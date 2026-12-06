"""Independently validate generated moves and explanations with python-chess."""
import collections
import json
from pathlib import Path
import re
import chess

root = Path(__file__).resolve().parent.parent
rep = json.loads((root / 'app/src/main/assets/repertoire.json').read_text())
nodes = rep['nodes']
boards = [None] * len(nodes)
boards[0] = chess.Board()
odds = [0.0] * len(nodes)
odds[0] = 1.0
ends = castles = winning_ends = 0
end_reasons = collections.Counter()
answers = collections.defaultdict(set)
terminal_odds = 0.0
castle_odds = 0.0
max_white_moves = 0
PLAN_PIECE = {"d2d4": "P", "c1f4": "B", "e2e3": "P", "g1f3": "N", "c2c3": "P", "b1d2": "N", "f1d3": "B", "e1g1": "K"}
P = chess.Piece.from_symbol


def setup_complete(b):
    want = {chess.D4: "P", chess.E3: "P", chess.C3: "P", chess.F3: "N", chess.D2: "N", chess.D3: "B"}
    return (all(b.piece_at(s) == P(p) for s, p in want.items())
            and any(b.piece_at(s) == P("B") for s in chess.SquareSet(chess.BB_DARK_SQUARES)))


def black_took(b, square):
    """Black captured on `square` in the unbroken run of captures that ends with Black's last move."""
    before = b.copy()
    while before.move_stack:
        m = before.pop()
        if not before.is_capture(m):
            return False
        if before.turn == chess.BLACK and m.to_square == square:
            return True
    return False


def check_text(i, b, n, move):
    """Every explanation must be true of its board."""
    w, t = n['w'], n['t']
    last_capture = False
    if b.move_stack:
        before = b.copy(); last = before.pop(); last_capture = before.is_capture(last)
    after = b.copy(); after.push(move)
    if t == 'plan':
        assert n['u'] in PLAN_PIECE and b.piece_at(move.from_square) == P(PLAN_PIECE[n['u']]), ('plan text for a non-plan piece', i, n['s'])
    if n['u'] == 'e1g1' or n['u'] == 'e1c1':
        assert t not in ('plan', 'castle') or b.is_castling(move), ('castling text for a non-castling move', i)
    if 'setup is complete' in w:
        assert setup_complete(after), ('setup called complete but is not', i)
    if w.startswith('Recapture'):
        assert black_took(b, move.to_square), ('recapture of nothing', i)
    if 'traded on' in w:
        assert last_capture and b.peek().to_square == move.to_square, ('traded on a square Black did not just take on', i)
    if w.startswith('Support d4'):
        assert b.piece_at(chess.D4) == P('P'), ('supports a missing d4 pawn', i)
    if 'is hitting b2' in w:
        assert b.piece_at(chess.B6) == P('q') and chess.B2 in b.attacks(chess.B6), ('queen not hitting b2', i)
        assert 'axb3' not in w or b.piece_at(chess.A2) == P('P'), ('no a2 pawn for axb3', i)
        assert 'axb6' not in w or b.piece_at(chess.A7) == P('p'), ('no a7 pawn for axb6', i)
    if 'brace it now with c3' in w:
        assert b.piece_at(chess.C5) == P('p') and b.piece_at(chess.D4) == P('P'), ('c3 brace without ...c5 vs d4', i)
    m = re.match(r"Black's (\w+) is after your bishop", w)
    if m:
        assert m.group(1) in {chess.piece_name(b.piece_type_at(s)) for s in b.attackers(chess.BLACK, chess.F4)}, ('wrong bishop attacker', i)
    if t == 'check' or 'in check' in w:
        assert b.is_check(), ('check text but not in check', i)
    if t == 'escape':
        assert b.is_attacked_by(chess.BLACK, move.from_square), ('escape from an unattacked square', i)
    m = re.search(r'hits the (\w+) on ([a-h][1-8])', w)
    if m:
        s = chess.parse_square(m.group(2))
        assert after.piece_at(s) and chess.piece_name(after.piece_type_at(s)) == m.group(1) and s in after.attacks(move.to_square), ('pressure target wrong', i)
    m = re.match(r'The next plan move, (\S+), runs into', w)
    if m:
        plan = next(u for u in n['r'] if b.san(chess.Move.from_uci(u)) == m.group(1))
        assert plan in PLAN_PIECE and b.piece_at(chess.parse_square(plan[:2])) == P(PLAN_PIECE[plan]), ('named plan move by a non-plan piece', i)
    if 'wins a piece' in w or 'wins the exchange' in w or 'wins a pawn' in w:
        assert b.is_capture(move), ('wins material without capturing', i)
    check_way_in(i, b, n)


def check_way_in(i, b, n):
    """Claims about Black's last move, checked for every move order into the node (b is one of them)."""
    if not b.move_stack:
        return
    w, to = n['w'], chess.parse_square(n['u'][2:4])
    before = b.copy(); last = before.pop(); captured = before.is_capture(last)
    if w.startswith('Recapture'):
        assert black_took(b, to), ('recapture of nothing on some move order', i)
    if 'traded on' in w:
        assert captured and last.to_square == to, ('traded on d4 without a capture on some move order', i)
    if 'win back what Black just took' in w:
        assert captured, ('nothing to win back on some move order', i)


for i, n in enumerate(nodes):
    b = boards[i]
    assert b is not None, ('unreachable', i)
    answers[b.epd()].add(n['u'])
    move = chess.Move.from_uci(n['u'])
    assert move in b.legal_moves, ('illegal White move', i, n['u'])
    assert b.san(move) == n['s'], ('wrong SAN', i)
    for u in n.get('a', []):
        assert chess.Move.from_uci(u) in b.legal_moves, ('illegal alternative', i, u)
    for u, (san, loss, punishment) in n.get('r', {}).items():
        attempt = chess.Move.from_uci(u)
        assert attempt in b.legal_moves, ('illegal rejected move', i, u)
        if punishment:
            after = b.copy(); after.push(attempt)
            answer = chess.Move.from_uci(punishment)
            assert answer in after.legal_moves and after.san(answer) == san, ('invalid punishment', i, u)
    if n.get('h'):
        passed = b.copy(); passed.turn = chess.BLACK; passed.ep_square = None
        threat = chess.Move.from_uci(n['h'][1])
        assert threat in passed.legal_moves and passed.san(threat) == n['h'][0], ('invalid threat', i)
    assert 'most accurate move' not in n['w'], ('filler', i)
    check_text(i, b, n, move)
    after = b.copy(); after.push(move)
    if not n['b']:
        ends += 1
        replay = chess.Board(); castled = False
        for m in after.move_stack:
            castled |= replay.turn == chess.WHITE and replay.is_castling(m); replay.push(m)
        castles += castled
        terminal_odds += odds[i]
        reason = 'castled' if castled else 'move limit' if (len(after.move_stack) + 1) // 2 == rep.get('engine', {}).get('max_white_moves', 24) else 'game over' if after.is_game_over() else 'decisive advantage'
        end_reasons[reason] += 1
        castle_odds += odds[i] if castled else 0
        max_white_moves = max(max_white_moves, (len(after.move_stack) + 1) // 2)
    total = sum(r[2] for r in n['b'])
    for u, san, weight, child in n['b']:
        reply = chess.Move.from_uci(u)
        assert reply in after.legal_moves and after.san(reply) == san, ('invalid Black move', i, u)
        assert child > i and weight > 0, ('bad edge', i, child, weight)
        nxt = after.copy(); nxt.push(reply)
        if boards[child] is None: boards[child] = nxt
        else:
            assert boards[child]._transposition_key() == nxt._transposition_key(), ('inconsistent transposition', child)
            check_way_in(child, nxt, nodes[child])
        odds[child] += odds[i] * weight / total
# Moves the 2.1 chess audit found to lose more than a pawn must not come back, by any move order.
by_position = collections.defaultdict(list)
for i, b in enumerate(boards):
    by_position[b.epd()].append(i)
mistakes = json.loads((root / 'tools/known_mistakes.json').read_text())['mistakes']
for m in mistakes:
    b = chess.Board()
    for u in m['path']:
        b.push_uci(u)
    for i in by_position.get(b.epd(), []):
        assert nodes[i]['u'] != m['bad'], ('known mistake taught again', i, m['line'], m['bad_san'])
        assert m['bad'] not in nodes[i].get('a', []), ('known mistake called playable', i, m['line'], m['bad_san'])
for group in rep['groups']:
    i = 0
    for move in group['p']:
        i = next(r[3] for r in nodes[i]['b'] if r[0] == move)
assert abs(terminal_odds - 1) < 1e-8, terminal_odds
assert castle_odds > .9, castle_odds
print(json.dumps({'positions': len(nodes), 'unique_positions': len({b.epd() for b in boards}),
                  'terminal_nodes': ends, 'castled_terminal_nodes': castles,
                  'weighted_castling_share': castle_odds, 'max_white_moves': max_white_moves,
                  'end_reasons': dict(end_reasons), 'known_mistakes_checked': len(mistakes), 'positions_with_multiple_answers': sum(len(v)>1 for v in answers.values()),
                  'explanations': dict(collections.Counter(n['t'] for n in nodes))}, indent=2))
