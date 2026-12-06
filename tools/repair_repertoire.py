#!/usr/bin/env python3
"""Targeted repertoire repairs without regenerating the whole graph.

  --fixes fixes.json   {"replace": [[node_id, "uci"], ...], "demote": [[node_id, "uci"], ...]}

replace: White's move at node_id becomes `uci`; that node's text, alternatives, rejected plan moves
  and threat are recomputed, and its Black replies and everything below are regrown with the
  generator's own logic (same frequencies, thematic tests and engine settings). Subtrees that are
  no longer reachable are dropped and ids renumbered (still breadth-first: children > parents).
  Saved progress is keyed by position, not node id, so renumbering is safe.
demote: a "rejected" plan move that isn't actually bad becomes an alternative (no punishment).

Needs `stockfish`. Node ids refer to the repertoire as it is when the script starts.
"""
import argparse, collections, importlib.util, json, os, sys, tempfile
from pathlib import Path
import chess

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


def describe(board, sf, move):
    """A node dict for White playing `move` here, with the generator's wording and bookkeeping."""
    lines = sf.top(board, 6)
    best_cp = lines[0][1]
    threat = sf.threat(board, best_cp)
    scored = {m: (cp, pv) for m, cp, pv in lines}

    def score(m):
        if m not in scored:
            scored[m] = sf.one(board, m)
        return scored[m]

    rejected = {}
    for plan in gen.PLAN:
        if plan == move.uci() or not gen.plan_ok(board, plan):
            continue
        cp, pv = score(chess.Move.from_uci(plan))
        if gen.sound(best_cp - cp, cp):
            continue
        after = board.copy(); after.push_uci(plan)
        reply = pv[1] if len(pv) > 1 else None
        rejected[plan] = [after.san(reply) if reply else None, best_cp - cp, reply.uci() if reply else None]
    uci = move.uci()
    reacts = dict(gen.reactive(board))
    if uci in gen.PLAN_PIECE and gen.plan_ok(board, uci):
        tag, why = 'plan', gen.plan_why(board, uci)
    elif uci in reacts:
        tag, why = 'react', reacts[uci]
    else:
        why, tag = gen.explain_engine(board, move, rejected, threat, score(move)[1])
    node = {'u': uci, 's': board.san(move), 't': tag, 'w': why, 'b': []}
    chosen_cp = score(move)[0]
    alts = [m.uci() for m, cp, _ in lines if m != move and chosen_cp - cp <= gen.TOLERANCE]
    if alts:
        node['a'] = alts
    if rejected:
        node['r'] = rejected
    if threat:
        node['h'] = list(threat)
    return node


def grow(nodes, ids, start, sf):
    """Breadth-first regrowth below the given (id, board-before-White, white_moves, forced move) roots."""
    queue = collections.deque(start)
    while queue:
        nid, board, white_moves, forced = queue.popleft()
        if forced is None:
            move, _tag, _why, *_ = gen.choose_white(board, sf)
        else:
            move = forced
        node = describe(board, sf, move)
        after = board.copy(); after.push(move)
        white_moves += 1
        over = after.is_game_over() or white_moves >= gen.MAX_WHITE_MOVES or board.is_castling(move)
        black_lines = None
        if not over:
            black_lines = sf.top(after, 8)
            over = black_lines[0][1] >= gen.WON
        if not over:
            played_black = [m.uci() for m in after.move_stack[1::2]]
            required = {p[len(played_black)] for _, _, p in gen.GROUPS
                        if len(p) > len(played_black) and p[:len(played_black)] == played_black}
            for reply, weight in gen.black_replies(after, sf, white_moves, black_lines, required):
                nxt = after.copy(); nxt.push(reply)
                if nxt.is_game_over():
                    continue
                k = (nxt._transposition_key(), white_moves)
                child = ids.get(k)
                if child is None or child <= nid:
                    child = len(nodes)
                    nodes.append(None)
                    ids[k] = child
                    queue.append((child, nxt, white_moves, None))
                node['b'].append([reply.uci(), after.san(reply), weight, child])
        nodes[nid] = node


def compact(nodes):
    """Drop unreachable nodes and renumber in order (children stay after parents)."""
    seen = [False] * len(nodes); seen[0] = True
    for i, n in enumerate(nodes):
        if seen[i]:
            for r in n['b']:
                seen[r[3]] = True
    new_id = {}
    for i in range(len(nodes)):
        if seen[i]:
            new_id[i] = len(new_id)
    out = []
    for i, n in enumerate(nodes):
        if seen[i]:
            for r in n['b']:
                r[3] = new_id[r[3]]
            out.append(n)
    return out, new_id


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--fixes', required=True)
    ap.add_argument('--nodes', type=int, default=60_000, help='engine budget, as in gen_repertoire')
    ap.add_argument('--cache', default=os.path.join(tempfile.gettempdir(), 'londontrainer-repair.sqlite'))
    ap.add_argument('--map', help='write old->new id map here')
    args = ap.parse_args()
    fixes = json.loads(Path(args.fixes).read_text())
    rep = json.loads(REP.read_text())
    nodes = rep['nodes']
    bs = boards(nodes)
    for i, uci in fixes.get('demote', []):
        r = nodes[i].get('r', {})
        assert uci in r, (i, uci)
        del r[uci]
        if not r:
            nodes[i].pop('r', None)
        nodes[i].setdefault('a', [])
        if uci not in nodes[i]['a']:
            nodes[i]['a'].append(uci)
    ids = {}
    for i, b in enumerate(bs):
        ids.setdefault((b._transposition_key(), (len(b.move_stack) + 1) // 2), i)
    sf = gen.Sf(args.nodes, args.cache)
    try:
        roots = []
        for i, uci in fixes.get('replace', []):
            b = bs[i]
            m = chess.Move.from_uci(uci)
            assert m in b.legal_moves, (i, uci)
            roots.append((i, b, len(b.move_stack) // 2, m))
        grow(nodes, ids, roots, sf)
    finally:
        sf.close()
    before = len(nodes)
    rep['nodes'], new_id = compact(nodes)
    REP.write_text(json.dumps(rep, separators=(',', ':')))
    if args.map:
        Path(args.map).write_text(json.dumps(new_id))
    print(f'{before} -> {len(rep["nodes"])} positions after repairs', file=sys.stderr)


if __name__ == '__main__':
    main()
