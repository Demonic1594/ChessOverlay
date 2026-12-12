package io.github.chessoverlay

import io.github.chessoverlay.chess.Board
import io.github.chessoverlay.overlay.Grade
import io.github.chessoverlay.vision.BoardTracker
import io.github.chessoverlay.vision.Img
import io.github.chessoverlay.vision.Recognition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** The game as the tracker followed it (BoardTracker.record): its moves, the engine's grade of each, and the game as a PGN. */
class GameRecordTest {
    private val start = Board.fromPlacement(START)
    private val corners = listOf(floatArrayOf(10f, 10f), floatArrayOf(330f, 10f), floatArrayOf(330f, 330f), floatArrayOf(10f, 330f))
    private val img = Img(340, 340)

    private fun rec(b: Board) = Recognition(b.placement(), false, 0.99f, 0.99f, corners, 0)

    /** The tracker seeing `from` (the position it has, or a first one), then `moves` one read each, as in auto mode. The last position. */
    private fun follow(t: BoardTracker, from: Board, vararg moves: String): Board {
        var b = from
        t.accept(img, rec(b), null, strict = true)
        for (m in moves) {
            b = b.copy().also { it.play(m) }
            t.accept(img, rec(b), null, strict = true)
        }
        return b
    }

    @Test fun aGameFollowedFromItsStart() {
        val t = BoardTracker()
        follow(t, start, "e2e4", "e7e5", "g1f3", "b8c6", "f1b5")
        val r = t.record()!!
        assertEquals(START, r.start.placement())
        assertTrue(r.whiteToMove)
        assertEquals(1, r.startNumber)
        assertEquals(listOf("e4", "e5", "Nf3", "Nc6", "Bb5"), r.moves.map { it.san })
        assertEquals("1. e4 e5 2. Nf3 Nc6 3. Bb5", r.movetext())
        assertNull(r.outcome)
        assertEquals("*", r.result)
        assertTrue(r.fromTheStart)
        assertEquals(
            "[Event \"ChessOverlay\"]\n[Site \"Read from the screen\"]\n[Date \"2026.11.24\"]\n[Round \"-\"]\n[White \"?\"]\n" +
                "[Black \"?\"]\n[Result \"*\"]\n\n1. e4 e5 2. Nf3 Nc6 3. Bb5 *\n", r.pgn("2026.11.24"))
        assertNull("nothing to average yet", r.accuracy().let { it.white to it.black }.first)
    }

    /** A grade comes when the position after the move was searched a while: the next move may have been read since. */
    @Test fun aGradeSticksToItsMove() {
        val t = BoardTracker()
        follow(t, start, "e2e4")
        t.grade("e2e4", Grade(0.05, false))
        var r = t.record()!!
        assertEquals(Grade(0.05, false), r.moves[0].grade)
        follow(t, t.board!!, "e7e5")
        // e4 is no longer the last move: its grade stays where it was put, and a new one for it has nowhere to go.
        t.grade("e2e4", Grade(0.9, false))
        r = t.record()!!
        assertEquals(Grade(0.05, false), r.moves[0].grade)
        assertNull(r.moves[1].grade)
        follow(t, t.board!!, "g1f3")
        t.grade("e7e5", Grade(0.25, false))      // one move late: e5 is the move that led to the last position kept
        follow(t, t.board!!, "b8c6")
        t.grade("g1f3", Grade(0.35, false))
        t.grade("e7e5", Grade(0.9, false))       // two moves late: not looked for
        r = t.record()!!
        assertEquals(Grade(0.05, false), r.moves[0].grade)
        assertEquals(Grade(0.25, false), r.moves[1].grade)
        assertEquals(Grade(0.35, false), r.moves[2].grade)
        assertNull(r.moves[3].grade)
        assertEquals("1. e4 e5 ? 2. Nf3 ?? Nc6", r.movetext(marks = true))
        assertTrue(r.pgn("2026.11.24").endsWith("\n\n1. e4 e5 $2 2. Nf3 $4 Nc6 *\n"))
        // Lichess's accuracy of each move, averaged plainly over the moves of each side that were graded.
        val a = r.accuracy()
        assertEquals(2, a.whiteMoves)
        assertEquals(1, a.blackMoves)
        assertEquals((Grade.accuracy(0.05) + Grade.accuracy(0.35)) / 2, a.white!!, 1e-9)
        assertEquals(Grade.accuracy(0.25), a.black!!, 1e-9)
    }

    @Test fun lichesssAccuracyAndMarks() {
        assertEquals(100.0, Grade.accuracy(0.0), 0.0)
        assertEquals(100.0, Grade.accuracy(-0.2), 0.0)
        assertEquals(80.8, Grade.accuracy(0.05), 0.2)
        assertEquals(64.6, Grade.accuracy(0.10), 0.2)
        assertEquals(9.5, Grade.accuracy(0.50), 0.2)
        assertEquals(0.0, Grade.accuracy(1.0), 0.0)
        assertEquals("★", Grade(0.9, true).label)
        assertEquals("✓", Grade(0.09, false).label)
        assertEquals("?!", Grade(0.10, false).label)
        assertEquals("?", Grade(0.20, false).label)
        assertEquals("??", Grade(0.30, false).label)
        assertNull(Grade(0.09, false).nag)
        assertEquals("$6", Grade(0.10, false).nag)
        assertEquals("$2", Grade(0.20, false).nag)
        assertEquals("$4", Grade(0.30, false).nag)
    }

    @Test fun aStepBackShortensTheGame() {
        val t = BoardTracker()
        follow(t, start, "e2e4", "e7e5", "g1f3", "b8c6", "f1b5", "a7a6", "b5a4", "g8f6")
        // Back to where the game was after 1... e5: six squares differ, so it is taken at once.
        val back = start.copy().also { it.play("e2e4"); it.play("e7e5") }
        assertTrue(t.accept(img, rec(back), null, strict = true) is BoardTracker.Result.Position)
        assertEquals(listOf("e4", "e5"), t.record()!!.moves.map { it.san })
        // On again from there: the line goes on.
        follow(t, back, "g1f3")
        assertEquals(listOf("e4", "e5", "Nf3"), t.record()!!.moves.map { it.san })
    }

    @Test fun aJumpStartsTheGameAgain() {
        val t = BoardTracker()
        follow(t, start, "e2e4", "e7e5")
        // Another game: the start position again, which is four squares away, so in auto mode it is read twice.
        assertTrue(t.accept(img, rec(start), null, strict = true) is BoardTracker.Result.Invalid)
        assertTrue(t.accept(img, rec(start), null, strict = true) is BoardTracker.Result.Position)
        var r = t.record()!!
        assertEquals(0, r.moves.size)
        assertEquals(1, r.startNumber)
        // A position no move explains, never seen before: the record starts from it, and nothing is known of its number.
        val other = Board.fromPlacement("r1bqkbnr/pppp1ppp/2n5/4p3/2B1P3/8/PPPP1PPP/RNBQK1NR")
        assertTrue(t.accept(img, rec(other), null, strict = true) is BoardTracker.Result.Position)
        r = t.record()!!
        assertEquals(other.placement(), r.start.placement())
        assertEquals(0, r.moves.size)
        assertNull(r.startNumber)
        follow(t, other, "g8f6")
        r = t.record()!!
        assertEquals(listOf("Nf6"), r.moves.map { it.san })
        assertNull(r.startNumber)
    }

    @Test fun aGameJoinedLateKeepsItsOwnPosition() {
        val t = BoardTracker()
        // A game joined after 1. e4 e5, with the side to move set by hand: Black's.
        val joined = start.copy().also { it.play("e2e4"); it.play("e7e5") }
        assertEquals(BoardTracker.Result.Position::class.java, t.accept(img, rec(joined), false, strict = true).javaClass)
        follow(t, joined, "b8c6")
        val r = t.record()!!
        assertEquals(joined.placement(), r.start.placement())
        assertFalse(r.whiteToMove)
        assertNull(r.startNumber)
        assertFalse(r.fromTheStart)
        assertEquals("1... Nc6", r.movetext())
        assertEquals(
            "[Event \"ChessOverlay\"]\n[Site \"Read from the screen\"]\n[Date \"2026.11.24\"]\n[Round \"-\"]\n[White \"?\"]\n" +
                "[Black \"?\"]\n[Result \"*\"]\n[SetUp \"1\"]\n" +
                "[FEN \"rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1\"]\n\n1... Nc6 *\n", r.pgn("2026.11.24"))
    }

    @Test fun twoMovesSeenAtOnceAreBothInTheGame() {
        val t = BoardTracker()
        follow(t, start, "e2e4")
        val both = t.board!!.copy().also { it.play("e7e5"); it.play("g1f3") }
        t.accept(img, rec(both), null, strict = true)
        val r = t.record()!!
        assertEquals(listOf("e4", "e5", "Nf3"), r.moves.map { it.san })
        // A move known only as one of two takes no grade.
        t.grade("e7e5", Grade(0.3, false))
        assertNull(t.record()!!.moves[1].grade)
    }

    @Test fun aMoveSeenAtOnceIsInTheGameUntilTheReadingSaysOtherwise() {
        val t = BoardTracker()
        follow(t, start)
        t.applyFast(listOf("e2e4"))
        assertEquals(listOf("e4"), t.record()!!.moves.map { it.san })
        t.abandonFast()      // the capture was thrown away
        assertEquals(0, t.record()!!.moves.size)
        // Read again: the move the reading gives is the game's.
        follow(t, start, "d2d4")
        assertEquals(listOf("d4"), t.record()!!.moves.map { it.san })
    }

    @Test fun aMateEndsTheGame() {
        val t = BoardTracker()
        follow(t, start, "e2e4", "e7e5", "f1c4", "b8c6", "d1h5", "g8f6", "h5f7")
        val r = t.record()!!
        assertEquals("Qxf7#", r.moves.last().san)
        assertEquals("Checkmate: White wins", r.outcome)
        assertEquals("1-0", r.result)
        assertTrue(r.pgn("2026.11.24").endsWith("4. Qxf7# 1-0\n"))
    }

    @Test fun aLongGameIsWrittenInShortLines() {
        val t = BoardTracker()
        // A game of random legal moves, one read each.
        val rng = Random(11)
        var b = start
        var white = true
        t.accept(img, rec(b), null, strict = true)
        var plies = 0
        while (plies < 90) {
            val moves = b.legalMoves(white)
            if (moves.isEmpty()) break
            b = b.copy().also { it.play(moves[rng.nextInt(moves.size)]) }
            assertTrue(t.accept(img, rec(b), null, strict = true) is BoardTracker.Result.Position)
            white = !white
            plies++
        }
        val r = t.record()!!
        assertEquals(plies, r.moves.size)
        assertTrue("a long game: $plies plies", plies >= 80)
        val pgn = r.pgn("2026.11.24")
        for (line in pgn.substringAfter("\n\n").lines()) assertTrue("a line of at most 80 characters: \"$line\"", line.length <= 80)
        // Every move is in it, in order, as its notation: the other words are the numbers, the marks and the result.
        val words = pgn.substringAfter("\n\n").trim().split(Regex("\\s+"))
        assertEquals(r.moves.map { it.san }, words.filter { !it.startsWith('$') && !it[0].isDigit() && it != r.result })
    }

    companion object {
        private const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"
    }
}
