package io.github.chessoverlay.overlay

import io.github.chessoverlay.engine.PvLine

/**
 * What a move cost the player who made it: the win chance given away,
 * between the engine's line for the position before it and its line for the
 * position after. Lichess's curve, and its thresholds (its analysis code,
 * `WinPercent.scala` and `Advice.scala`): a move that gives away 10 points
 * of win chance is an inaccuracy, 20 a mistake, 30 a blunder; the engine's
 * own move is the best whatever it costs.
 */
data class Grade(val lost: Double, val best: Boolean) {
    /** ★ best, ✓ good, ?! inaccuracy, ? mistake, ?? blunder. */
    val label: String
        get() = when {
            best -> "★"
            lost < INACCURACY -> "✓"
            lost < MISTAKE -> "?!"
            lost < BLUNDER -> "?"
            else -> "??"
        }

    /** The colour of the mark on the board. */
    val color: Int
        get() = when {
            best -> GOOD
            lost < INACCURACY -> GOOD
            lost < MISTAKE -> INACCURATE
            lost < BLUNDER -> MISTAKEN
            else -> BLUNDERED
        }

    /** The mark a PGN gives it (`$6` inaccuracy, `$2` mistake, `$4` blunder); a good move has none, as on Lichess. */
    val nag: String?
        get() = when {
            best -> null
            lost < INACCURACY -> null
            lost < MISTAKE -> "$6"
            lost < BLUNDER -> "$2"
            else -> "$4"
        }

    /** Lichess's accuracy of this one move, 0 to 100. */
    val accuracy: Double
        get() = accuracy(lost)

    companion object {
        /** The win chance given away that makes a move an inaccuracy, a mistake, a blunder. */
        const val INACCURACY = 0.10
        const val MISTAKE = 0.20
        const val BLUNDER = 0.30
        private val GOOD = 0xFF2E9E44.toInt()
        private val INACCURATE = 0xFFE0B020.toInt()
        private val MISTAKEN = 0xFFE07020.toInt()
        private val BLUNDERED = 0xFFD02020.toInt()

        /** The grade of the move that took `whiteBefore`'s position to the other: `best` when it was the engine's first line. */
        fun of(before: PvLine, whiteBefore: Boolean, after: PvLine, whiteAfter: Boolean, best: Boolean): Grade {
            val e0 = winChance(before.whiteScore(whiteBefore))
            val e1 = winChance(after.whiteScore(whiteAfter))
            return Grade(if (whiteBefore) e0 - e1 else e1 - e0, best)
        }

        /**
         * Lichess's accuracy of a move (`AccuracyPercent.scala`), a curve
         * fitted to its own judgements: no loss is 100, and it falls as the
         * loss grows; with the point it adds for what an analysis cannot see.
         */
        fun accuracy(lost: Double): Double {
            if (lost <= 0) return 100.0
            val raw = 103.1668100711649 * Math.exp(-0.04354415386753951 * lost * 100) - 3.166924740191411
            return (raw + 1).coerceIn(0.0, 100.0)
        }
    }
}
