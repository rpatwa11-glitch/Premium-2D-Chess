
package com.woodenchess.game.chess

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessClockTest {

    private fun createScope() =
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Test
    fun clockStartsWithWhiteByDefault() {
        val scope = createScope()

        try {
            var latestState: ClockState? = null

            val clock = ChessClock(
                initialMinutes = 5,
                scope = scope,
                onTick = { latestState = it },
                onTimeout = {}
            )

            clock.start()

            assertEquals(
                PieceColor.WHITE,
                latestState?.activeColor
            )
            assertTrue(latestState?.isRunning == true)

            clock.dispose()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun switchTurnChangesActivePlayer() {
        val scope = createScope()

        try {
            val clock = ChessClock(
                initialMinutes = 5,
                scope = scope,
                onTick = {},
                onTimeout = {}
            )

            clock.start(PieceColor.WHITE)
            clock.switchTurn()

            assertEquals(
                PieceColor.BLACK,
                clock.currentState().activeColor
            )

            clock.dispose()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun resetRestoresBothClocks() {
        val scope = createScope()

        try {
            val clock = ChessClock(
                initialMinutes = 5,
                scope = scope,
                onTick = {},
                onTimeout = {}
            )

            clock.start(PieceColor.WHITE)
            clock.reset(10)

            val state = clock.currentState()

            assertEquals(600_000L, state.whiteMillis)
            assertEquals(600_000L, state.blackMillis)
            assertNull(state.activeColor)
            assertFalse(state.isRunning)
            assertNull(state.timedOutColor)

            clock.dispose()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun restoreReinstatesPausedClockState() {
        val scope = createScope()

        try {
            val clock = ChessClock(
                initialMinutes = 5,
                scope = scope,
                onTick = {},
                onTimeout = {}
            )

            val savedState = ClockState(
                whiteMillis = 240_000L,
                blackMillis = 180_000L,
                activeColor = PieceColor.BLACK,
                isRunning = false
            )

            clock.restore(savedState)

            val restored = clock.currentState()

            assertEquals(240_000L, restored.whiteMillis)
            assertEquals(180_000L, restored.blackMillis)
            assertEquals(PieceColor.BLACK, restored.activeColor)
            assertFalse(restored.isRunning)

            clock.dispose()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun pauseStopsClock() {
        val scope = createScope()

        try {
            val clock = ChessClock(
                initialMinutes = 5,
                scope = scope,
                onTick = {},
                onTimeout = {}
            )

            clock.start()
            clock.pause()

            assertFalse(clock.currentState().isRunning)

            clock.dispose()
        } finally {
            scope.cancel()
        }
    }
}
