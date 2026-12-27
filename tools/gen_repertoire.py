#!/usr/bin/env python3
"""Generates app/src/main/assets/openings/<id>/repertoire.json: a closed graph of an opening's positions.

Every Black reply leads to a node with a White answer, so the app can't reach a
position it has no answer for. White plays the next London plan move unless
Stockfish says it fails; Black plays what club players really play (tools/freq.json,
from gen_frequencies.py), plus the thematic tests, then engine moves once games run out.

The settings below are the London's. --opening <id> reads another opening's plan from its
manifest and the rest from tools/openings/<id>.json (see docs/OPENING_DATA_FORMAT.md); the
player may then have Black, and "White"/"Black" in the comments mean the player/the opponent.

Usage: gen_repertoire.py [--opening ID] [--nodes N] [--limit N]   (needs `chess`, `stockfish` on PATH)
"""
import argparse, collections, gzip, hashlib, importlib.util, json, os, pickle, sqlite3, sys, tempfile
import chess, chess.engine

HERE = os.path.dirname(os.path.abspath(__file__))
OPENINGS = os.path.join(HERE, "..", "app/src/main/assets/openings")
OUT = os.path.join(OPENINGS, "london", "repertoire.json")
LOCAL_FREQ = os.path.join(HERE, "freq.json")
FREQ = json.load(open(LOCAL_FREQ) if os.path.exists(LOCAL_FREQ) else gzip.open(os.path.join(HERE, "frequencies.json.gz"), "rt"))

TOLERANCE = 45    # cp a plan move may always trail the best move
LOOSE = 100       # ...or trail by this much if White still stands near equality: staying in the London beats engine points
BLACK_TOL = 60    # how far from Black's best an engine reply may be
TEST_TOL = 130    # same, for the thematic test moves
WON = 500         # stop drilling: the point is the setup, not converting
MAX_WHITE_MOVES = 24  # room to finish the setup after detours
STOP_AT_CASTLE = True
MIN_GAMES = 40        # below this, a position's real game counts mean little
MIN_SHARE = 0.07      # a reply rarer than this isn't worth drilling...
FIRST_SHARE = 0.01    # ...except at move one, where the whole spread of openings matters
THREAT_GAP = 110      # cp a free move must be worth to Black to count as a threat (a tempo is ~40)

# Whose moves the tree teaches, and how to name the other side. configure() changes them for other openings.
OPENING = "london"
ME, THEM = chess.WHITE, chess.BLACK
POV = 1               # scores are kept from the player's side: +1 with White, -1 with Black
THEM_NAME, DOTS = "Black", "..."  # "Black is threatening ...Nxe4"; with Black: "White is threatening Nxe5"
THEIRS = 1            # where the opponent's moves start in a move stack
BOOK = {}             # epd -> [(uci, weight)]: the opponent's replies there, fixed by the opening's config
SOURCE = None         # where the opponent's replies come from, for the tree's "source" (None: frequency-source.json)
CONFIG_HASH = ""

# The recipe, in order. A move stays pending while it's still legal.
PLAN = ["d2d4", "c1f4", "e2e3", "g1f3", "c2c3", "b1d2", "f1d3", "e1g1"]

PLAN_WHY = {
    "d2d4": "Start the London by claiming space in the center.",
    "c1f4": "The signature move: get the dark-squared bishop out before e3 shuts it in.",
    "e2e3": "Support d4 with a pawn and give your pieces more room to develop.",
    "g1f3": "Develop toward the center. The knight eyes e5 and gets you closer to castling.",
    "c2c3": "Support d4 with the c-pawn. This helps meet Black's ...c5 break without giving up the center.",
    "b1d2": "The knight goes to d2, not c3: c3 belongs to the pawn, and from d2 it backs up the e4 break and watches c4.",
    "f1d3": "Put the bishop on its best diagonal, aiming at h7 and contesting e4.",
    "e1g1": "King safe, rook on f1. The setup is complete.",
}

# The piece each plan move is made with: a queen on c1 going to f4 is not the plan's Bf4.
PLAN_PIECE = {"d2d4": "P", "c1f4": "B", "e2e3": "P", "g1f3": "N", "c2c3": "P", "b1d2": "N", "f1d3": "B", "e1g1": "K"}


def plan_ok(board, uci):
    """A plan move that's legal *and* made by the plan's piece (O-O must really be castling)."""
    m = chess.Move.from_uci(uci)
    piece = board.piece_at(m.from_square)
    return (m in board.legal_moves and piece is not None and piece.symbol().upper() == PLAN_PIECE[uci]
            and (uci not in ("e1g1", "e8g8") or board.is_castling(m)))


def setup_complete(board):
    """d4, e3, c3, Nf3, Nd2, Bd3 all in place and the dark-squared bishop still on the board."""
    want = {chess.D4: "P", chess.E3: "P", chess.C3: "P", chess.F3: "N", chess.D2: "N", chess.D3: "B"}
    return (all(board.piece_at(s) is not None and board.piece_at(s).symbol() == p for s, p in want.items())
            and any(board.piece_at(s) == chess.Piece(chess.BISHOP, chess.WHITE) for s in chess.SquareSet(chess.BB_DARK_SQUARES)))


def plan_why(board, uci):
    """PLAN_WHY, made true for this board: no "support d4" without a d4 pawn, no "setup is complete" unless it is."""
    d4_pawn = board.piece_at(chess.D4) == chess.Piece(chess.PAWN, chess.WHITE)
    if uci == "e2e3" and not d4_pawn:
        return "e3 is part of the setup: it controls d4 and f4 and opens a path for your light-squared bishop."
    if uci == "c2c3" and not d4_pawn:
        return "c3 is part of the setup: it controls d4 and b4, keeping Black's pieces off those squares."
    if uci == "e1g1":
        after = board.copy(stack=False)
        after.push_uci(uci)
        if not setup_complete(after):
            return "King safe, rook on f1. Castling is the goal of the setup, so this line ends here."
    return PLAN_WHY[uci]


def black_captured(board):
    """True if Black's last move was a capture."""
    if not board.move_stack:
        return False
    before = board.copy()
    last = before.pop()
    return before.is_capture(last)


# Moves that test a London. Offered whenever they're legal and not a blunder.
TEST_MOVES = {"d8b6": "Qb6", "f6h5": "Nh5", "c7c5": "c5", "c6c5": "c5", "e7e5": "e5", "e6e5": "e5",
              "f8d6": "Bd6", "f6e4": "Ne4", "c8f5": "Bf5", "c8g4": "Bg4", "c5d4": "cxd4"}


# Practice-by-opening shortcuts: Black's moves, in order, to reach each one.
GROUPS = [
    ("Queen's pawn", "1...d5 and the classical setups", ["d7d5"]),
    ("The ...c5 strike", "1...d5, then hitting d4 at once", ["d7d5", "c7c5"]),
    ("Knight first", "1...Nf6 and flexible play", ["g8f6"]),
    ("King's Indian", "1...Nf6 and 2...g6", ["g8f6", "g7g6"]),
    ("French style", "1...e6", ["e7e6"]),
    ("Modern", "1...g6", ["g7g6"]),
    ("Old Indian", "1...d6", ["d7d6"]),
    ("Sicilian style", "1...c5", ["c7c5"]),
    ("Dutch", "1...f5", ["f7f5"]),
]


def width(white_moves):
    """Black replies explored after White's Nth move."""
    return 4 if white_moves <= 3 else 3 if white_moves <= 5 else 2 if white_moves <= 7 else 1


class Sf:
    def __init__(self, nodes, cache):
        self.e = chess.engine.SimpleEngine.popen_uci("stockfish")
        self.e.configure({"Threads": max(2, (os.cpu_count() or 4) - 2), "Hash": 512})
        self.limit = chess.engine.Limit(nodes=nodes)
        self.calls = self.hits = 0
        self.cache = sqlite3.connect(cache)
        self.cache.execute("CREATE TABLE IF NOT EXISTS analysis (key TEXT PRIMARY KEY, value TEXT NOT NULL)")

    def top(self, board, n, root_moves=None):
        """[(move, cp from the player's side, pv)], persisted (White-POV) after each engine call for interrupted builds."""
        key = json.dumps([board.fen(), n, self.limit.nodes, self.e.id.get("name"),
                          sorted(m.uci() for m in root_moves) if root_moves is not None else None])
        cached = self.cache.execute("SELECT value FROM analysis WHERE key = ?", (key,)).fetchone()
        if cached:
            self.hits += 1
            return [(chess.Move.from_uci(m), cp * POV, [chess.Move.from_uci(u) for u in pv])
                    for m, cp, pv in json.loads(cached[0])]
        self.calls += 1
        infos = self.e.analyse(board, self.limit, multipv=n, root_moves=root_moves)
        result = [(i["pv"][0], i["score"].white().score(mate_score=10000), i["pv"]) for i in infos if "pv" in i]
        packed = json.dumps([(m.uci(), cp, [u.uci() for u in pv]) for m, cp, pv in result])
        self.cache.execute("INSERT OR REPLACE INTO analysis VALUES (?, ?)", (key, packed))
        self.cache.commit()
        return [(m, cp * POV, pv) for m, cp, pv in result]

    def one(self, board, move):
        _, cp, pv = self.top(board, 1, [move])[0]
        return cp, pv

    def threat(self, board, best_cp):
        """What Black would do with a free move, as (san, uci), if that's worth real points."""
        if board.is_check():
            return None
        passed = chess.Board(board.fen())  # a flipped copy: engines can't take a null move
        passed.turn = THEM
        passed.ep_square = None
        lines = self.top(passed, 1)
        if not lines or best_cp - lines[0][1] < THREAT_GAP:
            return None
        return passed.san(lines[0][0]), lines[0][0].uci()

    def close(self):
        self.e.quit()
        self.cache.close()


def sound(loss, cp):
    return loss <= TOLERANCE or (loss <= LOOSE and cp >= -50)


def piece_name(board, square):
    return chess.piece_name(board.piece_type_at(square))


def attacked_by_cheaper(board, square):
    """An opponent's attacker worth less than the player's piece on `square`, or None."""
    vals = {chess.PAWN: 1, chess.KNIGHT: 3, chess.BISHOP: 3, chess.ROOK: 5, chess.QUEEN: 9, chess.KING: 99}
    mine = board.piece_type_at(square)
    cheapest = [s for s in board.attackers(THEM, square) if vals[board.piece_type_at(s)] < vals[mine]]
    return cheapest[0] if cheapest else None


def reactive(board):
    """Standard London responses to Black's usual tests: [(uci, why)] in preference order."""
    out = []
    last = board.peek() if board.move_stack else None
    bishop_on_f4 = board.piece_at(chess.F4) == chess.Piece.from_symbol("B")
    if bishop_on_f4 and board.attackers(chess.BLACK, chess.F4):
        attacker = piece_name(board, next(iter(board.attackers(chess.BLACK, chess.F4))))
        out.append(("f4g3", f"Black's {attacker} is after your bishop. Step back to g3: it stays on the same diagonal and stays your best piece."))
    if last and last.to_square == chess.D4 and board.piece_at(chess.D4).color == chess.BLACK and black_captured(board):
        why = "Black traded on d4. Recapture with a pawn so you keep a pawn in the center."
        out += [("e3d4", why), ("c3d4", why)]
    if board.piece_at(chess.C5) == chess.Piece.from_symbol("p") and board.piece_at(chess.C2) == chess.Piece.from_symbol("P") and board.piece_at(chess.E2):
        out.append(("c2c3", "Black is hitting d4 early, so brace it now with c3. Then continue developing behind your pawn center."))
    if board.piece_at(chess.G3) == chess.Piece.from_symbol("B") and board.piece_at(chess.H5) == chess.Piece.from_symbol("p"):
        out.append(("h2h3", "Black's h-pawn wants to kick or trap your bishop. h3 keeps a retreat open on h2."))
    if (last and last.uci() == "d8b6" and chess.B2 in board.attacks(chess.B6)
            and board.piece_at(chess.B2) == chess.Piece(chess.PAWN, chess.WHITE) and not board.is_attacked_by(chess.WHITE, chess.B2)):
        why = "Black's queen is hitting b2, which your bishop stopped guarding when it left c1. "
        trade = "Qb3 guards it and offers a queen trade"
        if board.piece_at(chess.A2) == chess.Piece(chess.PAWN, chess.WHITE):
            trade += ": if Black takes, axb3 doubles your b-pawns but gives your rook a half-open a-file"
        if board.piece_at(chess.A7) == chess.Piece(chess.PAWN, chess.BLACK):
            trade += ". If you take on b6 instead, axb6 doubles Black's b-pawns"
        out += [("d1b3", why + trade + "."),
                ("d1c1", why + "Qc1 defends quietly and keeps your queen on the board."),
                ("b2b3", why + "b3 removes the target altogether."),
                ("b1c3", why + "Nc3 leaves b2 as bait: if the queen grabs it, Rb1 or Nb5 starts chasing her.")]
    pieces = {"f4g3": "B", "e3d4": "P", "c3d4": "P", "c2c3": "P", "h2h3": "P", "d1b3": "Q", "d1c1": "Q", "b2b3": "P", "b1c3": "N"}
    return [(u, w) for u, w in out if chess.Move.from_uci(u) in board.legal_moves
            and board.piece_at(chess.parse_square(u[:2])).symbol() == pieces[u]]


def material(board):
    worth = {chess.PAWN: 1, chess.KNIGHT: 3, chess.BISHOP: 3, chess.ROOK: 5, chess.QUEEN: 9, chess.KING: 0}
    return sum(worth[p.piece_type] * (1 if p.color == ME else -1) for p in board.piece_map().values())


def gain(board, pv):
    """Material White really nets from the main line, so a plain trade isn't called a win.
    Counted from before Black's last move if that was a capture: taking back isn't winning."""
    after = board.copy(stack=False)
    for m in pv[:6]:
        after.push(m)
    base = board
    if black_captured(board):
        base = board.copy(); base.pop()
    return material(after) - material(base)


def regain(board, pv):
    """Material White gets back on the main line, counted from the board as it stands."""
    after = board.copy(stack=False)
    for m in pv[:6]:
        after.push(m)
    return material(after) - material(board)


def hit_target(board, move):
    """A black piece the move attacks that's bigger than the attacker or undefended, as a name."""
    vals = {chess.PAWN: 1, chess.KNIGHT: 3, chess.BISHOP: 3, chess.ROOK: 5, chess.QUEEN: 9, chess.KING: 99}
    after = board.copy(stack=False)
    after.push(move)
    mine = vals[after.piece_type_at(move.to_square)]
    for s in sorted(after.attacks(move.to_square), key=lambda s: -vals.get(after.piece_type_at(s), 0)):
        p = after.piece_at(s)
        if p and p.color == THEM and p.piece_type != chess.KING and (vals[p.piece_type] > mine or not after.attackers(THEM, s)):
            return f"{chess.piece_name(p.piece_type)} on {chess.square_name(s)}"
    return None


def explain_engine(board, move, rejected, threat, pv):
    """Why White left the plan, from what the move actually does."""
    san = board.san(move)
    if board.is_castling(move):
        after = board.copy(stack=False)
        after.push(move)
        r = "1" if ME == chess.WHITE else "8"
        side = (f"queenside: king on c{r}, rook on d{r}", "your rook joins the game") if board.is_queenside_castling(move) else (f"kingside: king on g{r}, rook on f{r}", "your rook joins the game")
        end = "The setup is complete." if setup_complete(after) else "This line ends here."
        return f"Castle {side[0]}. Your king leaves the center and {side[1]}. {end}", "castle"
    if board.is_check():
        return f"Your king is in check. {san} gets out of check before you continue developing.", "check"
    last = board.peek() if board.move_stack else None
    if board.is_capture(move) and last and last.to_square == move.to_square and black_captured(board):
        return f"Recapture with {san}. Take back first, then return to the plan.", "recapture"
    if board.is_capture(move):
        won = gain(board, pv)
        if won >= 1:
            prize = "a piece" if won >= 3 else "the exchange" if won == 2 else "a pawn"
            return f"{san} wins {prize}. Take what {THEM_NAME} offers; the setup can wait a move.", "capture"
        if black_captured(board) and regain(board, pv) >= 1:
            return f"{san} first. You win back what {THEM_NAME} just took over the next moves, instead of recapturing at once.", "capture"
        return f"{san} simplifies. Make the trade now rather than let {THEM_NAME} choose when to, then return to the plan.", "capture"
    frm = move.from_square
    if board.is_attacked_by(THEM, frm) and attacked_by_cheaper(board, frm) is not None:
        return f"Your {piece_name(board, frm)} is under attack, so move it first with {san}. The plan resumes next move.", "escape"
    rejected = {u: r for u, r in rejected.items() if u not in PLAN_PIECE or plan_ok(board, u)}
    for uci, (refute, _, _) in rejected.items():
        if refute:
            return f"The next plan move, {board.san(chess.Move.from_uci(uci))}, runs into {DOTS}{refute}. Play {san} first, then return to the plan.", "engine"
    if threat:
        if "x" in threat[0] or "+" in threat[0]:
            return f"{THEM_NAME} is threatening {DOTS}{threat[0]}. {san} deals with it, then the plan can continue.", "threat"
        return f"{THEM_NAME} wants to play {DOTS}{threat[0]} next. {san} gets in first, then the plan can continue.", "threat"
    target = hit_target(board, move)
    if target:
        return f"{san} hits the {target}. {THEM_NAME} has to respond, so you lose no time on the plan.", "pressure"
    for uci, (_, loss, _) in rejected.items():
        return f"{san} first: the plan move {board.san(chess.Move.from_uci(uci))} gives away about {loss / 100:.1f} pawns right now.", "order"
    piece = piece_name(board, move.from_square)
    destination = chess.square_name(move.to_square)
    after = board.copy(stack=False)
    after.push(move)
    defended = [chess.square_name(q) for q in after.attacks(move.to_square)
                if after.piece_at(q) and after.piece_at(q).color == ME
                and board.is_attacked_by(THEM, q)]
    if defended:
        return f"{san} brings your {piece} to {destination}, adding protection to {', '.join(defended)}. Keep those pieces covered while you develop.", "defend"
    if piece == "pawn":
        squares = ', '.join(chess.square_name(q) for q in after.attacks(move.to_square))
        return f"{san} takes space and controls {squares}. That pawn control makes room for your pieces before you return to developing.", "space"
    attacked = list(after.attacks(move.to_square))
    center = {chess.D4, chess.E4, chess.D5, chess.E5, chess.C4, chess.F4, chess.C5, chess.F5}
    targets = sorted(attacked, key=lambda q: (q not in center, abs(chess.square_rank(q) - (3 if ME == chess.WHITE else 4)), q))[:3]
    squares = ', '.join(chess.square_name(q) for q in targets)
    return f"{san} brings your {piece} to {destination}, where it controls {squares}. Keep those squares covered as you finish developing.", "develop"


def choose_white(board, sf):
    """Returns (move, tag, why, top lines, rejected plan moves, Black's threat)."""
    lines = sf.top(board, 6)
    best_move, best_cp, best_pv = lines[0]
    rejected = {}
    threat = sf.threat(board, best_cp)

    reactions = reactive(board)
    candidates = {chess.Move.from_uci(u) for u in PLAN if plan_ok(board, u)}
    candidates.update(chess.Move.from_uci(u) for u, _ in reactions)
    scored = {m: (cp, pv) for m, cp, pv in lines}

    def score(move):
        if move not in scored:
            missing = sorted(candidates - scored.keys(), key=lambda m: m.uci())
            scored.update({m: (cp, pv) for m, cp, pv in sf.top(board, len(missing), missing)})
        return scored[move]

    for uci, why in reactions:
        m = chess.Move.from_uci(uci)
        cp, _ = score(m)
        if sound(best_cp - cp, cp):
            # A reactive answer must explain why blindly continuing any legal setup move fails.
            for plan in PLAN:
                candidate = chess.Move.from_uci(plan)
                if not plan_ok(board, plan):
                    continue
                score_cp, pv = score(candidate)
                if sound(best_cp - score_cp, score_cp):
                    continue
                after = board.copy(); after.push(candidate)
                reply = pv[1] if len(pv) > 1 else None
                rejected[plan] = [after.san(reply) if reply else None, best_cp - score_cp,
                                  reply.uci() if reply else None]
            return m, "react", why, lines, rejected, threat

    for uci in PLAN:
        m = chess.Move.from_uci(uci)
        if not plan_ok(board, uci):
            continue
        cp, pv = score(m)
        if sound(best_cp - cp, cp):
            return m, "plan", plan_why(board, uci), lines, rejected, threat
        refute = refute_uci = None
        if len(pv) > 1:
            after = board.copy(); after.push(m)
            refute, refute_uci = after.san(pv[1]), pv[1].uci()
        rejected[uci] = [refute, best_cp - cp, refute_uci]

    why, tag = explain_engine(board, best_move, rejected, threat, best_pv)
    return best_move, tag, why, lines, rejected, threat


def real_replies(board, limit, share):
    """The moves club players chose here, as [(move, percent)], or None if too few played it."""
    seen = FREQ.get(board.epd())
    total = sum(seen.values()) if seen else 0
    if total < MIN_GAMES:
        return None
    ranked = sorted(seen.items(), key=lambda kv: -kv[1])
    return [(chess.Move.from_uci(u), max(1, round(100 * n / total))) for u, n in ranked[:limit] if n / total >= share]


def black_replies(board, sf, white_moves, lines=None, required=()):
    book = BOOK.get(board.epd())
    first = len(board.move_stack) == 1
    real = real_replies(board, 8 if first else width(white_moves), FIRST_SHARE if first else MIN_SHARE)
    def include_required(picks):
        observed = FREQ.get(board.epd(), {})
        total = sum(observed.values())
        for uci in sorted(required):
            m = chess.Move.from_uci(uci)
            if m in board.legal_moves and m not in picks:
                picks[m] = max(1, round(100 * observed.get(uci, 0) / total)) if total else 1
        return picks

    if book is not None:
        return list(include_required(collections.OrderedDict((chess.Move.from_uci(u), w) for u, w in book)).items())
    if first and real:  # without game data, move one is chosen like any other
        return list(include_required(collections.OrderedDict(real or [])).items())
    lines = lines if lines is not None else sf.top(board, 8)
    best = lines[0][1]

    # The score is from the player's side, so bigger means worse for the opponent.
    picks = collections.OrderedDict(real or [])
    if not picks:
        for rank, (m, cp, _) in enumerate(lines[:width(white_moves)]):
            if cp - best <= BLACK_TOL:
                picks[m] = max(1, 5 - rank)
    tests = [m for m in board.legal_moves if m.uci() in TEST_MOVES and m not in picks]
    added = 0
    for m in tests:
        if added == (1 if white_moves <= 5 else 0):
            break
        cp, _ = next(((c, p) for mv, c, p in lines if mv == m), (None, None))
        if cp is None:
            cp, _ = sf.one(board, m)
        if cp - best <= TEST_TOL:
            picks[m] = 8 if real else 3  # shown now and then, even if the crowd rarely plays it
            added += 1
    return list(include_required(picks).items())


def setup_in_place(board):
    """Every setup move's piece stands on its square (castling aside): the default for other openings."""
    for uci in PLAN:
        if PLAN_PIECE[uci] != "K":
            p = board.piece_at(chess.parse_square(uci[2:4]))
            if p is None or p.color != ME or p.symbol().upper() != PLAN_PIECE[uci]:
                return False
    return True


def plan_text(board, uci):
    """The opening's own text for a setup move; castling before the setup is complete just ends the line."""
    if STOP_AT_CASTLE and board.is_castling(chess.Move.from_uci(uci)):
        after = board.copy(stack=False)
        after.push_uci(uci)
        if not setup_complete(after):
            return "Castle to bring your king to safety. This practice line stops here."
    return PLAN_WHY[uci]


def configure(opening):
    """Points the generator at an opening. London uses the settings above; any other opening takes its plan
    from openings/<id>/opening.json and the rest from tools/openings/<id>.json, with optional functions
    (reactive, setup_complete, plan_why) from tools/openings/<id>.py."""
    global OPENING, OUT, ME, THEM, POV, THEM_NAME, DOTS, THEIRS, PLAN, PLAN_WHY, PLAN_PIECE, TEST_MOVES, GROUPS
    global MAX_WHITE_MOVES, STOP_AT_CASTLE, BOOK, FREQ, SOURCE, CONFIG_HASH, reactive, setup_complete, plan_why, width
    OPENING = opening
    with open(os.path.join(OPENINGS, opening, "opening.json"), "rb") as manifest_file:
        manifest_bytes = manifest_file.read()
    manifest = json.loads(manifest_bytes)
    OUT = os.path.join(OPENINGS, opening, manifest["tree"])
    if opening == "london":
        return
    config_path = os.path.join(HERE, "openings", f"{opening}.json")
    raw = open(config_path, "rb").read()
    config = json.loads(raw)
    ME = chess.WHITE if manifest["side"] == "white" else chess.BLACK
    THEM = not ME
    POV = 1 if ME == chess.WHITE else -1
    THEM_NAME, DOTS = ("Black", "...") if THEM == chess.BLACK else ("White", "")
    THEIRS = 1 if ME == chess.WHITE else 0
    PLAN = [m["uci"] for m in manifest["plan"]]
    PLAN_PIECE = {m["uci"]: m["piece"] for m in manifest["plan"]}
    PLAN_WHY = {m["uci"]: m["why"] for m in manifest["plan"] if m.get("why")}
    missing = [u for u in PLAN if u not in PLAN_WHY]
    assert not missing, f"{config_path}: no \"why\" for plan moves {missing}"
    TEST_MOVES = config.get("tests", {})
    GROUPS = [(g["name"], g["blurb"], g["prefix"]) for g in config.get("groups", [])]
    MAX_WHITE_MOVES = config.get("max_moves", MAX_WHITE_MOVES)
    STOP_AT_CASTLE = config.get("stop_at_castle", STOP_AT_CASTLE)
    if "width" in config:  # opponent replies explored after the player's 1st, 2nd... move; the last repeats
        widths = config["width"]
        width = lambda white_moves: widths[max(0, min(white_moves, len(widths)) - 1)]
    BOOK = {}
    for entry in config.get("book", []):
        board = chess.Board()
        for uci in entry["after"]:
            board.push_uci(uci)
        assert board.turn == THEM, f"{config_path}: book entry after {entry['after']} isn't {THEM_NAME}'s move"
        assert entry["replies"] and all(chess.Move.from_uci(u) in board.legal_moves and w > 0 for u, w in entry["replies"]), f"{config_path}: invalid book replies after {entry['after']}"
        BOOK[board.epd()] = [(u, w) for u, w in entry["replies"]]
    freq = os.path.join(HERE, "frequencies", f"{opening}.json.gz")
    FREQ = json.load(gzip.open(freq, "rt")) if os.path.exists(freq) else {}
    source = os.path.join(HERE, "frequencies", f"{opening}-source.json")
    SOURCE = json.load(open(source)) if os.path.exists(freq) and os.path.exists(source) else config["source"]
    reactive, setup_complete, plan_why = (lambda board: []), setup_in_place, plan_text
    hooks_path = os.path.join(HERE, "openings", f"{opening}.py")
    if os.path.exists(hooks_path):
        raw += open(hooks_path, "rb").read()
        spec = importlib.util.spec_from_file_location(f"opening_{opening.replace('-', '_')}", hooks_path)
        hooks = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(hooks)
        reactive = getattr(hooks, "reactive", reactive)
        setup_complete = getattr(hooks, "setup_complete", setup_complete)
        plan_why = getattr(hooks, "plan_why", plan_why)
    fingerprint = hashlib.sha256(manifest_bytes + raw)
    for path in (freq, source):
        if os.path.exists(path):
            with open(path, "rb") as input_file:
                fingerprint.update(input_file.read())
    CONFIG_HASH = fingerprint.hexdigest()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--opening", default="london", help="an id from app/src/main/assets/openings/index.json")
    ap.add_argument("--nodes", type=int, default=60_000)
    ap.add_argument("--limit", type=int, default=0, help="stop after N positions (smoke test)")
    ap.add_argument("--output", help="write a candidate tree outside the assets")
    ap.add_argument("--review", help="path for the engine explanation review list (defaults beside --output, or under tools/)")
    token = hashlib.sha256(HERE.encode()).hexdigest()[:12]
    ap.add_argument("--checkpoint", help="resume file (default: one per opening in the temp directory)")
    ap.add_argument("--cache", default=os.path.join(tempfile.gettempdir(), f"londontrainer-{token}.sqlite"))
    args = ap.parse_args()
    configure(args.opening)
    if args.checkpoint is None:
        suffix = "" if OPENING == "london" else f"-{OPENING}"
        args.checkpoint = os.path.join(tempfile.gettempdir(), f"londontrainer-{token}{suffix}.pkl")
    if args.limit and not args.output:
        ap.error("--limit requires --output to keep the partial tree out of the shipped assets")

    sf = Sf(args.nodes, args.cache)
    try:
        build(sf, args)
    finally:
        sf.close()


def opponent_first(sf):
    """With Black, the opponent's first moves and the nodes they lead to: ids and queue to start from."""
    board = chess.Board()
    required = {prefix[0] for _, _, prefix in GROUPS if prefix}
    ids, queue, first = {}, collections.deque(), []
    for reply, weight in black_replies(board, sf, 0, None, required):
        nxt = board.copy()
        nxt.push(reply)
        k = (nxt._transposition_key(), 0)
        if k not in ids:
            ids[k] = len(ids)
            queue.append((nxt, 0))
        first.append([reply.uci(), board.san(reply), weight, ids[k]])
    return ids, queue, first


def build(sf, args):
    board = chess.Board()
    ids = {(board._transposition_key(), 0): 0}  # keyed by move number too, so lines can never loop
    queue = collections.deque([(board, 0)])
    first = []
    if ME == chess.BLACK:
        ids, queue, first = opponent_first(sf)
    nodes = []
    tags = collections.Counter()
    review = []
    signature = (args.nodes, args.limit, hashlib.sha256(open(__file__, "rb").read()).hexdigest(),
                 hashlib.sha256(open(os.path.join(HERE, "frequency-source.json"), "rb").read()).hexdigest(), OPENING, CONFIG_HASH)
    if os.path.exists(args.checkpoint):
        # Only this local generator writes this trusted checkpoint; never load external pickle files.
        with open(args.checkpoint, "rb") as saved:
            state = pickle.load(saved)
        if state[0] == signature:
            _, ids, queue, nodes, tags, review, first = state
            print(f"Resuming {len(nodes)} positions, {len(queue)} pending", file=sys.stderr, flush=True)

    def checkpoint():
        with open(args.checkpoint + ".tmp", "wb") as saved:
            pickle.dump((signature, ids, queue, nodes, tags, review, first), saved, protocol=pickle.HIGHEST_PROTOCOL)
        os.replace(args.checkpoint + ".tmp", args.checkpoint)

    while queue:
        board, white_moves = queue.popleft()
        nid = ids[(board._transposition_key(), white_moves)]
        move, tag, why, lines, rejected, threat = choose_white(board, sf)
        tags[tag] += 1
        node = {"u": move.uci(), "s": board.san(move), "t": tag, "w": why, "b": []}
        chosen_cp = next((cp for m, cp, _ in lines if m == move), lines[0][1])
        alts = [m.uci() for m, cp, _ in lines if m != move and chosen_cp - cp <= TOLERANCE]
        if alts:
            node["a"] = alts
        if rejected:
            node["r"] = rejected
        if threat:
            node["h"] = threat
        if tag not in ("plan", "react"):
            review.append((tag, " ".join(b.uci() for b in board.move_stack), node["s"], why))

        after = board.copy()
        after.push(move)
        white_moves += 1
        castled = STOP_AT_CASTLE and board.is_castling(move)
        over = after.is_game_over() or white_moves >= MAX_WHITE_MOVES or castled
        black_lines = None
        if not over:
            black_lines = sf.top(after, 8)
            over = black_lines[0][1] >= WON
        if not over:
            played_black = [m.uci() for m in after.move_stack[THEIRS::2]]
            required = {prefix[len(played_black)] for _, _, prefix in GROUPS
                        if len(prefix) > len(played_black) and prefix[:len(played_black)] == played_black}
            for reply, weight in black_replies(after, sf, white_moves, black_lines, required):
                nxt = after.copy()
                nxt.push(reply)
                if nxt.is_game_over():
                    continue
                k = (nxt._transposition_key(), white_moves)
                if k not in ids:
                    if args.limit and len(ids) >= args.limit:
                        continue
                    ids[k] = len(ids)
                    queue.append((nxt, white_moves))
                node["b"].append([reply.uci(), after.san(reply), weight, ids[k]])
        while len(nodes) <= nid:
            nodes.append(None)
        nodes[nid] = node
        if len(nodes) % 25 == 0:
            checkpoint()
            print(f"{len(nodes)} done, {len(ids)} seen, queue {len(queue)}, {dict(tags)}", file=sys.stderr, flush=True)

    checkpoint()

    output = os.path.abspath(args.output or OUT)
    os.makedirs(os.path.dirname(output), exist_ok=True)
    groups = [{"n": n, "d": d, "p": p} for n, d, p in GROUPS]
    source = SOURCE or json.load(open(os.path.join(HERE, "frequency-source.json")))
    json.dump({"format": 1, "nodes": nodes, "groups": groups, "source": source,
               "engine": {"name": sf.e.id.get("name", "Stockfish"), "nodes_per_analysis": args.nodes, "max_moves": MAX_WHITE_MOVES},
               **({"first": first} if first else {})},
              open(output + ".tmp", "w"), separators=(",", ":"))
    os.replace(output + ".tmp", output)
    review_path = args.review or (output + ".review.json" if args.output else
                                  os.path.join(HERE, "review.json" if OPENING == "london" else f"review-{OPENING}.json"))
    with open(review_path, "w") as review_file:
        json.dump(review, review_file, indent=0)
    ends = sum(1 for n in nodes if not n["b"])
    print(f"{len(nodes)} positions, {ends} ends, {os.path.getsize(output)//1024} KB, {dict(tags)}, {sf.calls} engine calls")


if __name__ == "__main__":
    main()
