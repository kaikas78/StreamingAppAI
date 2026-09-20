package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.GameId

/**
 * Fetches the real period length (in seconds) for the given game straight
 * from Torneopal's own match data, so the app's configured max-round-time
 * can follow the actual competition instead of a manually-typed guess.
 *
 * Returns [Result.success] with:
 *  - a positive [Int] when Torneopal reports one, OR
 *  - `null` when Torneopal is disabled or the match doesn't report a usable
 *    period length — callers should keep whatever max-round-time is already
 *    configured in that case, not treat it as zero.
 *
 * Returns [Result.failure] on network / parsing errors.
 */
interface FetchPeriodLengthUseCase {
    suspend fun execute(gameId: GameId): Result<Int?>
}
