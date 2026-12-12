package io.github.chessoverlay

import io.github.chessoverlay.engine.PvLine
import io.github.chessoverlay.overlay.Analyst
import io.github.chessoverlay.overlay.winChance
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.ln

/** The grade of a move by the win chance the mover gave away: Lichess's curve, and its thresholds. */
class GradeTest {
    /** A line whose score (the side to move's view) gives that side the win chance `chance`. */
    private fun line(chance: Double, move: String): PvLine {
        val pawns = ln(chance / (1 - chance)) / 0.368208
        return PvLine(1, 20, Math.round(pawns * 100).toInt(), null, listOf(move))
    }

    @Test fun tenTwentyThirtyPointsOfWinChance() {
        // White moves with 60 of 100 points of win chance. What is left afterwards decides.
        fun grade(left: Double, best: Boolean = false) = Analyst.grade(line(0.60, "e2e4"), true, line(left, "d2d4"), true, best, 0).label
        assertEquals("✓", grade(0.60 - 0.09))
        assertEquals("?!", grade(0.60 - 0.11))
        assertEquals("?", grade(0.60 - 0.21))
        assertEquals("??", grade(0.60 - 0.31))
        // The engine's own move, whatever it costs in win chance.
        assertEquals("★", grade(0.60 - 0.31, best = true))
        // Black is the mover (its line's score is from Black's view): what White gains is what it gives away.
        assertEquals("?!", Analyst.grade(line(0.60, "e7e5"), false, line(0.51, "e7e6"), true, false, 1).label)
        assertEquals("✓", Analyst.grade(line(0.60, "e7e5"), false, line(0.49, "e7e6"), true, false, 1).label)
        // A forced mate counts as everything.
        val mate = PvLine(1, 20, null, 3, listOf("d2d4"))
        assertEquals("✓", Analyst.grade(line(0.60, "e2e4"), true, mate, true, false, 0).label)
        assertEquals("??", Analyst.grade(mate, true, line(0.10, "a2a3"), true, false, 0).label)
    }

    @Test fun lichesssCurve() {
        // 1 / (1 + e^(-0.00368208 * centipawns)), as Lichess computes it.
        assertEquals(0.5, winChance(0.0), 1e-9)
        assertEquals(0.6, winChance(ln(0.6 / 0.4) / 0.368208), 1e-6)
        assertEquals(0.591, winChance(1.0), 0.001)
        assertEquals(0.409, winChance(-1.0), 0.001)
        assertEquals(0.5, winChance(0.01), 0.001)
    }
}
