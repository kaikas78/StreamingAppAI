import UIKit
import PDFKit

/// Port of `LocalAdRenderer.kt`. Loads advertisement images from local file
/// paths (Android's `content://` becomes a plain file path/URL on iOS —
/// same substitution as `TeamLogoLoader`). Supports IMAGE and PDF_PAGE
/// media types, cached by "<ad.id>_<ad.pageIndex>".
///
/// Not in the original Files to Modify table in
/// ios-phase2-overlay-compositor.md — added while implementing, since
/// `updateAdvertisement` needs somewhere to load images from. Mirrors
/// `LocalAdRenderer`'s scope exactly (image + PDF page, cache-on-success
/// only); does not port the Android-specific EXIF-orientation correction
/// (`ExifInterface`), since `UIImage(contentsOfFile:)` already honors EXIF
/// orientation automatically on iOS — a real platform difference, not a
/// gap.
final class AdImageLoader {
    private var cache: [String: CGImage?] = [:]
    private let queue = DispatchQueue(label: "AdImageLoader", qos: .utility)

    /// Loads (and caches) the image for [ad], calling [completion] on an
    /// unspecified background queue. Blocking work happens off the calling
    /// thread; call from anywhere.
    func load(_ ad: Advertisement, completion: @escaping (CGImage?) -> Void) {
        let key = "\(ad.id)_\(ad.pageIndex)"
        queue.async { [weak self] in
            guard let self else { return }
            if let cached = self.cache[key] {
                DispatchQueue.main.async { completion(cached) }
                return
            }
            let image: CGImage?
            switch ad.mediaType {
            case .image:
                image = UIImage(contentsOfFile: ad.sourceUri)?.cgImage
            case .pdfPage:
                image = Self.renderPdfPage(path: ad.sourceUri, pageIndex: ad.pageIndex)
            }
            self.cache[key] = image
            DispatchQueue.main.async { completion(image) }
        }
    }

    func release() {
        queue.sync { cache.removeAll() }
    }

    /// Renders a PDF page at roughly 1280 px wide, preserving aspect ratio
    /// — same target size as Android's `loadPdfPage`. Uses PDFKit
    /// (`PDFDocument`/`PDFPage`), the standard iOS equivalent of Android's
    /// `PdfRenderer`. This is the least-tested path here, same as Android's
    /// own PDF-ad support being its least common case.
    private static func renderPdfPage(path: String, pageIndex: Int) -> CGImage? {
        guard let document = PDFDocument(url: URL(fileURLWithPath: path)),
              pageIndex < document.pageCount,
              let page = document.page(at: pageIndex) else { return nil }
        let pageRect = page.bounds(for: .mediaBox)
        let targetWidth: CGFloat = 1280
        let scale = targetWidth / pageRect.width
        let targetSize = CGSize(width: targetWidth, height: pageRect.height * scale)

        let renderer = UIGraphicsImageRenderer(size: targetSize)
        let image = renderer.image { ctx in
            UIColor.white.setFill()
            ctx.fill(CGRect(origin: .zero, size: targetSize))
            let cg = ctx.cgContext
            cg.translateBy(x: 0, y: targetSize.height)
            cg.scaleBy(x: scale, y: -scale)
            page.draw(with: .mediaBox, to: cg)
        }
        return image.cgImage
    }
}
