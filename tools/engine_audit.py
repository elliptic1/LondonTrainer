#!/usr/bin/env python3
"""Engine pass over every repertoire position (slow; needs `stockfish` on PATH).

For each node: Stockfish eval of the best move vs the stored White move, plus every
stored "rejected" plan move, so blunders and false punishments show up.

Usage: engine_audit.py [--depth 16 | --nodes 500000] [--jobs N] [--out report.json] [--only ID,ID]
Results stream to <out>.jsonl as they finish (most likely positions first), so an
interrupted run resumes where it stopped.
Output: JSON list of {id, fen, move, best, best_cp, move_cp, drop, rejected:{uci: cp}}
(cp from White's point of view).
"""
import argparse, json, multiprocessing as mp, os, sys
from pathlib import Path
import chess, chess.engine

ROOT = Path(__file__).resolve().parent.parent
REP = ROOT / 'app/src/main/assets/repertoire.json'


def boards(nodes):
    out = [None] * len(nodes)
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
    ap.add_argument('--depth', type=int, default=16)
    ap.add_argument('--nodes', type=int, default=0, help='node budget per search instead of a depth')
    ap.add_argument('--jobs', type=int, default=max(1, (os.cpu_count() or 2) - 1))
    ap.add_argument('--threads', type=int, default=1)
    ap.add_argument('--out', default='engine-audit.json')
    ap.add_argument('--only', default='')
    args = ap.parse_args()
    nodes = json.loads(REP.read_text())['nodes']
    bs = boards(nodes)
    odds = [0.0] * len(nodes); odds[0] = 1.0
    for i, n in enumerate(nodes):
        total = sum(r[2] for r in n['b'])
        for _, _, w, child in n['b']:
            odds[child] += odds[i] * w / total
    ids = [int(x) for x in args.only.split(',') if x] or sorted(range(len(nodes)), key=lambda i: -odds[i])
    stream = Path(args.out + '.jsonl')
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
