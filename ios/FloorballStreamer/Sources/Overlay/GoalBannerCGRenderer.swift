import UIKit

/// Core Graphics/UIKit port of `GoalBannerRenderer.kt`. Renders "MAALI!" +
/// scorer/assist into a single `CGImage`, displayed bottom-centre via one
/// `ImageScreenObject` (see `HaishinKitOverlayRenderer`).
final class GoalBannerCGRenderer {
    private let width: CGFloat
    private let height: CGFloat

    init(width: CGFloat = 720, height: CGFloat = 110) {
        self.width = width
        self.height = height
    }

    /// [scoringTeamShortName] mirrors Android: resolved by the caller from
    /// `event.scoringTeam`, since `GoalEvent` itself only knows the side,
    /// not team names. Nil omits it, falling back to a bare "MAALI!".
    func render(event: GoalEvent, scoringTeamShortName: String? = nil) -> CGImage? {
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: width, height: height))
        let image = renderer.image { ctx in
            let cg = ctx.cgContext
            let cx = width / 2

            let bgPath = UIBezierPath(roundedRect: CGRect(x: 0, y: 0, width: width, height: height), cornerRadius: 14)
            UIColor.black.withAlphaComponent(210.0 / 255.0).setFill()
            bgPath.fill()

            let titleFont = UIFont.boldSystemFont(ofSize: 46)
            let playerFont = UIFont.boldSystemFont(ofSize: 30)
            let title = (scoringTeamShortName?.isEmpty ?? true) ? "MAALI!" : "MAALI! \(scoringTeamShortName!)"

            let scorer = event.scorer
            let assist = event.assist

            if let assist {
                drawCentered(title, in: cg, x: cx, y: 52, font: titleFont)
                drawCentered("#\(scorer.number)  \(scorer.name)  (#\(assist.number) \(assist.name))", in: cg, x: cx, y: 90, font: playerFont)
            } else if !scorer.name.isEmpty {
                drawCentered(title, in: cg, x: cx, y: 52, font: titleFont)
                drawCentered("#\(scorer.number)  \(scorer.name)", in: cg, x: cx, y: 90, font: playerFont)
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
