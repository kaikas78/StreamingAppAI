package com.example.salibandystreamingapp.infrastructure.torneopal

import com.example.salibandystreamingapp.domain.model.Period
import com.example.salibandystreamingapp.domain.model.Player
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.MatchEventDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.RosterPlayerDto
import com.example.salibandystreamingapp.infrastructure.torneopal.dto.TeamRosterDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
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


    // ── mapGoalEvent — field values below are taken from a real completed
    // match (September 2026 live testing) so the mapping is checked against
    // the API's actual quirks, not an assumed shape. ─────────────────────

    @Test
    fun `mapGoalEvent maps scorer and connected assist`() {
        val goal = MatchEventDto(
            eventId = "41877360",
            code = "maali",
            team = "B",
            playerName = "Niskanen Matilda",
            shirtNumber = "4",
            time = "0:20",
            period = "1",
            connectedEventId = "0",
            scoreA = "0",
            scoreB = "1",
        )
        val assist = MatchEventDto(
            eventId = "41877372",
            code = "syotto",
            team = "B",
            playerName = "Huovinen Sinna",
            shirtNumber = "32",
            time = "0:20",
            period = "1",
            connectedEventId = "41877360",
            scoreA = "0",
            scoreB = "1",
        )

        val event = TorneopalMapper.mapGoalEvent(goal, assist)

        assertEquals(Player(4, "Niskanen Matilda"), event.scorer)
        assertEquals(Player(32, "Huovinen Sinna"), event.assist)
        assertEquals(0, event.homeGoals)
        assertEquals(1, event.awayGoals)
        assertEquals(Period.InProgress(1), event.period)
        assertEquals(20, event.gameTimeSeconds)
    }

    @Test
    fun `mapGoalEvent handles an unassisted goal`() {
        // Real data: an unassisted goal simply has no "syotto" event whose
        // connected_event_id points back at it — never a blank/placeholder one.
        val goal = MatchEventDto(
            eventId = "41885320",
            code = "maali",
            team = "B",
            playerName = "Kärki Vilma",
            shirtNumber = "99",
            time = "23:26",
            period = "2",
            connectedEventId = "0",
            scoreA = "4",
            scoreB = "6",
        )

        val event = TorneopalMapper.mapGoalEvent(goal, assist = null)

        assertEquals(Player(99, "Kärki Vilma"), event.scorer)
        assertNull(event.assist)
        assertEquals(Period.InProgress(2), event.period)
    }

    @Test
    fun `mapGoalEvent treats a blank assist player name the same as no assist`() {
        // Real data: an assist event with no actual passer still exists
        // (code "syotto") but with an empty player_name — e.g. after a
        // faceoff-won-and-shot sequence the competition doesn't credit to a
        // named passer. GoalBannerRenderer would otherwise render "(#0 )".
        val goal = MatchEventDto(
            eventId = "41878882", code = "maali", team = "A",
            playerName = "Halonen Silja", shirtNumber = "12",
            time = "3:51", period = "1", scoreA = "1", scoreB = "3",
        )
        val blankAssist = MatchEventDto(
            eventId = "41878886", code = "syotto", team = "A",
            playerName = "", shirtNumber = "",
            time = "3:51", period = "1", connectedEventId = "41878882",
            scoreA = "1", scoreB = "3",
        )

        val event = TorneopalMapper.mapGoalEvent(goal, blankAssist)

        assertNull(event.assist)
    }

    @Test
    fun `mapGoalEvent defaults missing shirt number and period to safe values`() {
        val goal = MatchEventDto(playerName = "Mäkinen", time = "1:00")

        val event = TorneopalMapper.mapGoalEvent(goal, assist = null)

        assertEquals(0, event.scorer.number)
        assertEquals(Period.NotStarted, event.period)
    }
}