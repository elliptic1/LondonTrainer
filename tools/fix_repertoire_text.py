#!/usr/bin/env python3
"""Rewrites repertoire explanations that don't match their board, using gen_repertoire's
(corrected) wording, without regenerating the graph: moves, replies and weights are untouched.

Idempotent: a second run changes nothing. Capture texts ("wins a pawn", "simplifies") depend on
an engine line, so an existing capture text is kept; Stockfish (depth 16) is only asked for a line
when a node newly needs one.

Usage: fix_repertoire_text.py [--dry-run] [--log changes.json]
"""
import argparse, importlib.util, json, sys
from pathlib import Path
import chess, chess.engine

HERE = Path(__file__).resolve().parent
REP = HERE.parent / 'app/src/main/assets/openings/london/repertoire.json'
spec = importlib.util.spec_from_file_location('gen_repertoire', HERE / 'gen_repertoire.py')
gen = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gen)


def boards(nodes):
    out = [None] * len(nodes)
    out[0] = chess.Board()
    for i, n in enumerate(nodes):
        after = out[i].copy(); after.push_uci(n['u'])
        for u, _, _, child in n['b']:
            if out[child] is None:
                nxt = after.copy(); nxt.push_uci(u); out[child] = nxt
    return out


def expected(board, node, pv):
    """(tag, why) the corrected generator would write for the stored move."""
    uci = node['u']
    if node['t'] == 'plan' and uci in gen.PLAN_PIECE and gen.plan_ok(board, uci):
        return 'plan', gen.plan_why(board, uci)
    if node['t'] == 'react':
        why = dict(gen.reactive(board)).get(uci)
        if why:
            return 'react', why
    move = chess.Move.from_uci(uci)
    if (board.is_capture(move) and node['t'] == 'capture' and 'simplifies' in node['w']
            and not (board.move_stack and gen.black_captured(board) and board.peek().to_square == move.to_square)):
        return node['t'], node['w']  # engine-line dependent wording, and no material claim: keep
    if node['t'] == 'capture' and node['w'].startswith(node['s'] + ' first. You win back'):
        return node['t'], node['w']
    why, tag = gen.explain_engine(board, move, node.get('r', {}), node.get('h'), pv)
    return tag, why


class LazyPv(list):
    """An engine line for the stored move, fetched only if explain_engine reads it."""
    def __init__(self, engine, board, move):
        super().__init__(); self.args = (engine, board, move); self.loaded = False

    def _load(self):
        if not self.loaded:
            engine, board, move = self.args
            engine().configure({'Clear Hash': None})  # same answer on every run
            info = engine().analyse(board, chess.engine.Limit(depth=16), root_moves=[move])
            self.extend(info['pv']); self.loaded = True

    def __getitem__(self, k): self._load(); return super().__getitem__(k)
    def __iter__(self): self._load(); return super().__iter__()
    def __len__(self): self._load(); return super().__len__()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--dry-run', action='store_true')
    ap.add_argument('--log')
    args = ap.parse_args()
    raw = REP.read_text()
    rep = json.loads(raw)
    nodes = rep['nodes']
    bs = boards(nodes)
    engine = None

    def get_engine():
        nonlocal engine
        if engine is None:
            engine = chess.engine.SimpleEngine.popen_uci('stockfish')
            engine.configure({'Threads': 1, 'Hash': 64})
        return engine

    changes = []
    try:
        for i, n in enumerate(nodes):
            b = bs[i]
            tag, why = expected(b, n, LazyPv(get_engine, b, chess.Move.from_uci(n['u'])))
            if (tag, why) != (n['t'], n['w']):
                changes.append({'id': i, 'line': chess.Board().variation_san(b.move_stack), 'move': n['s'],
                                'old': [n['t'], n['w']], 'new': [tag, why]})
                n['t'], n['w'] = tag, why
    finally:
        if engine:
            engine.quit()
    if args.log:
        Path(args.log).write_text(json.dumps(changes, indent=1))
    print(f'{len(changes)} explanations changed', file=sys.stderr)
    if changes and not args.dry_run:
        REP.write_text(json.dumps(rep, separators=(',', ':')))


if __name__ == '__main__':
    main()
