import UIKit
import HaishinKit

/// Implements `OverlayRendering` using HaishinKit's own `Screen`/
/// `ScreenObject` compositor, per the design decision in
/// specs/features/ios-phase2-overlay-compositor.md.
///
/// ── AC2.1 (the big open question) ───────────────────────────────────────
/// How a `Screen` reaches the published RTMP output was NOT found directly
/// documented (the fetched `RTMPStream` reference page didn't show a
/// `screen` property at all), but was pieced together from real, confirmed
/// evidence on `IOStream` (which `RTMPStream` is-a):
///   - `IOStream.screen: Screen` — "The offscreen rendering object."
///   - `IOStream.attachCamera(_:track:configuration:)` takes a `track`
///     number, and `VideoTrackScreenObject.track: UInt8` — "the track
///     number how the displays the visual content" — is the same kind of
///     number. Attaching the camera on `HaishinKitTrack.camera` (see
///     RTMPPublisher.swift) and building a `VideoTrackScreenObject` with
///     that same track number is the mechanism this class relies on to
///     get the live camera into the `Screen`'s composite.
///   - `IOStream.videoMixerSettings: IOVideoMixerSettings` has a `mode`
///     (`"the image rendering mode"`) and `mainTrack: UInt8`, strongly
///     suggesting there IS a mixer mode that renders through `screen`
///     rather than passing the main track straight through — but the
///     `Mode` enum's actual case names were not found in the fetched docs.
/// This chain is real evidence, not a guess pulled from thin air, but it
/// stops short of a working example. **First thing to verify on a real
/// device**: does simply adding children to `rtmpStream.screen` change the
/// published output at all, or does `videoMixerSettings.mode` need to be
/// set to something first? If the published stream still shows only the
/// raw camera with no overlay, that mixer mode is where to look next.
///
/// ── Design choices carried over from Android ────────────────────────────
/// Each overlay layer is one `ImageScreenObject` fed a single `CGImage`
/// rendered off-screen (`ScoreboardCGRenderer` etc.) — mirrors
/// `OpenGlOverlayAdapter`'s one-bitmap-per-layer approach, not a tree of
/// live `TextScreenObject`/`ImageScreenObject` children. Visibility is
/// `isVisible` toggling rather than `addChild`/`removeChild` churn, so
/// z-order (set once, at `initialize`) never has to be reasoned about
/// again: camera (bottom) → scoreboard → ad → goal banner → penalty
/// banner → replay badge (top), matching Android's draw order exactly.
///
/// All `Screen`/`ScreenObject` mutations are funneled through a private
/// serial queue — HaishinKit's own thread-safety for these calls is not
/// documented either way, and Android's equivalent (a single dedicated GL
/// thread) suggests it's the safer default to assume nothing here is
/// thread-safe until proven otherwise.
final class HaishinKitOverlayRenderer: OverlayRendering {
    private let stream: RTMPStream
    private let queue = DispatchQueue(label: "HaishinKitOverlayRenderer")

    private let scoreboardRenderer = ScoreboardCGRenderer()
    private let goalBannerRenderer = GoalBannerCGRenderer()
    private let penaltyBannerRenderer = PenaltyBannerCGRenderer()
    private let teamLogoLoader = TeamLogoLoader()
    private let adImageLoader = AdImageLoader()

    private var cameraTrackObject: VideoTrackScreenObject?
    private var scoreboardObject: ImageScreenObject?
    private var adObject: ImageScreenObject?
    private var goalBannerObject: ImageScreenObject?
    private var penaltyBannerObject: ImageScreenObject?
    private var replayObject: ImageScreenObject?

    private var frameWidth: CGFloat = 0
    private var frameHeight: CGFloat = 0
    private var lastScoreboardState: ScoreboardState?

    init(stream: RTMPStream) {
        self.stream = stream
    }

    func initialize(width: Int, height: Int) {
        let w = CGFloat(width)
        let h = CGFloat(height)
        queue.async { [weak self] in
            guard let self else { return }
            self.frameWidth = w
            self.frameHeight = h

            let screen = self.stream.screen
            screen.size = CGSize(width: w, height: h)
            screen.backgroundColor = UIColor.black.cgColor

            let camera = VideoTrackScreenObject()
            camera.track = HaishinKitTrack.camera
            camera.videoGravity = .resizeAspectFill
            camera.horizontalAlignment = .left
            camera.verticalAlignment = .top
            camera.size = CGSize(width: w, height: h)
            self.cameraTrackObject = camera

            let scoreboard = ImageScreenObject()
            scoreboard.size = CGSize(width: 720, height: 80)
            scoreboard.horizontalAlignment = .left
            scoreboard.verticalAlignment = .top
            scoreboard.isVisible = false
            self.scoreboardObject = scoreboard

            let ad = ImageScreenObject()
            ad.size = CGSize(width: w, height: h)
            ad.horizontalAlignment = .left
            ad.verticalAlignment = .top
            ad.isVisible = false
            self.adObject = ad

            let goalBanner = ImageScreenObject()
            goalBanner.size = CGSize(width: 720, height: 110)
            goalBanner.horizontalAlignment = .center
            goalBanner.verticalAlignment = .bottom
            goalBanner.layoutMargin = NSEdgeInsets(top: 0, left: 0, bottom: 30, right: 0)
            goalBanner.isVisible = false
            self.goalBannerObject = goalBanner

            let penaltyBanner = ImageScreenObject()
            penaltyBanner.size = CGSize(width: 720, height: 110)
            penaltyBanner.horizontalAlignment = .center
            penaltyBanner.verticalAlignment = .bottom
            penaltyBanner.layoutMargin = NSEdgeInsets(top: 0, left: 0, bottom: 150, right: 0)
            penaltyBanner.isVisible = false
            self.penaltyBannerObject = penaltyBanner

            let replay = ImageScreenObject()
            replay.size = CGSize(width: 220, height: 60)
            replay.horizontalAlignment = .left
            replay.verticalAlignment = .top
            replay.layoutMargin = NSEdgeInsets(top: 20, left: 20, bottom: 0, right: 0)
            replay.isVisible = false
            self.replayObject = replay

            // Order matters: added bottom-to-top, matching Android's draw
            // order. addChild's throws-or-not is unconfirmed (see this
            // file's AC2.1 note) — `try?` either swallows a real error
            // silently (wrong) or is simply unneeded (harmless); this is
            // the first spot to correct once Xcode shows the real
            // signature.
            for object in [camera, scoreboard, ad, goalBanner, penaltyBanner, replay] {
                try? screen.addChild(object)
            }
        }
    }

    func updateScoreboard(_ state: ScoreboardState) {
        lastScoreboardState = state
        let homeLogoUri = state.homeTeam.logoUri.flatMap { $0.isEmpty ? nil : $0 }
        let awayLogoUri = state.awayTeam.logoUri.flatMap { $0.isEmpty ? nil : $0 }

        let homeLogo = homeLogoUri.flatMap { teamLogoLoader.cached($0) }
        let awayLogo = awayLogoUri.flatMap { teamLogoLoader.cached($0) }

        // Kick off a background load for any logo not yet cached, then
        // re-render this exact state once it lands — mirrors Android's
        // updateScoreboard/TeamLogoLoader recursion-avoidance exactly (the
        // follow-up call finds the logo already cached, so it won't loop).
        if let homeLogoUri, !teamLogoLoader.isCached(homeLogoUri) {
            teamLogoLoader.load(homeLogoUri) { [weak self] image in
                guard image != nil, let self, let latest = self.lastScoreboardState else { return }
                self.updateScoreboard(latest)
            }
        }
        if let awayLogoUri, !teamLogoLoader.isCached(awayLogoUri) {
            teamLogoLoader.load(awayLogoUri) { [weak self] image in
                guard image != nil, let self, let latest = self.lastScoreboardState else { return }
                self.updateScoreboard(latest)
            }
        }

        guard let cgImage = scoreboardRenderer.render(state: state, homeLogo: homeLogo, awayLogo: awayLogo) else { return }
        queue.async { [weak self] in
            guard let scoreboard = self?.scoreboardObject else { return }
            scoreboard.cgImage = cgImage
            scoreboard.isVisible = true
            scoreboard.invalidateLayout()
        }
    }

    func updateAdvertisement(_ ad: Advertisement?) {
        guard let ad else {
            queue.async { [weak self] in self?.adObject?.isVisible = false }
            return
        }
        adImageLoader.load(ad) { [weak self] image in
            guard let self else { return }
            self.queue.async {
                guard let adObject = self.adObject else { return }
                if let image {
                    adObject.cgImage = image
                    adObject.isVisible = true
                } else {
                    adObject.isVisible = false
                }
            }
        }
    }

    func updateGoalBanner(_ event: GoalEvent?, scoringTeamShortName: String? = nil) {
        guard let event else {
            queue.async { [weak self] in self?.goalBannerObject?.isVisible = false }
            return
        }
        guard let cgImage = goalBannerRenderer.render(event: event, scoringTeamShortName: scoringTeamShortName) else { return }
        queue.async { [weak self] in
            guard let banner = self?.goalBannerObject else { return }
            banner.cgImage = cgImage
            banner.isVisible = true
        }
    }

    func updatePenaltyBanner(_ event: PenaltyEvent?, penalizedTeamShortName: String? = nil) {
        guard let event else {
            queue.async { [weak self] in self?.penaltyBannerObject?.isVisible = false }
            return
        }
        guard let cgImage = penaltyBannerRenderer.render(event: event, penalizedTeamShortName: penalizedTeamShortName) else { return }
        queue.async { [weak self] in
            guard let banner = self?.penaltyBannerObject else { return }
            banner.cgImage = cgImage
            banner.isVisible = true
        }
    }

    func updateReplayIndicator(_ visible: Bool) {
        queue.async { [weak self] in
            guard let self, let replay = self.replayObject else { return }
            if visible {
                replay.cgImage = self.renderReplayBadge()
            }
            replay.isVisible = visible
        }
    }

    /// [normX]/[normY] are top-left fractions of the frame (0.0–1.0) — see
    /// AC2.2. This maps them onto `layoutMargin.left`/`.top` with
    /// `horizontalAlignment = .left`/`verticalAlignment = .top` fixed at
    /// `initialize` time. Unverified against real rendered output; if a
    /// device test shows this doesn't behave like Android's free
    /// positioning, the documented fallback is to bake the offset directly
    /// into `ScoreboardCGRenderer`'s output image instead (a full-frame
    /// canvas with the scoreboard drawn at the target pixel offset).
    func updateScoreboardPosition(normX: Float, normY: Float) {
        queue.async { [weak self] in
            guard let self, let scoreboard = self.scoreboardObject, self.frameWidth > 0, self.frameHeight > 0 else { return }
            let left = CGFloat(normX) * self.frameWidth
            let top = CGFloat(normY) * self.frameHeight
            scoreboard.layoutMargin = NSEdgeInsets(top: top, left: left, bottom: 0, right: 0)
            scoreboard.invalidateLayout()
        }
    }

    func release() {
        queue.async { [weak self] in
            guard let self else { return }
            let screen = self.stream.screen
            for object in [self.cameraTrackObject, self.scoreboardObject, self.adObject, self.goalBannerObject, self.penaltyBannerObject, self.replayObject] {
                screen.removeChild(object)
            }
            self.cameraTrackObject = nil
            self.scoreboardObject = nil
            self.adObject = nil
            self.goalBannerObject = nil
            self.penaltyBannerObject = nil
            self.replayObject = nil
            self.frameWidth = 0
            self.frameHeight = 0
            self.lastScoreboardState = nil
        }
        teamLogoLoader.release()
        adImageLoader.release()
    }

    /// Port of `renderReplayBadge()` — a small red "REPLAY" badge.
    private func renderReplayBadge() -> CGImage? {
        let size = CGSize(width: 220, height: 60)
        let renderer = UIGraphicsImageRenderer(size: size)
        let image = renderer.image { ctx in
            let path = UIBezierPath(roundedRect: CGRect(origin: .zero, size: size), cornerRadius: 10)
            UIColor(red: 220.0 / 255, green: 40.0 / 255, blue: 40.0 / 255, alpha: 200.0 / 255).setFill()
            path.fill()

            let paragraph = NSMutableParagraphStyle()
            paragraph.alignment = .center
            let attrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.boldSystemFont(ofSize: 32),
                .foregroundColor: UIColor.white,
                .paragraphStyle: paragraph,
            ]
            let text = NSAttributedString(string: "REPLAY", attributes: attrs)
            let textSize = text.size()
            text.draw(at: CGPoint(x: (size.width - textSize.width) / 2, y: (size.height - textSize.height) / 2))
        }
        return image.cgImage
    }
}
