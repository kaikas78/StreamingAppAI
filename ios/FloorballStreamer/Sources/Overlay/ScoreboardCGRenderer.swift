import UIKit
import CoreGraphics

/// Core Graphics/UIKit port of `ScoreboardRenderer.kt` — read in full for
/// this port; every zone, color fallback, and text-fit rule below mirrors
/// it line-for-line where iOS APIs allow. Renders a `ScoreboardState` to a
/// single `CGImage` that `HaishinKitOverlayRenderer` uploads into one
/// `ImageScreenObject`, instead of Android's GL texture upload.
///
/// Layout (left → right), identical to Android:
///   HOME  │  score  │  AWAY  │  Erä N  MM:SS
final class ScoreboardCGRenderer {
    private let width: CGFloat
    private let height: CGFloat

    private static let minTeamTextSize: CGFloat = 15
    private static let teamTextEdgePad: CGFloat = 6
    private static let baseTeamTextSize: CGFloat = 26

    init(width: CGFloat = 720, height: CGFloat = 80) {
        self.width = width
        self.height = height
    }

    /// [homeLogo]/[awayLogo] are whatever `TeamLogoLoader` currently has
    /// cached — nil draws no logo (not yet loaded, load failed, or none
    /// set). This method never touches disk/network itself; the caller
    /// (`HaishinKitOverlayRenderer`) is responsible for kicking off async
    /// loads, mirroring Android's `updateScoreboard`/`TeamLogoLoader` split.
    func render(state: ScoreboardState, homeLogo: CGImage? = nil, awayLogo: CGImage? = nil) -> CGImage? {
        let defaultBg = parseHexColor(state.bgColorHex, fallback: UIColor(white: 0, alpha: 0.8))
        let textColor = parseHexColor(state.textColorHex, fallback: .white)
        let homeBg = state.homeTeam.bgColorHex.flatMap { $0.isEmpty ? nil : parseHexColor($0, fallback: defaultBg) } ?? defaultBg
        let awayBg = state.awayTeam.bgColorHex.flatMap { $0.isEmpty ? nil : parseHexColor($0, fallback: defaultBg) } ?? defaultBg
        let scoreClockBg = state.scoreClockBgColorHex.flatMap { $0.isEmpty ? nil : parseHexColor($0, fallback: defaultBg) } ?? defaultBg
        let dividerColor = textColor.withAlphaComponent(120.0 / 255.0)

        let renderer = UIGraphicsImageRenderer(size: CGSize(width: width, height: height))
        let image = renderer.image { ctx in
            let cg = ctx.cgContext
            let midY = height / 2

            // Clip to the overall rounded shape first so the zone edges
            // inside stay sharp while the outer corners stay rounded.
            let bgRect = CGRect(x: 0, y: 0, width: width, height: height)
            let clipPath = UIBezierPath(roundedRect: bgRect, cornerRadius: 12)
            cg.saveGState()
            clipPath.addClip()

            let scoreAreaRight: CGFloat = 490
            let scoreCenterX = scoreAreaRight / 2
            let scoreBandHalfWidth: CGFloat = 60
            let scoreBandLeft = scoreCenterX - scoreBandHalfWidth
            let scoreBandRight = scoreCenterX + scoreBandHalfWidth

            homeBg.setFill()
            cg.fill(CGRect(x: 0, y: 0, width: scoreBandLeft, height: height))
            scoreClockBg.setFill()
            cg.fill(CGRect(x: scoreBandLeft, y: 0, width: scoreBandRight - scoreBandLeft, height: height))
            awayBg.setFill()
            cg.fill(CGRect(x: scoreBandRight, y: 0, width: scoreAreaRight - scoreBandRight, height: height))
            scoreClockBg.setFill()
            cg.fill(CGRect(x: scoreAreaRight, y: 0, width: width - scoreAreaRight, height: height))
            cg.restoreGState()

            let homeText = state.homeTeam.shortName
            let awayText = state.awayTeam.shortName
            let scoreText = "\(state.score.homeGoals)  –  \(state.score.awayGoals)"

            let logoSize: CGFloat = height - 16
            let logoPad: CGFloat = 8
            var homeTextX: CGFloat = 16
            var awayTextRight: CGFloat = scoreAreaRight - 16

            if let homeLogo {
                let dst = CGRect(x: logoPad, y: logoPad, width: logoSize, height: logoSize)
                cg.draw(homeLogo, in: dst)
                homeTextX = logoPad + logoSize + 8
            }
            if let awayLogo {
                let dst = CGRect(x: scoreAreaRight - logoPad - logoSize, y: logoPad, width: logoSize, height: logoSize)
                cg.draw(awayLogo, in: dst)
                awayTextRight = scoreAreaRight - logoPad - logoSize - 8
            }

            let teamFont = UIFont.boldSystemFont(ofSize: Self.baseTeamTextSize)
            let homeFontSize = fitTeamTextSize(homeText, maxWidth: scoreBandLeft - homeTextX - Self.teamTextEdgePad, font: teamFont)
            drawText(homeText, in: cg, at: CGPoint(x: homeTextX, y: midY), font: teamFont.withSize(homeFontSize), color: textColor, alignment: .left)

            drawText(scoreText, in: cg, at: CGPoint(x: scoreCenterX, y: midY), font: .boldSystemFont(ofSize: 36), color: textColor, alignment: .center)

            let awayFontSize = fitTeamTextSize(awayText, maxWidth: awayTextRight - scoreBandRight - Self.teamTextEdgePad, font: teamFont)
            drawText(awayText, in: cg, at: CGPoint(x: awayTextRight, y: midY), font: teamFont.withSize(awayFontSize), color: textColor, alignment: .right)

            // ── Period + clock section ──────────────────────────────────
            let showRound = state.roundDisplayVisible
            let showClock = state.clockVisible
            if showRound || showClock {
                cg.setStrokeColor(dividerColor.cgColor)
                cg.setLineWidth(1.5)
                cg.move(to: CGPoint(x: scoreAreaRight, y: 8))
                cg.addLine(to: CGPoint(x: scoreAreaRight, y: height - 8))
                cg.strokePath()

                let sectionMid = scoreAreaRight + (width - scoreAreaRight) / 2
                let gap: CGFloat = 6
                let periodFont = UIFont.boldSystemFont(ofSize: 22)
                let clockFont = UIFont.monospacedDigitSystemFont(ofSize: 22, weight: .bold)

                let periodText = showRound ? periodLabel(state.score.period) : ""
                let clockText = showClock ? formatClock(displayClockSeconds(state)) : ""

                if !periodText.isEmpty && !clockText.isEmpty {
                    let periodW = (periodText as NSString).size(withAttributes: [.font: periodFont]).width
                    let clockW = (clockText as NSString).size(withAttributes: [.font: clockFont]).width
                    let startX = sectionMid - (periodW + gap + clockW) / 2
                    drawText(periodText, in: cg, at: CGPoint(x: startX, y: midY), font: periodFont, color: textColor, alignment: .left)
                    drawText(clockText, in: cg, at: CGPoint(x: startX + periodW + gap, y: midY), font: clockFont, color: textColor, alignment: .left)
                } else if !periodText.isEmpty {
                    drawText(periodText, in: cg, at: CGPoint(x: sectionMid, y: midY), font: periodFont, color: textColor, alignment: .center)
                } else if !clockText.isEmpty {
                    drawText(clockText, in: cg, at: CGPoint(x: sectionMid, y: midY), font: clockFont, color: textColor, alignment: .center)
                }
            }
        }
        return image.cgImage
    }

    // MARK: - Helpers

    /// Draws [text] vertically centered on [point.y] the way Android's
    /// baseline math (`midY + textSize/3`) approximates — UIKit draws from
    /// a bounding-box origin rather than a baseline, so this centers the
    /// box on [point.y] directly instead of replicating that baseline
    /// offset exactly. Close enough visually; revisit if a device render
    /// looks vertically off.
    private func drawText(_ text: String, in cg: CGContext, at point: CGPoint, font: UIFont, color: UIColor, alignment: NSTextAlignment) {
        let paragraph = NSMutableParagraphStyle()
        paragraph.alignment = alignment
        let attrs: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: color, .paragraphStyle: paragraph]
        let attributed = NSAttributedString(string: text, attributes: attrs)
        let size = attributed.size()
        var origin = CGPoint(x: point.x, y: point.y - size.height / 2)
        switch alignment {
        case .center: origin.x = point.x - size.width / 2
        case .right: origin.x = point.x - size.width
        default: break
        }
        attributed.draw(at: origin)
    }

    /// Mirrors `fitTeamTextSize` — the largest size (capped at
    /// `baseTeamTextSize`, floored at `minTeamTextSize`) at which [text]
    /// measures within [maxWidth].
    private func fitTeamTextSize(_ text: String, maxWidth: CGFloat, font: UIFont) -> CGFloat {
        guard maxWidth > 0 else { return Self.minTeamTextSize }
        let measured = (text as NSString).size(withAttributes: [.font: font]).width
        guard measured > maxWidth else { return Self.baseTeamTextSize }
        let fitted = Self.baseTeamTextSize * (maxWidth / measured) * 0.97
        return max(fitted, Self.minTeamTextSize)
    }

    private func periodLabel(_ period: Period) -> String {
        switch period {
        case .inProgress(let number): return "Erä \(number)"
        case .intermission: return "Tauko"
        case .finished: return "Loppu"
        case .notStarted: return "Erä 1"
        }
    }

    private func formatClock(_ totalSeconds: Int) -> String {
        let s = max(totalSeconds, 0)
        return String(format: "%d:%02d", s / 60, s % 60)
    }

    private func displayClockSeconds(_ state: ScoreboardState) -> Int {
        guard state.showTotalGameClock else { return state.score.gameTimeSeconds }
        let periodNumber: Int
        if case .inProgress(let number) = state.score.period { periodNumber = number } else { periodNumber = 1 }
        return state.score.gameTimeSeconds + max(periodNumber - 1, 0) * state.maxRoundTimeSeconds
    }
}

/// Parses an ARGB hex string (`#AARRGGBB` or `#RRGGBB`), matching Android's
/// `Color.parseColor` behavior used throughout the overlay renderers.
/// Falls back to [fallback] on any parse failure.
func parseHexColor(_ hex: String, fallback: UIColor) -> UIColor {
    var s = hex.trimmingCharacters(in: .whitespaces)
    guard s.hasPrefix("#") else { return fallback }
    s.removeFirst()
    guard let value = UInt64(s, radix: 16) else { return fallback }
    switch s.count {
    case 8:
        let a = CGFloat((value >> 24) & 0xFF) / 255
        let r = CGFloat((value >> 16) & 0xFF) / 255
        let g = CGFloat((value >> 8) & 0xFF) / 255
        let b = CGFloat(value & 0xFF) / 255
        return UIColor(red: r, green: g, blue: b, alpha: a)
    case 6:
        let r = CGFloat((value >> 16) & 0xFF) / 255
        let g = CGFloat((value >> 8) & 0xFF) / 255
        let b = CGFloat(value & 0xFF) / 255
        return UIColor(red: r, green: g, blue: b, alpha: 1)
    default:
        return fallback
    }
}
