#!/usr/bin/env python3
"""Engine pass over every repertoire position (slow; needs `stockfish` on PATH).

For each node: Stockfish eval of the best move vs the stored player move, plus every
stored "rejected" plan move, so blunders and false punishments show up.

Usage: engine_audit.py [--opening ID] [--tree FILE] [--depth 16 | --nodes 500000] [--jobs N] [--out report.json] [--only ID,ID]
Results stream to <out>.jsonl as they finish (most likely positions first), so an
interrupted run resumes where it stopped.
Output: JSON list of {id, fen, move, best, best_cp, move_cp, drop, rejected:{uci: cp}}
(scores from White's point of view; drop from the player's).
"""
import argparse, hashlib, json, multiprocessing as mp, os, sys
from pathlib import Path
import chess, chess.engine

ROOT = Path(__file__).resolve().parent.parent
OPENINGS = ROOT / 'app/src/main/assets/openings'


def boards(nodes, first=()):
    out = [None] * len(nodes)
    if first:
        for u, _, _, child in first:
            b = chess.Board()
            b.push_uci(u)
            out[child] = b
    else:
        out[0] = chess.Board()
    for i, n in enumerate(nodes):
        after = out[i].copy(stack=False); after.push_uci(n['u'])
        for u, _, _, child in n['b']:
            if out[child] is None:
                nxt = after.copy(stack=False); nxt.push_uci(u); out[child] = nxt
    return out


_engine = None
_limit = None


def _init(depth, nodes, threads):
    global _engine, _limit
    _engine = chess.engine.SimpleEngine.popen_uci('stockfish')
    _engine.configure({'Threads': threads, 'Hash': 128})
    _limit = chess.engine.Limit(nodes=nodes) if nodes else chess.engine.Limit(depth=depth)


def cp(info):
    return info['score'].white().score(mate_score=10000)


def _work(job):
    i, fen, move, rejected = job
    b = chess.Board(fen)
    top = _engine.analyse(b, _limit, multipv=2)
    best = top[0]['pv'][0]
    scores = {t['pv'][0].uci(): cp(t) for t in top}
    for u in [move] + rejected:
        if u not in scores:
            scores[u] = cp(_engine.analyse(b, _limit, root_moves=[chess.Move.from_uci(u)]))
    best_cp = scores[best.uci()]
    sign = 1 if b.turn == chess.WHITE else -1
    return {'id': i, 'fen': fen, 'move': move, 'best': best.uci(), 'best_cp': best_cp,
            'move_cp': scores[move], 'drop': sign * (best_cp - scores[move]),
            'rejected': {u: scores[u] for u in rejected}}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--opening', default='london')
    ap.add_argument('--tree', type=Path, help='check a candidate tree instead of the registered asset')
    ap.add_argument('--depth', type=int, default=16)
    ap.add_argument('--nodes', type=int, default=0, help='node budget per search instead of a depth')
    ap.add_argument('--jobs', type=int, default=max(1, (os.cpu_count() or 2) - 1))
    ap.add_argument('--threads', type=int, default=1)
    ap.add_argument('--out', help='output JSON (default: engine-audit-<opening>.json)')
    ap.add_argument('--only', default='')
    args = ap.parse_args()
    if not args.out:
        args.out = f'engine-audit-{args.opening}.json'
    folder = OPENINGS / args.opening
    manifest = json.loads((folder / 'opening.json').read_text())
    raw = (args.tree or folder / manifest['tree']).read_bytes()
    rep = json.loads(raw)
    nodes, first = rep['nodes'], rep.get('first', [])
    if (manifest['side'] == 'black') != bool(first):
        ap.error('tree first moves do not match the opening side')
    bs = boards(nodes, first)
    odds = [0.0] * len(nodes)
    if first:
        total = sum(r[2] for r in first)
        for _, _, weight, child in first:
            odds[child] += weight / total
    else:
        odds[0] = 1.0
    for i, n in enumerate(nodes):
        total = sum(r[2] for r in n['b'])
        for _, _, w, child in n['b']:
            odds[child] += odds[i] * w / total
    ids = [int(x) for x in args.only.split(',') if x] or sorted(range(len(nodes)), key=lambda i: -odds[i])
    stream = Path(args.out + '.jsonl')
    signature_file = Path(args.out + '.inputs.json')
    signature = {'tree': hashlib.sha256(raw).hexdigest(), 'nodes': args.nodes,
                 'depth': args.depth, 'only': args.only, 'opening': args.opening}
    if stream.exists() and (not signature_file.exists() or json.loads(signature_file.read_text()) != signature):
        ap.error(f'{stream} belongs to a different audit. Use a new --out path.')
    signature_file.write_text(json.dumps(signature))
    out = [json.loads(l) for l in stream.read_text().splitlines()] if stream.exists() else []
    done = {r['id'] for r in out}
    jobs = [(i, bs[i].fen(), nodes[i]['u'], list(nodes[i].get('r', {}))) for i in ids if i not in done]
    with mp.Pool(args.jobs, _init, (args.depth, args.nodes, args.threads)) as pool, stream.open('a') as log:
        for k, r in enumerate(pool.imap_unordered(_work, jobs, chunksize=4)):
            r['odds'] = odds[r['id']]
            out.append(r)
            log.write(json.dumps(r) + '\n'); log.flush()
            if k % 500 == 0:
                print(f'{k}/{len(jobs)}', file=sys.stderr, flush=True)
    out.sort(key=lambda r: r['id'])
    Path(args.out).write_text(json.dumps(out))
    bad = [r for r in out if r['drop'] > 100]
    print(json.dumps({'positions': len(out), 'drop_over_100cp': len(bad),
                      'worst': sorted(bad, key=lambda r: -r['drop'])[:20]}, indent=1))


if __name__ == '__main__':
    main()
