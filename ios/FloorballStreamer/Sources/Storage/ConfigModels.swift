import Foundation

/// Plain Swift mirrors of the remaining Kotlin domain models
/// `ConfigurationStore` needs that Phase 2's `OverlayModels.swift` didn't
/// already define (`OverlayConfig`/`OverlayPosition` weren't needed by the
/// overlay renderer itself — it receives already-resolved `normX`/`normY`
/// and `ScoreboardState` — only by settings storage, which is this phase).
/// Same approach as `OverlayModels.swift`: mirrors
/// `shared/src/commonMain/.../domain/model/{OverlayConfig,CameraSource}.kt`
/// field-for-field, not yet wired to `:shared`.

enum OverlayPosition: String, Codable {
    case topLeft = "TOP_LEFT"
    case topRight = "TOP_RIGHT"
    case bottomLeft = "BOTTOM_LEFT"
    case bottomRight = "BOTTOM_RIGHT"
    case topCenter = "TOP_CENTER"
    case bottomCenter = "BOTTOM_CENTER"
}

struct OverlayConfig: Equatable {
    let scoreboardEnabled: Bool
    let scoreboardPosition: OverlayPosition
    let advertisementsEnabled: Bool
    let adRotationIntervalSeconds: Int

    init(
        scoreboardEnabled: Bool = true,
        scoreboardPosition: OverlayPosition = .bottomLeft,
        advertisementsEnabled: Bool = true,
        adRotationIntervalSeconds: Int = 8
    ) {
        self.scoreboardEnabled = scoreboardEnabled
        self.scoreboardPosition = scoreboardPosition
        self.advertisementsEnabled = advertisementsEnabled
        self.adRotationIntervalSeconds = adRotationIntervalSeconds
    }
}

enum CameraSource: String, Codable, Hashable {
    case auto = "AUTO"
    case builtInBack = "BUILT_IN_BACK"
    case builtInFront = "BUILT_IN_FRONT"
    case external = "EXTERNAL"
}
