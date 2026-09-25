import UIKit

/// Core Graphics/UIKit port of `PenaltyBannerRenderer.kt`. Renders the
/// "Jäähy" banner into a single `CGImage`, displayed stacked directly above
/// the goal banner (see `HaishinKitOverlayRenderer`).
final class PenaltyBannerCGRenderer {
    private let width: CGFloat
    private let height: CGFloat

    init(width: CGFloat = 720, height: CGFloat = 110) {
        self.width = width
        self.height = height
    }

    /// [penalizedTeamShortName] mirrors Android: resolved by the caller
    /// from `event.penalizedTeam`. Nil omits it, falling back to a bare
    /// "Jäähy".
    func render(event: PenaltyEvent, penalizedTeamShortName: String? = nil) -> CGImage? {
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: width, height: height))
        let image = renderer.image { ctx in
            let cg = ctx.cgContext
            let cx = width / 2

            let bgPath = UIBezierPath(roundedRect: CGRect(x: 0, y: 0, width: width, height: height), cornerRadius: 14)
            UIColor.black.withAlphaComponent(210.0 / 255.0).setFill()
            bgPath.fill()

            let titleFont = UIFont.boldSystemFont(ofSize: 38)
            let playerFont = UIFont.boldSystemFont(ofSize: 30)

            let player = event.player
            let reason = [event.reasonCode, event.reasonText]
                .filter { !$0.isEmpty }
                .joined(separator: ", ")
            let header = "Jäähy" + ((penalizedTeamShortName?.isEmpty ?? true) ? "" : " \(penalizedTeamShortName!)")
            let title = reason.isEmpty ? header : "\(header) (\(reason))"

            if !player.name.isEmpty {
                drawCentered(title, in: cg, x: cx, y: 48, font: titleFont)
                drawCentered("#\(player.number)  \(player.name)", in: cg, x: cx, y: 88, font: playerFont)
            } else {
                drawCentered(title, in: cg, x: cx, y: height / 2, font: titleFont)
            }
        }
        return image.cgImage
    }

    private func drawCentered(_ text: String, in cg: CGContext, x: CGFloat, y: CGFloat, font: UIFont) {
        let paragraph = NSMutableParagraphStyle()
        paragraph.alignment = .center
        let attrs: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: UIColor.white, .paragraphStyle: paragraph]
        let attributed = NSAttributedString(string: text, attributes: attrs)
        let size = attributed.size()
        attributed.draw(at: CGPoint(x: x - size.width / 2, y: y - size.height / 2))
    }
}
