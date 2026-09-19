package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.PenaltyEvent

/**
 * Fetches the most recent penalty ("jäähy") event for the given game from
 * the data source.
 *
 * Returns [Result.success] with:
 *  - a [PenaltyEvent] when the API returns at least one penalty, OR
 *  - `null` when no penalties have occurred yet or Torneopal is disabled.
 *
 * Returns [Result.failure] on network / parsing errors.
 *
 * Unlike goals, there is no score-change signal to auto-detect a new
 * penalty, so this is meant to be triggered on-demand by the operator
 * (pressing a button right after seeing a penalty on the ice) rather than
 * polled continuously.
 */
interface FetchLastPenaltyUseCase {
    suspend fun execute(gameId: GameId): Result<PenaltyEvent?>
}
