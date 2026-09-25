import Foundation
import SwiftUI
import UIKit

/// The draggable/expandable scoreboard chip and its edit dialogs — the
/// "Live scoreboard editing" surface described in
/// ios-phase4-swiftui-operator-ui.md (§5h in the research, AC4.7-adjacent).
/// Not compiled/verified, like every other file in this project — see
/// StreamingViewModel.swift's CONCURRENCY CAVEAT and this repo's standing
/// "no Xcode toolchain in this session" limitation.

/// Positioned by `StreamingView` inside a `GeometryReader`-sized `ZStack`;
/// `containerSize` is that reader's `geo.size`, used both to render the
/// chip at `viewModel.scoreboardNormX/Y` and to convert a drag back into
/// normalized coordinates for `updateScoreboardPosition`.
struct ScoreboardChipView: View {
    @ObservedObject var viewModel: StreamingViewModel
    let containerSize: CGSize

    @GestureState private var dragOffset: CGSize = .zero
    @State private var activeSheet: ScoreboardSheet?

    private enum ScoreboardSheet: Identifiable {
        case teamEdit(isHome: Bool)
        case eraLength
        case clockSet
        case scoreClockColor

        var id: String {
            switch self {
            case .teamEdit(let isHome): return "teamEdit-\(isHome)"
            case .eraLength: return "eraLength"
            case .clockSet: return "clockSet"
            case .scoreClockColor: return "scoreClockColor"
            }
        }
    }

    var body: some View {
        chipContent
            .position(
                x: CGFloat(viewModel.scoreboardNormX) * containerSize.width + dragOffset.width,
                y: CGFloat(viewModel.scoreboardNormY) * containerSize.height + dragOffset.height
            )
            .gesture(dragGesture)
            .sheet(item: $activeSheet, onDismiss: { viewModel.editingTeamIsHome = nil }) { sheet in
                switch sheet {
                case .teamEdit(let isHome):
                    TeamEditDialogView(viewModel: viewModel, isHome: isHome)
                case .eraLength:
                    EraLengthDialogView(viewModel: viewModel)
                case .clockSet:
                    ClockSetDialogView(viewModel: viewModel)
                case .scoreClockColor:
                    ScoreClockColorDialogView(viewModel: viewModel)
                }
            }
    }

    private var dragGesture: some Gesture {
        DragGesture()
            .updating($dragOffset) { value, state, _ in state = value.translation }
            .onEnded { value in
                guard containerSize.width > 0, containerSize.height > 0 else { return }
                let newX = Float((CGFloat(viewModel.scoreboardNormX) * containerSize.width + value.translation.width) / containerSize.width)
                let newY = Float((CGFloat(viewModel.scoreboardNormY) * containerSize.height + value.translation.height) / containerSize.height)
                viewModel.updateScoreboardPosition(normX: newX.clamped(to: 0...1), normY: newY.clamped(to: 0...1))
            }
    }

    @ViewBuilder
    private var chipContent: some View {
        VStack(spacing: 6) {
            HStack(spacing: 10) {
                teamLabel(isHome: true)
                Text("\(viewModel.currentScore.homeGoals) - \(viewModel.currentScore.awayGoals)")
                    .font(.headline)
                    .foregroundColor(.white)
                teamLabel(isHome: false)
                Button {
                    viewModel.scoreboardExpanded.toggle()
                } label: {
                    Image(systemName: viewModel.scoreboardExpanded ? "chevron.up" : "chevron.down")
                        .foregroundColor(.white)
                }
            }

            if viewModel.clockVisible {
                Text(clockText)
                    .font(.subheadline.monospacedDigit())
                    .foregroundColor(.white)
            }

            if viewModel.scoreboardExpanded {
                expandedControls
            }
        }
        .padding(10)
        .background(Color(uiColor: parseHexColor(viewModel.scoreboardBgColor, fallback: UIColor.black.withAlphaComponent(0.8))))
        .cornerRadius(10)
    }

    @ViewBuilder
    private func teamLabel(isHome: Bool) -> some View {
        let team = isHome ? viewModel.game.homeTeam : viewModel.game.awayTeam
        Button {
            viewModel.editingTeamIsHome = isHome
            activeSheet = .teamEdit(isHome: isHome)
        } label: {
            VStack(spacing: 2) {
                if let logoUri = team.logoUri, let uiImage = UIImage(contentsOfFile: logoUri) {
                    Image(uiImage: uiImage).resizable().scaledToFit().frame(width: 20, height: 20)
                }
                Text(team.shortName).font(.caption).foregroundColor(.white)
            }
        }
    }

    @ViewBuilder
    private var expandedControls: some View {
        VStack(spacing: 8) {
            if viewModel.isTorneopalEnabled {
                Toggle("Manual score override", isOn: $viewModel.manualScoreOverrideEnabled)
                    .font(.caption2)
                    .foregroundColor(.white)
                Toggle("Manual clock override", isOn: $viewModel.manualClockOverrideEnabled)
                    .font(.caption2)
                    .foregroundColor(.white)
            }

            if canAdjustScoreManually {
                HStack(spacing: 20) {
                    scoreAdjustColumn(
                        label: viewModel.game.homeTeam.shortName,
                        onIncrement: { viewModel.adjustScore(homeDelta: 1) },
                        onDecrement: { viewModel.adjustScore(homeDelta: -1) }
                    )
                    scoreAdjustColumn(
                        label: viewModel.game.awayTeam.shortName,
                        onIncrement: { viewModel.adjustScore(awayDelta: 1) },
                        onDecrement: { viewModel.adjustScore(awayDelta: -1) }
                    )
                }
            }

            if canControlClockManually {
                HStack(spacing: 12) {
                    Button(viewModel.clockRunning ? "Pause" : "Start") {
                        if viewModel.clockRunning {
                            viewModel.operatorPauseClock()
                        } else {
                            viewModel.operatorResumeClock()
                        }
                    }
                    Button("Set clock") { activeSheet = .clockSet }
                    Button("Era length") { activeSheet = .eraLength }
                }
                .font(.caption)
                .foregroundColor(.white)
            }

            Button("Score/clock color") { activeSheet = .scoreClockColor }
                .font(.caption)
                .foregroundColor(.white)
        }
        .padding(.top, 4)
    }

    /// Manual +/- score adjustment is available whenever Torneopal isn't
    /// driving the score, or the operator has explicitly flipped on manual
    /// override — matches `pollScoreOnce()`'s own `manualScoreOverrideEnabled`
    /// gate in StreamingViewModel.swift.
    private var canAdjustScoreManually: Bool {
        !viewModel.isTorneopalEnabled || viewModel.manualScoreOverrideEnabled
    }

    private var canControlClockManually: Bool {
        !viewModel.isTorneopalEnabled || viewModel.manualClockOverrideEnabled
    }

    private func scoreAdjustColumn(label: String, onIncrement: @escaping () -> Void, onDecrement: @escaping () -> Void) -> some View {
        VStack(spacing: 2) {
            Text(label).font(.caption2).foregroundColor(.white)
            HStack(spacing: 10) {
                Button(action: onDecrement) { Image(systemName: "minus.circle").foregroundColor(.white) }
                Button(action: onIncrement) { Image(systemName: "plus.circle").foregroundColor(.white) }
            }
        }
    }

    private var clockText: String {
        let seconds = viewModel.showTotalGameClock ? totalElapsedSeconds : viewModel.currentScore.gameTimeSeconds
        let minutes = seconds / 60
        let remSeconds = seconds % 60
        let timeText = String(format: "%02d:%02d", minutes, remSeconds)
        return viewModel.roundDisplayVisible ? "\(periodLabel) \(timeText)" : timeText
    }

    private var periodLabel: String {
        switch viewModel.currentScore.period {
        case .notStarted: return "Not started"
        case .inProgress(let number): return "Erä \(number)"
        case .intermission: return "Intermission"
        case .finished: return "Finished"
        }
    }

    private var totalElapsedSeconds: Int {
        let periodNumber: Int
        if case .inProgress(let number) = viewModel.currentScore.period {
            periodNumber = number
        } else {
            periodNumber = 1
        }
        return max(0, periodNumber - 1) * viewModel.maxRoundTimeSeconds + viewModel.currentScore.gameTimeSeconds
    }
}

/// Edit a team's name/short name/logo/color, or swap in an entirely
/// different saved team (which also swaps its roster — see
/// `StreamingViewModel.swapTeam`). Mirrors Android's "team-name-edit
/// dialog" from the research behind ios-phase4-swiftui-operator-ui.md.
struct TeamEditDialogView: View {
    @ObservedObject var viewModel: StreamingViewModel
    let isHome: Bool
    @Environment(\.dismiss) private var dismiss

    @State private var name: String
    @State private var shortName: String
    @State private var logoPath: String?
    @State private var colorHex: String
    @State private var savedTeams: [SavedTeam] = []

    init(viewModel: StreamingViewModel, isHome: Bool) {
        self.viewModel = viewModel
        self.isHome = isHome
        let team = isHome ? viewModel.game.homeTeam : viewModel.game.awayTeam
        _name = State(initialValue: team.name)
        _shortName = State(initialValue: team.shortName)
        _logoPath = State(initialValue: team.logoUri)
        _colorHex = State(initialValue: team.bgColorHex ?? "")
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Team") {
                    TextField("Name", text: $name)
                    TextField("Short name (max 8 chars)", text: $shortName)
                    LogoPickerRow(logoPath: $logoPath)
                }
                Section("Color") {
                    ColorSwatchPicker(selectedHex: $colorHex)
                }
                if !savedTeams.isEmpty {
                    Section("Swap for a saved team") {
                        ForEach(savedTeams) { team in
                            Button(team.name) {
                                viewModel.swapTeam(isHome: isHome, savedTeam: team)
                                dismiss()
                            }
                        }
                    }
                }
            }
            .navigationTitle(isHome ? "Home Team" : "Away Team")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        viewModel.updateTeamName(isHome: isHome, name: name, shortName: shortName)
                        viewModel.updateTeamColor(isHome: isHome, hex: colorHex)
                        if let logoPath {
                            viewModel.updateTeamLogo(isHome: isHome, logoPath: logoPath)
                        }
                        dismiss()
                    }
                }
            }
            .onAppear {
                if case .success(let teams) = SavedTeamStore().getAll() {
                    savedTeams = teams
                }
            }
        }
    }
}

/// Changes the current era's length in minutes — rolls over `setClockTime`
/// calls into subsequent periods, matching `setEraLengthMinutes`'s own
/// non-clamping-of-the-clock behavior in StreamingViewModel.swift.
struct EraLengthDialogView: View {
    @ObservedObject var viewModel: StreamingViewModel
    @Environment(\.dismiss) private var dismiss
    @State private var minutes: Int

    init(viewModel: StreamingViewModel) {
        self.viewModel = viewModel
        _minutes = State(initialValue: max(1, viewModel.maxRoundTimeSeconds / 60))
    }

    var body: some View {
        NavigationStack {
            Form {
                Stepper("Era length: \(minutes) min", value: $minutes, in: 1...90)
            }
            .navigationTitle("Era Length")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        viewModel.setEraLengthMinutes(minutes)
                        dismiss()
                    }
                }
            }
        }
    }
}

/// Sets the game clock to an absolute mm:ss value — rolls over into
/// subsequent periods if beyond the current era's length, matching
/// `setClockTime(totalSeconds:)`'s documented behavior.
struct ClockSetDialogView: View {
    @ObservedObject var viewModel: StreamingViewModel
    @Environment(\.dismiss) private var dismiss
    @State private var minutesText: String
    @State private var secondsText: String

    init(viewModel: StreamingViewModel) {
        self.viewModel = viewModel
        let total = viewModel.currentScore.gameTimeSeconds
        _minutesText = State(initialValue: String(total / 60))
        _secondsText = State(initialValue: String(total % 60))
    }

    var body: some View {
        NavigationStack {
            Form {
                HStack {
                    TextField("Minutes", text: $minutesText)
                        .keyboardType(.numberPad)
                    Text(":")
                    TextField("Seconds", text: $secondsText)
                        .keyboardType(.numberPad)
                }
            }
            .navigationTitle("Set Clock")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Set") {
                        let minutes = max(0, Int(minutesText) ?? 0)
                        let seconds = max(0, min(59, Int(secondsText) ?? 0))
                        viewModel.setClockTime(totalSeconds: minutes * 60 + seconds)
                        dismiss()
                    }
                }
            }
        }
    }
}

/// Overrides just the scoreboard's clock/score panel background color,
/// separately from the overall scoreboard background — matches
/// `updateScoreClockColor`'s own separate `scoreClockBgColorHex` field on
/// `ScoreboardState` (Overlay/OverlayModels.swift), which falls back to the
/// scoreboard's own background when unset.
struct ScoreClockColorDialogView: View {
    @ObservedObject var viewModel: StreamingViewModel
    @Environment(\.dismiss) private var dismiss
    @State private var colorHex: String

    init(viewModel: StreamingViewModel) {
        self.viewModel = viewModel
        _colorHex = State(initialValue: viewModel.scoreClockBgColor)
    }

    var body: some View {
        NavigationStack {
            Form {
                ColorSwatchPicker(selectedHex: $colorHex)
            }
            .navigationTitle("Score/Clock Color")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        viewModel.updateScoreClockColor(colorHex)
                        dismiss()
                    }
                }
            }
        }
    }
}
