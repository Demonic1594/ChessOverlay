package io.github.chessoverlay

import io.github.chessoverlay.chess.Board
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The rules against python-chess, on games python-chess played (see
 * tools/rules/reference.py, which says how to make the file). For every
 * position: the FEN the app writes (castling rights, the en passant square,
 * the clock), the legal moves, the short algebraic notation of each, and how
 * the game stands. Each game is played on with the app's own moves, so what
 * `play` keeps of the game is compared too.
 *
 * Runs only with RULES_REFERENCE set to that file; skipped without.
 */
class RulesCrossCheckTest {
    private val file = System.getenv("RULES_REFERENCE")?.let(::File)?.takeIf { it.isFile }

    @Test fun theRulesAgreeWithPythonChess() {
        assumeTrue("set RULES_REFERENCE to a file made by tools/rules/reference.py", file != null)
        var positions = 0
        var notations = 0
        var ended = 0
        var board: Board? = null   // the game so far, played on with the app's own moves
        for (line in file!!.readLines()) {
            if (line.isEmpty()) {
                board = null
                continue
            }
            val (fen, state, played, moves) = line.split('\t')
            val fields = fen.split(' ')
            val white = fields[1] == "w"
            val mine = board ?: Board.fromFen(fen)
            assertEquals(fen, fen, mine.fen(white, fields[5].toInt()))

            val expected = moves.split(' ').filter { it.isNotEmpty() }.map { it.substringBefore(':') to it.substringAfter(':') }
            assertEquals("$fen: the legal moves", expected.map { it.first }.sorted(), mine.legalMoves(white).sorted())
            for ((uci, san) in expected) {
                assertEquals("$fen: $uci", san, mine.moveText(uci))
                notations++
            }
            assertEquals("$fen: how the game stands", when (state) {
                "m" -> "Checkmate: ${if (white) "Black" else "White"} wins"
                "s" -> "Stalemate: a draw"
                "d" -> "Draw: insufficient material"
                else -> null
            }, mine.outcome(white))
            if (state != "-") ended++
            positions++

            board = if (played == "-") null else mine.copy().also { it.play(played) }
        }
        assertTrue("$positions positions, $notations notations, $ended ended: too few to say anything", positions > 5000 && ended > 20)
    }
}
