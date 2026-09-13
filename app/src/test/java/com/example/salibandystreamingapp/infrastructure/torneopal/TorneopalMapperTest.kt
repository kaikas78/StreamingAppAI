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
            shirtNumber = "7"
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
        val dto = RosterPlayerDto(firstName = null, lastName = "Mäkinen", shirtNumber = "7")

        val player = TorneopalMapper.mapRosterPlayer(dto)

        assertEquals("Mäkinen", player.name)
    }

    @Test
    fun `mapRoster maps all players preserving order`() {
        val dto = TeamRosterDto(
            id = "team-1",
            name = "Classic Helsinki",
            players = listOf(
                RosterPlayerDto(firstName = "Mikko", lastName = "Mäkinen", shirtNumber = "7"),
                RosterPlayerDto(firstName = "Ville", lastName = "Virtanen", shirtNumber = "15"),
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

    @Test
    fun `mapRoster filters out players removed from the team`() {
        // A real getTeam response includes every player who was EVER on the
        // team, not just the current squad — "removed" holds a real
        // timestamp for someone who left, and "0000-00-00 00:00:00" (or
        // blank) for someone still on it. Confirmed against production data.
        val dto = TeamRosterDto(
            players = listOf(
                RosterPlayerDto(firstName = "Mikko", lastName = "Mäkinen", shirtNumber = "7", removed = "0000-00-00 00:00:00"),
                RosterPlayerDto(firstName = "Ville", lastName = "Virtanen", shirtNumber = "15", removed = "2024-06-01 00:00:00"),
                RosterPlayerDto(firstName = "Aino", lastName = "Koskinen", shirtNumber = "3", removed = null),
            )
        )

        val players = TorneopalMapper.mapRoster(dto)

        assertEquals(2, players.size)
        assertEquals(Player(7, "Mikko Mäkinen"), players[0])
        assertEquals(Player(3, "Aino Koskinen"), players[1])
    }

    @Test
    fun `mapRoster filters out inactive players`() {
        val dto = TeamRosterDto(
            players = listOf(
                RosterPlayerDto(firstName = "Mikko", lastName = "Mäkinen", shirtNumber = "7", inactive = "0"),
                RosterPlayerDto(firstName = "Ville", lastName = "Virtanen", shirtNumber = "15", inactive = "1"),
            )
        )

        val players = TorneopalMapper.mapRoster(dto)

        assertEquals(1, players.size)
        assertEquals(Player(7, "Mikko Mäkinen"), players[0])
    }
}
