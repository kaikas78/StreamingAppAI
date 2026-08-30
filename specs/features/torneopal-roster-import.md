# Feature: Import Team Roster from Torneopal

## Overview
- **Status:** Done (implementation + unit tests complete; endpoint path/field names pending live-API verification — see Risk Assessment)
- **Created:** 2026-07-03
- **Affected Subsystems:** Torneopal integration (`infrastructure/torneopal/`), Game selection presentation (`presentation/gameselection/`), Domain ports (`domain/port/`)

## Problem Statement
Player rosters (jersey number + name) are currently entered only by hand as a
CSV blob (`"number,name"` per line) in the game-selection screen. When
Torneopal already has the official roster for a team, retyping it is slow
and error-prone. We want an optional way to pull the roster from the
Torneopal API instead of typing it manually, while keeping manual entry as
the default/fallback (e.g. when Torneopal is disabled or the fetch fails).

## Current Behavior
- `GameSelectionScreen.kt` → `RosterCard` (Torneopal mode) and
  `ManualGameEntry` (manual mode) both expose two free-text
  `OutlinedTextField`s for "Pelaajat CSV".
- `GameSelectionViewModel.saveRosters(homeCsv, awayCsv)` persists the raw CSV
  strings via `ConfigurationPort.saveHomeTeamRosterCsv/saveAwayTeamRosterCsv`
  (DataStore).
- `StreamingViewModel.parseRosterCsv(csv)` parses `"number,name"` lines into
  `List<Player>` for the in-stream goal/assist picker.
- `GameDataPort` (outbound) / `TorneopalApiAdapter` already fetch games,
  live score and goals from Torneopal (`TorneopalApiService`), but expose
  no roster/squad endpoint. `Game.homeTeam.id` / `Game.awayTeam.id`
  (`TeamId`) are already available once a game is loaded from Torneopal.

## Proposed Change
1. Add a `getTeamRoster(teamId: TeamId): Result<List<Player>>` capability to
   the outbound `GameDataPort`, implemented in `TorneopalApiAdapter` via a
   new `TorneopalApiService.getTeam(teamId, roster = "current")` call
   (Torneopal `getTeam` endpoint, which returns a `players` array — per
   product confirmation). Falls back to mock roster data when Torneopal is
   disabled, matching the existing `MockData` pattern.
2. Add an inbound `FetchTeamRosterUseCase`, implemented by
   `FetchTeamRosterUseCaseImpl`, bound in `DomainModule`.
3. In `GameSelectionViewModel`, add `fetchHomeRosterFromTorneopal(teamId)` /
   `fetchAwayRosterFromTorneopal(teamId)` which call the use case, map the
   returned `Player` list to the existing `"number,name"` CSV format, and
   expose the result + a loading/error state to the UI.
4. In `GameSelectionScreen`'s `RosterCard` (Torneopal mode only), add:
   - a compact selector for which loaded game's teams to fetch rosters for
     (defaults to the first upcoming game),
   - a "Hae Torneopalista" button next to each of the home/away CSV fields
     that triggers the fetch and fills the (still editable) CSV field.
   Manual mode (`ManualGameEntry`) is unaffected — Torneopal team IDs are
   not available there.
5. Existing storage/parsing (`saveRosters`, `parseRosterCsv`,
   `SavedTeamEntity.rosterCsv`) is reused unchanged — the feature only
   changes how the CSV text gets populated, not how it's stored or consumed
   downstream. This keeps the change minimal and consistent with the
   "optional, instead of manual input" requirement: the field stays
   editable, so users can fetch-then-tweak or ignore the fetch and type.

## Acceptance Criteria

### AC1: Fetch populates the CSV field
**Given** Torneopal is enabled and at least one upcoming game is loaded
**When** the user selects a reference game and taps "Hae Torneopalista" next to the home roster field
**Then** the home roster CSV field is filled with `"number,name"` lines built from the fetched players, and remains editable

### AC2: Away team fetch is independent
**Given** the same context as AC1
**When** the user taps "Hae Torneopalista" next to the away roster field
**Then** only the away roster CSV field is updated, using the reference game's away team ID

### AC3: API failure surfaces an error, doesn't crash
**Given** the Torneopal roster call fails (network error, 404, empty body)
**When** the user taps a fetch button
**Then** the CSV field is left unchanged and an error message is shown; the user can still type manually or retry

### AC4: Torneopal disabled — no fetch UI
**Given** Torneopal is disabled (manual mode)
**When** the user views the game entry form
**Then** no "Hae Torneopalista" button is shown (manual CSV entry is the only option, as today)

### AC5: Mock fallback when Torneopal disabled but port called directly
**Given** `ConfigurationPort.isTorneopalEnabled()` returns `false`
**When** `TorneopalApiAdapter.getTeamRoster(teamId)` is called
**Then** it returns `Result.success` with mock roster data, consistent with `getUpcomingGames`/`getLiveScore`

## Files to Modify

| File | Change Description |
|------|--------------------|
| `infrastructure/torneopal/dto/TeamRosterDto.kt` (new) | `RosterPlayerDto`, `TeamRosterDto` matching Torneopal `getTeam` response shape |
| `infrastructure/torneopal/TorneopalApiService.kt` | Add `getTeam(teamId, roster): TeamRosterDto?` |
| `infrastructure/torneopal/TorneopalMapper.kt` | Add `mapRosterPlayer`, `mapRoster` |
| `infrastructure/torneopal/TorneopalApiAdapter.kt` | Implement `getTeamRoster`, add `MockData.roster` |
| `domain/port/outbound/GameDataPort.kt` | Add `getTeamRoster(teamId): Result<List<Player>>` |
| `domain/port/inbound/FetchTeamRosterUseCase.kt` (new) | Use case interface |
| `domain/usecase/FetchTeamRosterUseCaseImpl.kt` (new) | Use case implementation |
| `infrastructure/di/DomainModule.kt` | Bind `FetchTeamRosterUseCase` |
| `presentation/gameselection/GameSelectionViewModel.kt` | Fetch actions + state |
| `presentation/gameselection/GameSelectionScreen.kt` | Reference-game selector + fetch buttons in `RosterCard` |

## Risk Assessment
- **What could break:** Existing manual CSV flow is untouched; risk is isolated to the new fetch path and to `GameDataPort` implementers (only one: `TorneopalApiAdapter`).
- **Rollback plan:** Revert the listed files; no schema/storage format changes, so no data migration is needed.
- **Dependencies:** Exact Torneopal `getTeam` field names (`shirt_number`, `first_name`, `last_name`) should be verified against the live API/API key before production use; DTO fields are nullable/defaulted to fail soft if names differ slightly.

## Testing Strategy

### Unit Tests
| Function | Test Case | Given | When | Then | Mocks |
|----------|-----------|-------|------|------|-------|
| `TorneopalMapper.mapRosterPlayer` | happy path | DTO with first/last name + shirt_number | map called | `Player(number, "First Last")` returned | none |
| `TorneopalMapper.mapRosterPlayer` | missing shirt number | DTO with `shirtNumber = null` | map called | `Player(0, name)` returned | none |
| `TorneopalMapper.mapRoster` | multiple players | `TeamRosterDto` with 2 players | map called | list of 2 mapped `Player`s, order preserved | none |
| `FetchTeamRosterUseCaseImpl.execute` | happy path | port returns success | execute called | `Result.success(players)` | `GameDataPort` mock |
| `FetchTeamRosterUseCaseImpl.execute` | port failure | port returns failure | execute called | `Result.failure` propagated | `GameDataPort` mock |
| `TorneopalApiAdapter.getTeamRoster` | Torneopal disabled | `isTorneopalEnabled() = false` | called | mock roster returned, no API call made | `ConfigurationPort`, `TorneopalApiService` mocks |
| `TorneopalApiAdapter.getTeamRoster` | Torneopal enabled, success | API returns DTO | called | mapped players returned | `TorneopalApiService` mock |
| `TorneopalApiAdapter.getTeamRoster` | Torneopal enabled, null body | API returns `null` | called | `Result.failure` | `TorneopalApiService` mock |
| `GameSelectionViewModel.fetchHomeRosterFromTorneopal` | happy path | use case returns players | called with teamId | `fetchedHomeRosterCsv` updated with CSV, `rosterFetchState = Idle` | `FetchTeamRosterUseCase` mock |
| `GameSelectionViewModel.fetchAwayRosterFromTorneopal` | failure | use case returns failure | called with teamId | `rosterFetchState = Error(message)`, `fetchedAwayRosterCsv` unchanged | `FetchTeamRosterUseCase` mock |

### Integration Tests
Not applicable — no real network calls are exercised in CI; `TorneopalApiAdapter` unit tests use mocked `TorneopalApiService` (consistent with existing `TorneopalApiAdapter`-adjacent tests in this codebase, which mock the Retrofit service rather than hit `MockWebServer`).

### E2E Tests
Not applicable — no instrumented/Compose UI test harness exists in this repo for `GameSelectionScreen` today; manual verification only (see Testing note in final summary).

### Coverage Target
- Minimum: match existing codebase convention (unit tests for mapper, use case, adapter, and viewmodel logic — no formal % gate is enforced elsewhere in this repo, so none is introduced here).
- Critical paths: mapping and fetch-success/fetch-failure branches: 100%.

### Test Data
- Fixtures: sample `RosterPlayerDto`/`TeamRosterDto` JSON-equivalent objects built inline in tests, following `SelectGameUseCaseTest.kt` conventions.
- Mocks: MockK for `GameDataPort`, `TorneopalApiService`, `ConfigurationPort`, `FetchTeamRosterUseCase`.

## Related Documentation
No `docs/` tier-1/2/3 documentation exists yet in this repository (only `floorball-streamer-architecture.md` at the repo root, which does not cover rosters). This spec is grounded directly in the existing source code listed above.
