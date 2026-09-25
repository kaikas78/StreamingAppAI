import Foundation

// SavedTeam (a struct, declared in Domain/StreamingDomainModels.swift) now
// conforms to Codable directly at its declaration rather than via an
// extension here -- Swift only auto-synthesizes a struct's
// encode(to:)/init(from:) when the conformance is declared in the same
// file as the struct itself (see the 2026-09-25 CI run this fixes:
// "extension outside of file declaring struct 'SavedTeam' prevents
// automatic synthesis"), and this file is a different one.

/// Port of Android's `SavedTeamDao` (Room). Backed by a single JSON file
/// (an array of `SavedTeam`) in the app's Documents directory, same
/// pattern as `AdvertisementStore` — see that file's header for why plain
/// files are preferred over a database here.
final class SavedTeamStore {
    private let fileURL: URL
    private let queue = DispatchQueue(label: "SavedTeamStore")

    init(directory: URL? = nil) {
        let dir = directory ?? FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        self.fileURL = dir.appendingPathComponent("saved_teams.json")
    }

    /// Alphabetical by name, matching Android's `SavedTeamDao.getAll()`.
    func getAll() -> Result<[SavedTeam], Error> {
        queue.sync {
            do {
                return .success(try readAll().sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending })
            } catch {
                return .failure(error)
            }
        }
    }

    func upsert(_ team: SavedTeam) -> Result<Void, Error> {
        queue.sync {
            do {
                var all = (try? readAll()) ?? []
                all.removeAll { $0.id == team.id }
                all.append(team)
                try write(all)
                return .success(())
            } catch {
                return .failure(error)
            }
        }
    }

    func deleteById(_ id: String) -> Result<Void, Error> {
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

    private func readAll() throws -> [SavedTeam] {
        guard FileManager.default.fileExists(atPath: fileURL.path) else { return [] }
        let data = try Data(contentsOf: fileURL)
        if data.isEmpty { return [] }
        return try JSONDecoder().decode([SavedTeam].self, from: data)
    }

    private func write(_ teams: [SavedTeam]) throws {
        let data = try JSONEncoder().encode(teams)
        try data.write(to: fileURL, options: .atomic)
    }
}
