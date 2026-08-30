package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.RosterPlayerDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.TeamRosterDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TorneopalMapperTest {

    @Test
    fun `mapRosterPlayer combines first and last name with shirt number`() {
        val dto = RosterPlayerDto(
            playerId = "p1",
            firstName = "Mikko",
            lastName = "Mäkinen",
            shirtNumber = 7
        )

        val player = TorneopalMapper.mapRosterPlayer(dto)

        assertEquals(Player(7, "Mikko Mäkinen"), player)
    }

    @Test
    fun `mapRosterPlayer defaults missing shirt number to zero`() {
        val dto = RosterPlayerDto(firstName = "Mikko", lastName = "Mäkinen", shirtNumber = null)

        val player = TorneopalMapper.mapRosterPlayer(dto)

        assertEquals(0, player.number)
    }

    @Test
    fun `mapRosterPlayer handles missing name parts gracefully`() {
        val dto = RosterPlayerDto(firstName = null, lastName = "Mäkinen", shirtNumber = 7)

        val player = TorneopalMapper.mapRosterPlayer(dto)

        assertEquals("Mäkinen", player.name)
    }

    @Test
    fun `mapRoster maps all players preserving order`() {
        val dto = TeamRosterDto(
            id = "team-1",
            name = "Classic Helsinki",
            players = listOf(
                RosterPlayerDto(firstName = "Mikko", lastName = "Mäkinen", shirtNumber = 7),
                RosterPlayerDto(firstName = "Ville", lastName = "Virtanen", shirtNumber = 15),
            )
        )

        val players = TorneopalMapper.mapRoster(dto)

        assertEquals(2, players.size)
        assertEquals(Player(7, "Mikko Mäkinen"), players[0])
        assertEquals(Player(15, "Ville Virtanen"), players[1])
    }

    @Test
    fun `mapRoster returns empty list when no players present`() {
        val dto = TeamRosterDto(id = "team-1", name = "Classic Helsinki")

        val players = TorneopalMapper.mapRoster(dto)

        assertTrue(players.isEmpty())
    }
}
