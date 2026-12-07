
package com.woodenchess.game.chess

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.max

data class ClockState(
    val whiteMillis: Long,
    val blackMillis: Long,
    val activeColor: PieceColor?,
    val isRunning: Boolean,
    val timedOutColor: PieceColor? = null
)

class ChessClock(
    private val initialMinutes: Int,
    private val scope: CoroutineScope,
    private val onTick: (ClockState) -> Unit,
    private val onTimeout: (PieceColor) -> Unit
) {
    private val initialMillis = initialMinutes * 60_000L

    private var whiteMillis = initialMillis
    private var blackMillis = initialMillis

    private var activeColor: PieceColor? = null
    private var running = false
    private var timedOutColor: PieceColor? = null

    private var ticker: Job? = null
    private var lastTick = 0L

    fun start(color: PieceColor = PieceColor.WHITE) {
        if (timedOutColor != null) return

        activeColor = color
        running = true
        lastTick = System.nanoTime()
        startTicker()
        publish()
    }

    fun switchTurn() {
        if (!running || timedOutColor != null) return

        updateElapsedTime()

        if (timedOutColor != null) return

        activeColor = activeColor?.opposite()
        lastTick = System.nanoTime()
        publish()
    }

    fun pause() {
        if (!running) return

        updateElapsedTime()
        running = false
        ticker?.cancel()
        ticker = null
        publish()
    }

    fun resume() {
        if (running || timedOutColor != null) return
        if (activeColor == null) return

        running = true
        lastTick = System.nanoTime()
        startTicker()
        publish()
    }

    fun reset(minutes: Int = initialMinutes) {
        ticker?.cancel()
        ticker = null

        val millis = minutes * 60_000L
        whiteMillis = millis
        blackMillis = millis

        activeColor = null
        running = false
        timedOutColor = null

        publish()
    }

    fun restore(state: ClockState) {
        ticker?.cancel()
        ticker = null

        whiteMillis = state.whiteMillis.coerceAtLeast(0L)
        blackMillis = state.blackMillis.coerceAtLeast(0L)
        activeColor = state.activeColor
        timedOutColor = state.timedOutColor

        running = state.isRunning && timedOutColor == null
        lastTick = System.nanoTime()

        if (running) {
            startTicker()
        }

        publish()
    }

    fun currentState(): ClockState {
        return ClockState(
            whiteMillis = whiteMillis,
            blackMillis = blackMillis,
            activeColor = activeColor,
            isRunning = running,
            timedOutColor = timedOutColor
        )
    }

    fun dispose() {
        ticker?.cancel()
        ticker = null
        running = false
    }

    private fun startTicker() {
        ticker?.cancel()

        ticker = scope.launch {
            while (coroutineContext.isActive && running) {
                delay(100L)
                updateElapsedTime()
                publish()

                if (timedOutColor != null) break
            }
        }
    }

    private fun updateElapsedTime() {
        if (!running) return

        val now = System.nanoTime()
        val elapsed = max(0L, (now - lastTick) / 1_000_000L)
        lastTick = now

        when (activeColor) {
            PieceColor.WHITE -> {
                whiteMillis = max(0L, whiteMillis - elapsed)
                if (whiteMillis == 0L) {
                    finishOnTimeout(PieceColor.WHITE)
                }
            }

            PieceColor.BLACK -> {
                blackMillis = max(0L, blackMillis - elapsed)
                if (blackMillis == 0L) {
                    finishOnTimeout(PieceColor.BLACK)
                }
            }

            null -> Unit
        }
    }

    private fun finishOnTimeout(color: PieceColor) {
        if (timedOutColor != null) return

        timedOutColor = color
        running = false
        ticker?.cancel()
        ticker = null

        onTimeout(color)
        // Publish immediately: switchTurn() can detect timeout between ticker
        // callbacks and stop the ticker before its next regular publish.
        publish()
    }

    private fun publish() {
        onTick(currentState())
    }
}
