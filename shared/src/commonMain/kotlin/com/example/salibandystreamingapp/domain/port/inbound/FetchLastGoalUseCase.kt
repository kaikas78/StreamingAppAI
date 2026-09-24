package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.GameId
import com.example.salibandystreamingapp.domain.model.GoalEvent

/**
 * Fetches the most recent goal event for the given game from the data source.
 *
 * Returns [Result.success] with:
 *  - a [GoalEvent] when the API returns at least one goal, OR
 *  - `null` when no goals have been scored yet or Torneopal is disabled.
 *
 * Returns [Result.failure] on network / parsing errors.
 */
interface FetchLastGoalUseCase {
    suspend fun execute(gameId: GameId): Result<GoalEvent?>
}
