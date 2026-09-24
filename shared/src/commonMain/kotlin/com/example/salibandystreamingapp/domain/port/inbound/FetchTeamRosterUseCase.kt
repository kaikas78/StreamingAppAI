package com.example.salibandystreamingapp.domain.port.inbound

import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.model.TeamId

/** Fetches a team's current roster from Torneopal (or mock data when disabled). */
interface FetchTeamRosterUseCase {
    suspend fun execute(teamId: TeamId): Result<List<Player>>
}
