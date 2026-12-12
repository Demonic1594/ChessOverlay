package io.github.chessoverlay.chess

import io.github.chessoverlay.overlay.Grade

/**
 * A game as the tracker followed it (BoardTracker.record): where the line
 * starts, the moves played in order, and what the engine found of each.
 * The line is only the part in which every position came from the one
 * before by known moves: where the tracker jumped (a game joined late, a
 * step to another move), the record starts again after it.
 */
class GameRecord(
    /** The position the line starts from. */
    val start: Board,
    /** The side to move there, and the number of its move when the game was followed from its start position (else null). */
    val whiteToMove: Boolean,
    val startNumber: Int?,
    /** The moves played, each with its notation in the position it was played in, and its grade when the engine gave one. */
    val moves: List<Move>,
    /** How the game stands after the last move ("Checkmate: White wins", "Stalemate: a draw", ...), or null while it goes on. */
    val outcome: String?,
) {
    class Move(val uci: String, val san: String, val grade: Grade?) {
        /**
         * The notation with the mark of the grade behind it: "Bb5 ?!". Only
         * what the engine found wrong is marked (as [Grade.nag] says): a
         * good move or the best has none, as on Lichess.
         */
        val marked: String
            get() {
                val g = grade ?: return san
                return if (g.nag == null) san else "$san ${g.label}"
            }
    }

    /** The result of the game as a PGN gives it: "*" while it goes on. */
    val result: String
        get() = when (outcome) {
            "Checkmate: White wins" -> "1-0"
            "Checkmate: Black wins" -> "0-1"
            null -> "*"
            else -> "1/2-1/2"
        }

    /** Whether the line starts where every game starts, so that a PGN needs no position of its own. */
    val fromTheStart: Boolean
        get() = start.placement() == START && whiteToMove && (startNumber == null || startNumber == 1)

    /**
     * The moves with their numbers: "1. e4 e5 2. Nf3 Nc6 3. Bb5 a6". A
     * game not followed from its first move starts with the number it was
     * joined at ("23... Nf6 24. Nxf6"), as a PGN does.
     */
    fun movetext(marks: Boolean = false): String {
        val sb = StringBuilder()
        var white = whiteToMove
        var n = startNumber ?: 1
        for ((i, m) in moves.withIndex()) {
            if (i > 0) sb.append(' ')
            if (white) {
                sb.append(n).append(". ")
            } else if (i == 0) {
                sb.append(n).append("... ")
            }
            sb.append(if (marks) m.marked else m.san)
            if (!white) n++
            white = !white
        }
        return sb.toString()
    }

    /**
     * The game as a PGN: seven headers every PGN has, and the position the
     * line starts from when that is not the first position of a game, then
     * the moves with the grades Lichess's analysis gives ($6 inaccuracy,
     * $2 mistake, $4 blunder) and the result. `date` as a PGN writes it
     * ("2026.11.24").
     */
    fun pgn(date: String): String {
        val sb = StringBuilder()
        sb.append("[Event \"ChessOverlay\"]\n[Site \"Read from the screen\"]\n[Date \"").append(date).append("\"]\n")
        sb.append("[Round \"-\"]\n[White \"?\"]\n[Black \"?\"]\n[Result \"").append(result).append("\"]\n")
        if (!fromTheStart) sb.append("[SetUp \"1\"]\n[FEN \"").append(start.fen(whiteToMove, startNumber ?: 1)).append("\"]\n")
        sb.append('\n')
        var white = whiteToMove
        var n = startNumber ?: 1
        var line = 0
        fun word(s: String) {
            // Lines of at most 80 characters, as PGNs are usually written.
            if (line > 0 && line + 1 + s.length > 80) {
                sb.append('\n')
                line = 0
            } else if (line > 0) {
                sb.append(' ')
                line++
            }
            sb.append(s)
            line += s.length
        }
        for ((i, m) in moves.withIndex()) {
            if (white) word("${n}.") else if (i == 0) word("$n...")
            word(m.san)
            m.grade?.nag?.let { word(it) }
            if (!white) n++
            white = !white
        }
        word(result)
        sb.append('\n')
        return sb.toString()
    }

    /** Lichess's accuracy of each side, over the moves of its that were graded, and how many those were. */
    class Accuracy(val white: Double?, val black: Double?, val whiteMoves: Int, val blackMoves: Int)

    fun accuracy(): Accuracy {
        var whiteSum = 0.0
        var blackSum = 0.0
        var whiteMoves = 0
        var blackMoves = 0
        var white = whiteToMove
        for (m in moves) {
            m.grade?.let {
                if (white) { whiteSum += it.accuracy; whiteMoves++ } else { blackSum += it.accuracy; blackMoves++ }
            }
            white = !white
        }
        return Accuracy(if (whiteMoves > 0) whiteSum / whiteMoves else null, if (blackMoves > 0) blackSum / blackMoves else null,
            whiteMoves, blackMoves)
    }

    private companion object {
        private const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"
    }
}
