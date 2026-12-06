#!/usr/bin/env python3
"""Targeted repertoire repairs without regenerating the whole graph.

  --fixes fixes.json   {"replace": [[node_id, "uci"], ...], "demote": [[node_id, "uci"], ...],
                        "punish": [[node_id, "uci", "reply san", loss_cp, "reply uci"], ...]}

replace: White's move at node_id becomes `uci`; that node's text, alternatives, rejected plan moves
  and threat are recomputed, and its Black replies and everything below are regrown with the
  generator's own logic (same frequencies, thematic tests, tolerances and engine settings). Subtrees
  that are no longer reachable are dropped and ids renumbered (still breadth-first: children >
  parents). Saved progress is keyed by position, not node id, so renumbering is safe.
demote: a "rejected" plan move that isn't actually bad becomes an alternative (no punishment).
punish: a move found to lose (e.g. the old answer a replace removed) is marked wrong at that node and
  Black's refutation is played, exactly like a rejected plan move; it stops being an alternative.

Regrowth runs in parallel (--jobs): each new Black reply below a repaired node grows in its own
worker. Afterwards every (position, move number) is merged into one node, preferring the original
(already audited) node over a regrown copy, and the graph is renumbered breadth-first exactly as the
generator numbers it, so an untouched repertoire keeps every id.

Needs `stockfish`. Node ids refer to the repertoire as it is when the script starts.
Writes the repertoire in place; --new-ids lists the ids of every regrown node for re-auditing.
"""
import argparse, collections, importlib.util, json, multiprocessing as mp, os, sys, tempfile
from pathlib import Path
import chess

HERE = Path(__file__).resolve().parent
REP = HERE.parent / 'app/src/main/assets/repertoire.json'
spec = importlib.util.spec_from_file_location('gen_repertoire', HERE / 'gen_repertoire.py')
gen = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gen)


def boards(nodes):
    """The position at each node (None if unreachable); needs children numbered after parents."""
    out = [None] * len(nodes)
    out[0] = chess.Board()
    for i, n in enumerate(nodes):
        if out[i] is None:
            continue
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
    if uci in reacts:  # the generator prefers a reactive explanation, then the plan's
        tag, why = 'react', reacts[uci]
    elif uci in gen.PLAN_PIECE and gen.plan_ok(board, uci):
        tag, why = 'plan', gen.plan_why(board, uci)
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


def expand(board, sf, move, white_moves):
    """(node, [(reply, san, weight, board after reply)]) for White's `move`, as gen_repertoire.build does."""
    node = describe(board, sf, move)
    after = board.copy(); after.push(move)
    white_moves += 1
    over = after.is_game_over() or white_moves >= gen.MAX_WHITE_MOVES or board.is_castling(move)
    black_lines = None
    if not over:
        black_lines = sf.top(after, 8)
        over = black_lines[0][1] >= gen.WON
    children = []
    if not over:
        played_black = [m.uci() for m in after.move_stack[1::2]]
        required = {p[len(played_black)] for _, _, p in gen.GROUPS
                    if len(p) > len(played_black) and p[:len(played_black)] == played_black}
        for reply, weight in gen.black_replies(after, sf, white_moves, black_lines, required):
            nxt = after.copy(); nxt.push(reply)
            if not nxt.is_game_over():
                children.append((reply, after.san(reply), weight, nxt))
    return node, children, white_moves


def grow_local(board, white_moves, sf):
    """Breadth-first growth from `board` (White to move) into a fresh local node list (root = 0)."""
    nodes = [None]
    ids = {(board._transposition_key(), white_moves): 0}
    queue = [(0, board, white_moves)]
    while queue:
        nid, b, wm = queue.pop(0)
        move, *_ = gen.choose_white(b, sf)
        node, children, wm2 = expand(b, sf, move, wm)
        for reply, san, weight, nxt in children:
            k = (nxt._transposition_key(), wm2)
            child = ids.get(k)
            if child is None or child <= nid:
                child = len(nodes); nodes.append(None); ids[k] = child
                queue.append((child, nxt, wm2))
            node['b'].append([reply.uci(), san, weight, child])
        nodes[nid] = node
    return nodes


_sf = None


def engine(budget, cache, threads):
    sf = gen.Sf(budget, cache)
    sf.e.configure({'Threads': threads, 'Hash': 128})
    return sf


def _init(budget, cache, threads):
    global _sf
    _sf = engine(budget, f'{cache}.{os.getpid()}', threads)


def _work(task):
    t, moves, white_moves = task
    b = chess.Board()
    for u in moves:
        b.push_uci(u)
    return t, grow_local(b, white_moves, _sf)


def key(board):
    return board._transposition_key(), len(board.move_stack) // 2


def renumber(nodes):
    """One node per (position, move number), the lowest id winning, unreachable nodes dropped, and
    ids handed out breadth-first from the start as gen_repertoire does: every edge goes one move
    number deeper, so children always come after parents. Returns (nodes, {old id: new id})."""
    bs = boards(nodes)
    canon = {}
    for i, b in enumerate(bs):
        if b is not None:
            canon.setdefault(key(b), i)

    def target(c):
        return canon[key(bs[c])]

    new_id, order, queue = {0: 0}, [0], collections.deque([0])
    while queue:
        for r in nodes[queue.popleft()]['b']:
            c = target(r[3])
            if c not in new_id:
                new_id[c] = len(order); order.append(c); queue.append(c)
    out = []
    for i in order:
        n = nodes[i]
        n['b'] = [[u, s, w, new_id[target(c)]] for u, s, w, c in n['b']]
        out.append(n)
    old_to_new = {i: new_id[target(i)] for i, b in enumerate(bs) if b is not None and target(i) in new_id}
    return out, old_to_new


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--fixes', required=True)
    ap.add_argument('--nodes', type=int, default=60_000, help='engine budget, as in gen_repertoire')
    ap.add_argument('--jobs', type=int, default=max(1, (os.cpu_count() or 2) // 3))
    ap.add_argument('--threads', type=int, default=1, help='Stockfish threads per job')
    ap.add_argument('--cache', default=os.path.join(tempfile.gettempdir(), 'londontrainer-repair.sqlite'))
    ap.add_argument('--new-ids', help='write the ids of regrown nodes (after renumbering) here')
    ap.add_argument('--map', help='write {old id: new id} for every surviving node here')
    args = ap.parse_args()
    fixes = json.loads(Path(args.fixes).read_text())
    rep = json.loads(REP.read_text())
    nodes = rep['nodes']
    original = len(nodes)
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

    for i, uci, san, loss, reply in fixes.get('punish', []):
        assert uci != nodes[i]['u'] and chess.Move.from_uci(uci) in bs[i].legal_moves, (i, uci)
        nodes[i].setdefault('r', {})[uci] = [san, loss, reply]
        if uci in nodes[i].get('a', []):
            nodes[i]['a'].remove(uci)
            if not nodes[i]['a']:
                del nodes[i]['a']

    replace = dict((i, u) for i, u in fixes.get('replace', []))
    # Skip repairs that only sit under another repaired node: that subtree is regrown anyway.
    live = [False] * original; live[0] = True
    for i, n in enumerate(nodes):
        if live[i] and i not in replace:
            for r in n['b']:
                live[r[3]] = True
    roots = sorted(i for i in replace if live[i])
    # New replies may land on existing positions, but only ones still reachable: a cut subtree
    # could hide another bad move that is no longer on the repair list.
    ids = {}
    for i, b in enumerate(bs):
        if live[i]:
            ids.setdefault((b._transposition_key(), len(b.move_stack) // 2), i)

    sf = engine(args.nodes, args.cache, args.threads)
    tasks, task_of = [], {}
    try:
        for i in roots:
            b = bs[i]
            m = chess.Move.from_uci(replace[i])
            assert m in b.legal_moves, (i, replace[i])
            node, children, wm = expand(b, sf, m, len(b.move_stack) // 2)
            for reply, san, weight, nxt in children:
                k = (nxt._transposition_key(), wm)
                child = ids.get(k)
                if child is None or child <= i:
                    if k not in task_of:
                        task_of[k] = len(tasks)
                        tasks.append((len(tasks), [x.uci() for x in nxt.move_stack], wm))
                    child = -1 - task_of[k]
                node['b'].append([reply.uci(), san, weight, child])
            nodes[i] = node
            print(f'root {i}: {node["s"]} with {len(children)} replies', file=sys.stderr, flush=True)
    finally:
        sf.close()

    print(f'{len(roots)} repaired nodes, {len(tasks)} subtrees to grow', file=sys.stderr, flush=True)
    order = sorted(tasks, key=lambda t: t[2])  # shallow (big) subtrees first
    grown = {}
    with mp.Pool(args.jobs, _init, (args.nodes, args.cache, args.threads)) as pool:
        for k, (t, local) in enumerate(pool.imap_unordered(_work, order)):
            grown[t] = local
            print(f'subtree {k + 1}/{len(tasks)}: {len(local)} positions', file=sys.stderr, flush=True)
    base = {}
    for t in range(len(tasks)):
        base[t] = len(nodes)
        for n in grown[t]:
            for r in n['b']:
                r[3] += base[t]
            nodes.append(n)
    for i in roots:
        for r in nodes[i]['b']:
            if r[3] < 0:
                r[3] = base[-1 - r[3]]

    before = len(nodes)
    rep['nodes'], new_id = renumber(nodes)
    REP.write_text(json.dumps(rep, separators=(',', ':')))
    if args.new_ids:  # regrown or repaired nodes that survived the merge with originals
        old = {new_id[i] for i in range(original) if i in new_id and i not in replace}
        Path(args.new_ids).write_text(json.dumps(sorted(set(range(len(rep['nodes']))) - old)))
    if args.map:
        Path(args.map).write_text(json.dumps({i: new_id[i] for i in range(original) if i in new_id}))
    print(f'{original} -> {len(rep["nodes"])} positions ({before - original} grown)', file=sys.stderr)


if __name__ == '__main__':
    main()
