package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.Game
import java.time.LocalDate

interface SelectGameUseCase {
    suspend fun execute(): Result<List<Game>>
    /** Same as [execute] but for an arbitrary [date] — lets the operator browse
     *  a future day's schedule to set up teams/rosters ahead of time. */
    suspend fun executeForDate(date: LocalDate): Result<List<Game>>
}
