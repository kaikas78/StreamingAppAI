import Foundation
import SwiftUI
import UIKit

/// The manual goal/penalty entry chips (Torneopal-disabled mode only — see
/// `StreamingViewModel.openGoalTracker`/`openPenaltyTracker`) and the goal/
/// penalty notification banners (shown in both modes: manual entry via
/// `selectPasserAndSubmit`/`submitManualPenalty`, or Torneopal-driven via
/// `fetchGoalAndShowBanner`/`checkForNewPenalty`/`fetchLastPenaltyOnDemand`).
/// Mirrors the two-step scorer/passer picker and single-step penalty picker
/// described in AC4.9 of ios-phase4-swiftui-operator-ui.md. Not compiled/
/// verified — see StreamingViewModel.swift's CONCURRENCY CAVEAT.

/// Manual goal entry — Torneopal-disabled mode's ⚽ button opens this via
/// `openGoalTracker()`. `selectingIsHome` is purely local UI state (which
/// roster to show for scorer/passer selection); the view model itself only
/// tracks this internally as `pendingGoalIsHome` (private), since the View
/// already knows which side it asked to start entry for.
struct GoalTrackerChipView: View {
    @ObservedObject var viewModel: StreamingViewModel
    @State private var selectingIsHome = true

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            switch viewModel.goalSelectionStep {
            case .idle:
                HStack(spacing: 12) {
                    Text("Goal for:").font(.subheadline)
                    Button(viewModel.game.homeTeam.shortName) {
                        selectingIsHome = true
                        viewModel.startManualGoalEntry(isHome: true)
                    }
                    Button(viewModel.game.awayTeam.shortName) {
                        selectingIsHome = false
                        viewModel.startManualGoalEntry(isHome: false)
                    }
                    Spacer()
                    Button("Cancel") { viewModel.cancelGoalEntry() }
                }
            case .selectingScorer:
                playerPicker(
                    title: "Who scored?",
                    roster: selectingIsHome ? viewModel.homeRoster : viewModel.awayRoster,
                    allowsNone: false,
                    onSelect: { player in viewModel.selectScorer(player) }
                )
            case .selectingPasser:
                playerPicker(
                    title: "Assist? (optional)",
                    roster: selectingIsHome ? viewModel.homeRoster : viewModel.awayRoster,
                    allowsNone: true,
                    onSelect: { player in viewModel.selectPasserAndSubmit(player) }
                )
            }
        }
        .padding(12)
        .background(Color.black.opacity(0.75))
        .foregroundColor(.white)
        .cornerRadius(10)
        .frame(maxWidth: 260)
    }

    @ViewBuilder
    private func playerPicker(title: String, roster: [Player], allowsNone: Bool, onSelect: @escaping (Player?) -> Void) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.subheadline)
            ScrollView {
                VStack(alignment: .leading, spacing: 4) {
                    ForEach(roster, id: \.number) { player in
                        Button("#\(player.number) \(player.name)") { onSelect(player) }
                    }
                    if allowsNone {
                        Button("No assist") { onSelect(nil) }
                    }
                }
            }
            .frame(maxHeight: 160)
            Button("Cancel") { viewModel.cancelGoalEntry() }
        }
    }
}

/// Manual penalty entry — Torneopal-disabled mode's ⚠️ button opens this via
/// `openPenaltyTracker()`. Single step beyond team selection (a penalty
/// involves only one player, no passer), matching `submitManualPenalty`'s
/// signature.
struct PenaltyTrackerChipView: View {
    @ObservedObject var viewModel: StreamingViewModel
    @State private var selectingIsHome = true
    @State private var pickingPlayer = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if !pickingPlayer {
                HStack(spacing: 12) {
                    Text("Penalty for:").font(.subheadline)
                    Button(viewModel.game.homeTeam.shortName) {
                        selectingIsHome = true
                        pickingPlayer = true
                    }
                    Button(viewModel.game.awayTeam.shortName) {
                        selectingIsHome = false
                        pickingPlayer = true
                    }
                    Spacer()
                    Button("Cancel") { viewModel.penaltyTrackerExpanded = false }
                }
            } else {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Which player?").font(.subheadline)
                    ScrollView {
                        VStack(alignment: .leading, spacing: 4) {
                            ForEach(selectingIsHome ? viewModel.homeRoster : viewModel.awayRoster, id: \.number) { player in
                                Button("#\(player.number) \(player.name)") {
                                    viewModel.submitManualPenalty(isHome: selectingIsHome, player: player)
                                    pickingPlayer = false
                                }
                            }
                        }
                    }
                    .frame(maxHeight: 160)
                    Button("Cancel") { pickingPlayer = false }
                }
            }
        }
        .padding(12)
        .background(Color.black.opacity(0.75))
        .foregroundColor(.white)
        .cornerRadius(10)
        .frame(maxWidth: 260)
    }
}

/// Transient goal notification banner. Penalty banners reuse this same
/// styling input (goal banner colors/duration) — see
/// `StreamingViewModel.showPenaltyBanner`'s comment on why there is no
/// separate penalty styling, matching Android.
struct GoalBannerView: View {
    let event: GoalEvent
    let bgColorHex: String
    let textColorHex: String

    var body: some View {
        VStack(spacing: 4) {
            Text("GOAL!").font(.title2.bold())
            Text("#\(event.scorer.number) \(event.scorer.name)").font(.headline)
            if let assist = event.assist {
                Text("Assist: #\(assist.number) \(assist.name)").font(.subheadline)
            }
            Text("\(event.homeGoals) - \(event.awayGoals)").font(.title3.monospacedDigit())
        }
        .padding(16)
        .background(Color(uiColor: parseHexColor(bgColorHex, fallback: UIColor.black.withAlphaComponent(0.85))))
        .foregroundColor(Color(uiColor: parseHexColor(textColorHex, fallback: .white)))
        .cornerRadius(14)
    }
}

struct PenaltyBannerView: View {
    let event: PenaltyEvent
    let bgColorHex: String
    let textColorHex: String

    var body: some View {
        VStack(spacing: 4) {
            Text("PENALTY").font(.title2.bold())
            Text("#\(event.player.number) \(event.player.name)").font(.headline)
        }
        .padding(16)
        .background(Color(uiColor: parseHexColor(bgColorHex, fallback: UIColor.black.withAlphaComponent(0.85))))
        .foregroundColor(Color(uiColor: parseHexColor(textColorHex, fallback: .white)))
        .cornerRadius(14)
    }
}
