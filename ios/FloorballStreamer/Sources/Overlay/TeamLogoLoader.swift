import UIKit

/// Port of `TeamLogoLoader.kt`. Loads and caches team-logo images for the
/// stream overlay (`ScoreboardCGRenderer`/`HaishinKitOverlayRenderer`) —
/// this is a separate rendering path from any on-screen SwiftUI preview,
/// same as on Android, so a logo shown in the app's own settings UI is not
/// automatically part of the composited stream without going through here.
///
/// Supports a plain `http(s)://` URL (typed into the logo field) and a
/// local file path (a photo picked on the phone) — the closest iOS
/// equivalent to Android's `content://`/`file://` split, since iOS has no
/// `content://` scheme.
///
/// All loading is async (`URLSession`/off-thread file read); callers must
/// not block on it. Mirrors Android's cache/no-cache-on-failure behavior so
/// a transient failure is retried on the next `updateScoreboard` call
/// instead of being permanently wedged.
final class TeamLogoLoader {
    private var cache: [String: CGImage] = [:]
    private let queue = DispatchQueue(label: "TeamLogoLoader", qos: .utility)

    /// Non-blocking cache lookup — safe to call from any thread/queue.
    func cached(_ uriString: String) -> CGImage? {
        queue.sync { cache[uriString] }
    }

    func isCached(_ uriString: String) -> Bool {
        queue.sync { cache[uriString] != nil }
    }

    /// Loads (and caches) the image at [uriString], calling [completion] on
    /// an unspecified background queue. Does not cache on failure, so a
    /// later call can retry — mirrors Android's rationale exactly (a
    /// transient network hiccup or a not-yet-propagated file permission
    /// shouldn't wedge a logo as "tried and failed" forever).
    func load(_ uriString: String, completion: @escaping (CGImage?) -> Void) {
        if let cached = cached(uriString) {
            completion(cached)
            return
        }
        guard let url = URL(string: uriString) else {
            completion(nil)
            return
        }
        if url.scheme == "http" || url.scheme == "https" {
            let task = URLSession.shared.dataTask(with: url) { [weak self] data, _, _ in
                guard let self, let data, let image = UIImage(data: data)?.cgImage else {
                    completion(nil)
                    return
                }
                self.queue.async { self.cache[uriString] = image }
                completion(image)
            }
            task.resume()
        } else {
            queue.async { [weak self] in
                guard let self else { completion(nil); return }
                let fileURL = url.isFileURL ? url : URL(fileURLWithPath: uriString)
                guard let data = try? Data(contentsOf: fileURL), let image = UIImage(data: data)?.cgImage else {
                    DispatchQueue.main.async { completion(nil) }
                    return
                }
                self.cache[uriString] = image
                DispatchQueue.main.async { completion(image) }
            }
        }
    }

    func release() {
        queue.sync { cache.removeAll() }
    }
}
