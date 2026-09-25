import Foundation

// `Advertisement`/`AdvertisementMediaType` are defined in Phase 2's
// OverlayModels.swift without Codable conformance (Phase 2 never persisted
// one). `AdvertisementMediaType` (a raw-value enum) can pick up Codable via
// a retroactive extension from any file, but `Advertisement` (a struct)
// cannot -- Swift only auto-synthesizes a struct's encode(to:)/init(from:)
// when the conformance is declared in the SAME file as the struct itself
// (see the 2026-09-25 CI run this fixes: "extension outside of file
// declaring struct 'Advertisement' prevents automatic synthesis"), so
// Advertisement now conforms directly at its declaration in OverlayModels.swift.
extension AdvertisementMediaType: Codable {}

/// Port of `RoomAssetAdapter.kt` — mirrors `AssetStoragePort`'s three
/// methods. Backed by a single JSON file (an array of `Advertisement`) in
/// the app's Documents directory rather than Room/SQLite, matching this
/// app's existing preference for simple file-based storage over a full
/// database where one isn't otherwise needed (see Phase 2's
/// `TeamLogoLoader`/`AdImageLoader`, also plain files).
final class AdvertisementStore {
    private let fileURL: URL
    private let queue = DispatchQueue(label: "AdvertisementStore")

    init(directory: URL? = nil) {
        let dir = directory ?? FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        self.fileURL = dir.appendingPathComponent("advertisements.json")
    }

    func saveAdvertisement(_ ad: Advertisement) -> Result<Void, Error> {
        queue.sync {
            do {
                var all = (try? readAll()) ?? []
                all.removeAll { $0.id == ad.id }
                all.append(ad)
                try write(all)
                return .success(())
            } catch {
                return .failure(error)
            }
        }
    }

    func getAdvertisements() -> Result<[Advertisement], Error> {
        queue.sync {
            do {
                return .success(try readAll())
            } catch {
                return .failure(error)
            }
        }
    }

    func deleteAdvertisement(id: String) -> Result<Void, Error> {
        queue.sync {
            do {
                var all = try readAll()
                all.removeAll { $0.id == id }
                try write(all)
                return .success(())
            } catch {
                return .failure(error)
            }
        }
    }

    // MARK: - Private

    private func readAll() throws -> [Advertisement] {
        guard FileManager.default.fileExists(atPath: fileURL.path) else { return [] }
        let data = try Data(contentsOf: fileURL)
        if data.isEmpty { return [] }
        return try JSONDecoder().decode([Advertisement].self, from: data)
    }

    private func write(_ ads: [Advertisement]) throws {
        let data = try JSONEncoder().encode(ads)
        try data.write(to: fileURL, options: .atomic)
    }
}
