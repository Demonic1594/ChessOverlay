package io.github.chessoverlay.chess

/**
 * A minimal board: enough to turn a recognised piece placement into a full,
 * legal FEN for an engine, and to print engine moves readably. Squares are
 * 0..63 with a1 = 0, h1 = 7, a8 = 56. Pieces are FEN letters, '.' = empty.
 *
 * A board also keeps what the game left behind and no single picture shows:
 * the castling rights, the en passant square and the count of moves since
 * the last capture or pawn move. [play] keeps them up to date, so a game
 * followed move by move remembers that the king or a rook has moved. A
 * board made from a placement alone ([fromPlacement]) has no history:
 * castling is taken to be possible while king and rook stand on their
 * squares, and so is a capture en passant past an enemy pawn.
 */
class Board private constructor(
    private val sq: CharArray,
    /** The castling rights still there as far as the game is known (WHITE_OO etc. bits). */
    private var rights: Int,
    /** The square a pawn has just passed by advancing two squares, or NO_EP. */
    private var ep: Int,
    /** Whether [ep] is known: false for a board read from the screen alone. */
    private var epKnown: Boolean,
    /** Moves played since the last capture or pawn move, as far as the game is known. */
    private var halfmoves: Int,
) {

    fun copy() = Board(sq.copyOf(), rights, ep, epKnown, halfmoves)

    operator fun get(square: Int): Char = sq[square]

    /** FEN piece placement (first field). */
    fun placement(): String {
        val sb = StringBuilder()
        for (rank in 7 downTo 0) {
            var empty = 0
            for (file in 0..7) {
                val c = sq[rank * 8 + file]
                if (c == '.') {
                    empty++
                } else {
                    if (empty > 0) sb.append(empty).also { empty = 0 }
                    sb.append(c)
                }
            }
            if (empty > 0) sb.append(empty)
            if (rank > 0) sb.append('/')
        }
        return sb.toString()
    }

    fun kingSquare(white: Boolean): Int = sq.indexOf(if (white) 'K' else 'k')

    fun count(piece: Char): Int = sq.count { it == piece }

    /** True if `square` is attacked by a piece of the given colour. */
    fun attacked(square: Int, byWhite: Boolean): Boolean {
        val f = square % 8
        val r = square / 8
        // Pawns: a white pawn attacks diagonally upwards, so it stands on the rank below the square.
        val pawn = if (byWhite) 'P' else 'p'
        val pr = if (byWhite) r - 1 else r + 1
        if (pr in 0..7) {
            if (f > 0 && sq[pr * 8 + f - 1] == pawn) return true
            if (f < 7 && sq[pr * 8 + f + 1] == pawn) return true
        }
        val knight = if (byWhite) 'N' else 'n'
        for (s in KNIGHT_TO[square]) if (sq[s] == knight) return true
        val king = if (byWhite) 'K' else 'k'
        for (s in KING_TO[square]) if (sq[s] == king) return true
        val queen = if (byWhite) 'Q' else 'q'
        val lines = LINES[square]
        for (d in 0 until 8) {
            val along = if (d < 4) (if (byWhite) 'R' else 'r') else (if (byWhite) 'B' else 'b')
            for (s in lines[d]) {
                val c = sq[s]
                if (c != '.') { if (c == queen || c == along) return true; break }
            }
        }
        return false
    }

    fun inCheck(white: Boolean): Boolean {
        val k = kingSquare(white)
        return k >= 0 && attacked(k, !white)
    }

    /** "Checkmate: White wins", "Stalemate: a draw", "Draw: insufficient material", or null while `whiteToMove` has a legal move and something to play for. */
    fun outcome(whiteToMove: Boolean): String? {
        if (!hasLegalMove(whiteToMove)) {
            return if (inCheck(whiteToMove)) "Checkmate: ${if (whiteToMove) "Black" else "White"} wins" else "Stalemate: a draw"
        }
        return if (insufficientMaterial()) "Draw: insufficient material" else null
    }

    /** Whether no line of play can give mate: the kings alone, with one knight or one bishop, or with two bishops that both stand on squares of one colour. */
    fun insufficientMaterial(): Boolean {
        var knights = 0
        var bishops = 0
        var colours = 0
        for (s in 0 until 64) when (sq[s]) {
            'P', 'p', 'R', 'r', 'Q', 'q' -> return false
            'N', 'n' -> knights++
            'B', 'b' -> { bishops++; colours = colours or (1 shl ((s % 8 + s / 8) and 1)) }   // bit 1: a light square, bit 2: a dark one
        }
        // One minor piece, or two bishops on squares of one colour. Two knights, or a knight with a bishop, can mate.
        return knights + bishops <= 1 || (knights == 0 && bishops == 2 && (colours == 1 || colours == 2))
    }

    /**
     * The castling rights as far as the game is known, as the FEN field. A
     * king or rook that moved takes its right with it (see [play]); of a
     * position read from the screen alone they are assumed while king and
     * rook stand on their original squares.
     */
    fun castling(): String {
        val sb = StringBuilder()
        if (rights and WHITE_OO != 0) sb.append('K')
        if (rights and WHITE_OOO != 0) sb.append('Q')
        if (rights and BLACK_OO != 0) sb.append('k')
        if (rights and BLACK_OOO != 0) sb.append('q')
        return if (sb.isEmpty()) "-" else sb.toString()
    }

    /** Why this placement with this side to move cannot be given to an
     *  engine, or null if it can. */
    fun problem(whiteToMove: Boolean): String? {
        // A real game can never break these (promotions only replace pawns),
        // so a board that does was read wrongly.
        var whiteKings = 0
        var blackKings = 0
        var whitePawns = 0
        var blackPawns = 0
        var white = 0
        var black = 0
        var pawnOnLastRank = false
        for (s in 0 until 64) {
            val c = sq[s]
            if (c == '.') continue
            val rank = s / 8
            if (c.isUpperCase()) {
                white++
                when (c) { 'K' -> whiteKings++; 'P' -> { whitePawns++; pawnOnLastRank = pawnOnLastRank || rank == 0 || rank == 7 } }
            } else {
                black++
                when (c) { 'k' -> blackKings++; 'p' -> { blackPawns++; pawnOnLastRank = pawnOnLastRank || rank == 0 || rank == 7 } }
            }
        }
        if (whiteKings != 1 || blackKings != 1) return "$whiteKings white and $blackKings black kings"
        if (pawnOnLastRank) return "a pawn on the first or last rank"
        if (whitePawns > 8 || blackPawns > 8) return "more than 8 pawns of one colour"
        if (white > 16 || black > 16) return "$white white and $black black pieces; a side has at most 16"
        if (inCheck(!whiteToMove)) return "the side not to move is in check"
        return null
    }

    /** The position as a FEN, for an engine. `fullmove`: the number of the move to be played, when the game's is known (else 1, as for a board read from a screen). */
    fun fen(whiteToMove: Boolean, fullmove: Int = 1): String =
        "${placement()} ${if (whiteToMove) "w" else "b"} ${castling()} ${enPassantField(whiteToMove)} $halfmoves $fullmove"

    /**
     * Whether this is the same position as `other` with the same side to
     * move, as for a repetition: the same pieces on the same squares, the
     * same castling rights and the same en passant capture.
     */
    fun samePosition(other: Board, whiteToMove: Boolean): Boolean =
        placement() == other.placement() && castling() == other.castling() &&
            enPassantField(whiteToMove) == other.enPassantField(whiteToMove)

    /**
     * The FEN's en passant field: the square when the side to move has a pawn
     * that could capture there (engines report it that way too), else "-".
     */
    private fun enPassantField(whiteToMove: Boolean): String {
        if (!epKnown || ep == NO_EP) return "-"
        // That pawn stands beside the one that advanced, on its rank.
        val moved = if (whiteToMove) ep - 8 else ep + 8
        val pawn = if (whiteToMove) 'P' else 'p'
        for (df in intArrayOf(-1, 1)) {
            val f = ep % 8 + df
            if (f in 0..7 && sq[moved + df] == pawn) return squareName(ep)
        }
        return "-"
    }

    /**
     * Play a UCI move (e2e4, e7e8q, e1g1) without legality checks, except
     * that `uci` must be a move of that form (see [isMove]); anything else,
     * as a broken engine line, throws IllegalArgumentException. A line may
     * still hold a move no piece can make (an empty square as its start, a
     * king two files from where it never stood): that changes nothing it
     * should not, and nothing here breaks on it. The castling rights, the
     * en passant square and the move count go with the move: a king that
     * moves loses both its rights, a rook that leaves its square, or is
     * taken on it, loses that side's, only a pawn advancing two squares
     * leaves an en passant square behind, and a capture or a pawn move
     * starts the count again.
     */
    fun play(uci: String) {
        require(isMove(uci)) { "not a UCI move: \"$uci\"" }
        val from = squareOf(uci.substring(0, 2))
        val to = squareOf(uci.substring(2, 4))
        val piece = sq[from]
        if (piece == '.' || from == to) return   // nothing there to move
        val white = piece.isUpperCase()
        val kind = piece.lowercaseChar()
        val captured = sq[to] != '.'
        val rook = if (white) 'R' else 'r'
        val pawn = if (white) 'P' else 'p'
        // Castling: bring the rook across.
        if (kind == 'k' && castles(from, to)) {
            if (to > from) { sq[from + 1] = rook; sq[from + 3] = '.' } else { sq[from - 1] = rook; sq[from - 4] = '.' }
        }
        // En passant: a pawn moves diagonally onto an empty square, past an enemy pawn that stands beside it.
        if (kind == 'p' && (to - from) % 8 != 0 && sq[to] == '.') {
            val passed = if (white) to - 8 else to + 8
            if (passed in 0..63 && sq[passed] == (if (white) 'p' else 'P')) sq[passed] = '.'
        }
        sq[to] = if (uci.length > 4 && kind == 'p') (if (white) uci[4].uppercaseChar() else uci[4]) else piece
        sq[from] = '.'
        if (piece == 'K') rights = rights and (WHITE_OO or WHITE_OOO).inv()
        if (piece == 'k') rights = rights and (BLACK_OO or BLACK_OOO).inv()
        // A rook leaving its square, or anything landing on it.
        rights = rights and rightOf(from).inv() and rightOf(to).inv()
        ep = if (kind == 'p' && (to - from == 16 || from - to == 16)) (from + to) / 2 else NO_EP
        epKnown = true
        halfmoves = if (kind == 'p' || captured) 0 else halfmoves + 1
    }

    /** Short algebraic notation for a UCI move in this position: piece
     *  letter (with the file or rank when two such pieces could go there),
     *  x for captures, destination, =Q for promotions, O-O for castling, +
     *  for a check and # for a mate. */
    fun moveText(uci: String): String {
        if (!isMove(uci)) return uci
        val from = squareOf(uci.substring(0, 2))
        val to = squareOf(uci.substring(2, 4))
        if (from !in 0..63 || to !in 0..63) return uci
        val piece = sq[from]
        if (piece == '.') return uci
        val type = piece.uppercaseChar()
        val sb = StringBuilder()
        if (type == 'K' && castles(from, to)) {
            sb.append(if (to > from) "O-O" else "O-O-O")
        } else {
            val capture = sq[to] != '.' || (type == 'P' && (to - from) % 8 != 0)
            if (type == 'P') {
                if (capture) sb.append('a' + from % 8)
            } else {
                sb.append(type)
                if (type != 'K') sb.append(disambiguation(from, to, piece))
            }
            if (capture) sb.append('x')
            sb.append(uci.substring(2, 4))
            if (uci.length > 4 && type == 'P') sb.append('=').append(uci[4].uppercaseChar())
        }
        val after = copy()
        after.play(uci)
        val opponent = !piece.isUpperCase()
        if (after.inCheck(opponent)) sb.append(if (after.hasLegalMove(opponent)) '+' else '#')
        return sb.toString()
    }

    /**
     * Whether `from`-`to` is castling, as [play] makes it: a king two files
     * along its own back rank from the square it starts on, with its rook
     * still in the corner it castles with. Anything else is a king's step,
     * whatever a broken engine line meant by it.
     */
    private fun castles(from: Int, to: Int): Boolean {
        if (from / 8 != to / 8 || from % 8 != 4 || kotlin.math.abs(to - from) != 2) return false
        val white = sq[from] == 'K'
        if (!white && sq[from] != 'k') return false
        return sq[if (to > from) from + 3 else from - 4] == (if (white) 'R' else 'r')
    }

    /** "", a file, a rank or a square: what tells `from` apart from other
     *  pieces like it that could also move to `to` (pinned ones cannot). */
    private fun disambiguation(from: Int, to: Int, piece: Char): String {
        val white = piece.isUpperCase()
        val others = (0..63).filter { o ->
            o != from && sq[o] == piece && reaches(o, to) &&
                copy().also { it.play(squareName(o) + squareName(to)) }.inCheck(white).not()
        }
        if (others.isEmpty()) return ""
        if (others.none { it % 8 == from % 8 }) return "${'a' + from % 8}"
        if (others.none { it / 8 == from / 8 }) return "${'1' + from / 8}"
        return squareName(from)
    }

    /**
     * Whether the piece on `from` could move to `to` by the way it moves
     * (paths clear, no own piece on `to`). Checks, pins and castling rights
     * are not considered: this only rules out moves no piece can make, so a
     * misread is not taken for a move.
     */
    fun canMove(from: Int, to: Int): Boolean {
        val p = sq[from]
        if (p == '.' || from == to) return false
        val t = sq[to]
        if (t != '.' && t.isUpperCase() == p.isUpperCase()) return false
        val df = to % 8 - from % 8
        val dr = to / 8 - from / 8
        return when (p.lowercaseChar()) {
            'p' -> {
                val dir = if (p.isUpperCase()) 1 else -1
                val start = if (p.isUpperCase()) 1 else 6
                when {
                    df == 0 && dr == dir -> t == '.'
                    df == 0 && dr == 2 * dir -> from / 8 == start && t == '.' && sq[from + 8 * dir] == '.'
                    // A capture, or en passant: onto an empty square only past an
                    // enemy pawn, and in a game that is followed only on the square
                    // the last move left.
                    kotlin.math.abs(df) == 1 && dr == dir ->
                        t != '.' || ((!epKnown || ep == to) &&
                            sq[to - 8 * dir] == (if (p.isUpperCase()) 'p' else 'P'))
                    else -> false
                }
            }
            'k' -> (kotlin.math.abs(df) <= 1 && kotlin.math.abs(dr) <= 1) ||
                (dr == 0 && kotlin.math.abs(df) == 2 && from % 8 == 4 && (from / 8 == 0 || from / 8 == 7))
            else -> reaches(from, to)
        }
    }

    /**
     * The moves `white` can make (UCI, promotions included) that do not
     * leave its own king in check. Castling needs its right, a king that is
     * not in check, and a square crossed that is not attacked; a capture en
     * passant needs the square the last move left (assumed possible for a
     * board without history, see the class).
     */
    fun legalMoves(white: Boolean): List<String> {
        val out = ArrayList<String>(40)
        generate(white) { out += it; true }
        return out
    }

    /** Whether `white` has a legal move. Said at the first one found: the others are not looked for. */
    fun hasLegalMove(white: Boolean): Boolean {
        var found = false
        generate(white) { found = true; false }
        return found
    }

    /** Whether `white` has more than one move to make: a move it was forced to is not judged. */
    fun hasChoice(white: Boolean): Boolean = legalMoves(white).size > 1

    /**
     * Every legal move of `white`, given to `emit` by start square and there
     * by destination, until `emit` says that it has enough.
     *
     * A move is played out on a copy only where that could show the king in
     * check: a king's own move, a pinned piece's, a capture en passant (two
     * squares are emptied at once), and any move while the king is in check.
     * Every other move is legal as it stands, which is what makes this
     * quick: of some thirty moves, a handful is tried.
     */
    private fun generate(white: Boolean, emit: (String) -> Boolean) {
        val check = inCheck(white)
        val pinned = pinned(white)
        val rook = if (white) 'R' else 'r'
        val last = if (white) 7 else 0
        val to = IntArray(28)   // a queen reaches at most 27 squares

        /** Gives a move on unless it is not legal; false once `emit` has enough. */
        fun offer(from: Int, target: Int, piece: Char, enPassant: Boolean, promotion: Char?): Boolean {
            val m = squareName(from) + squareName(target) + (promotion?.toString() ?: "")
            // A king's own move, a pinned piece's, a capture en passant (two squares are emptied at once) and any move while
            // in check can leave the king in check; those are tried on a copy, the others are legal as they stand.
            val mustTry = piece.lowercaseChar() == 'k' || enPassant || check || (pinned and (1L shl from)) != 0L
            if (mustTry) {
                val after = copy()
                after.play(m)
                if (after.inCheck(white)) return true
            }
            return emit(m)
        }

        for (from in 0 until 64) {
            val p = sq[from]
            if (p == '.' || p.isUpperCase() != white) continue
            val kind = p.lowercaseChar()
            var n = 0
            if (kind == 'p') {
                val step = if (white) 8 else -8
                val ahead = from + step
                if (ahead in 0..63) {   // a pawn on the last rank (never in a position a game reaches) has nowhere to go
                    if (sq[ahead] == '.') {
                        to[n++] = ahead
                        if (from / 8 == (if (white) 1 else 6) && sq[from + 2 * step] == '.') to[n++] = from + 2 * step
                    }
                    // A capture, or en passant (see [pawnTakes]).
                    if (from % 8 > 0 && pawnTakes(white, ahead - 1, from - 1)) to[n++] = ahead - 1
                    if (from % 8 < 7 && pawnTakes(white, ahead + 1, from + 1)) to[n++] = ahead + 1
                }
            } else if (kind == 'n' || kind == 'k') {
                for (t in (if (kind == 'n') KNIGHT_TO[from] else KING_TO[from])) if (sq[t] == '.' || sq[t].isUpperCase() != white) to[n++] = t
                if (kind == 'k' && from / 8 == (if (white) 0 else 7) && from % 8 == 4) {
                    // Castling: the right must still be there (the king and that rook never moved), the rook in its corner, the squares
                    // between them empty, and the king not in check now nor crossing an attacked square.
                    if (hasRight(white, true) && sq[from + 3] == rook && sq[from + 1] == '.' && sq[from + 2] == '.' &&
                        !check && !attacked(from + 1, !white)) to[n++] = from + 2
                    if (hasRight(white, false) && sq[from - 4] == rook && sq[from - 1] == '.' && sq[from - 2] == '.' && sq[from - 3] == '.' &&
                        !check && !attacked(from - 1, !white)) to[n++] = from - 2
                }
            } else {
                val lines = LINES[from]
                for (d in (if (kind == 'b') 4 else 0) until (if (kind == 'r') 4 else 8)) {
                    for (t in lines[d]) {
                        val c = sq[t]
                        if (c == '.') to[n++] = t
                        else {
                            if (c.isUpperCase() != white) to[n++] = t
                            break
                        }
                    }
                }
            }
            to.sort(0, n)
            for (i in 0 until n) {
                val t = to[i]
                val pawn = kind == 'p'
                if (pawn && t / 8 == last) {
                    // Each promotion piece is a move of its own.
                    for (promo in PROMOTION) if (!offer(from, t, p, false, promo)) return
                } else if (!offer(from, t, p, pawn && (t - from) % 8 != 0, null)) return
            }
        }
    }

    /**
     * Whether the pawn of `white` on `behind` may move to `t`: to take a piece of the other colour that stands there, or onto an
     * empty square only as a capture en passant, in a game that is followed only on the square the last move left.
     */
    private fun pawnTakes(white: Boolean, t: Int, behind: Int): Boolean {
        val c = sq[t]
        return if (c != '.') c.isUpperCase() != white else (!epKnown || ep == t) && sq[behind] == (if (white) 'p' else 'P')
    }

    /**
     * The squares of `white`'s pieces that alone stand between their king
     * and an enemy rook or queen (on a rank or a file), or bishop or queen
     * (on a diagonal). Such a piece cannot leave that line.
     */
    private fun pinned(white: Boolean): Long {
        val k = kingSquare(white)
        if (k < 0) return 0L
        val queen = if (white) 'q' else 'Q'
        val lines = LINES[k]
        var result = 0L
        for (d in 0 until 8) {
            val slider = if (d < 4) (if (white) 'r' else 'R') else (if (white) 'b' else 'B')
            var blocker = -1
            for (s in lines[d]) {
                val c = sq[s]
                if (c == '.') continue
                if (c.isUpperCase() == white) {
                    // A second own piece on the line: the first is not pinned either.
                    if (blocker < 0) blocker = s else break
                } else {
                    if (blocker >= 0 && (c == queen || c == slider)) result = result or (1L shl blocker)
                    break
                }
            }
        }
        return result
    }

    /**
     * Whether the pawn of `white` that stands on `behind` may move to the empty square `t`: only as a capture en passant, and in a game
     * that is followed only on the square the last move left, past an enemy pawn.
     */
    private fun pawnPasses(white: Boolean, t: Int, behind: Int): Boolean =
        (!epKnown || ep == t) && sq[behind] == (if (white) 'p' else 'P')

    /** Whether `white` may still castle to the side `kingside` (O-O, not O-O-O). */
    private fun hasRight(white: Boolean, kingside: Boolean): Boolean =
        rights and (if (white) (if (kingside) WHITE_OO else WHITE_OOO) else (if (kingside) BLACK_OO else BLACK_OOO)) != 0

    /** Whether the knight, bishop, rook or queen on `from` attacks `to`. */
    private fun reaches(from: Int, to: Int): Boolean {
        val df = to % 8 - from % 8
        val dr = to / 8 - from / 8
        val adf = kotlin.math.abs(df)
        val adr = kotlin.math.abs(dr)
        val line = when (sq[from].lowercaseChar()) {
            'n' -> return (adf == 1 && adr == 2) || (adf == 2 && adr == 1)
            'b' -> adf == adr
            'r' -> df == 0 || dr == 0
            'q' -> adf == adr || df == 0 || dr == 0
            else -> return false
        }
        if (!line) return false
        val step = Integer.signum(dr) * 8 + Integer.signum(df)
        var s = from + step
        while (s != to) { if (sq[s] != '.') return false; s += step }
        return true
    }

    /** Text for a whole line, e.g. "1. e4 e5 2. Nf3" (or "1... e5 2. Nf3"); `firstMove` is the number of the first (the game's, when known). A move that is not one ends the line. */
    fun lineText(pv: List<String>, whiteToMove: Boolean, maxMoves: Int = 8, firstMove: Int = 1): String {
        val b = copy()
        val sb = StringBuilder()
        var white = whiteToMove
        var n = firstMove
        for ((i, m) in pv.take(maxMoves).withIndex()) {
            if (!isMove(m)) break
            if (white) sb.append("$n. ") else if (i == 0) sb.append("$n... ")
            sb.append(b.moveText(m)).append(' ')
            b.play(m)
            if (!white) n++
            white = !white
        }
        return sb.toString().trim()
    }

    companion object {
        /** From each square, the squares a knight reaches (that a king steps to), ascending. */
        private val KNIGHT_TO: Array<IntArray> = jumps(1 to 2, 2 to 1, -1 to 2, -2 to 1, 1 to -2, 2 to -1, -1 to -2, -2 to -1)
        private val KING_TO: Array<IntArray> = jumps(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1)
        /**
         * From each square, along each of the eight lines away from it, the
         * squares in order, the nearest first: the four a rook takes, then
         * the four a bishop takes.
         */
        private val LINES: Array<Array<IntArray>> = run {
            val steps = listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0, 1 to 1, 1 to -1, -1 to 1, -1 to -1)
            Array(64) { s ->
                steps.map { (df, dr) ->
                    var f = s % 8 + df
                    var r = s / 8 + dr
                    val out = ArrayList<Int>()
                    while (f in 0..7 && r in 0..7) {
                        out += r * 8 + f
                        f += df; r += dr
                    }
                    out.toIntArray()
                }.toTypedArray()
            }
        }
        /** The pieces a pawn may promote to, in the order its moves are given. */
        private val PROMOTION = charArrayOf('q', 'r', 'b', 'n')
        private const val WHITE_OO = 1
        private const val WHITE_OOO = 2
        private const val BLACK_OO = 4
        private const val BLACK_OOO = 8
        /** No pawn has just advanced two squares. */
        private const val NO_EP = -1
        private val WHITESPACE = Regex("\\s+")

        private fun jumps(vararg steps: Pair<Int, Int>): Array<IntArray> = Array(64) { s ->
            steps.mapNotNull { (df, dr) ->
                val f = s % 8 + df
                val r = s / 8 + dr
                if (f in 0..7 && r in 0..7) r * 8 + f else null
            }.sorted().toIntArray()
        }

        fun squareOf(name: String): Int {
            if (name.length != 2) return -1
            val f = name[0] - 'a'
            val r = name[1] - '1'
            return if (f in 0..7 && r in 0..7) r * 8 + f else -1
        }

        /** Whether `uci` has the form of a UCI move: two squares, and for a promotion a piece (q, r, b or n). */
        fun isMove(uci: String): Boolean = uci.length in 4..5 && squareOf(uci.substring(0, 2)) >= 0 &&
            squareOf(uci.substring(2, 4)) >= 0 && (uci.length == 4 || uci[4] in "qrbnQrbn")

        /** The castling right of the rook that starts on `square` (0 for any other square). */
        private fun rightOf(square: Int) = when (square) {
            0 -> WHITE_OOO
            7 -> WHITE_OO
            56 -> BLACK_OOO
            63 -> BLACK_OO
            else -> 0
        }

        /** From the first FEN field. Throws IllegalArgumentException if
         * malformed. The position has no history: castling is taken to be
         * possible while king and rook stand on their original squares, and
         * whether a pawn has just advanced two squares is not known. */
        fun fromPlacement(placement: String): Board {
            val sq = squaresOf(placement)
            var rights = 0
            if (sq[4] == 'K') { if (sq[7] == 'R') rights = rights or WHITE_OO; if (sq[0] == 'R') rights = rights or WHITE_OOO }
            if (sq[60] == 'k') { if (sq[63] == 'r') rights = rights or BLACK_OO; if (sq[56] == 'r') rights = rights or BLACK_OOO }
            return Board(sq, rights, NO_EP, epKnown = false, halfmoves = 0)
        }

        /** The first FEN field as 64 squares (a1 = 0, h1 = 7, a8 = 56), '.' for an empty one. */
        private fun squaresOf(placement: String): CharArray {
            val rows = placement.trim().split(' ')[0].split('/')
            require(rows.size == 8) { "placement needs 8 ranks" }
            val sq = CharArray(64) { '.' }
            for ((i, row) in rows.withIndex()) {
                val rank = 7 - i
                var file = 0
                for (c in row) {
                    if (c.isDigit()) {
                        file += c - '0'
                    } else {
                        require(c in "KQRBNPkqrbnp") { "bad piece '$c'" }
                        require(file < 8) { "rank too long" }
                        sq[rank * 8 + file] = c
                        file++
                    }
                }
                require(file == 8) { "rank ${8 - i} has $file squares" }
            }
            return sq
        }

        /**
         * From a FEN. The fields after the piece placement are taken as
         * they stand when they are there: the castling rights, the en
         * passant square ("-" for none) and the count of moves since the
         * last capture or pawn move. The side to move and the move number
         * are not kept here; they are given to [fen] and [legalMoves]. A
         * FEN of the placement alone makes a position without history, as
         * [fromPlacement] does. Throws IllegalArgumentException if malformed.
         */
        fun fromFen(fen: String): Board {
            val fields = fen.trim().split(WHITESPACE)
            val sq = squaresOf(fields[0])
            if (fields.size < 2) return fromPlacement(fields[0])
            require(fields[1] == "w" || fields[1] == "b") { "the side to move is w or b, not \"${fields[1]}\"" }
            var rights = 0
            val castling = fields.getOrNull(2) ?: "-"
            if (castling != "-") for (c in castling) {
                val right = when (c) {
                    'K' -> WHITE_OO
                    'Q' -> WHITE_OOO
                    'k' -> BLACK_OO
                    'q' -> BLACK_OOO
                    else -> throw IllegalArgumentException("bad castling field in \"$fen\"")
                }
                require(rights and right == 0) { "bad castling field in \"$fen\"" }
                rights = rights or right
            }
            val behind = fields.getOrNull(3) ?: "-"
            val ep = if (behind == "-") NO_EP else squareOf(behind).also { require(it >= 0) { "bad en passant field in \"$fen\"" } }
            val quiet = fields.getOrNull(4)?.let { n -> requireNotNull(n.toIntOrNull()) { "bad halfmove clock in \"$fen\"" } } ?: 0
            require(quiet >= 0) { "bad halfmove clock in \"$fen\"" }
            return Board(sq, rights, ep, epKnown = true, halfmoves = quiet)
        }

        /**
         * The side to move for a recognised position. A side whose king is
         * in check must be the one to move; otherwise the preferred side, or
         * the other one if only that is valid. Returns null if neither is.
         */
        fun sideToMove(b: Board, preferWhite: Boolean): Boolean? {
            if (b.problem(preferWhite) == null) return preferWhite
            if (b.problem(!preferWhite) == null) return !preferWhite
            return null
        }

        /**
         * The single move that turns `before` into `after` (UCI, e.g. "e2e4",
         * "e1g1", "e7e8q"), or null if there is none. Tries every from/to
         * pair among the changed squares that the piece could move between
         * (see canMove), so castling, en passant and promotions are found
         * too. `white` = only moves of that colour.
         */
        fun findMove(before: Board, after: Board, white: Boolean? = null): String? {
            val changed = (0..63).filter { before[it] != after[it] }
            if (changed.isEmpty() || changed.size > 4) return null
            val target = after.placement()
            for (from in changed) {
                val p = before[from]
                if (p == '.' || after[from] != '.') continue  // the mover leaves its square empty
                if (white != null && p.isUpperCase() != white) continue
                for (to in changed) {
                    if (to == from || !before.canMove(from, to)) continue
                    val base = squareName(from) + squareName(to)
                    val promo = p.lowercaseChar() == 'p' && (to / 8 == 7 || to / 8 == 0)
                    for (suffix in if (promo) listOf("q", "r", "b", "n") else listOf("")) {
                        val m = base + suffix
                        val b = before.copy()
                        b.play(m)
                        if (b.placement() == target) return m
                    }
                }
            }
            return null
        }

        /**
         * Two moves, the first by `firstWhite`'s side, that turn `before`
         * into `after`: the reply came before the screen was read. The side
         * to move is then the same as before them. Null if none.
         */
        fun findTwoMoves(before: Board, after: Board, firstWhite: Boolean): Pair<String, String>? {
            val changed = (0..63).filter { before[it] != after[it] }
            if (changed.size < 2 || changed.size > 8) return null
            for (from in changed) {
                val p = before[from]
                if (p == '.' || p.isUpperCase() != firstWhite) continue
                // The first move may land where the reply recaptures, which can
                // look unchanged (a pawn taken and retaken by a pawn): any square.
                for (to in 0..63) {
                    if (!before.canMove(from, to)) continue
                    val base = squareName(from) + squareName(to)
                    val promo = p.lowercaseChar() == 'p' && (to / 8 == 7 || to / 8 == 0)
                    for (suffix in if (promo) listOf("q", "r", "b", "n") else listOf("")) {
                        val mid = before.copy()
                        mid.play(base + suffix)
                        val reply = findMove(mid, after, !firstWhite) ?: continue
                        return base + suffix to reply
                    }
                }
            }
            return null
        }

        fun squareName(sq: Int) = "${'a' + sq % 8}${'1' + sq / 8}"

        /**
         * Which colour moved between two placements, if they differ by about
         * one move: the colour of the pieces that left their squares.
         */
        fun mover(before: Board, after: Board): Boolean? {
            var white = 0
            var black = 0
            for (i in 0..63) {
                val a = before[i]
                val b = after[i]
                if (a != '.' && a != b) {
                    // A piece left (or was captured on) this square. Count
                    // only squares that became empty: captured pieces are
                    // replaced, the mover's origin square is emptied.
                    if (b == '.') { if (a.isUpperCase()) white++ else black++ }
                }
            }
            return when {
                white > 0 && black == 0 -> true
                black > 0 && white == 0 -> false
                else -> null
            }
        }
    }
}
