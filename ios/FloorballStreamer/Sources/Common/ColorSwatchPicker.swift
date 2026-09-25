import SwiftUI

/// A horizontally-scrollable row of 18 fixed ARGB-hex presets (first entry
/// `""` meaning "inherit default") shown as tappable circular swatches,
/// plus a compact custom-hex text field ("#AARRGGBB") + Apply button.
/// Mirrors Android's `ColorSwatchPicker.kt`, reused identically across
/// Game Selection's manual team setup, the live team-color editor, and the
/// score/clock color dialog — see the Phase 4 research's note calling this
/// out as the one consistent color-selection pattern worth replicating
/// as-is. Reuses `parseHexColor` from Phase 2's `ScoreboardCGRenderer.swift`
/// rather than re-implementing hex parsing.
struct ColorSwatchPicker: View {
    /// ARGB hex string, e.g. "#CC1976D2". Empty string means "inherit
    /// default" — matches Android's blank-means-inherit convention.
    @Binding var selectedHex: String

    @State private var customHexText: String = ""

    static let swatches: [String] = [
        "",
        "#CC000000", "#CCFFFFFF", "#CC1976D2", "#CCD32F2F", "#CC388E3C",
        "#CCF57C00", "#CC7B1FA2", "#CC0097A7", "#CCFBC02D", "#CC5D4037",
        "#CC455A64", "#CCC2185B", "#CC303F9F", "#CC00796B", "#CCE64A19",
        "#CC512DA8", "#CC689F38", "#CC212121",
    ]

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(Self.swatches, id: \.self) { hex in
                        swatchCircle(hex)
                            .onTapGesture { selectedHex = hex }
                    }
                }
                .padding(.vertical, 4)
            }
            HStack(spacing: 8) {
                TextField("#AARRGGBB", text: $customHexText)
                    .textFieldStyle(.roundedBorder)
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.characters)
                Button("Apply") {
                    let trimmed = customHexText.trimmingCharacters(in: .whitespaces)
                    guard !trimmed.isEmpty else { return }
                    selectedHex = trimmed
                }
            }
        }
        .onAppear { customHexText = selectedHex }
    }

    @ViewBuilder
    private func swatchCircle(_ hex: String) -> some View {
        let isSelected = hex == selectedHex
        Circle()
            .fill(hex.isEmpty ? Color(white: 0.85) : Color(uiColor: parseHexColor(hex, fallback: .lightGray)))
            .frame(width: 28, height: 28)
            .overlay(
                Circle().stroke(isSelected ? Color.accentColor : Color.gray.opacity(0.4), lineWidth: isSelected ? 3 : 1)
            )
    }
}
