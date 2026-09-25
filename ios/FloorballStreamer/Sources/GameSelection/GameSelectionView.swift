import SwiftUI
import PhotosUI

struct GameSelectionView: View {
    @ObservedObject var viewModel: GameSelectionViewModel
    let onGameSelected: (Game) -> Void

    var body: some View {
        Group {
            if viewModel.torneopalEnabled {
                torneopalModeBody
            } else {
                manualModeBody
            }
        }
        .navigationTitle("Select Game")
        .toolbar {
            if viewModel.torneopalEnabled {
                ToolbarItem(placement: .primaryAction) {
                    Button { viewModel.refresh() } label: { Image(systemName: "arrow.clockwise") }
                }
            }
        }
        .onAppear { viewModel.onAppear() }
    }

    // MARK: - Torneopal mode

    private var torneopalModeBody: some View {
        VStack(spacing: 0) {
            dateSelectorRow
            rosterCard
            switch viewModel.loadState {
            case .loading:
                Spacer()
                ProgressView()
                Spacer()
            case .failure(let message):
                Spacer()
                VStack(spacing: 12) {
                    Text(message).multilineTextAlignment(.center).foregroundStyle(.secondary)
                    Button("Retry") { viewModel.refresh() }
                }
                .padding()
                Spacer()
            case .success(let games) where games.isEmpty:
                Spacer()
                VStack(spacing: 8) {
                    Text(viewModel.isAtToday ? "No games today" : "No games on the selected day")
                    Text("Try browsing forward, or refresh.").font(.caption).foregroundStyle(.secondary)
                    Button("Refresh") { viewModel.refresh() }
                }
                Spacer()
            case .success(let games):
                List(games, id: \.id.value) { game in
                    Button {
                        Task {
                            await viewModel.fetchRosters(for: game)
                            viewModel.saveRosters()
                            onGameSelected(game)
                        }
                    } label: {
                        HStack {
                            Text(game.homeTeam.name)
                            Text("vs").foregroundStyle(.secondary)
                            Text(game.awayTeam.name)
                        }
                    }
                }
                .listStyle(.plain)
            }
        }
    }

    private var dateSelectorRow: some View {
        HStack {
            Button { viewModel.goToPreviousDay() } label: { Image(systemName: "chevron.left") }
                .disabled(viewModel.isAtToday)
            Spacer()
            Button("Today") { viewModel.goToToday() }
            Spacer()
            Button { viewModel.goToNextDay() } label: { Image(systemName: "chevron.right") }
        }
        .padding(.horizontal)
        .padding(.vertical, 8)
    }

    private var rosterCard: some View {
        DisclosureGroup("Rosters") {
            VStack(alignment: .leading, spacing: 8) {
                rosterFetchField(label: "Home roster", csv: $viewModel.homeRosterCsv, state: viewModel.homeRosterFetchState)
                rosterFetchField(label: "Away roster", csv: $viewModel.awayRosterCsv, state: viewModel.awayRosterFetchState)
                Button("Save rosters") { viewModel.saveRosters() }
            }
            .padding(.top, 4)
        }
        .padding(.horizontal)
    }

    private func rosterFetchField(label: String, csv: Binding<String>, state: GameSelectionViewModel.RosterFetchState) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label).font(.caption).foregroundStyle(.secondary)
            TextField("number,name per line", text: csv, axis: .vertical)
                .lineLimit(2...4)
                .textFieldStyle(.roundedBorder)
            if state == .loading {
                Text("Fetching…").font(.caption).foregroundStyle(.secondary)
            } else if case .failure(let message) = state {
                Text(message).font(.caption).foregroundStyle(.red)
            }
        }
    }

    // MARK: - Manual mode

    private var manualModeBody: some View {
        ScrollView {
            VStack(spacing: 20) {
                teamForm(isHome: true)
                teamForm(isHome: false)
                Button("Start Stream") {
                    onGameSelected(viewModel.createManualGame())
                }
                .buttonStyle(.borderedProminent)
                .disabled(viewModel.homeName.isEmpty || viewModel.awayName.isEmpty)
            }
            .padding()
        }
    }

    @ViewBuilder
    private func teamForm(isHome: Bool) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(isHome ? "Home Team" : "Away Team").font(.headline)

            if !viewModel.savedTeams.isEmpty {
                Menu("Pick a saved team") {
                    ForEach(viewModel.savedTeams) { team in
                        Button(team.name) { viewModel.applySavedTeam(team, toHome: isHome) }
                    }
                }
            }

            TextField("Name", text: isHome ? $viewModel.homeName : $viewModel.awayName)
                .textFieldStyle(.roundedBorder)
            TextField("Short name (max 8 chars)", text: isHome ? $viewModel.homeShortName : $viewModel.awayShortName)
                .textFieldStyle(.roundedBorder)

            LogoPickerRow(logoPath: isHome ? $viewModel.homeLogoPath : $viewModel.awayLogoPath)

            ColorSwatchPicker(selectedHex: isHome ? $viewModel.homeBgColor : $viewModel.awayBgColor)

            TextField("Roster (number,name per line)", text: isHome ? $viewModel.homeRosterCsv : $viewModel.awayRosterCsv, axis: .vertical)
                .lineLimit(3...6)
                .textFieldStyle(.roundedBorder)

            Button("Save as team") {
                if isHome { viewModel.saveHomeAsTeam() } else { viewModel.saveAwayAsTeam() }
            }
        }
        .padding()
        .background(Color(.secondarySystemBackground))
        .cornerRadius(10)
    }
}

/// Shared logo-picking control — `PhotosPicker` (iOS 16+, see project.yml's
/// deployment-target note) copies the selected image into the app's own
/// storage so it survives after the picker's transfer session ends.
struct LogoPickerRow: View {
    @Binding var logoPath: String?
    @State private var pickerItem: PhotosPickerItem?

    var body: some View {
        HStack {
            if let logoPath, let uiImage = UIImage(contentsOfFile: logoPath) {
                Image(uiImage: uiImage).resizable().scaledToFit().frame(width: 32, height: 32)
            }
            PhotosPicker("Choose logo", selection: $pickerItem, matching: .images)
        }
        .onChange(of: pickerItem) { _, newItem in
            Task {
                guard let newItem, let data = try? await newItem.loadTransferable(type: Data.self) else { return }
                logoPath = Self.writeToAppStorage(data)
            }
        }
    }

    private static func writeToAppStorage(_ data: Data) -> String? {
        let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("logos", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let destination = dir.appendingPathComponent("\(UUID().uuidString).jpg")
        do {
            try data.write(to: destination)
            return destination.path
        } catch {
            return nil
        }
    }
}
