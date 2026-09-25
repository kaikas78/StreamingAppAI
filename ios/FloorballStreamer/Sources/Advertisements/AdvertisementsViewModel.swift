import Foundation
import PDFKit

/// Backs BOTH the standalone Advertisements screen and Overlay Settings'
/// ad section — Android has two independent view models over the same
/// storage (a known, called-out duplication); this is the deliberate
/// unification described in AC4.6. Inject ONE shared instance (see
/// `FloorballStreamerApp.swift`) so both screens observe the same state.
@MainActor
final class AdvertisementsViewModel: ObservableObject {
    @Published private(set) var ads: [Advertisement] = []
    @Published var errorMessage: String?

    private let store: AdvertisementStore

    init(store: AdvertisementStore = AdvertisementStore()) {
        self.store = store
        refresh()
    }

    func refresh() {
        switch store.getAdvertisements() {
        case .success(let list):
            ads = list.sorted { $0.order < $1.order }
        case .failure(let error):
            errorMessage = error.localizedDescription
        }
    }

    /// Imports files picked via `fileImporter`. Images become one
    /// `Advertisement` each; a PDF is split into one `Advertisement` per
    /// page (`mediaType = .pdfPage`) — mirrors Android's PDF-splitting
    /// logic in both `OverlaySettingsViewModel.importFiles` and the
    /// Advertisements screen's own copy (unified here, see AC4.6).
    func importFiles(_ urls: [URL]) {
        for url in urls {
            let accessed = url.startAccessingSecurityScopedResource()
            defer { if accessed { url.stopAccessingSecurityScopedResource() } }

            let ext = url.pathExtension.lowercased()
            if ext == "pdf" {
                importPdf(url)
            } else if ["png", "jpg", "jpeg", "heic", "gif"].contains(ext) {
                importImage(url, name: url.deletingPathExtension().lastPathComponent)
            } else {
                errorMessage = "Unsupported file type: \(url.lastPathComponent)"
            }
        }
        refresh()
    }

    /// URL-based ad add — matches Android's Overlay Settings "name + Image
    /// URL" path. `AdImageLoader` (Phase 2) only loads local file paths
    /// today (see its header comment), so a remote-URL ad will not render
    /// on the live overlay until Track B teaches it to download/cache
    /// remote images. Flagged here rather than silently assumed to work.
    func addFromUrl(name: String, imageUrlString: String) {
        let trimmedName = name.trimmingCharacters(in: .whitespaces)
        let trimmedUrl = imageUrlString.trimmingCharacters(in: .whitespaces)
        guard !trimmedName.isEmpty, !trimmedUrl.isEmpty else { return }
        save(Advertisement(id: UUID().uuidString, name: trimmedName, sourceUri: trimmedUrl, mediaType: .image, order: nextOrder()))
        refresh()
    }

    func delete(_ id: String) {
        _ = store.deleteAdvertisement(id: id)
        refresh()
    }

    func clearAll() {
        for ad in ads { _ = store.deleteAdvertisement(id: ad.id) }
        refresh()
    }

    func setIncludeInRotation(_ id: String, _ include: Bool) {
        guard let ad = ads.first(where: { $0.id == id }) else { return }
        save(Advertisement(id: ad.id, name: ad.name, sourceUri: ad.sourceUri, mediaType: ad.mediaType, pageIndex: ad.pageIndex, durationSeconds: ad.durationSeconds, order: ad.order, includeInRotation: include))
        refresh()
    }

    // MARK: - Private

    private func importImage(_ url: URL, name: String) {
        guard let localPath = copyIntoAppStorage(url) else { return }
        save(Advertisement(id: UUID().uuidString, name: name, sourceUri: localPath, mediaType: .image, order: nextOrder()))
    }

    private func importPdf(_ url: URL) {
        guard let localPath = copyIntoAppStorage(url), let document = PDFDocument(url: URL(fileURLWithPath: localPath)) else {
            errorMessage = "Could not read PDF: \(url.lastPathComponent)"
            return
        }
        let baseName = url.deletingPathExtension().lastPathComponent
        for pageIndex in 0..<document.pageCount {
            save(Advertisement(id: UUID().uuidString, name: "\(baseName) p\(pageIndex + 1)", sourceUri: localPath, mediaType: .pdfPage, pageIndex: pageIndex, order: nextOrder()))
        }
    }

    private func save(_ ad: Advertisement) {
        if case .failure(let error) = store.saveAdvertisement(ad) {
            errorMessage = error.localizedDescription
        }
    }

    private func nextOrder() -> Int {
        (ads.map(\.order).max() ?? -1) + 1
    }

    /// Copies an imported file into the app's own Documents directory so
    /// it survives after the file picker's security-scoped access ends —
    /// `AdImageLoader`/`PDFDocument` both need a stable local path.
    private func copyIntoAppStorage(_ sourceURL: URL) -> String? {
        let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("ads", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let destination = dir.appendingPathComponent("\(UUID().uuidString)_\(sourceURL.lastPathComponent)")
        do {
            try FileManager.default.copyItem(at: sourceURL, to: destination)
            return destination.path
        } catch {
            errorMessage = "Could not import \(sourceURL.lastPathComponent): \(error.localizedDescription)"
            return nil
        }
    }
}
