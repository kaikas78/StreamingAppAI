package com.example.salibandystreamingapp.domain.usecase

import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.domain.model.TeamId
import com.example.salibandystreamingapp.domain.port.inbound.FetchTeamRosterUseCase
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import javax.inject.Inject

class FetchTeamRosterUseCaseImpl @Inject constructor(
    private val gameDataPort: GameDataPort
) : FetchTeamRosterUseCase {
    override suspend fun execute(teamId: TeamId): Result<List<Player>> =
        gameDataPort.getTeamRoster(teamId)
}
