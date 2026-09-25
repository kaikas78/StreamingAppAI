import Foundation
import CoreGraphics

/// Mirrors `OverlayRendererPort` (shared/src/commonMain/.../domain/port/
/// outbound/OverlayRendererPort.kt), the outbound port Android's
/// `OpenGlOverlayAdapter` implements.
///
/// Deliberately DROPS `getCameraInputSurface()`: that method exists on
/// Android because Camera2 needs an explicit `Surface` target to draw into
/// before the GL compositor can read from it. On iOS, per Phase 1's AC1.1,
/// HaishinKit's `attachCamera` already owns capture end-to-end — there is
/// no separate "camera input surface" for this port to hand back. This is
/// a deliberate architectural divergence, not an oversight (see
/// specs/features/ios-phase2-overlay-compositor.md, Files to Modify).
protocol OverlayRendering: AnyObject {
    /// Must be called once before any other method. [width]/[height] are
    /// the stream's output pixel dimensions (matching the encoder's
    /// configured resolution).
    func initialize(width: Int, height: Int)

    func updateScoreboard(_ state: ScoreboardState)
    func updateAdvertisement(_ ad: Advertisement?)

    /// [scoringTeamShortName] mirrors Android: resolved by the caller from
    /// [event.scoringTeam] against the game's actual team names, not
    /// looked up here.
    func updateGoalBanner(_ event: GoalEvent?, scoringTeamShortName: String?)

    /// [penalizedTeamShortName] mirrors Android: resolved by the caller.
    func updatePenaltyBanner(_ event: PenaltyEvent?, penalizedTeamShortName: String?)

    func updateReplayIndicator(_ visible: Bool)

    /// [normX]/[normY] are top-left fractions (0.0–1.0) of the stream
    /// frame, matching Android's drag-to-position behavior exactly (see
    /// AC2.2's positioning discussion — inferred, not verified).
    func updateScoreboardPosition(normX: Float, normY: Float)

    func release()
}
