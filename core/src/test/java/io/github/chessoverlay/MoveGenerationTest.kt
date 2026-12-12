package io.github.chessoverlay

import io.github.chessoverlay.chess.Board
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

/**
 * The rules of play.
 *
 * [nodeCountsMatchThePublishedOnes] counts the positions a game can reach
 * (perft) from six that are published with every kind of move, and with the
 * ones a generator gets wrong: castling through a check, pins, a capture en
 * passant that opens a line to the king. [agreesWithTheSimplerGenerator]
 * sets the generator against the form it had, square pair by square pair,
 * on thousands of positions.
 */
class MoveGenerationTest {
    private fun perft(b: Board, white: Boolean, depth: Int): Long {
        val moves = b.legalMoves(white)
        if (depth == 1) return moves.size.toLong()
        var n = 0L
        for (m in moves) {
            val c = b.copy()
            c.play(m)
            n += perft(c, !white, depth - 1)
        }
        return n
    }

    private fun whiteToMove(fen: String) = fen.split(' ')[1] == "w"

    @Test fun nodeCountsMatchThePublishedOnes() {
        // The position (a FEN: the side to move is its second field), and the node counts at depths 1, 2, ...
        val cases = listOf(
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1" to longArrayOf(20, 400, 8902, 197281),
            // "Kiwipete": both sides may castle, pinned pieces, a promotion.
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1" to longArrayOf(48, 2039, 97862, 4085603),
            // A pawn of each colour on its fifth rank, a rook behind a king.
            "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1" to longArrayOf(14, 191, 2812, 43238, 674624),
            "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1" to longArrayOf(6, 264, 9467, 422333),
            // The one before, turned round for Black: the counts are the same.
            "r2q1rk1/pP1p2pp/Q4n2/bbp1p3/Np6/1B3NBn/pPPP1PPP/R3K2R b KQ - 0 1" to longArrayOf(6, 264, 9467, 422333),
            // A pawn about to promote, a knight on f2 between the kings.
            "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8" to longArrayOf(44, 1486, 62379, 2103487),
            "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10" to longArrayOf(46, 2079, 89890, 3894594),
        )
        for ((fen, counts) in cases) {
            val board = Board.fromFen(fen)
            for (depth in counts.indices) {
                assertEquals("$fen, depth ${depth + 1}", counts[depth], perft(board, whiteToMove(fen), depth + 1))
            }
        }
    }

    /** The generator as it was: every square pair a piece could move between, each move played out on a copy. */
    private fun pairByPair(b: Board, white: Boolean): List<String> {
        val out = ArrayList<String>()
        val rights = b.castling()
        for (from in 0..63) {
            val p = b[from]
            if (p == '.' || p.isUpperCase() != white) continue
            for (to in 0..63) {
                if (!b.canMove(from, to)) continue
                if (p.lowercaseChar() == 'k' && abs(to - from) == 2) {
                    val kingside = to > from
                    if ((if (white) if (kingside) 'K' else 'Q' else if (kingside) 'k' else 'q') !in rights) continue
                    val rook = if (kingside) from + 3 else from - 4
                    if (b[rook] != (if (white) 'R' else 'r')) continue
                    if ((minOf(from, rook) + 1 until maxOf(from, rook)).any { b[it] != '.' }) continue
                    if (b.inCheck(white) || b.attacked(from + if (kingside) 1 else -1, !white)) continue
                }
                val base = Board.squareName(from) + Board.squareName(to)
                val promo = p.lowercaseChar() == 'p' && (to / 8 == 7 || to / 8 == 0)
                for (suffix in if (promo) listOf("q", "r", "b", "n") else listOf("")) {
                    val m = base + suffix
                    val c = b.copy()
                    c.play(m)
                    if (!c.inCheck(white)) out += m
                }
            }
        }
        return out
    }

    /** Games of random moves from `start`, as far as they go: each position a game can reach, with the side to move. */
    private fun randomGames(seed: Long, games: Int, each: (Board, Boolean) -> Unit) {
        val rng = Random(seed)
        repeat(games) {
            var b = Board.fromFen(START)
            var white = true
            repeat(120) {
                each(b, white)
                val moves = b.legalMoves(white)
                if (moves.isEmpty()) return@repeat
                b = b.copy().also { it.play(moves[rng.nextInt(moves.size)]) }
                white = !white
            }
        }
    }

    @Test fun agreesWithTheSimplerGenerator() {
        var positions = 0
        var moves = 0
        randomGames(seed = 20261124, games = 60) { b, white ->
            val mine = b.legalMoves(white)
            assertEquals("the same moves, in the same order", pairByPair(b, white), mine)
            assertEquals("a legal move, or none", mine.isNotEmpty(), b.hasLegalMove(white))
            // No move leaves the mover's king in check.
            for (m in mine) {
                val after = b.copy()
                after.play(m)
                assertFalse("$m leaves the king in check", after.inCheck(white))
                moves++
            }
            positions++
        }
        assertTrue("$positions positions, $moves moves: not enough to say anything", positions > 2000 && moves > 40000)
    }

    /** Pieces set out at random, kings and up to eight others, so that pieces often stand on a line with a king. */
    @Test fun agreesOnScatteredPositions() {
        val rng = Random(7)
        val pieces = "QRRBBNNPPPPPPPP"
        repeat(4000) {
            val squares = (0 until 64).shuffled(rng)
            val text = CharArray(64) { '.' }
            text[squares[0]] = 'K'
            text[squares[1]] = 'k'
            val n = 2 + rng.nextInt(8)
            for (i in 2 until 2 + n) {
                val c = pieces[rng.nextInt(pieces.length)]
                text[squares[i]] = if (rng.nextBoolean()) c else c.lowercaseChar()
            }
            // No pawn on the first or the last rank.
            for (s in 0 until 64) if ((s / 8 == 0 || s / 8 == 7) && (text[s] == 'P' || text[s] == 'p')) text[s] = '.'
            val placement = (7 downTo 0).joinToString("/") { r ->
                var empty = 0
                var row = ""
                for (f in 0..7) {
                    val c = text[r * 8 + f]
                    if (c == '.') {
                        empty++
                    } else {
                        if (empty > 0) {
                            row += empty; empty = 0
                        }
                        row += c
                    }
                }
                row + (if (empty > 0) empty.toString() else "")
            }
            val b = Board.fromFen("$placement w KQkq - 0 1")
            for (white in listOf(true, false)) {
                if (b.inCheck(!white)) continue   // the side not to move is in check: no such position
                assertEquals(placement, pairByPair(b, white), b.legalMoves(white))
            }
        }
    }

    @Test fun fensAreReadAndWritten() {
        val fens = listOf(
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
            "r2q1rk1/pP1p2pp/Q4n2/bbp1p3/Np6/1B3NBn/pPPP1PPP/R3K2R b KQ - 0 1",
            "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8",
            "8/8/8/3pP3/8/8/8/K1k5 w - d6 0 30",   // a square a pawn has just passed, beside a pawn that could take on it
            "8/8/8/8/8/8/8/K1k5 b - - 12 9",
        )
        for (fen in fens) {
            val fields = fen.split(' ')
            assertEquals(fen, fen, Board.fromFen(fen).fen(fields[1] == "w", fields[5].toInt()))
        }
        // The rights and the clock are the FEN's, not what the pieces suggest: the black king and rooks stand where they start.
        val read = Board.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w - - 3 7")
        assertEquals("-", read.castling())
        assertEquals("r3k2r/8/8/8/8/8/8/R3K2R w - - 3 7", read.fen(true, 7))
        // A placement alone is a position without history, as from a screen.
        assertEquals(Board.fromPlacement(START_PLACEMENT).fen(true), Board.fromFen(START_PLACEMENT).fen(true))
        for (bad in listOf("8/8/8/8/8/8/8/K1k5 x - - 0 1", "8/8/8/8/8/8/8/K1k5 w Kx - 0 1", "8/8/8/8/8/8/8/K1k5 w KK - 0 1",
            "8/8/8/8/8/8/8/K1k5 w - e9 0 1", "8/8/8/8/8/8/8/K1k5 w - - x 1", "8/8/8/8/8/8/8/K1k5 w - - -1 1")) {
            try {
                Board.fromFen(bad)
            } catch (_: IllegalArgumentException) {
                continue
            }
            throw AssertionError("\"$bad\" should be refused")
        }
    }

    @Test fun matesAreMarked() {
        // 1. e4 e5 2. Bc4 Nc6 3. Qh5 Nf6?? 4. Qxf7#
        val mate = game("e2e4", "e7e5", "f1c4", "b8c6", "d1h5", "g8f6")
        assertEquals("Qxf7#", mate.moveText("h5f7"))
        assertEquals("4. Qxf7#", mate.lineText(listOf("h5f7"), true, firstMove = 4))
        // 1. e4 e5 2. Qh5 Nc6 3. Qxf7+: the king may take.
        val check = game("e2e4", "e7e5", "d1h5", "b8c6")
        assertEquals("Qxf7+", check.moveText("h5f7"))
        assertEquals("O-O+", Board.fromFen("5k2/8/8/8/8/8/8/4K2R w - - 0 1").moveText("e1g1"))
    }

    /** A move a player was forced to is not judged, on Lichess as here: there is nothing to choose. */
    @Test fun aForcedMoveIsKnown() {
        assertTrue(Board.fromPlacement(START_PLACEMENT).hasChoice(true))
        // The king must take the queen that stands beside it: every other square is hers.
        val forced = Board.fromFen("k7/8/8/8/8/8/6q1/7K w - - 0 1")
        assertEquals(listOf("h1g2"), forced.legalMoves(true))
        assertFalse(forced.hasChoice(true))
        assertTrue(Board.fromFen("k7/8/8/8/8/8/6q1/7K b - - 0 1").hasChoice(false))
    }

    @Test fun aDrawByMaterialIsNoStalemate() {
        val dead = listOf(   // kings; a knight; a bishop; two bishops, both on dark squares
            "k7/8/8/8/8/8/8/7K w - - 0 1", "k7/8/8/8/8/8/8/6NK w - - 0 1", "k7/8/8/8/8/8/8/6BK b - - 0 1",
            "k7/8/1b6/8/8/8/8/2B1K3 w - - 0 1")
        for (fen in dead) {
            val b = Board.fromFen(fen)
            assertTrue("$fen: there are moves", b.hasLegalMove(whiteToMove(fen)))
            assertEquals(fen, "Draw: insufficient material", b.outcome(whiteToMove(fen)))
        }
        val alive = listOf(   // a rook; two knights of one side; a knight with a bishop; bishops of both colours; a pawn; a knight each
            "k7/8/8/8/8/8/8/R6K w - - 0 1", "k7/8/8/8/8/8/8/NN5K w - - 0 1", "k7/8/8/8/8/8/8/BN5K w - - 0 1",
            "k1b5/8/8/8/8/8/8/2B1K3 w - - 0 1", "k7/8/8/8/8/8/P7/K7 w - - 0 1", "k6n/8/8/8/8/8/8/KN6 w - - 0 1")
        for (fen in alive) assertNull(fen, Board.fromFen(fen).outcome(whiteToMove(fen)))
        assertEquals("Stalemate: a draw", Board.fromFen("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1").outcome(false))
    }

    /** An engine's line may hold a move no piece can make (a broken line, an engine that lost its way): nothing may break on it, and no piece may change into another. */
    @Test fun aLineNoPieceCanMakeChangesNothingItShouldNot() {
        val both = Board.fromFen("4k3/8/8/8/8/8/8/R3K2R w KQ - 0 1")
        // A king two files from where it never stood, with no rook in the corner: a step, not castling.
        assertEquals("4k3/8/8/8/8/8/8/R4RK1", both.copy().also { it.play("e1g1") }.placement())
        assertEquals("4k3/8/8/8/8/8/8/R5K1 w - - 1 1", Board.fromFen("4k3/8/8/8/8/8/8/R3K3 w K - 0 1").also { it.play("e1g1") }.fen(true))
        // Castling as it is: the rook comes to the other side of the king.
        assertEquals("4k3/8/8/8/8/8/8/2KR3R w - - 1 1", both.copy().also { it.play("e1c1") }.fen(true))
        assertEquals("4k3/8/8/8/8/8/8/2K4R w - - 1 1", Board.fromFen("4k3/8/8/8/8/8/8/4K2R w - - 0 1").also { it.play("e1c1") }.fen(true))
        // From the corner of the board, where the rook's square would be off it.
        assertEquals("4k3/8/8/8/8/8/8/2K5 w - - 1 1", Board.fromFen("4k3/8/8/8/8/8/8/K7 w - - 0 1").also { it.play("a1c1") }.fen(true))
        assertEquals("Kc1", Board.fromFen("4k3/8/8/8/8/8/8/K7 w - - 0 1").moveText("a1c1"))
        // A move from an empty square moves nothing at all.
        val start = Board.fromPlacement(START_PLACEMENT)
        start.play("e4e5")
        assertEquals(START_PLACEMENT, start.placement())
        // A pawn "moving" backwards onto an empty square captures nothing (there is no pawn of the other colour behind it):
        // the pawn of e4 stands on d3, the one of d2 still where it was.
        assertEquals("rnbqkbnr/pppppppp/8/8/8/3P4/PPPP1PPP/RNBQKBNR", game("e2e4").also { it.play("e4d3") }.placement())
        // Only a pawn promotes: a rook "promoting" stays a rook.
        assertEquals("4k3/8/8/8/8/8/7R/4K3", Board.fromFen("4k3/8/8/8/8/8/8/4K2R w - - 0 1").also { it.play("h1h2q") }.placement())
        assertEquals("4k3/8/8/8/8/8/7R/R3K3", both.copy().also { it.play("h1h2q") }.placement())
    }

    private fun game(vararg moves: String) = Board.fromPlacement(START_PLACEMENT).also { b -> moves.forEach { b.play(it) } }

    companion object {
        private const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        private const val START_PLACEMENT = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"
    }
}
