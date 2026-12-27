"""Independently validate generated moves and explanations with python-chess."""
import argparse
import collections
import json
from pathlib import Path
import re
import chess

parser = argparse.ArgumentParser()
parser.add_argument('--opening', default='london')
parser.add_argument('--tree', type=Path, help='check a candidate tree instead of the registered asset')
args = parser.parse_args()
folder = Path(__file__).resolve().parent.parent / 'app/src/main/assets/openings' / args.opening
manifest = json.loads((folder / 'opening.json').read_text())
rep = json.loads((args.tree or folder / manifest['tree']).read_text())
is_london = args.opening == 'london'
player = chess.WHITE if manifest['side'] == 'white' else chess.BLACK
first = rep.get('first', [])
assert bool(first) == (player == chess.BLACK), 'tree first moves do not match the opening side'
nodes = rep['nodes']
boards = [None] * len(nodes)
odds = [0.0] * len(nodes)
if first:
    total = sum(r[2] for r in first)
    for u, san, weight, child in first:
        b = chess.Board()
        move = chess.Move.from_uci(u)
        assert move in b.legal_moves and b.san(move) == san, ('invalid first move', u)
        assert weight > 0 and boards[child] is None, ('bad first edge', child, weight)
        b.push(move)
        boards[child] = b
        odds[child] = weight / total
else:
    boards[0] = chess.Board()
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
    if w.startswith('Recapture') or 'traded on' in w:
        assert last_capture and b.peek().to_square == move.to_square, ('recapture after a non-capture', i)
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


for i, n in enumerate(nodes):
    b = boards[i]
    assert b is not None, ('unreachable', i)
    answers[b.epd()].add(n['u'])
    move = chess.Move.from_uci(n['u'])
    assert b.turn == player and move in b.legal_moves, ('illegal player move', i, n['u'])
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
        passed = b.copy(); passed.turn = not player; passed.ep_square = None
        threat = chess.Move.from_uci(n['h'][1])
        assert threat in passed.legal_moves and passed.san(threat) == n['h'][0], ('invalid threat', i)
    assert 'most accurate move' not in n['w'], ('filler', i)
    if is_london:
        check_text(i, b, n, move)
    after = b.copy(); after.push(move)
    if not n['b']:
        ends += 1
        replay = chess.Board(); castled = False
        for m in after.move_stack:
            castled |= replay.turn == player and replay.is_castling(m); replay.push(m)
        castles += castled
        terminal_odds += odds[i]
        count = (len(after.move_stack) + int(player == chess.WHITE)) // 2
        engine = rep.get('engine', {})
        limit = engine.get('max_moves', engine.get('max_white_moves', 24))
        reason = ('castled' if castled else 'move limit' if count == limit else 'game over' if after.is_game_over()
                  else 'curated endpoint' if rep.get('source', {}).get('kind') == 'curated' else 'decisive advantage')
        end_reasons[reason] += 1
        castle_odds += odds[i] if castled else 0
        max_white_moves = max(max_white_moves, count)
    total = sum(r[2] for r in n['b'])
    for u, san, weight, child in n['b']:
        reply = chess.Move.from_uci(u)
        assert reply in after.legal_moves and after.san(reply) == san, ('invalid opponent move', i, u)
        assert child > i and weight > 0, ('bad edge', i, child, weight)
        nxt = after.copy(); nxt.push(reply)
        if boards[child] is None: boards[child] = nxt
        else: assert boards[child]._transposition_key() == nxt._transposition_key(), ('inconsistent transposition', child)
        odds[child] += odds[i] * weight / total
for group in rep['groups']:
    i = None if first else 0
    for move in group['p']:
        i = next(r[3] for r in (first if i is None else nodes[i]['b']) if r[0] == move)
for trap in manifest['guide'].get('traps', []):
    b = chess.Board()
    for u, san in trap['line']:
        move = chess.Move.from_uci(u)
        assert move in b.legal_moves and b.san(move) == san, ('invalid trap move', trap['title'], u)
        b.push(move)
assert abs(terminal_odds - 1) < 1e-8, terminal_odds
if is_london:
    assert castle_odds > .9, castle_odds
print(json.dumps({'positions': len(nodes), 'unique_positions': len({b.epd() for b in boards}),
                  'terminal_nodes': ends, 'castled_terminal_nodes': castles,
                  'weighted_castling_share': castle_odds, ('max_white_moves' if is_london else 'max_player_moves'): max_white_moves,
                  'end_reasons': dict(end_reasons), 'positions_with_multiple_answers': sum(len(v)>1 for v in answers.values()),
                  'explanations': dict(collections.Counter(n['t'] for n in nodes))}, indent=2))
