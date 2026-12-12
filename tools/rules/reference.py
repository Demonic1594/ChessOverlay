"""A reference for the rules of play, made with python-chess.

The app's rules (core, chess/Board) were checked against python-chess once,
by hand; this makes that check one any machine can repeat. Games of seeded
random moves are played with python-chess from the initial position, from
positions full of castling, pins and promotions, and from endgames set out
at random. For every position along the way a line says what python-chess
makes of it; RulesCrossCheckTest (core) reads the file, replays every line
with the app's own Board and compares: the FEN, the legal moves, the
notation of each, and how the game stands (mate, stalemate, a dead
position).

    pip install "chess==1.11.2"
    python3 tools/rules/reference.py build/rules-reference.txt
    RULES_REFERENCE=build/rules-reference.txt ./gradlew :core:test

A line is one position, its fields apart by tabs: the FEN (the en passant
square as the app writes it: only beside a pawn that could take on it); how
the game stands (m: mate, s: stalemate, d: dead position, -: going on);
the move played from the position as UCI, or -; and each legal move with
its short algebraic notation, "uci:SAN". A game ends with an empty line.
The same seeds give the same file every time.
"""

import pathlib
import random
import sys

import chess

# Where the games start: the initial position; "Kiwipete" and its like (castling both sides, pins, a
# promotion about to happen); the endgame with pawns on their fifth ranks; a king and pawns about to promote.
STARTS = [
    chess.STARTING_FEN,
    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
    "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1",
    "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8",
    "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1",
    "8/PPPk4/8/8/8/8/4Kppp/8 w - - 0 1",
    "4k3/8/8/8/8/8/8/4K2R w K - 0 1",
    "r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R b KQkq - 0 1",
]
GAMES_FROM_EACH_START = 6     # the last one of each is cut short, to leave games unfinished
GAMES_FROM_RANDOM_ENDGAMES = 40
MOST_PLIES = 160
LOUD = 0.4                   # how often a capture, a check, a promotion or castling is preferred


def fen(board):
    """The FEN as the app writes it: the en passant square only where a pawn stands beside the one that advanced."""
    return board.fen(en_passant="xfen")


def state(board):
    if board.is_checkmate():
        return "m"
    if board.is_stalemate():
        return "s"
    if board.is_insufficient_material():
        return "d"
    return "-"


def moves(board):
    return " ".join(f"{m.uci()}:{board.san(m)}" for m in sorted(board.legal_moves, key=lambda m: (m.from_square, m.to_square, m.promotion or 0)))


def pick(board, rng):
    legal = list(board.legal_moves)
    if not legal:
        return None
    loud = [m for m in legal if board.is_capture(m) or board.gives_check(m) or m.promotion or board.is_castling(m)]
    return rng.choice(loud) if loud and rng.random() < LOUD else rng.choice(legal)


def play(out, board, rng, plies):
    """A game from `board`: a line per position, ended by an empty line."""
    for ply in range(plies):
        move = pick(board, rng)
        out.append(f"{fen(board)}\t{state(board)}\t{move.uci() if move else '-'}\t{moves(board)}")
        if move is None:
            break
        board.push(move)
        if board.is_seventyfive_moves() or board.is_fivefold_repetition():
            break
    out.append("")


def endgame(rng):
    """Kings and one to seven other pieces, placed at random where they legally may stand."""
    while True:
        board = chess.Board(None)
        squares = rng.sample(range(64), 2 + rng.randint(1, 7))
        board.set_piece_at(squares[0], chess.Piece(chess.KING, chess.WHITE))
        board.set_piece_at(squares[1], chess.Piece(chess.KING, chess.BLACK))
        for square in squares[2:]:
            piece = rng.choice([chess.PAWN, chess.PAWN, chess.KNIGHT, chess.BISHOP, chess.ROOK, chess.QUEEN, chess.QUEEN])
            if piece == chess.PAWN and chess.square_rank(square) in (0, 7):
                continue
            board.set_piece_at(square, chess.Piece(piece, rng.choice([chess.WHITE, chess.BLACK])))
        board.turn = rng.choice([chess.WHITE, chess.BLACK])
        if board.status() == chess.STATUS_VALID:
            return board


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__.split("\n")[0] + "\nusage: reference.py OUT_FILE")
    out = []
    rng = random.Random(20261124)
    for i, start in enumerate(STARTS):
        for game in range(GAMES_FROM_EACH_START):
            # The last game of a start ends early: positions left unfinished matter too.
            plies = 2 + rng.randint(0, 20) if game == GAMES_FROM_EACH_START - 1 else MOST_PLIES
            play(out, chess.Board(start), rng, plies)
    for _ in range(GAMES_FROM_RANDOM_ENDGAMES):
        play(out, endgame(rng), rng, MOST_PLIES)
    pathlib.Path(sys.argv[1]).write_text("\n".join(out) + "\n")
    positions = sum(1 for line in out if line)
    print(f"{positions} positions in {STARTS and len(STARTS) * GAMES_FROM_EACH_START + GAMES_FROM_RANDOM_ENDGAMES} games -> {sys.argv[1]}")


if __name__ == "__main__":
    main()
