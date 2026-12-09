package dev.pausepd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameWatchLatchTest {

    @Test
    fun manualEnableBeforeGame_neverClaimsOwnershipOrDisarmsOnExit() {
        var armed = false

        // User enabled pass-through manually, then opened a watched game.
        val whileInGame = GameWatchLatch.decide(
            chargerPresent = true,
            inWatchedGame = true,
            requested = true,
            armed = armed,
        )
        assertEquals(GameWatchLatch.Action.NONE, whileInGame)
        assertFalse(armed)

        // User leaves the game: must NOT disarm the manual session.
        val afterExit = GameWatchLatch.decide(
            chargerPresent = true,
            inWatchedGame = false,
            requested = true,
            armed = armed,
        )
        assertEquals(GameWatchLatch.Action.NONE, afterExit)
        assertFalse(armed)
    }

    @Test
    fun autoArmInGame_disarmsOnGameExitOrUnplug() {
        var armed = false

        // Game opens while charger is present and pass-through is off -> ARM.
        val enterAction = GameWatchLatch.decide(
            chargerPresent = true,
            inWatchedGame = true,
            requested = false,
            armed = armed,
        )
        assertEquals(GameWatchLatch.Action.ARM, enterAction)
        armed = true

        // Subsequent poll while still in game -> NONE, keeps armed = true.
        val stayAction = GameWatchLatch.decide(
            chargerPresent = true,
            inWatchedGame = true,
            requested = true,
            armed = armed,
        )
        assertEquals(GameWatchLatch.Action.NONE, stayAction)
        assertTrue(armed)

        // User exits game -> DISARM.
        val exitAction = GameWatchLatch.decide(
            chargerPresent = true,
            inWatchedGame = false,
            requested = true,
            armed = armed,
        )
        assertEquals(GameWatchLatch.Action.DISARM, exitAction)

        // Charger unplugged while still inside game -> DISARM.
        val unplugAction = GameWatchLatch.decide(
            chargerPresent = false,
            inWatchedGame = true,
            requested = true,
            armed = true,
        )
        assertEquals(GameWatchLatch.Action.DISARM, unplugAction)
    }
}
