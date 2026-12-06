# London Trainer 2.1 chess audit

This audit checks everything the app teaches: the repertoire moves and their explanations (`app/src/main/assets/repertoire.json`), the Guide screen (`Guide.kt`), the feedback after each move (`Trainer.kt`, `Drill.kt`) and the generator that writes the repertoire (`tools/gen_repertoire.py`). The baseline is live 2.0 (develop `dc6d06b`). The fixes are on branch `lt21/chess-audit`.

Evaluations are Stockfish 19 in pawns from White's side (+1.00 means White is a pawn better). A taught move counts as an error if it is more than **1.0 pawn** worse than the best move at 1.5M nodes. A punished setup move counts as a false punishment if it is less than **0.5 pawn** worse than the taught move.

## Results

| | 2.0 | 2.1 |
|---|---|---|
| Positions taught | 14,586 | 14,839 |
| Distinct lines (start to end) | 8,614 | 8,400 |
| Lines ending in castling, weighted by how often Black plays them | 92.63% | 92.26% |
| Taught moves more than 1 pawn worse than best, confirmed at 1.5M nodes | 184 | 0 |
| Setup moves punished though they cost under half a pawn | 134 | 0 found |
| Explanations corrected (false for their board, or citing a punishment that was wrong) | 2,283 | 0 found |
| Wrong feedback for a queen or rook making a setup square move | yes | fixed |

Every correction is listed below. The corrections are 142 taught moves replaced, 19 old answers taken off the 'playable' list, 108 false punishments removed, 1,912 explanations rewritten (302 distinct texts), 2 feedback fixes, 2 Guide fixes and 11 generator rules.

## How it was checked

| Check | Tool | Scope |
|---|---|---|
| Every line replays legally from the start, with correct SAN. Every reply, alternative, punishment and threat is legal. | `tools/audit_repertoire.py` (python-chess); `ChessTextTest.everyLineReplays` and `TrainerTest` (the app's own move generator) | all 14,839 positions |
| Every explanation is true of its board: piece names, squares, captures, check, "recapture", "support d4", "setup is complete", the b2 / axb3 / axb6 claims, named attackers and targets | `audit_repertoire.check_text`, `ChessTextTest` | all positions, and every move order into a position for claims about Black's last move |
| Every taught White move against Stockfish's best | `tools/engine_audit.py`, 100k nodes per search | all 14,586 positions of 2.0, plus every regrown position (2,264) |
| Each flagged move re-checked deeper. A move is flagged if it is more than 1 pawn worse, or if a punished setup move is within 0.4 pawn of it. | Stockfish at 1.5M nodes per search | 436 positions |
| Choice of replacement | the generator's own rule fed 1.5M-node evaluations: a setup or standard reactive move if it is within 0.45 pawn of best (0.70 while White is not worse than −0.50), otherwise the engine's best | 142 replaced positions |
| "Wins a pawn / piece / the exchange" claims | material along the engine line, counted from before Black's captures | every such claim |
| Black's replies | no duplicates, positive weights, probabilities sum to 1, realistic mistakes kept and punished | all positions |
| Theory | standard London practice compared with the Guide and the most played lines. Practice here means 1.d4 and 2.Bf4; the e3 / c3 / Nf3 / Nbd2 / Bd3 setup; ...c5 met by c3; ...Qb6 met by Qb3, Qc1, Nc3 or b3; ...Bd6 met by Bg3; ...Nh5 met by Bg3 and hxg3; King's Indian setups; ...e5, ...Bf5 and ...Bg4 lines. | Guide, the most played lines, every flagged position |

Saved progress is keyed by position, not by node number, so learners keep their cards. Positions removed by the repairs simply stop appearing.

## Corrections

### 1. Feedback after a move (`Trainer.kt`, `Drill.kt`)

1. **`judge()` ignored which piece moved.**
   - Was: `fun judge(node: Node, move: String): Attempt` with `PLAN.firstOrNull { it.first == move }` and `"Normally the plan, but not now: Black answers ...${r.san} costing about $pawns pawns compared with the right move."` for any piece.
   - Now: `fun judge(node: Node, move: String, piece: Char? = null)`. The setup credit and the "Normally the plan" wording apply only when `PLAN_PIECE[move] == piece`. A punished move by another piece reads `"Not here: Black answers ..."`.
   - Why: a queen going c1 to f4, or a rook going e1 to g1, was praised as "part of the setup" (Bf4, O-O) or told it was "normally the plan".

2. **The setup checklist ticked moves made by the wrong piece.**
   - Was: `val played get() = steps.filterIndexed { i, _ -> i % 2 == 0 }.map { it.ply.uci }.toSet()`
   - Now: `val played get() = steps.filterIndexed { i, s -> i % 2 == 0 && PLAN_PIECE[s.ply.uci] == s.position.board[Position.sq(s.ply.uci, 2)] }.map { it.ply.uci }.toSet()`
   - Why: a rook going e1 to g1 lit up "O-O" in the plan row.

### 2. Guide (`Guide.kt`)

1. **...Bd6 card.**
   - Was: "Black offers to trade your best bishop. Step back to g3. If ...Bxg3, hxg3 gives your rook a half-open h-file for your rook and keeps your kingside solid."
   - Now: "Black offers to trade your best bishop. Step back to g3. If ...Bxg3, hxg3 gives your rook a half-open h-file and keeps your kingside solid."
   - Why: "for your rook" was said twice.

2. **...Bf5 card.**
   - Was: title "Keep to the plan", text "Black copies your bishop. Finish developing; Bd3 will challenge it."
   - Now: title "Watch d3", text "Black copies your bishop. Bd3 challenges it only while your queen still guards d3. Once c3 and Nbd2 are in, ...Bxd3 just wins the bishop, so develop it to e2 instead."
   - Why: after c3 and Nbd2, nothing can take back on d3. The knight on d2 blocks the queen, and the c- and e-pawns have moved. Bd3 then loses a piece to ...Bxd3, and the repertoire itself punishes Bd3 there.

### 3. Taught moves that lost more than a pawn (`repertoire.json`)

Each row is a position where 2.0 taught a move that a 1.5M-node search puts more than a pawn below the best. The new move is the one the generator's rule picks from 1.5M-node evaluations. The old move is never offered as "Playable" again. Everything below a repaired position was regrown with the generator's logic and engine-checked again. Rows are ordered by how often the position comes up.

| # | Line (Black just played the last move) | 2.0 taught | eval | 2.1 teaches | eval | Best |
|---|---|---|---|---|---|---|
| 1 | 1. d4 d5 2. Bf4 e6 3. e3 Bd6 4. Bg3 Bxg3 5. hxg3 h6 6. Nf3 Nf6 7. c3 c6 8. Nbd2 Nbd7 9. Bd3 e5 10. dxe5 Ng4 | O-O | -0.05 | **e6** | +2.04 | +2.04 |
| 2 | 1. d4 d5 2. Bf4 Nf6 3. e3 c5 4. Nf3 Bf5 | c3 | -0.06 | **dxc5** | +0.94 | +0.94 |
| 3 | 1. d4 d5 2. Bf4 Nf6 3. e3 Nc6 4. Nf3 Bg4 5. c3 Bxf3 6. Qxf3 e6 7. Nd2 Bd6 8. Bg3 Bxg3 9. hxg3 h5 | Bd3 | +0.37 | **g4** | +1.56 | +1.56 |
| 4 | 1. d4 d5 2. Bf4 Bg4 3. Nf3 c5 4. Ne5 Nf6 | c3 | +0.38 | **Nxg4** | +1.96 | +1.96 |
| 5 | 1. d4 d5 2. Bf4 Nf6 3. e3 Nc6 4. Nf3 Nh5 5. Bg3 Nxg3 6. hxg3 Nb8 | c3 | +0.17 | **Ng5** | +1.29 | +1.29 |
| 6 | 1. d4 Nf6 2. Bf4 d6 3. e3 Nc6 4. Nf3 e5 | Bg3 | +0.05 | **dxe5** | +1.59 | +1.59 |
| 7 | 1. d4 d5 2. Bf4 Bg4 3. Nf3 c5 4. Ne5 Bd7 | c3 | +0.35 | **e4** | +1.40 | +1.40 |
| 8 | 1. d4 d5 2. Bf4 Nf6 3. e3 e6 4. Nf3 Nh5 5. Bg3 c5 6. c3 Qb6 7. Qb3 Bd7 8. Nbd2 Nxg3 9. hxg3 Nc6 10. Bd3 c4 11. Qxb6 axb6 12. Bb1 b5 13. e4 b4 14. a4 b5 15. Nf1 bxa4 16. Ne3 Ra5 17. exd5 exd5 18. Rh5 bxc3 19. bxc3 Be6 | Nxc4 | -2.07 | **Ne5** | -0.32 | -0.32 |
| 9 | 1. d4 c5 2. c3 Nc6 | Bf4 | -0.25 | **d5** | +1.28 | +1.28 |
| 10 | 1. d4 d5 2. Bf4 Nf6 3. e3 Bf5 4. Nf3 Nh5 5. Bg3 e6 6. c3 Be7 7. Nbd2 Nxg3 8. hxg3 Nd7 9. Nh4 Bxh4 10. Rxh4 O-O 11. c4 c6 12. Qb3 Qe7 13. Bd3 Bxd3 14. Qxd3 Nf6 15. a4 Rac8 16. c5 b6 17. Rc1 g6 18. Rh1 Nd7 19. cxb6 axb6 20. Rc2 c5 | Rc3 | -2.01 | **Ke2** | -0.66 | -0.66 |
| 11 | 1. d4 d5 2. Bf4 Nf6 3. e3 Bf5 4. Nf3 c6 5. c3 e6 6. Nbd2 Nbd7 7. Nh4 Bg4 8. Qb3 e5 9. Bg3 exd4 10. cxd4 Qa5 11. Bd3 Bb4 | O-O | -2.03 | **Qc2** | -0.43 | -0.43 |
| 12 | 1. d4 Nf6 2. Bf4 g6 3. e3 Bg7 4. Nf3 O-O 5. c3 Nh5 6. Bg3 d6 7. Nbd2 Nxg3 8. hxg3 e5 9. Bd3 exd4 10. exd4 Re8+ 11. Kf1 a5 12. Rh4 d5 13. Kg1 Nd7 14. Nf1 Nf6 15. Ne3 h5 16. Ne5 c5 17. Bb5 Re7 18. a4 Qd6 19. Qf3 Bh6 20. Rf4 Bxf4 21. Qxf4 Ne4 22. Nxd5 Qxd5 23. Bc4 Qd6 | Bxf7+ | -3.68 | **Qxe4** | -0.18 | -0.18 |
| 13 | 1. d4 d5 2. Bf4 Nf6 3. e3 Bf5 4. Nf3 Nh5 5. Bg3 e6 6. c3 Be7 7. Nbd2 Nd7 8. Be5 f6 9. Bg3 Nxg3 10. hxg3 g5 11. Nb3 Bg6 12. Bd3 f5 | O-O | -0.86 | **g4** | +0.06 | +0.30 |
| 14 | 1. d4 d5 2. Bf4 Nc6 3. e3 e5 4. dxe5 Bf5 5. Nf3 Bc5 6. c3 f6 | Nbd2 | +1.21 | **Bb5** | +2.60 | +2.60 |
| 15 | 1. d4 d5 2. Bf4 Bg4 3. Nf3 Bxf3 4. gxf3 Nc6 5. e3 e6 6. c3 a6 7. Nd2 Bd6 8. Bg3 h5 9. h3 Bxg3 10. fxg3 Qg5 11. Kf2 h4 12. g4 e5 13. Bd3 Nf6 14. Re1 O-O | Rg1 | -0.07 | **Bf5** | +0.83 | +0.84 |
| 16 | 1. d4 g6 2. Bf4 Bg7 3. e3 d6 4. Nf3 Bf5 5. c3 c5 | Nbd2 | +0.23 | **dxc5** | +1.55 | +1.55 |
| 17 | 1. d4 e6 2. Bf4 d6 3. e3 Nf6 4. Nf3 Be7 5. c3 b6 6. Nbd2 c5 7. Bd3 Nh5 | Bg3 | -0.14 | **Bxd6** | +2.51 | +2.51 |
| 18 | 1. d4 e6 2. Bf4 c5 3. c3 cxd4 4. cxd4 Nc6 5. e3 Nf6 6. Nf3 Nh5 7. Bg3 Nxg3 8. hxg3 d5 9. Nbd2 Bd7 10. Bd3 Qb6 11. Qb3 Nb4 12. Ne5 Nxd3+ 13. Qxd3 Ba4 | Rxh7 | -2.62 | **Rc1** | -0.41 | -0.41 |
| 19 | 1. d4 g6 2. Bf4 Bg7 3. e3 d6 4. Nf3 Nc6 5. c3 e5 6. Bg3 Nh6 7. Nbd2 O-O 8. Bd3 exd4 9. exd4 Re8+ 10. Be2 Qe7 11. Nc4 g5 12. Ne3 f5 | O-O | -1.51 | **Bc4+** | +0.18 | +0.43 |
| 20 | 1. d4 g6 2. Bf4 Bg7 3. e3 c5 4. Nf3 cxd4 5. exd4 Qb6 6. Qc1 Nf6 7. c3 Qe6+ 8. Be2 b6 9. c4 d5 10. Nc3 O-O | O-O | +0.14 | **cxd5** | +1.23 | +1.23 |
| 21 | 1. d4 d5 2. Bf4 c5 3. c3 cxd4 4. cxd4 Qb6 5. Qb3 e6 6. e3 Qxb3 7. axb3 Bb4+ 8. Nd2 Nc6 9. Nf3 f6 10. Bd3 g5 11. Bg3 h5 12. h3 Nge7 13. Ke2 Bd7 14. h4 g4 15. Ne1 Na5 16. Nc2 Bxd2 17. Ra3 Bxe3 18. Kxe3 b6 19. f3 gxf3 20. gxf3 Kf7 21. Rha1 Rhc8 22. Bd6 a6 23. Nb4 Bb5 | Bxb5 | -3.89 | **Nxa6** | -2.62 | -2.62 |
| 22 | 1. d4 d5 2. Bf4 Nc6 3. e3 a6 4. Nf3 e5 5. dxe5 Bf5 6. c3 f6 7. Nbd2 fxe5 8. Nxe5 Nxe5 9. Bxe5 Qd7 10. Nb3 c5 11. c4 Rd8 12. cxd5 b5 13. Bc3 Nf6 14. Bd3 Bxd3 15. Bxf6 gxf6 16. Qxd3 Qg4 17. f3 Qb4+ | Kf2 | +0.56 | **Kf1** | +1.69 | +1.69 |
| 23 | 1. d4 g6 2. Bf4 c5 3. c3 Bh6 | Bg3 | -0.17 | **Bxh6** | +0.94 | +0.94 |
| 24 | 1. d4 d5 2. Bf4 Bf5 3. e3 e6 4. Nf3 c5 5. c3 c4 6. Nbd2 Nc6 7. b3 Qa5 8. bxc4 Qxc3 9. Rc1 Qb2 10. c5 h6 11. g4 Bh7 12. h4 Nf6 13. g5 Nd7 14. a3 Be7 15. Be2 e5 16. Bxe5 Ndxe5 17. Nxe5 Nxe5 18. dxe5 Rc8 | O-O | -0.09 | **e6** | +1.09 | +1.09 |
| 25 | 1. d4 g6 2. Bf4 Bg7 3. e3 d6 4. Nf3 Nc6 5. c3 e5 6. Bg3 Nh6 7. Nbd2 Nf5 8. Bd3 h5 | h3 | -1.87 | **Bxf5** | -0.68 | -0.68 |
| 26 | 1. d4 Nf6 2. Bf4 d6 3. e3 g6 4. Nf3 Bf5 5. c3 Nh5 6. Bg3 Nd7 7. Nbd2 e5 8. Bc4 Qe7 | O-O | -0.09 | **Nh4** | +1.06 | +1.06 |
| 27 | 1. d4 d5 2. Bf4 Bg4 3. Nf3 Bxf3 4. gxf3 Nc6 5. e3 e5 6. dxe5 Nge7 7. c3 g6 8. Bg5 Bg7 9. f4 h6 10. Bxe7 Nxe7 11. Nd2 f6 12. exf6 Bxf6 13. Qg4 Qd7 14. Qxd7+ Kxd7 | Bd3 | +0.88 | **h4** | +1.93 | +2.15 |
| 28 | 1. d4 d5 2. Bf4 Bf5 3. e3 e6 4. Nf3 Bd6 5. Bg3 c5 6. c3 Bxg3 7. hxg3 cxd4 8. exd4 Nf6 9. Nbd2 O-O 10. Ne5 Nc6 11. Bd3 Nxe5 12. Bxf5 Ned7 13. Bd3 e5 | O-O | -0.31 | **dxe5** | +2.17 | +2.17 |
| 29 | 1. d4 Nf6 2. Bf4 Nh5 3. Bg3 Nxg3 4. hxg3 e5 5. e3 Qe7 6. Nf3 exd4 7. Nxd4 h6 | c3 | -0.41 | **Nc3** | +0.67 | +0.67 |
| 30 | 1. d4 d5 2. Bf4 c5 3. c3 Qb6 4. Qb3 Qxb3 5. axb3 e6 6. e3 f6 7. Nf3 Nc6 8. Nbd2 g5 9. Bg3 h5 10. h3 cxd4 11. exd4 Nh6 12. Bd3 Nf5 | O-O | -1.26 | **Bh2** | +0.01 | +0.01 |
| 31 | 1. d4 Nf6 2. Bf4 d6 3. e3 Nc6 4. Nf3 e5 5. Bg3 Bf5 6. c3 Be7 | Nbd2 | -0.23 | **dxe5** | +1.01 | +1.01 |
| 32 | 1. d4 d5 2. Bf4 Bf5 3. e3 c5 4. Nf3 Qb6 5. Nc3 e6 6. Nb5 Na6 7. c3 Be7 8. dxc5 Bxc5 9. b4 Be7 10. Qa4 Kf8 11. Be2 f6 12. Nfd4 g5 13. Bg3 Nh6 14. h4 e5 15. hxg5 exd4 16. Nxd4 fxg5 | Be5 | +1.77 | **Rxh6** | +4.65 | +4.65 |
| 33 | 1. d4 d5 2. Bf4 Bg4 3. Nf3 Bxf3 4. gxf3 Nc6 5. e3 e5 6. dxe5 Bc5 7. c3 Bb6 8. Nd2 Qe7 9. Bb5 Qe6 10. Nb3 Ne7 11. Nd4 Bxd4 12. cxd4 O-O | O-O | +0.94 | **Rc1** | +2.34 | +2.34 |
| 34 | 1. d4 Nf6 2. Bf4 d6 3. e3 g6 4. Nf3 Bf5 5. c3 Ne4 6. Nbd2 a5 | Bd3 | -0.30 | **h4** | +0.84 | +0.84 |
| 35 | 1. d4 d5 2. Bf4 Nc6 3. e3 a6 4. Nf3 Bg4 5. c3 e5 6. Bxe5 Bxf3 7. gxf3 Qd7 8. Nd2 Nxe5 9. dxe5 f6 10. f4 O-O-O 11. Rg1 Qe8 | Qg4+ | +0.84 | **Nf3** | +2.08 | +2.08 |
| 36 | 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Bf5 6. Nf3 Nb4 | Bb5+ | -0.85 | **Na3** | +0.59 | +0.59 |
| 37 | 1. d4 Nf6 2. Bf4 Nh5 3. Bg3 Nxg3 4. hxg3 e5 5. e3 Qe7 6. Nf3 d6 7. c3 Nd7 8. Nbd2 e4 9. Ng1 Nf6 10. d5 Kd8 11. Qb3 g6 12. Ne2 a6 13. Nf4 b6 14. a4 Bg7 15. a5 b5 16. c4 bxc4 17. Bxc4 h5 18. Rc1 Nd7 19. Qc2 Rb8 20. Nb3 Be5 21. Ne2 Nc5 22. Ned4 Bd7 | O-O | -0.45 | **Nxc5** | +0.76 | +0.76 |
| 38 | 1. d4 d5 2. Bf4 c5 3. c3 Nc6 4. e3 Qb6 5. Qb3 c4 6. Qc2 f6 7. Nf3 Bg4 8. Nbd2 g5 9. Bg3 Bh5 10. e4 Bg6 | Rb1 | -0.11 | **Be2** | +1.18 | +1.18 |
| 39 | 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 Bf5 5. Nf3 Nb4 | Nh4 | -1.09 | **Na3** | +0.60 | +0.60 |
| 40 | 1. d4 Nf6 2. Bf4 d6 3. e3 Nc6 4. Nf3 e6 5. c3 Qe7 6. Nbd2 h6 7. h3 e5 8. Bg3 e4 9. Ng1 g6 10. Qb3 Bg7 11. Ne2 a5 12. a4 O-O 13. Nf4 Kh8 14. Bh2 Qd8 15. g4 Ne7 16. Bg2 d5 | O-O | -1.55 | **c4** | +0.12 | +0.12 |
| 41 | 1. d4 d5 2. Bf4 Bf5 3. e3 a6 4. Nf3 h6 5. c3 e6 6. Nbd2 c5 7. dxc5 Bxc5 8. Qb3 Qb6 9. a4 Nd7 10. Qxb6 Bxb6 11. c4 Ne7 12. a5 Bc5 13. Be2 Bb4 | O-O | -2.81 | **Ra4** | -0.14 | -0.14 |
| 42 | 1. d4 d5 2. Bf4 Bg4 3. Nf3 Nc6 4. e3 Bxf3 5. Qxf3 e6 6. c3 Bd6 7. Bg3 e5 8. Qxd5 exd4 9. Qe4+ Kf8 10. cxd4 Bxg3 11. hxg3 Nb4 12. Nd2 Nf6 13. Qb1 Qe7 14. Be2 c5 15. a3 Na6 16. Bxa6 bxa6 | O-O | +1.69 | **dxc5** | +3.01 | +3.01 |
| 43 | 1. d4 d5 2. Bf4 Nf6 3. e3 c5 4. Nf3 Bf5 5. c3 Qb6 6. Qb3 e6 7. Nbd2 c4 8. Qxb6 axb6 9. Nh4 Be4 10. Nxe4 Nxe4 11. Bxb8 Rxb8 12. Nf3 b5 13. a3 Ra8 14. Nd2 Nxd2 15. Kxd2 b4 16. Be2 b3 17. e4 Kd7 18. Bf3 Kc6 19. Rhe1 Bd6 | Rg1 | -2.43 | **Bh5** | -0.89 | -0.76 |
| 44 | 1. d4 Nf6 2. Bf4 e6 3. e3 Be7 4. Nf3 O-O 5. c3 Ne4 6. Nbd2 Nf6 7. Bd3 d6 8. Qe2 Nh5 | Bg3 | +0.50 | **h4** | +1.60 | +1.62 |
| 45 | 1. d4 g6 2. Bf4 Bg7 3. e3 e6 4. Nf3 c5 5. Na3 a6 | c3 | +0.40 | **Nc4** | +2.65 | +2.65 |
| 46 | 1. d4 d5 2. Bf4 c5 3. c3 e6 4. e3 c4 5. Nf3 b5 6. Nbd2 Bb7 7. a4 b4 8. a5 a6 | Bxb8 | -0.90 | **Be2** | +0.20 | +0.20 |
| 47 | 1. d4 d5 2. Bf4 Bg4 3. Nf3 Nc6 4. e3 e5 5. dxe5 g5 6. Bg3 Bg7 7. c3 Bxf3 8. gxf3 Bxe5 9. Nd2 Qf6 10. Bd3 O-O-O | Qa4 | -0.11 | **f4** | +1.70 | +1.70 |
| 48 | 1. d4 Nf6 2. Bf4 d6 3. e3 Bf5 4. Nf3 h6 5. c3 c6 6. Nbd2 a5 7. a4 e6 8. Qb3 Ra7 9. Rg1 g5 10. Bg3 Nh5 | O-O-O | -0.52 | **Bxd6** | +1.12 | +1.12 |
| 49 | 1. d4 d6 2. Bf4 Bf5 3. e3 e5 4. dxe5 dxe5 5. Bxe5 Nc6 6. Nf3 Nxe5 7. Nxe5 Qxd1+ 8. Kxd1 g6 9. c3 Bg7 | Bb5+ | -2.77 | **Nf3** | +0.63 | +0.63 |
| 50 | 1. d4 e6 2. Bf4 Bd6 3. Bg3 Be7 4. e3 b6 5. Nf3 c5 | c3 | +0.11 | **d5** | +1.01 | +1.01 |
| 51 | 1. d4 f5 2. Bf4 Nf6 3. e3 d6 4. Nf3 e6 5. c3 Nc6 6. Nbd2 h6 7. h3 Qe7 8. Bh2 g5 9. Bd3 e5 10. dxe5 dxe5 11. Bb5 Bd7 | O-O | +0.08 | **Bxc6** | +2.38 | +2.38 |
| 52 | 1. d4 Nf6 2. Bf4 d6 3. e3 Bg4 4. Nf3 Bxf3 5. Qxf3 c6 6. c3 Qb6 7. b3 Qa5 | Nd2 | -1.18 | **Bd3** | +0.34 | +0.40 |
| 53 | 1. d4 e6 2. Bf4 c5 3. c3 Qb6 4. Qb3 Qxb3 5. axb3 Nf6 6. e3 cxd4 7. exd4 Be7 8. Nf3 d6 9. Nbd2 Nh5 10. Nc4 Nxf4 11. Nb6 Bd8 12. Nxa8 a6 13. g3 Ng6 14. h4 b5 | Bxb5+ | -3.12 | **Be2** | -1.53 | -1.53 |
| 54 | 1. d4 c6 2. Bf4 d5 3. e3 Bf5 4. Nf3 e6 5. c3 Qb6 6. Qb3 Nd7 7. Nbd2 h5 8. a4 Qxb3 9. Nxb3 f6 10. h4 Nh6 11. Na5 Nf7 | Nxb7 | -2.17 | **Be2** | -0.02 | -0.02 |
| 55 | 1. d4 d5 2. Bf4 Bf5 3. e3 c5 4. Nf3 c4 5. c3 Nd7 6. Nbd2 Ngf6 7. a4 a6 8. a5 Nh5 9. Bg3 b5 10. axb6 Qxb6 | Qc1 | +0.05 | **b3** | +0.85 | +1.34 |
| 56 | 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Bf5 6. Nf3 h4 7. Bh2 Nb4 8. Na3 e4 9. Nd2 c6 10. c3 Nd5 11. c4 Ndf6 12. d5 Rh6 13. Qb3 Qb6 14. dxc6 bxc6 15. Qa4 Nd7 16. b4 Rg6 17. Rb1 Qd8 18. Qxc6 Ne7 19. Qa4 a5 | b5 | +0.49 | **Nb5** | +4.14 | +4.14 |
| 57 | 1. d4 Nf6 2. Bf4 Nh5 3. Bg3 c5 4. c3 cxd4 5. cxd4 e5 | e3 | +0.26 | **Bxe5** | +1.50 | +1.50 |
| 58 | 1. d4 d5 2. Bf4 Bg4 3. Nf3 Nc6 4. e3 e5 5. dxe5 g5 6. Bg3 Bg7 7. c3 h5 | h3 | +0.31 | **h4** | +1.38 | +1.38 |
| 59 | 1. d4 g6 2. Bf4 Bg7 3. e3 e6 4. Nf3 c5 5. Na3 cxd4 6. exd4 a6 | c3 | +0.68 | **Nc4** | +2.58 | +2.58 |
| 60 | 1. d4 d6 2. Bf4 Bf5 3. e3 e5 4. dxe5 Nc6 5. Nf3 dxe5 6. Nxe5 Qxd1+ 7. Kxd1 Nxe5 8. Bxe5 Nf6 9. Nd2 Ng4 10. Bg3 O-O-O | c3 | -2.65 | **Bd3** | +0.25 | +0.91 |
| 61 | 1. d4 d5 2. Bf4 c5 3. c3 cxd4 4. cxd4 Qb6 5. Qb3 Bd7 6. e3 Qxb3 7. axb3 a6 8. Nf3 Nc6 9. Bd3 Nb4 10. Kd2 Nxd3 11. Kxd3 e6 12. Nc3 Nf6 13. Ne5 Rc8 14. h4 Nh5 15. Bh2 Bd6 | Nxf7 | -1.49 | **g4** | +0.26 | +0.20 |
| 62 | 1. d4 d5 2. Bf4 Nc6 3. e3 a6 4. Nf3 e5 5. dxe5 f6 6. c3 fxe5 7. Nxe5 Bd6 8. Qh5+ g6 9. Nxg6 Nf6 10. Qh6 Rg8 11. Bxd6 Qxd6 12. Nf4 Bf5 13. Nd2 O-O-O 14. Bd3 Bxd3 15. Nxd3 d4 16. Qh3+ Kb8 17. exd4 Rge8+ 18. Kd1 Nxd4 19. cxd4 Qxd4 20. Re1 Ng4 | Re2 | -0.07 | **Qg3** | +2.57 | +2.57 |
| 63 | 1. d4 Nf6 2. Bf4 d6 3. e3 Bf5 4. Nf3 h6 5. c3 Nh5 6. Bg3 Nd7 7. Nbd2 Ndf6 8. Qb3 Nxg3 9. hxg3 Qb8 10. e4 Bg4 11. e5 Be6 12. Bc4 d5 | Bb5+ | +3.15 | **Bd3** | +4.54 | +4.54 |
| 64 | 1. d4 f5 2. Bf4 c5 3. c3 cxd4 4. cxd4 Qb6 5. Qb3 Qxb3 6. axb3 Nc6 7. e3 Nb4 8. Kd2 Nf6 9. Nf3 Ne4+ 10. Ke2 b6 | Nbd2 | -1.35 | **Nfd2** | -0.20 | -0.20 |
| 65 | 1. d4 g6 2. Bf4 Bg7 3. e3 e6 4. Nf3 c5 5. Na3 cxd4 6. exd4 Bf8 7. Nb5 d6 | c3 | +0.41 | **Qd3** | +1.70 | +1.70 |
| 66 | 1. d4 g6 2. Bf4 c5 3. c3 Qb6 4. Qb3 Qxb3 5. axb3 Na6 6. e3 cxd4 7. exd4 Bg7 8. Nf3 Nf6 9. Nbd2 Nd5 10. Bg3 Nac7 | Bd3 | -0.02 | **c4** | +1.43 | +1.43 |
| 67 | 1. d4 Nf6 2. Bf4 Nh5 3. Bg3 c5 4. c3 e6 5. e3 Nxg3 6. hxg3 Qb6 7. Qb3 Be7 8. Nf3 d5 9. Nbd2 Nc6 10. g4 c4 11. Qc2 e5 12. e4 exd4 13. exd5 d3 | Bxd3 | +0.56 | **Qa4** | +5.02 | +5.02 |
| 68 | 1. d4 f5 2. Bf4 c5 3. c3 Nf6 4. e3 e6 5. Nf3 Qb6 6. Qb3 Qxb3 7. axb3 cxd4 8. exd4 Nc6 9. Nbd2 Nd5 | Bg3 | -1.73 | **g3** | +0.13 | +0.13 |
| 69 | 1. d4 e6 2. Bf4 c5 3. c3 cxd4 4. cxd4 Qb6 5. Qc1 Bb4+ 6. Nd2 Bxd2+ 7. Qxd2 Nf6 8. e3 d5 9. Nf3 Ne4 10. Qc2 Bd7 11. Bd3 Na6 12. a3 Qa5+ 13. Ke2 O-O 14. Qb3 Bc6 15. Rhc1 f6 | Rxc6 | -0.06 | **Bxe4** | +0.95 | +0.95 |
| 70 | 1. d4 d5 2. Bf4 Bf5 3. e3 c5 4. Nf3 c4 5. c3 Qb6 6. Qc1 e6 7. Nbd2 h6 8. e4 Bh7 9. b3 cxb3 10. Rb1 Qd8 11. Rxb3 Nf6 12. Bxb8 Qxb8 | Bb5+ | +3.39 | **Qb2** | +4.56 | +4.56 |
| 71 | 1. d4 g6 2. Bf4 Bg7 3. e3 e6 4. Nf3 c5 5. Na3 Nf6 6. Nb5 O-O 7. Bc7 Qe8 8. Bd6 Na6 9. c3 Qd8 10. Bd3 Re8 11. h4 cxd4 12. exd4 b6 13. h5 Nxh5 14. Ne5 Qg5 15. Qf3 Bxe5 16. dxe5 Rb8 17. b4 Bb7 18. Qe3 Nf4 19. Kd2 h6 | c4 | +1.86 | **Bf1** | +3.60 | +4.19 |
| 72 | 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Nge7 6. Nf3 Nf5 7. Bh2 g5 | c3 | -0.72 | **d5** | +0.48 | +0.48 |
| 73 | 1. d4 f5 2. Bf4 Nf6 3. e3 d6 4. Nf3 Nh5 5. Bg3 Nxg3 6. hxg3 Nd7 | c3 | +0.44 | **Ng5** | +2.74 | +2.74 |
| 74 | 1. d4 c6 2. Bf4 d5 3. e3 Bf5 4. Nf3 Qb6 5. Qc1 e6 6. c3 Nf6 7. Nbd2 Nbd7 8. Nh4 Nh5 9. Bg3 Bg6 10. Nxg6 hxg6 11. Bh4 Bd6 12. Bd3 c5 | O-O | -1.64 | **Qc2** | -0.05 | -0.05 |
| 75 | 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 exd4 5. exd4 Bf5 6. Nf3 d5 7. c3 h5 8. h3 Bd6 9. Nbd2 Bxg3 10. Qe2+ Kf8 11. fxg3 Rh6 12. Ne5 Re6 | O-O-O | -2.93 | **Ndf3** | -1.33 | -1.33 |
| 76 | 1. d4 d6 2. Bf4 Bf5 3. e3 e5 4. dxe5 dxe5 5. Bxe5 Nc6 6. Nf3 Nxe5 7. Nxe5 Qf6 8. Qd4 a6 | Nd2 | +0.59 | **Nc3** | +2.06 | +2.06 |
| 77 | 1. d4 d6 2. Bf4 Bf5 3. e3 Nd7 4. Nf3 e5 5. Bg3 h5 6. h3 Ngf6 7. c3 Ne4 8. Bh2 g5 9. Nbd2 Qf6 | Qa4 | +0.00 | **dxe5** | +1.92 | +1.92 |
| 78 | 1. d4 d5 2. Bf4 c5 3. c3 Qb6 4. Qb3 Nf6 5. e3 c4 6. Qc2 Nc6 7. Nf3 Bf5 8. Qc1 h6 9. Nbd2 Nh5 10. Bg3 Nxg3 11. hxg3 e6 12. e4 dxe4 13. Nxc4 Qc7 14. Nfe5 Nxe5 15. Nxe5 O-O-O 16. Nc4 g5 17. a4 Kb8 18. a5 e5 19. Nxe5 f6 20. Nc4 Be6 21. Ne3 f5 22. Qc2 a6 | g4 | -1.50 | **b3** | -0.23 | -0.23 |
| 79 | 1. d4 g6 2. Bf4 Bg7 3. e3 e6 4. Nf3 c5 5. Na3 Nf6 6. Nb5 Nd5 | Bg3 | +1.51 | **Nd6+** | +3.30 | +3.30 |
| 80 | 1. d4 d5 2. Bf4 c5 3. c3 Qb6 4. Qb3 Nf6 5. e3 Ne4 6. Nf3 c4 7. Qc2 g6 8. Nbd2 Bf5 9. Nh4 Nxf2 10. Nxf5 Nxh1 11. Nh4 Nd7 12. Nhf3 Bg7 | e4 | -1.90 | **g3** | -0.67 | -0.67 |
| 81 | 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 exd4 5. exd4 d5 6. Nf3 Bg4 7. c3 Qe7+ 8. Qe2 O-O-O 9. Qe3 Re8 | Nbd2 | -2.78 | **Qxe7** | -0.47 | -0.47 |
| 82 | 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Nf6 6. Nf3 Ne4 7. Bh2 Qe7 8. c3 f5 9. Nbd2 Nxd2 10. Qxd2 e4 11. Ng1 h4 12. c4 Qf7 13. f3 Be7 14. Ne2 exf3 15. Nf4 Kd8 16. gxf3 g5 17. Nd5 Be6 | Bd3 | -0.06 | **Nxe7** | +1.06 | +1.06 |
| 83 | 1. d4 Nf6 2. Bf4 d6 3. e3 Nbd7 4. Nf3 Nh5 5. Bg3 e5 6. Nbd2 Nxg3 7. hxg3 Qe7 8. Bd3 exd4 | O-O | -2.62 | **Nxd4** | -0.68 | -0.68 |
| 84 | 1. d4 f5 2. Bf4 c5 3. c3 Nf6 4. e3 e6 5. Nf3 Be7 6. Nbd2 Nh5 7. Bg3 cxd4 8. exd4 f4 9. Bh4 Bxh4 10. g4 Bxf2+ 11. Kxf2 Nf6 12. h3 g6 13. Bd3 d6 14. Ne4 Nc6 15. Qb3 Nxe4+ 16. Bxe4 Qc7 17. Rae1 O-O 18. h4 Na5 19. Qb4 h6 | Reg1 | -1.22 | **c4** | +0.57 | +0.57 |
| 85 | 1. d4 d5 2. Bf4 Bf5 3. e3 a6 4. Nf3 c5 5. Nbd2 Qb6 6. Bd3 e6 | O-O | +0.20 | **Bxf5** | +2.55 | +2.55 |
| 86 | 1. d4 d5 2. Bf4 Bg4 3. Nf3 Nc6 4. e3 Bxf3 5. Qxf3 f6 6. Bd3 g6 7. Bb5 a6 8. Bxc6+ bxc6 9. c3 Qb8 10. Nd2 e5 | Bg3 | +0.39 | **dxe5** | +2.45 | +2.45 |
| 87 | 1. d4 d6 2. Bf4 Bf5 3. e3 Nd7 4. Nf3 c5 5. c3 Ngf6 6. Nbd2 cxd4 7. exd4 e5 8. dxe5 dxe5 | Bg3 | +0.01 | **Nxe5** | +1.40 | +1.40 |
| 88 | 1. d4 f5 2. Bf4 Nf6 3. e3 d6 4. Nf3 e6 5. c3 Nh5 6. Bg3 g5 7. Nbd2 Nc6 8. Bd3 g4 9. Ng1 Bd7 10. Qb3 Na5 11. Qc2 Nc6 12. Ne2 Qf6 | O-O | -0.78 | **h3** | +0.42 | +0.42 |
| 89 | 1. d4 f5 2. Bf4 Nf6 3. e3 Ne4 4. Nf3 d6 5. c3 e5 6. dxe5 g5 7. Bg3 g4 | Nbd2 | -0.64 | **exd6** | +1.35 | +1.35 |
| 90 | 1. d4 e6 2. Bf4 d6 3. e3 Be7 4. Nf3 h6 5. c3 c5 6. Nbd2 Nc6 | Bd3 | +0.16 | **dxc5** | +1.45 | +1.45 |
| 91 | 1. d4 Nf6 2. Bf4 d6 3. e3 Bf5 4. Nf3 Nh5 5. Bg3 e5 6. dxe5 Nxg3 7. hxg3 Nc6 | c3 | +0.41 | **Bb5** | +1.60 | +1.60 |
| 92 | 1. d4 d6 2. Bf4 Bf5 3. e3 e5 4. dxe5 Nc6 5. Nf3 Nxe5 6. c3 Qe7 7. Nbd2 O-O-O 8. Nd4 Nd3+ 9. Bxd3 Bxd3 10. c4 g5 11. Bg3 Bg7 12. h4 Nf6 13. Qb3 Be4 14. hxg5 Nd7 15. Nxe4 Qxe4 | O-O | -0.07 | **O-O-O** | +0.94 | +0.94 |
| 93 | 1. d4 f5 2. Bf4 Nf6 3. e3 d6 4. Nf3 Nc6 5. c3 Qd7 6. Nbd2 h6 7. h3 e6 | Bd3 | -1.63 | **a4** | +0.24 | +0.31 |
| 94 | 1. d4 c5 2. c3 Qb6 3. e3 d5 4. Nf3 Nf6 5. Nbd2 Bf5 6. dxc5 Qxc5 7. c4 g6 8. cxd5 Nbd7 9. Qa4 Nxd5 10. e4 Nb4 11. Nb3 Nc2+ 12. Kd1 Qxf2 13. exf5 O-O-O 14. Bd2 Nb6 15. Qxa7 Ne3+ 16. Kc1 Nxf1 | Bf4 | -3.01 | **Kc2** | -1.02 | -1.02 |
| 95 | 1. d4 d6 2. Bf4 Bf5 3. e3 e5 4. dxe5 dxe5 5. Bxe5 Nc6 6. Nf3 Qxd1+ 7. Kxd1 O-O-O+ 8. Nbd2 Nf6 9. Bd3 Bxd3 10. cxd3 Rxd3 | Bxf6 | +0.32 | **Bd4** | +1.79 | +1.79 |
| 96 | 1. d4 d6 2. Bf4 Bf5 3. e3 e5 4. dxe5 dxe5 5. Bxe5 Qxd1+ 6. Kxd1 Nd7 7. Nf3 Ngf6 8. Nbd2 Nxe5 9. Nxe5 Bd6 10. Bd3 Bh3 11. Nec4 Bxg2 12. Rg1 Bh3 13. Nxd6+ cxd6 14. Rxg7 Ke7 15. Ke2 Be6 16. Nb3 Rag8 17. Rgg1 h5 18. f3 Bh3 19. Nd4 a5 20. Kf2 Rc8 | c3 | +3.05 | **Rg3** | +4.01 | +4.01 |
| 97 | 1. d4 Nf6 2. Bf4 d6 3. e3 Bg4 4. Nf3 Nh5 5. c3 e5 6. dxe5 Nd7 7. Bg3 Nxg3 8. hxg3 Nxe5 9. Nbd2 c6 10. Qa4 h5 11. Nxe5 dxe5 12. Be2 Be6 13. Rxh5 b5 14. Qc2 Rxh5 15. Bxh5 Qd7 16. Nf3 O-O-O 17. Nxe5 Qd5 18. f4 f6 19. Rd1 Qc5 20. Rxd8+ Kxd8 21. Qd2+ Kc7 22. Bg4 Qd5 | Qd4 | -1.31 | **Bxe6** | +0.36 | +0.36 |
| 98 | 1. d4 f5 2. Bf4 Nf6 3. e3 Ne4 4. Nf3 d6 5. c3 e5 6. dxe5 g5 7. Bg3 h5 8. exd6 Nc6 9. Nbd2 cxd6 10. h3 Nxg3 11. fxg3 Qe7 12. Bd3 g4 13. Nh4 Qe5 14. Kf2 Qf6 15. Rf1 d5 16. Kg1 Ne7 17. c4 Bd7 18. cxd5 O-O-O 19. Nxf5 Kb8 | hxg4 | +0.00 | **Ne4** | +1.72 | +1.72 |
| 99 | 1. d4 c6 2. Bf4 Qb6 3. b3 d6 4. e3 Qa5+ 5. c3 c5 6. Nf3 Nf6 7. Nbd2 Nd5 8. Bg3 Nc6 | Bd3 | -0.77 | **c4** | +0.47 | +0.51 |
| 100 | 1. d4 d6 2. Bf4 Bf5 3. e3 Nd7 4. Nf3 e6 5. c3 h6 6. Nbd2 g5 7. Bg3 Ne7 8. a4 a5 9. e4 Bh7 10. Bd3 f5 | Nxg5 | -1.73 | **exf5** | +0.54 | +0.54 |
| 101 | 1. d4 f5 2. Bf4 Nf6 3. e3 Ne4 4. Nf3 c5 5. c3 g6 6. Nbd2 d5 7. Nxe4 fxe4 8. Ne5 Qb6 9. Qb3 c4 | Bxc4 | +0.00 | **Qa4+** | +1.04 | +1.04 |
| 102 | 1. d4 f5 2. Bf4 c5 3. c3 Nf6 4. e3 cxd4 5. exd4 Qb6 6. Qb3 Nc6 7. Nf3 Qxb3 8. axb3 Nd5 9. Bg3 f4 10. Bc4 Ndb4 11. cxb4 fxg3 12. b5 gxf2+ 13. Kxf2 Nb4 14. Nbd2 e6 15. Be2 Be7 16. Nc4 Nd5 17. Ra4 O-O 18. Rha1 g5 19. Ne3 d6 20. g4 h5 | Rxa7 | -2.48 | **gxh5** | -0.96 | -0.97 |
| 103 | 1. d4 c6 2. Bf4 d6 3. e3 h6 4. Nf3 Qb6 5. Qc1 c5 6. c3 g5 7. Bg3 Bf5 8. Nbd2 Nf6 9. Nc4 Qc7 10. dxc5 Qxc5 11. Nd4 Bg6 12. f3 Nbd7 13. e4 g4 14. h3 gxf3 15. gxf3 a6 16. Qd2 h5 17. Bf2 Bh6 18. Be3 Bxe3 19. Nxe3 O-O-O | Bd3 | -1.37 | **Rg1** | -0.21 | -0.19 |
| 104 | 1. d4 c6 2. Bf4 d6 3. e3 Qc7 4. Nf3 Nf6 5. c3 Qb6 6. Nbd2 Qxb2 | e4 | -0.96 | **Rc1** | +0.15 | +0.15 |
| 105 | 1. d4 f5 2. Bf4 Nf6 3. e3 Ne4 4. Nf3 c5 5. c3 Qb6 6. Qb3 d6 7. Nbd2 Nxd2 8. Nxd2 g6 9. Bb5+ Bd7 10. a4 Bg7 | O-O | +2.82 | **Nc4** | +4.70 | +4.70 |
| 106 | 1. d4 f5 2. Bf4 Nf6 3. e3 Ne4 4. Nf3 d6 5. c3 a5 6. Nbd2 Nxd2 7. Nxd2 Nd7 8. Bd3 e5 9. Bg3 g6 | O-O | -0.01 | **Bxf5** | +2.33 | +2.33 |
| 107 | 1. d4 f5 2. Bf4 Nf6 3. e3 d5 4. Nf3 Nh5 5. Bg3 Nxg3 6. hxg3 Nd7 | c3 | +0.27 | **Ng5** | +2.05 | +2.05 |
| 108 | 1. d4 c6 2. Bf4 d5 3. e3 e6 4. Nf3 Bd6 5. Bg3 Qc7 6. c3 Nd7 7. Nbd2 e5 8. e4 exd4 | cxd4 | -0.31 | **e5** | +1.89 | +1.89 |
| 109 | 1. d4 c6 2. Bf4 Qb6 3. b3 d6 4. e3 Qa5+ 5. c3 e5 6. Bg3 h5 7. h3 Bf5 8. Nf3 e4 9. Nfd2 h4 10. b4 Qd8 11. Bh2 d5 12. c4 Bd6 13. Bxd6 Qxd6 14. b5 cxb5 15. cxd5 Qg6 16. Nc3 a6 17. Qb3 Nf6 | a4 | +0.71 | **Qa3** | +4.23 | +4.23 |
| 110 | 1. d4 c6 2. Bf4 Qb6 3. b3 d6 4. e3 Nf6 5. Nf3 Bf5 6. c3 Nh5 7. Bg3 Nd7 8. Nbd2 h6 | Bxd6 | -3.74 | **e4** | +0.07 | +0.07 |
| 111 | 1. d4 d6 2. Bf4 Bf5 3. e3 c5 4. Nf3 cxd4 5. exd4 Qb6 6. Qc1 Nf6 7. c3 h6 8. Nbd2 e6 9. Nc4 Qc7 10. Ne3 Bh7 11. h3 Be7 12. Qd1 Nc6 | Bd3 | -1.57 | **Bc4** | +0.06 | +0.12 |
| 112 | 1. d4 d6 2. Bf4 Bf5 3. e3 e6 4. Nf3 Be7 5. c3 a6 6. Nbd2 Nf6 7. Nh4 Bg4 8. Nhf3 Bf5 9. Nh4 Be4 10. Nxe4 Nxe4 11. Nf3 g5 12. Bg3 d5 13. Bd3 h5 | h3 | -1.50 | **O-O** | -0.26 | +0.13 |
| 113 | 1. d4 e6 2. Bf4 d6 3. e3 Be7 4. Nf3 h6 5. c3 Nd7 6. Nbd2 a5 7. Bd3 a4 | O-O | -0.52 | **h3** | +0.62 | +0.73 |
| 114 | 1. d4 g6 2. Bf4 c5 3. c3 Qb6 4. Qb3 cxd4 5. cxd4 Nc6 6. e3 Nf6 7. Nf3 Nd5 | Bg3 | +0.06 | **Qxd5** | +2.88 | +2.88 |
| 115 | 1. d4 f5 2. Bf4 d6 3. e3 c5 4. Nf3 cxd4 5. exd4 e6 | c3 | +0.63 | **Bb5+** | +2.35 | +2.35 |
| 116 | 1. d4 f5 2. Bf4 d6 3. e3 c5 4. Nf3 Nf6 5. c3 a6 6. Nbd2 Nc6 7. dxc5 e5 8. Bg3 e4 9. Nd4 Nxd4 10. exd4 dxc5 11. Nb3 Be6 12. Nxc5 Bd5 13. Be2 Qb6 | Qc1 | +0.53 | **b4** | +2.17 | +2.17 |
| 117 | 1. d4 d6 2. Bf4 Bf5 3. e3 Nd7 4. Nf3 e5 5. Bg3 c6 6. c3 h5 7. h3 Ne7 8. Nbd2 e4 9. Ng5 d5 10. h4 f6 11. Nh3 g6 12. c4 Bxh3 13. Rxh3 f5 14. Qb3 Qb6 15. a4 Qxb3 16. Nxb3 a5 17. c5 Kd8 18. Bf4 Bh6 19. Bg3 Rf8 20. Bf4 Bxf4 21. exf4 Kc7 22. Rc3 Rfb8 | Be2 | -3.05 | **O-O-O** | -1.82 | -1.82 |
| 118 | 1. d4 c5 2. c3 Qb6 3. e3 cxd4 4. exd4 d5 5. Bf4 e5 6. dxe5 Qxb2 | Nf3 | -1.61 | **Nd2** | +0.26 | +0.26 |
| 119 | 1. d4 d6 2. Bf4 Bf5 3. e3 c5 4. Nf3 cxd4 5. exd4 Qb6 6. Qc1 g6 7. c3 Bg7 8. Nbd2 Nc6 9. Nc4 Qd8 10. Qe3 Kf8 11. Bd3 b5 12. Bxf5 gxf5 13. Ncd2 Nf6 14. Qd3 Qd7 | O-O | -0.53 | **d5** | +1.08 | +1.08 |
| 120 | 1. d4 f5 2. Bf4 c5 3. c3 e6 4. e3 Qb6 5. Qb3 cxd4 6. exd4 Nf6 7. Nf3 Nd5 | Bg3 | -1.67 | **Bd2** | +0.58 | +0.58 |
| 121 | 1. d4 c6 2. Bf4 d6 3. e3 Qb6 4. Qc1 g5 5. Bg3 c5 6. Nf3 cxd4 7. exd4 g4 8. Nfd2 Qxd4 9. c3 Qf6 10. Na3 Bd7 11. Bd3 Qe6+ 12. Kf1 Nc6 13. Qc2 h5 14. h3 gxh3 15. Rxh3 Qh6 16. Rh4 e5 17. Nac4 Be7 18. Nf3 Bxh4 19. Bxh4 Nge7 | Rd1 | -2.26 | **b4** | -1.61 | -1.61 |
| 122 | 1. d4 f5 2. Bf4 d6 3. e3 e6 4. Nf3 Be7 5. c3 Bf6 6. Nbd2 Ne7 7. Bd3 e5 | Bg3 | -1.27 | **dxe5** | +0.08 | +0.08 |
| 123 | 1. d4 f5 2. Bf4 c5 3. c3 e6 4. e3 Be7 5. Nf3 a6 6. Nbd2 cxd4 7. exd4 Nf6 8. Bd3 Nd5 9. Bg3 f4 10. Ne5 g6 11. Qg4 Rg8 | Bxf4 | -1.48 | **Qh3** | +2.10 | +2.10 |
| 124 | 1. d4 d6 2. Bf4 Nc6 3. e3 Bf5 4. Nf3 e5 5. Bg3 exd4 6. exd4 Nf6 7. c3 g6 8. Nbd2 Nh5 9. d5 Ne7 10. Bh4 Bg7 11. Nd4 Bxd4 12. Qa4+ Qd7 13. Qxd4 O-O 14. f3 c5 | dxc6 | -1.86 | **Qc4** | -0.79 | -0.79 |
| 125 | 1. d4 f5 2. Bf4 d6 3. e3 c5 4. Nf3 Qb6 5. Qc1 Nf6 6. c3 h6 7. Nbd2 cxd4 8. exd4 g5 9. Nc4 Qc7 10. Bd2 Nc6 11. Qc2 e5 12. dxe5 dxe5 | h4 | -2.91 | **O-O-O** | -0.39 | -0.39 |
| 126 | 1. d4 c6 2. Bf4 d6 3. e3 Qc7 4. Nf3 Bf5 5. c3 Nd7 6. Nbd2 e5 7. Bg3 Be7 8. Nh4 Nh6 9. Nxf5 Nxf5 10. Bd3 Nxg3 11. hxg3 g6 12. f4 O-O-O 13. g4 exd4 14. exd4 d5 | O-O | -1.30 | **Qf3** | -0.46 | -0.45 |
| 127 | 1. d4 d6 2. Bf4 Bf5 3. e3 c5 4. Nf3 cxd4 5. exd4 e6 6. c3 Be7 7. Nbd2 g5 8. Bg3 g4 9. Ng1 d5 10. h3 Nf6 11. hxg4 Nxg4 12. Ngf3 h5 13. Nh4 Bh7 14. Qb3 b6 15. Nhf3 Bf5 16. Be2 Kf8 17. Nh4 Bh7 18. Nhf3 Bg6 | O-O | +0.00 | **Nh4** | +1.04 | +1.17 |
| 128 | 1. d4 c6 2. Bf4 d6 3. e3 h6 4. Nf3 Bf5 5. c3 Qb6 6. Qb3 Nd7 7. Nbd2 Ngf6 8. Nc4 Qc7 9. h3 b5 10. Ncd2 e5 11. Bg3 e4 12. Qc2 Be7 13. a4 bxa4 | Ba6 | -1.25 | **Nc4** | +0.11 | +0.11 |
| 129 | 1. d4 c6 2. Bf4 Qb6 3. b3 Nf6 4. e3 Ne4 5. Nf3 d5 6. c3 Bg4 7. Bd3 Nd7 | Nbd2 | -0.84 | **O-O** | -0.17 | +0.34 |
| 130 | 1. d4 c5 2. c3 Qb6 3. e3 cxd4 4. exd4 e6 5. Bf4 Qxb2 6. Nd2 Nc6 | Ngf3 | -1.58 | **Rc1** | -0.43 | -0.43 |
| 131 | 1. d4 g6 2. Bf4 c5 3. c3 d5 4. e3 Qb6 5. Qb3 cxd4 6. exd4 Bh6 7. Bg3 Nf6 8. Nf3 Qe6+ 9. Be2 O-O 10. Nbd2 Nh5 11. Ne5 Nc6 12. Bg4 Bxd2+ 13. Kxd2 Qf6 14. Bxh5 gxh5 15. Nf3 Bf5 16. Qxd5 Rac8 | Nh4 | -2.52 | **Qb5** | +0.62 | +0.62 |
| 132 | 1. d4 c6 2. Bf4 Qb6 3. b3 Nf6 4. e3 Ne4 5. Nf3 c5 6. c3 cxd4 7. exd4 Nc6 8. Bd3 Nf6 9. Nbd2 Nd5 10. Bg3 Nxc3 | Qc2 | -0.94 | **Qc1** | +0.32 | +0.32 |
| 133 | 1. d4 c6 2. Bf4 d6 3. e3 h6 4. Nf3 Bf5 5. c3 Qb6 6. Qb3 g5 7. Bg3 Bg7 8. Nbd2 Nf6 9. h3 Nbd7 10. Nc4 Qxb3 11. axb3 a5 | Rxa5 | -0.03 | **Bxd6** | +1.13 | +1.13 |
| 134 | 1. d4 c6 2. Bf4 Qb6 3. b3 c5 4. c3 e6 5. e3 Nf6 6. Nf3 cxd4 7. exd4 Bd6 8. Bg3 Be7 9. Nbd2 O-O 10. Bd3 Nh5 | O-O | +0.16 | **Ng5** | +1.74 | +1.74 |
| 135 | 1. d4 c5 2. c3 Qb6 3. e3 cxd4 4. exd4 d5 5. Bf4 e5 6. dxe5 Nc6 7. Nf3 Bc5 8. Qe2 Bf5 9. b4 Bxb4 10. cxb4 Nd4 11. Qb2 Nc2+ 12. Kd1 Nxa1 13. Be3 Qg6 14. Na3 Ne7 15. h4 O-O 16. Bc5 Bd3 17. Bxe7 Bxf1 18. Rxf1 Qd3+ 19. Nd2 Rfc8 20. b5 Rc7 21. Bd6 Rc3 22. Re1 Nc2 23. Nxc2 Rac8 | Nb4 | +4.04 | **Na3** | +5.62 | +5.62 |
| 136 | 1. d4 b6 2. Bf4 c5 3. c3 cxd4 4. cxd4 Nf6 5. e3 Ne4 6. Nf3 Bb7 7. Nbd2 Nxd2 8. Nxd2 Na6 9. Bd3 Bxg2 10. Bxa6 Bxh1 11. f3 Bg2 12. Qc2 e6 13. Ke2 Bh3 14. Qc3 Be7 | Bb7 | -1.44 | **Rg1** | -0.14 | -0.14 |
| 137 | 1. d4 f5 2. Bf4 d6 3. e3 e6 4. Nf3 Be7 5. c3 Bf6 6. Nbd2 Qe7 7. Bg3 g5 8. Bd3 e5 9. Qa4+ Bd7 10. Qb3 b6 11. dxe5 dxe5 12. Bc4 Nc6 13. Bxg8 g4 14. Bd5 gxf3 15. Qc4 fxg2 16. Bxg2 e4 17. Qa6 Ne5 | O-O-O | -3.75 | **Bf1** | -0.19 | -0.19 |
| 138 | 1. d4 c6 2. Bf4 Qb6 3. b3 Qa5+ 4. c3 c5 5. e3 cxd4 6. exd4 g6 7. Nf3 Bg7 8. Nbd2 Nf6 9. Bd3 Nd5 10. Bg3 Nxc3 11. Qc2 Nc6 12. Nc4 Nxd4 13. Nxd4 Qc5 14. Qxc3 d5 | O-O | -0.80 | **Rd1** | +3.87 | +3.87 |
| 139 | 1. d4 c5 2. c3 Qb6 3. e3 d6 4. Nf3 Bf5 5. Nbd2 cxd4 6. exd4 Qc7 7. d5 Nf6 8. Nd4 Bd7 | Bd3 | -0.47 | **Bc4** | +0.70 | +0.70 |
| 140 | 1. d4 f5 2. Bf4 d6 3. e3 c5 4. Nf3 cxd4 5. exd4 Qb6 6. Nc3 e6 7. Bb5+ Nc6 | O-O | +4.07 | **d5** | +5.51 | +5.51 |
| 141 | 1. d4 f5 2. Bf4 d6 3. e3 c5 4. Nf3 Qb6 5. Qc1 cxd4 6. exd4 e6 7. c3 h6 8. Bd3 g5 | Bg3 | -0.84 | **Be3** | +0.68 | +0.68 |
| 142 | 1. d4 c5 2. c3 Nf6 3. Bf4 d5 4. e3 Bf5 5. Nf3 Nbd7 6. Nbd2 e6 7. Ne5 cxd4 8. exd4 Nxe5 9. dxe5 Nd7 10. Nb3 g5 11. Bg3 Qb6 12. Qc1 Be7 13. Nd4 Bc5 | Qd2 | -1.05 | **Nxf5** | -0.01 | -0.01 |

A further 42 confirmed errors sat in lines that the repairs above removed (a parent position now teaches a different move). They are gone with those lines and stay on the regression list:

| Line | 2.0 taught | eval | Best | Best eval |
|---|---|---|---|---|
| 1. d4 d5 2. Bf4 Bg4 3. Nf3 c5 4. Ne5 Nf6 5. c3 Qb6 | Qb3 | +0.01 | Nxg4 | +1.38 |
| 1. d4 d5 2. Bf4 Bg4 3. Nf3 c5 4. Ne5 Bd7 5. c3 e6 6. e3 h5 | Bd3 | -1.40 | h3 | +0.71 |
| 1. d4 Nf6 2. Bf4 d6 3. e3 g6 4. Nf3 Bf5 5. c3 Ne4 6. Nbd2 a5 7. Bd3 Nxc3 8. Qc2 Bxd3 | Qxc3 | -1.87 | Qxd3 | -0.37 |
| 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 Bf5 5. Nf3 Nb4 6. Nh4 Nxc2+ 7. Kd2 Nxa1 8. Nxf5 g6 9. Nh4 exd4 | exd4 | -2.06 | Qa4+ | +0.04 |
| 1. d4 c6 2. Bf4 d5 3. e3 Bf5 4. Nf3 e6 5. c3 Qb6 6. Qb3 Nd7 7. Nbd2 h5 8. a4 Qxb3 9. Nxb3 f6 10. h4 Nh6 11. Na5 Nf7 12. Nxb7 a5 13. Nd2 e5 | Bg3 | -2.31 | e4 | -0.97 |
| 1. d4 d5 2. Bf4 Bf5 3. e3 c5 4. Nf3 Qb6 5. Nc3 e6 6. Nb5 Na6 7. c3 Be7 8. dxc5 Bxc5 9. b4 Be7 10. Qa4 Kf8 11. Be2 f6 12. Nfd4 g5 13. Bg3 Nh6 14. h4 e5 15. hxg5 exd4 16. Nxd4 fxg5 17. Be5 Rg8 | Nxf5 | +0.07 | f4 | +1.51 |
| 1. d4 d5 2. Bf4 Bg4 3. Nf3 c5 4. Ne5 Bd7 5. c3 e6 6. e3 h5 7. Bd3 g5 8. Qb3 Qc8 9. Bxg5 Nc6 10. Nxd7 Qxd7 11. Qa4 h4 12. Nd2 c4 13. Be2 f6 14. Bf4 e5 15. dxe5 fxe5 16. Bg5 Qg7 17. f4 Be7 | Nf3 | +0.31 | e4 | +2.11 |
| 1. d4 e6 2. Bf4 c5 3. c3 cxd4 4. cxd4 Nc6 5. e3 Nf6 6. Nf3 Nh5 7. Bg3 Nxg3 8. hxg3 d5 9. Nbd2 Bd7 10. Bd3 Qb6 11. Qb3 Nb4 12. Ne5 Nxd3+ 13. Qxd3 Ba4 14. Rxh7 Rxh7 15. Qxh7 Qxb2 16. Rb1 Qc3 17. Ke2 Bc2 | Rc1 | -6.08 | Qh5 | -3.46 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 Na5 | e3 | +0.22 | Nd2 | +1.35 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 cxd4 4. cxd4 e5 5. dxe5 f6 | Nf3 | +0.10 | exf6 | +1.36 |
| 1. d4 g6 2. Bf4 c5 3. c3 Bh6 4. Bg3 Nf6 5. e3 Nh5 6. Nf3 Qb6 | Qb3 | +0.32 | Bxb8 | +2.07 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 Na5 5. e3 g6 6. Nd2 Nf6 | Ngf3 | -0.58 | Be5 | +3.26 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 e5 5. Bg3 Na5 6. e3 d6 | Nf3 | -0.72 | b3 | +1.10 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 Na5 5. e3 Qxb2 6. Nd2 Nf6 7. e4 a6 | Ngf3 | +0.09 | Bc7 | +1.30 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 Qxb2 5. Nd2 Nd8 6. Ngf3 Qxc3 7. e4 Nf6 8. Rb1 Nxe4 9. Be5 Qa5 | Bd3 | -0.49 | Rb5 | +3.29 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 e5 5. Bg3 Qxb2 6. Nd2 Na5 7. e3 f6 8. Ngf3 Qxc3 9. Nxe5 fxe5 10. Qh5+ Kd8 11. Bxe5 Qc2 12. e4 d6 | Qg5+ | -2.92 | Qf3 | -0.12 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 e5 5. Bg3 Nce7 6. Nf3 e4 7. Nbd2 exf3 8. Nc4 Qf6 9. Be5 Qg6 10. exf3 Kd8 11. g4 Nh6 12. Bg3 Qg5 | Bd3 | +1.15 | d6 | +3.08 |
| 1. d4 f5 2. Bf4 d6 3. e3 c5 4. Nf3 Qb6 5. Qc1 Nf6 6. c3 h6 7. Nbd2 cxd4 8. exd4 g5 9. Nc4 Qc7 10. Bd2 Nc6 11. Qc2 e5 12. dxe5 dxe5 13. h4 g4 | Nfxe5 | -5.02 | Nh2 | -2.85 |
| 1. d4 d5 2. Bf4 Bg4 3. Nf3 c5 4. Ne5 Bd7 5. c3 f6 6. Nxd7 Nxd7 7. e3 Qb6 8. Qb3 e5 9. Bg3 Qxb3 10. axb3 cxd4 11. exd4 exd4 12. cxd4 Bb4+ 13. Nd2 Ne7 14. Bd3 Nf8 15. Ke2 Ne6 | Ke3 | -2.65 | Nf3 | -1.19 |
| 1. d4 e6 2. Bf4 c5 3. c3 cxd4 4. cxd4 Qb6 5. Qc1 Bb4+ 6. Nd2 Bxd2+ 7. Qxd2 Nf6 8. e3 d5 9. Nf3 Ne4 10. Qc2 Bd7 11. Bd3 Na6 12. a3 Qa5+ 13. Ke2 O-O 14. Qb3 Bc6 15. Rhc1 f6 16. Rxc6 bxc6 | Bxe4 | -1.43 | Rc1 | -0.08 |
| 1. d4 d6 2. Bf4 Nc6 3. e3 Bf5 4. Nf3 e5 5. Bg3 exd4 6. exd4 Nf6 7. c3 g6 8. Nbd2 Nh5 9. d5 Ne7 10. Bh4 Bg7 11. Nd4 Bxd4 12. Qa4+ Qd7 13. Qxd4 O-O 14. f3 c5 15. dxc6 Nxc6 16. Qa4 Rfe8+ 17. Kd1 Re5 | Bb5 | -3.57 | g4 | -1.54 |
| 1. d4 f5 2. Bf4 d6 3. e3 c5 4. Nf3 Qb6 5. Qc1 Nf6 6. c3 h6 7. Nbd2 cxd4 8. exd4 g5 9. Nc4 Qc7 10. Bd2 Nc6 11. Qc2 e5 12. dxe5 dxe5 13. h4 g4 14. Nfxe5 Nxe5 15. Nxe5 Qxe5+ 16. Be2 Kf7 17. Be3 Be6 | Bd3 | -7.82 | O-O | -4.86 |
| 1. d4 c5 2. c3 Qb6 3. e3 d5 4. Nf3 Nf6 5. Nbd2 Bf5 6. dxc5 Qxc5 7. c4 g6 8. cxd5 Nbd7 9. Qa4 Nxd5 10. e4 Nb4 11. Nb3 Nc2+ 12. Kd1 Qxf2 13. exf5 O-O-O 14. Bd2 Nb6 15. Qxa7 Ne3+ 16. Kc1 Nxf1 17. Bf4 Bg7 | Nbd2 | -6.55 | Qb8+ | -3.89 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 cxd4 4. cxd4 Qb6 5. Qc1 Qxd4 6. Nf3 Qf6 7. Bg3 e5 8. e3 Bb4+ 9. Nc3 Nge7 10. a3 Bxc3+ 11. Qxc3 d6 12. Bd3 Bf5 13. Be2 Rc8 14. Qb3 O-O 15. h3 Be6 16. Qxb7 Nf5 17. Bh2 e4 18. Nd2 Qg5 | g4 | -2.02 | O-O | -0.86 |
| 1. d4 c5 2. c3 Qb6 3. e3 d5 4. Nf3 Nf6 5. Nbd2 Bf5 6. dxc5 Qxc5 7. c4 g6 8. cxd5 Nbd7 9. Qa4 Nxd5 10. e4 Nb4 11. Nb3 Nc2+ 12. Kd1 Qxf2 13. exf5 O-O-O 14. Bd2 Nb6 15. Qxa7 Ne3+ 16. Kc1 Nxf1 17. Bf4 Bg7 18. Nbd2 Nxd2 19. Qb8+ Kd7 20. Qxb7+ Ke8 21. Bxd2 Kf8 | Re1 | -5.87 | Rb1 | -4.73 |
| 1. d4 d6 2. Bf4 Nc6 3. e3 Bf5 4. Nf3 e5 5. Bg3 exd4 6. exd4 Nf6 7. c3 g6 8. Nbd2 Nh5 9. d5 Ne7 10. Bh4 Bg7 11. Nd4 Bxd4 12. Qa4+ Qd7 13. Qxd4 O-O 14. f3 c5 15. dxc6 Nxc6 16. Qa4 Rfe8+ 17. Kd1 Re5 18. Bb5 g5 19. Bxg5 Bg6 20. Bh4 Qe6 21. g4 Nf6 22. Bxf6 Qxf6 | Bxc6 | -3.21 | f4 | -0.90 |
| 1. d4 d5 2. Bf4 Nc6 3. e3 a6 4. Nf3 e5 5. dxe5 f6 6. c3 fxe5 7. Nxe5 Bd6 8. Qh5+ g6 9. Nxg6 Nf6 10. Qh6 Rg8 11. Bxd6 Qxd6 12. Nf4 Bf5 13. Nd2 O-O-O 14. Bd3 Bxd3 15. Nxd3 d4 16. Qh3+ Kb8 17. exd4 Rge8+ 18. Kd1 Nxd4 19. cxd4 Qxd4 20. Re1 Ng4 21. Re2 Nxf2+ 22. Rxf2 Re3 23. Qh6 Qxd3 | Rc1 | -2.23 | Qh4 | +0.00 |
| 1. d4 d6 2. Bf4 Bf5 3. e3 Nd7 4. Nf3 e5 5. Bg3 c6 6. c3 h5 7. h3 Ne7 8. Nbd2 e4 9. Ng5 d5 10. h4 f6 11. Nh3 g6 12. c4 Bxh3 13. Rxh3 f5 14. Qb3 Qb6 15. a4 Qxb3 16. Nxb3 a5 17. c5 Kd8 18. Bf4 Bh6 19. Bg3 Rf8 20. Bf4 Bxf4 21. exf4 Kc7 22. Rc3 Rfb8 23. Be2 b6 | Rac1 | -4.62 | cxb6+ | -3.26 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 cxd4 4. cxd4 e5 5. dxe5 Qb6 6. Qc1 f6 | Nf3 | -0.06 | exf6 | +1.02 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 cxd4 4. cxd4 e5 5. dxe5 Qb6 6. Qc1 Qa5+ | Nd2 | +0.61 | Nc3 | +1.68 |
| 1. d4 g6 2. Bf4 c5 3. c3 Bh6 4. Bg3 Nf6 5. e3 Nh5 6. Nf3 Nxg3 7. hxg3 Bf8 | Nbd2 | -0.01 | Ng5 | +1.32 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Nf6 4. e3 cxd4 5. exd4 Ne4 6. Nf3 d5 7. Nbd2 Bg4 | Bd3 | +0.21 | Nxe4 | +1.71 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 Na5 5. e3 e5 6. Bxe5 d6 7. Bf4 Nf6 | Nd2 | +0.30 | b3 | +2.18 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 Qxb2 5. Nd2 Na5 6. Ngf3 d6 7. e4 Nf6 | e5 | -0.95 | Rb1 | +1.99 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 cxd4 4. cxd4 Qb6 5. Qc1 Qxd4 6. Nf3 Qf6 7. Bg3 d5 8. Nc3 e6 | e4 | -0.26 | Nb5 | +1.07 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Nf6 4. e3 cxd4 5. exd4 Nd5 6. Bg3 Qb6 7. Qb3 d6 8. Nf3 a6 | Nbd2 | +0.40 | Qxd5 | +1.74 |
| 1. d4 c5 2. c3 Qb6 3. e3 cxd4 4. exd4 e6 5. Bf4 Qxb2 6. Nd2 Nc6 7. Ngf3 Qxc3 8. Be2 Nf6 | O-O | -2.68 | Rc1 | -1.35 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 Qxb2 5. Nd2 Na5 6. Ngf3 d6 7. e4 Nf6 8. e5 Nxd5 9. Rb1 Qa3 10. Bb5+ Kd8 | Nc4 | -3.01 | exd6 | -0.86 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 cxd4 4. cxd4 e5 5. dxe5 Bb4+ 6. Nd2 d6 7. Nf3 dxe5 8. Nxe5 Qf6 9. Nxc6 bxc6 10. g3 Qxb2 11. Bg2 Bxd2+ 12. Bxd2 Ne7 | e3 | +0.23 | O-O | +1.49 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 Qxb2 5. Nd2 Na5 6. Ngf3 d6 7. e4 Nf6 8. e5 Nxd5 9. Rb1 Qa3 10. Bb5+ Kd8 11. Nc4 Nxc4 12. Qxd5 Qxc3+ 13. Ke2 Qc2+ 14. Nd2 Nb6 15. Qf3 Qf5 | Ne4 | -5.52 | Rhd1 | -3.01 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 Qxb2 5. Nd2 Na5 6. Ngf3 d6 7. e4 Nf6 8. e5 Nxd5 9. Rb1 Qa3 10. Bb5+ Kd8 11. Nc4 Nxc4 12. Qxd5 Qxc3+ 13. Ke2 Qc2+ 14. Nd2 Nb6 15. Qf3 Qf5 16. Ne4 Be6 17. Rhd1 Nd5 | g3 | -6.08 | Nxc5 | -2.34 |
| 1. d4 c5 2. c3 Nc6 3. Bf4 Qb6 4. d5 Na5 5. e3 e5 6. Bxe5 Qxb2 7. Nd2 f6 8. Rb1 Qxa2 9. Bc7 b6 10. Bd3 f5 | e4 | +2.38 | c4 | +3.96 |

The regrown lines were checked the same way: 2,264 new positions swept at 100k nodes, flags re-checked at 1.5M. These moves in regrown lines were fixed before release:

| Line | First regrown move | eval | Now | eval | Best |
|---|---|---|---|---|---|
| 1. d4 d5 2. Bf4 Bg4 3. Nf3 c5 4. Ne5 Nf6 5. Nxg4 Nxg4 | e3 | +0.66 | **e4** | +1.95 | +1.95 |
| 1. d4 c5 2. c3 Nc6 3. d5 Na5 4. Nf3 e6 5. e4 a6 | Nbd2 | +1.03 | **Bd3** | +2.11 | +2.11 |
| 1. d4 c5 2. c3 Nc6 3. d5 Na5 4. Nf3 Nf6 5. b4 Nc4 6. e4 b5 | Bd3 | +1.37 | **bxc5** | +2.51 | +2.51 |
| 1. d4 g6 2. Bf4 Bg7 3. e3 e6 4. Nf3 c5 5. Na3 a6 6. Nc4 d5 7. Nd6+ Kf8 | c3 | +1.56 | **Ne5** | +2.89 | +2.89 |
| 1. d4 c5 2. c3 Nc6 3. d5 Nb8 4. Bf4 Nf6 5. e3 g6 6. Nf3 b6 7. Bd3 d6 | Nbd2 | -0.30 | **O-O** | +0.65 | +0.74 |
| 1. d4 c5 2. c3 Nc6 3. d5 Nb8 4. Bf4 Qb6 5. Nf3 Nf6 6. Nbd2 Nxd5 7. Nc4 Qe6 | Bg3 | -0.73 | **Ng5** | +0.30 | +0.30 |
| 1. d4 c5 2. c3 Nc6 3. d5 Na5 4. Nf3 e5 5. Nxe5 Qe7 6. Bf4 g5 7. Bg3 Nh6 | Nd2 | +2.59 | **Nf3** | +3.68 | +3.68 |
| 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Nge7 6. Nf3 Nf5 7. Bh2 g5 8. d5 Nce7 | Nfd2 | -0.78 | **Nxg5** | +0.54 | +0.54 |
| 1. d4 c5 2. c3 Nc6 3. d5 Na5 4. Nf3 Qc7 5. e3 Nf6 6. b4 cxb4 7. cxb4 Nc4 8. Nc3 Nxe3 | Qd3 | -2.89 | **Nb5** | +2.56 | +2.56 |
| 1. d4 c5 2. c3 Nc6 3. d5 Na5 4. Nf3 e5 5. Nxe5 Nf6 6. Bf4 Nh5 7. e3 g6 8. Nd2 Bg7 | Bd3 | +1.29 | **b4** | +2.96 | +2.96 |
| 1. d4 c5 2. c3 Nc6 3. d5 Ne5 4. e4 d6 5. Nd2 e6 6. f4 Ng6 7. dxe6 fxe6 8. Ngf3 Nxf4 9. Nc4 Ng6 | Bd3 | +0.00 | **h4** | +1.24 | +1.24 |
| 1. d4 c5 2. c3 Nc6 3. d5 Na5 4. Nf3 e6 5. e4 Nf6 6. Nbd2 exd5 7. e5 Ne4 8. Nb3 d4 9. Bd3 d5 10. exd6 Nxd6 | Bf4 | -1.05 | **O-O** | +0.77 | +1.01 |
| 1. d4 g6 2. Bf4 Bg7 3. e3 e6 4. Nf3 c5 5. Na3 Nf6 6. Nb5 Nd5 7. Nd6+ Ke7 8. Bg3 Qa5+ 9. c3 cxd4 10. exd4 Bh6 11. Bd3 Nf4 | O-O | +2.88 | **Ne5** | +5.06 | +5.06 |
| 1. d4 f5 2. Bf4 c5 3. c3 cxd4 4. cxd4 Qb6 5. Qb3 Qxb3 6. axb3 Nc6 7. e3 Nb4 8. Kd2 Nf6 9. Nf3 Ne4+ 10. Ke2 b6 11. Nfd2 Ba6+ | Nc4 | -1.44 | **Rxa6** | +0.14 | +0.14 |
| 1. d4 d5 2. Bf4 Nf6 3. e3 Bf5 4. Nf3 c6 5. c3 e6 6. Nbd2 Nbd7 7. Nh4 Bg4 8. Qb3 e5 9. Bg3 exd4 10. cxd4 Qa5 11. Bd3 Bb4 12. Qc2 c5 | Bf5 | -3.19 | **a3** | -0.27 | -0.27 |
| 1. d4 c5 2. c3 Nc6 3. d5 Nb8 4. Bf4 g6 5. e3 Qb6 6. Qb3 Qxb3 7. axb3 Nf6 8. d6 Nc6 9. Nf3 Nh5 10. Na3 Nxf4 11. exf4 Rb8 12. Bd3 e6 13. Nc4 f6 | O-O | -2.11 | **h4** | -0.09 | -0.09 |
| 1. d4 c5 2. c3 Nc6 3. d5 Ne5 4. e4 Qc7 5. f4 Ng6 6. h4 e6 7. h5 Nxf4 8. Qf3 g5 9. g3 Nxd5 10. exd5 h6 11. Rh2 Bg7 12. Na3 d6 13. Nb5 Qb8 | Nh3 | +2.08 | **dxe6** | +3.13 | +3.13 |
| 1. d4 f5 2. Bf4 d6 3. e3 c5 4. Nf3 Nf6 5. c3 a6 6. Nbd2 Nc6 7. dxc5 e5 8. Bg3 e4 9. Nd4 Nxd4 10. exd4 dxc5 11. Nb3 Be6 12. Nxc5 Bd5 13. Be2 Qb6 14. b4 a5 | O-O | +1.14 | **a3** | +2.62 | +2.62 |
| 1. d4 c6 2. Bf4 d6 3. e3 h6 4. Nf3 Qb6 5. Qc1 c5 6. c3 g5 7. Bg3 Bf5 8. Nbd2 Nf6 9. Nc4 Qc7 10. dxc5 Qxc5 11. Nd4 Bg6 12. f3 Nbd7 13. e4 g4 14. h3 gxf3 15. gxf3 a6 16. Qd2 h5 17. Bf2 Bh6 18. Be3 Bxe3 19. Nxe3 O-O-O 20. Rg1 Ne5 | b4 | -4.68 | **O-O-O** | -0.19 | -0.19 |
| 1. d4 d5 2. Bf4 Bf5 3. e3 e6 4. Nf3 c5 5. c3 c4 6. Nbd2 Nc6 7. b3 Qa5 8. bxc4 Qxc3 9. Rc1 Qb2 10. c5 h6 11. g4 Bh7 12. h4 Nf6 13. g5 Nd7 14. a3 Be7 15. Be2 e5 16. Bxe5 Ndxe5 17. Nxe5 Nxe5 18. dxe5 Rc8 19. e6 Kf8 20. exf7 Rxc5 21. Rxc5 Bxc5 22. Qa4 Ke7 23. Bh5 b5 | Qa6 | +2.15 | **Qb3** | +4.39 | +4.39 |
| 1. d4 c5 2. c3 Nc6 3. d5 Ne5 4. e4 d6 5. Nd2 e6 6. f4 Ng6 7. dxe6 fxe6 8. Ngf3 Nxf4 9. Nc4 Ng6 10. h4 Be7 11. Bg5 Nf6 12. h5 Nxe4 | Bd3 | -0.36 | **hxg6** | +2.51 | +2.51 |
| 1. d4 e6 2. Bf4 Bd6 3. Bg3 Be7 4. e3 b6 5. Nf3 c5 6. d5 Nh6 | c3 | +0.66 | **Nc3** | +1.79 | +1.79 |

### 4. Setup moves no longer punished (`repertoire.json`)

In 2.0, playing these setup moves was marked wrong and Black's "refutation" was played on the board. At 1.5M nodes each costs less than half a pawn compared with the taught move. Now they get the gentle message "X is part of the setup, but Y comes first here."

| Line | Taught | No longer punished | Cost vs taught at 1.5M | 2.0 said it cost |
|---|---|---|---|---|
| 1. d4 d5 2. Bf4 Bf5 3. e3 a6 4. Nf3 c5 | Nbd2 | c3 | -0.14 | 1.0 pawns |
| 1. d4 Nf6 2. Bf4 g6 3. e3 Bg7 4. Nf3 Nh5 | Bg3 | Nbd2 | -0.23 | 0.9 pawns |
| 1. d4 f5 2. Bf4 c5 3. c3 Qb6 4. Qb3 cxd4 | cxd4 | e3 | -0.28 | 0.8 pawns |
| 1. d4 c5 2. c3 Nf6 3. Bf4 cxd4 4. cxd4 Qb6 | Qc1 | Nd2 | -0.49 | 0.8 pawns |
| 1. d4 c5 2. c3 Nf6 3. Bf4 Qb6 4. Qb3 Nh5 | Bg3 | e3 | -0.26 | 1.2 pawns |
| 1. d4 c5 2. c3 Qb6 3. e3 cxd4 4. exd4 e5 | Bd3 | Nf3 | -0.43 | 1.4 pawns |
| 1. d4 Nf6 2. Bf4 g6 3. e3 Bg7 4. Nf3 O-O 5. c3 Nh5 | Bg3 | Bd3 | 0.00 | 0.6 pawns |
| 1. d4 Nf6 2. Bf4 e6 3. e3 c5 4. Nf3 Qb6 5. Qc1 Nh5 | Bg3 | c3 | -0.37 | 0.5 pawns |
| 1. d4 Nf6 2. Bf4 d6 3. e3 Nbd7 4. Nf3 Nh5 5. Bg3 e5 | Nbd2 | c3 | +0.05 | 0.6 pawns |
| 1. d4 c6 2. Bf4 d6 3. e3 Nd7 4. Nf3 Qb6 5. Qc1 Ngf6 | Nbd2 | c3 | +0.05 | 1.1 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 Nf6 4. e3 g6 5. Nf3 Nh5 | Bg3 | c3 | -0.20 | 0.8 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 Nf6 4. e3 g6 5. Nf3 Nh5 | Bg3 | Nbd2 | -0.20 | 1.0 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 d5 4. e3 Nf6 5. Nf3 Nh5 | Bg3 | Nbd2 | -0.01 | 0.7 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 d5 4. e3 Bf5 5. Nf3 c5 | Nbd2 | c3 | -0.04 | 1.0 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 c5 4. c3 e6 5. e3 Bd6 | Bg3 | Nf3 | -0.32 | 1.1 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 c5 4. c3 e6 5. e3 Bd6 | Bg3 | Nd2 | -0.30 | 1.3 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 c5 4. c3 e6 5. e3 Bd6 | Bg3 | Bd3 | -0.38 | 1.5 pawns |
| 1. d4 f5 2. Bf4 c5 3. c3 Nf6 4. e3 Qb6 5. Qb3 Nh5 | Bg3 | Nd2 | -0.37 | 1.1 pawns |
| 1. d4 f5 2. Bf4 c5 3. c3 Nf6 4. e3 Qb6 5. Qb3 Nh5 | Bg3 | Bd3 | -0.40 | 1.1 pawns |
| 1. d4 f5 2. Bf4 c5 3. c3 e6 4. e3 Nc6 5. Nf3 Qb6 | Qb3 | Bd3 | -0.44 | 1.4 pawns |
| 1. d4 f5 2. Bf4 c5 3. c3 d5 4. e3 cxd4 5. exd4 Qb6 | Qb3 | Nd2 | -0.32 | 1.1 pawns |
| 1. d4 f5 2. Bf4 c5 3. c3 d5 4. e3 cxd4 5. exd4 Qb6 | Qb3 | Bd3 | -0.40 | 1.1 pawns |
| 1. d4 f5 2. Bf4 c5 3. c3 d5 4. e3 Nc6 5. Nf3 Qb6 | Qb3 | Bd3 | -0.10 | 1.3 pawns |
| 1. d4 b6 2. Bf4 c5 3. c3 Nf6 4. e3 g6 5. Nf3 Nh5 | Bg3 | Bd3 | -0.22 | 1.1 pawns |
| 1. d4 d5 2. Bf4 Nf6 3. e3 c5 4. Nf3 Qb6 5. Qc1 Bd7 6. c3 Nh5 | Bd3 | Nbd2 | +0.06 | 0.7 pawns |
| 1. d4 d5 2. Bf4 c5 3. c3 Qb6 4. Qb3 cxd4 5. cxd4 Qxd4 6. e3 Qc5 | Nd2 | Nf3 | +0.49 | 0.5 pawns |
| 1. d4 Nf6 2. Bf4 Nh5 3. Bg3 c5 4. c3 cxd4 5. cxd4 e6 6. e3 Qb6 | Qb3 | Nf3 | -0.24 | 1.2 pawns |
| 1. d4 Nf6 2. Bf4 Nh5 3. Bg3 c5 4. c3 cxd4 5. cxd4 e6 6. e3 Qb6 | Qb3 | Nd2 | -0.30 | 1.0 pawns |
| 1. d4 Nf6 2. Bf4 Nh5 3. Bg3 c5 4. c3 cxd4 5. cxd4 e6 6. e3 Qb6 | Qb3 | Bd3 | -0.46 | 1.3 pawns |
| 1. d4 g6 2. Bf4 c5 3. c3 Qb6 4. Qb3 cxd4 5. cxd4 Qxd4 6. e3 Qc5 | Nd2 | Nf3 | -0.17 | 1.2 pawns |
| 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Nge7 6. Nf3 Nf5 | Bh2 | Bd3 | +0.26 | 0.6 pawns |
| 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Nf6 6. Nf3 Ne4 | Bh2 | Bd3 | -0.48 | 0.6 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 d5 4. e3 g6 5. Nf3 Nf6 6. c3 Nh5 | Bg3 | Nbd2 | +0.14 | 0.8 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 d5 4. e3 g6 5. Nf3 Nf6 6. c3 Nh5 | Bg3 | Bd3 | -0.16 | 0.9 pawns |
| 1. d4 f5 2. Bf4 Nf6 3. e3 d5 4. Nf3 Nh5 5. Bg3 c6 6. c3 Nd7 | Bd3 | Nbd2 | -0.10 | 1.1 pawns |
| 1. d4 f5 2. Bf4 d6 3. e3 c5 4. Nf3 Nf6 5. c3 Qc7 6. Nbd2 e6 | Bb5+ | Bd3 | -0.28 | 1.2 pawns |
| 1. d4 c5 2. c3 Qb6 3. e3 d5 4. Nf3 cxd4 5. exd4 Nf6 6. Bf4 Qxb2 | Bd3 | Nbd2 | -0.41 | 0.8 pawns |
| 1. d4 d5 2. Bf4 Nf6 3. e3 c5 4. Nf3 Qb6 5. Qc1 Bd7 6. c3 e6 7. Nbd2 Nh5 | Bg3 | Bd3 | -0.20 | 0.6 pawns |
| 1. d4 d5 2. Bf4 c5 3. c3 Qb6 4. Qb3 cxd4 5. cxd4 Qxd4 6. e3 Qb6 7. Nf3 e6 | Bd3 | Nbd2 | -0.38 | 0.9 pawns |
| 1. d4 Nf6 2. Bf4 d6 3. e3 Nbd7 4. Nf3 Nh5 5. Bg3 e5 6. Nbd2 Nxg3 7. hxg3 Qe7 | Bd3 | c3 | +0.09 | 0.5 pawns |
| 1. d4 e6 2. Bf4 c5 3. c3 cxd4 4. cxd4 Nc6 5. e3 Nf6 6. Nf3 Nh5 7. Bg3 Qb6 | Qb3 | Nbd2 | -0.33 | 0.8 pawns |
| 1. d4 e6 2. Bf4 Bd6 3. Bg3 Bxg3 4. hxg3 c5 5. c3 cxd4 6. cxd4 Qb6 7. Qb3 Qxd4 | Nf3 | e3 | -0.20 | 0.7 pawns |
| 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Nge7 6. Nf3 exd4 7. exd4 Nf5 | Bd3 | c3 | -0.23 | 1.0 pawns |
| 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Nf6 6. Nf3 exd4 7. exd4 Ne4 | Bd3 | Nbd2 | -0.42 | 0.8 pawns |
| 1. d4 d6 2. Bf4 Bf5 3. e3 e5 4. dxe5 dxe5 5. Bxe5 Ne7 6. Nf3 Qxd1+ 7. Kxd1 Na6 | Bxa6 | c3 | -0.33 | 1.4 pawns |
| 1. d4 d6 2. Bf4 Bf5 3. e3 e5 4. dxe5 dxe5 5. Bxe5 Ne7 6. Nf3 Qxd1+ 7. Kxd1 Na6 | Bxa6 | Nbd2 | -0.22 | 1.3 pawns |
| 1. d4 d6 2. Bf4 Bf5 3. e3 e5 4. dxe5 dxe5 5. Bxe5 Ne7 6. Nf3 Qxd1+ 7. Kxd1 Na6 | Bxa6 | Bd3 | +0.08 | 1.2 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 Nf6 4. e3 g6 5. Nf3 Nh5 6. Bg3 Qa5+ 7. c3 d5 | Bd3 | Nbd2 | -0.05 | 1.0 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 d5 4. e3 g6 5. Nf3 Bg7 6. c3 Nf6 7. Nbd2 Nh5 | Bg3 | Bd3 | -0.06 | 0.8 pawns |
| 1. d4 f5 2. Bf4 c5 3. c3 cxd4 4. cxd4 Nf6 5. e3 Nc6 6. Nf3 Qb6 7. Qb3 d6 | Bd3 | Nbd2 | -0.23 | 0.8 pawns |
| 1. d4 c5 2. c3 Nf6 3. Bf4 cxd4 4. cxd4 d6 5. e3 Nc6 6. Nf3 Qa5+ 7. Nc3 Nd5 | Bg3 | Bd3 | -0.03 | 1.1 pawns |
| 1. d4 c5 2. c3 Qb6 3. e3 cxd4 4. exd4 e5 5. Bd3 Nc6 6. Nf3 exd4 7. cxd4 Nf6 | Nbd2 | Bf4 | -0.11 | 1.8 pawns |
| 1. d4 d5 2. Bf4 e6 3. e3 Bd6 4. Bg3 c5 5. Nf3 cxd4 6. exd4 Qb6 7. Qc1 Nf6 8. c3 Nh5 | Bxd6 | Nbd2 | -0.31 | 1.8 pawns |
| 1. d4 d5 2. Bf4 e6 3. e3 Bd6 4. Bg3 c5 5. Nf3 cxd4 6. exd4 Qb6 7. Qc1 Nf6 8. c3 Nh5 | Bxd6 | Bd3 | -0.33 | 1.7 pawns |
| 1. d4 d5 2. Bf4 c5 3. c3 cxd4 4. cxd4 Nc6 5. e3 Nf6 6. Nf3 Qb6 7. Qb3 Qxb3 8. axb3 e6 | Bd3 | Nbd2 | -0.30 | 0.7 pawns |
| 1. d4 d5 2. Bf4 c5 3. c3 cxd4 4. cxd4 Qb6 5. Qb3 Bd7 6. e3 Qxb3 7. axb3 a6 8. Nf3 Nc6 | Bd3 | Nbd2 | -0.45 | 0.7 pawns |
| 1. d4 e6 2. Bf4 d6 3. e3 h6 4. Nf3 g5 5. Bg3 Bg7 6. c3 f5 7. Nbd2 Nc6 8. Bd3 e5 | Qb3 | O-O | -0.19 | 0.5 pawns |
| 1. d4 e6 2. Bf4 Bd6 3. Bg3 Bxg3 4. hxg3 c5 5. c3 cxd4 6. cxd4 Qb6 7. Qb3 Qxd4 8. Nf3 Qc5 | Nc3 | Nbd2 | -0.40 | 0.9 pawns |
| 1. d4 g6 2. Bf4 c5 3. c3 Qb6 4. Qb3 Qxb3 5. axb3 cxd4 6. cxd4 Nc6 7. e3 Bg7 8. Nf3 d6 | Bd3 | Nbd2 | -0.29 | 0.6 pawns |
| 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Nf6 6. Nf3 Ne4 7. Bh2 exd4 8. exd4 d5 | Nbd2 | c3 | -0.15 | 0.6 pawns |
| 1. d4 c5 2. c3 Nf6 3. Bf4 cxd4 4. cxd4 d6 5. e3 Qb6 6. Qb3 Nc6 7. Nf3 Qxb3 8. axb3 Bd7 | Bd3 | Nbd2 | -0.36 | 0.6 pawns |
| 1. d4 d5 2. Bf4 Nf6 3. e3 e6 4. Nf3 Bd6 5. Bg3 Ne4 6. c3 O-O 7. Nbd2 f5 8. Bd3 Nxg3 9. hxg3 Nd7 | Qe2 | O-O | -0.42 | 0.8 pawns |
| 1. d4 d5 2. Bf4 Nf6 3. e3 e6 4. Nf3 Nh5 5. Bg3 c5 6. c3 Nxg3 7. hxg3 g6 8. Nbd2 Nc6 9. Bd3 Qb6 | Qc1 | O-O | -0.41 | 0.5 pawns |
| 1. d4 d5 2. Bf4 Nf6 3. e3 e6 4. Nf3 Nh5 5. Bg3 c5 6. c3 Qb6 7. Qb3 Nxg3 8. hxg3 Bd7 9. Nbd2 Bc6 | dxc5 | Bd3 | -0.28 | 0.7 pawns |
| 1. d4 d5 2. Bf4 Bg4 3. Nf3 Bxf3 4. gxf3 c5 5. c3 Qb6 6. Qb3 Qxb3 7. axb3 cxd4 8. cxd4 Nc6 9. e3 e6 | Bd3 | Nd2 | -0.24 | 0.6 pawns |
| 1. d4 Nf6 2. Bf4 e6 3. e3 c5 4. Nf3 cxd4 5. exd4 Nc6 6. c3 Be7 7. Nbd2 Nh5 8. Bg3 O-O 9. Bd3 f5 | d5 | O-O | -0.11 | 0.9 pawns |
| 1. d4 Nf6 2. Bf4 d6 3. e3 Bg4 4. Nf3 Nbd7 5. c3 Nh5 6. Bg3 e5 7. Nbd2 Nxg3 8. hxg3 c6 9. Bd3 Qe7 | Qb3 | O-O | -0.08 | 0.7 pawns |
| 1. d4 Nf6 2. Bf4 Nh5 3. Bg3 c5 4. c3 Nxg3 5. hxg3 cxd4 6. cxd4 Qb6 7. Qc1 Qa5+ 8. Nd2 Nc6 9. e3 e5 | Bd3 | Nf3 | +0.07 | 0.7 pawns |
| 1. d4 g6 2. Bf4 c5 3. c3 d5 4. e3 Nc6 5. Nf3 Bf5 6. Nbd2 cxd4 7. exd4 f6 8. Qb3 Qd7 9. c4 e6 | h3 | Bd3 | +0.05 | 0.5 pawns |
| 1. d4 d6 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Nge7 6. Nf3 Nf5 7. Bh2 exd4 8. exd4 Qe7+ 9. Be2 g5 | Nc3 | O-O | +0.34 | 0.5 pawns |
| 1. d4 c6 2. Bf4 d6 3. e3 Qb6 4. Qc1 g5 5. Bg3 c5 6. Nf3 cxd4 7. exd4 g4 8. Nfd2 Qxd4 9. c3 Qf6 | Na3 | Bd3 | -0.12 | 0.8 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 c5 4. c3 cxd4 5. cxd4 Nc6 6. e3 d6 7. Nf3 e5 8. Bg3 exd4 9. exd4 d5 | a3 | Nbd2 | -0.39 | 0.7 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 c5 4. c3 cxd4 5. cxd4 Nc6 6. e3 d6 7. Nf3 e5 8. Bg3 exd4 9. exd4 d5 | a3 | Bd3 | -0.10 | 0.6 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 c5 4. c3 cxd4 5. cxd4 Nc6 6. e3 d6 7. Nf3 Bg4 8. Nbd2 e5 9. Bg3 exd4 | exd4 | Bd3 | -0.31 | 0.5 pawns |
| 1. d4 f5 2. Bf4 c5 3. c3 cxd4 4. cxd4 Nf6 5. e3 Nc6 6. Nf3 e6 7. Nbd2 d6 8. Bd3 e5 9. Bg5 Be7 | Bc4 | O-O | -0.35 | 1.9 pawns |
| 1. d4 c5 2. c3 Nf6 3. Bf4 Qb6 4. Qb3 Qxb3 5. axb3 cxd4 6. cxd4 Nc6 7. e3 Nb4 8. Kd1 b6 9. Nf3 Bb7 | Nfd2 | Nbd2 | -0.01 | 0.5 pawns |
| 1. d4 c5 2. c3 Qb6 3. e3 d5 4. Nf3 cxd4 5. exd4 Bf5 6. Bf4 Qxb2 7. Nbd2 Nf6 8. Rc1 e6 9. Nb3 Nc6 | Bb5 | Bd3 | -0.35 | 0.8 pawns |
| 1. d4 d5 2. Bf4 Nf6 3. e3 Bf5 4. Nf3 e6 5. c3 Nh5 6. Bg3 c6 7. Nbd2 Nd7 8. Nh4 Bg6 9. Be2 Be7 10. Bxh5 Bxh4 | Bxh4 | O-O | -0.28 | 0.8 pawns |
| 1. d4 d5 2. Bf4 Nf6 3. e3 c5 4. Nf3 Qb6 5. Qc1 Nc6 6. c3 Nh5 7. dxc5 Qxc5 8. Nbd2 Nxf4 9. exf4 Bg4 10. Bd3 Qd6 | h3 | O-O | -0.16 | 0.7 pawns |
| 1. d4 f5 2. Bf4 c5 3. c3 cxd4 4. cxd4 Nf6 5. e3 Nc6 6. Nf3 Qb6 7. Qb3 Qxb3 8. axb3 Nb4 9. Ra4 Nbd5 10. Bg3 a6 | Bd3 | Nbd2 | +0.14 | 0.6 pawns |
| 1. d4 c5 2. c3 Qb6 3. e3 d5 4. Nf3 cxd4 5. exd4 Bf5 6. Bf4 Qxb2 7. Nbd2 Nf6 8. Rc1 e6 9. Nb3 Nc6 10. Bb5 a5 | Ne5 | O-O | -0.11 | 0.5 pawns |
| 1. d4 d5 2. Bf4 Bf5 3. e3 a6 4. Nf3 e6 5. c3 Bd6 6. Bg3 Nf6 7. Nbd2 Bxg3 8. hxg3 Nbd7 9. Nh4 h5 10. Nxf5 exf5 11. Bd3 g6 | c4 | O-O | -0.25 | 0.5 pawns |
| 1. d4 c6 2. Bf4 d6 3. e3 Qc7 4. Nf3 Bf5 5. c3 Nd7 6. Nbd2 e5 7. Bg3 Be7 8. Nh4 Nh6 9. Nxf5 Nxf5 10. Bd3 Nxg3 11. hxg3 g6 | f4 | O-O | -0.14 | 0.8 pawns |
| 1. d4 f5 2. Bf4 d6 3. e3 e6 4. Nf3 Be7 5. c3 Bf6 6. Nbd2 Qe7 7. Bg3 g5 8. Bd3 e5 9. Qa4+ Bd7 10. Qb3 b6 11. dxe5 dxe5 | Bc4 | O-O | -0.24 | 1.2 pawns |
| 1. d4 f5 2. Bf4 c5 3. c3 cxd4 4. cxd4 Nf6 5. e3 Nc6 6. Nf3 Qb6 7. Qb3 Qxb3 8. axb3 Nb4 9. Ra4 Nbd5 10. Bg3 a6 11. Bd3 d6 | O-O | Nbd2 | -0.35 | 0.6 pawns |
| 1. d4 d5 2. Bf4 Nf6 3. e3 e6 4. Nf3 Nh5 5. Bg3 c5 6. c3 Qb6 7. Qb3 Bd7 8. Nbd2 Nxg3 9. hxg3 Nc6 10. Bd3 c4 11. Qxb6 axb6 12. Bb1 b5 | e4 | O-O | -0.29 | 0.9 pawns |
| 1. d4 d5 2. Bf4 Bg4 3. Nf3 Bxf3 4. gxf3 Nc6 5. e3 e5 6. dxe5 Nge7 7. c3 g6 8. Bg5 Bg7 9. f4 h6 10. Bxe7 Nxe7 11. Nd2 f6 12. exf6 Bxf6 | Qg4 | Bd3 | -0.48 | 1.6 pawns |
| 1. d4 Nf6 2. Bf4 g6 3. e3 Nh5 4. Bg3 e6 5. Nf3 c5 6. c3 Be7 7. Nbd2 d5 8. Bd3 Nxg3 9. hxg3 Qb6 10. Qb3 c4 11. Qxb6 axb6 12. Bc2 b5 | a3 | O-O | -0.29 | 0.7 pawns |
| 1. d4 Nf6 2. Bf4 d6 3. e3 Nc6 4. Nf3 Bg4 5. c3 e5 6. Bg5 Be7 7. Nbd2 exd4 8. exd4 Nd5 9. Bc4 Nxc3 10. Qb3 O-O 11. Be3 d5 12. Bd3 Ne4 | Nxe4 | O-O | -0.27 | 0.5 pawns |
| 1. d4 c6 2. Bf4 d5 3. e3 Qb6 4. Qc1 Nd7 5. Nf3 Ngf6 6. c3 Nh5 7. Bg3 Nxg3 8. hxg3 e5 9. dxe5 g6 10. Nbd2 Bg7 11. Bd3 Nxe5 12. Nxe5 Bxe5 | a4 | O-O | +0.05 | 0.5 pawns |
| 1. d4 c6 2. Bf4 d6 3. e3 Qb6 4. Qc1 Bf5 5. Nf3 Nd7 6. c3 h6 7. Nbd2 d5 8. c4 g5 9. Bg3 g4 10. Nh4 Bh7 11. Be2 h5 12. h3 Ngf6 | Qc3 | O-O | +0.17 | 0.9 pawns |
| 1. d4 f5 2. Bf4 d6 3. e3 e6 4. Nf3 Be7 5. c3 Nc6 6. Nbd2 a5 7. Bd3 h5 8. h4 e5 9. Bg3 e4 10. Nxe4 fxe4 11. Bxe4 d5 12. Bg6+ Kf8 | a4 | O-O | -0.37 | 0.7 pawns |
| 1. d4 Nf6 2. Bf4 e6 3. e3 Bd6 4. Bg3 Ne4 5. Nf3 Be7 6. c3 d5 7. Nbd2 h5 8. Bd3 Nxd2 9. Nxd2 h4 10. Be5 f6 11. Bg6+ Kf8 12. Bf4 Nc6 13. Qf3 Bd7 | O-O-O | O-O | -0.09 | 1.1 pawns |
| 1. d4 e6 2. Bf4 c5 3. c3 Qb6 4. Qb3 Qxb3 5. axb3 Nf6 6. e3 cxd4 7. exd4 Be7 8. Nf3 d6 9. Nbd2 Nh5 10. Nc4 Nxf4 11. Nb6 Bd8 12. Nxa8 a6 13. g3 Ng6 | h4 | Bd3 | +0.39 | 1.3 pawns |
| 1. d4 e6 2. Bf4 c5 3. c3 Qb6 4. Qb3 cxd4 5. Qxb6 axb6 6. Nf3 dxc3 7. Nxc3 Bb4 8. e3 d6 9. Nd2 Nf6 10. Nc4 Ke7 11. Nxb6 Ra5 12. a3 Bxc3+ 13. bxc3 Rc5 | Na4 | Bd3 | -0.10 | 0.5 pawns |
| 1. d4 d6 2. Bf4 Bf5 3. e3 c5 4. Nf3 Qb6 5. Qc1 Nf6 6. c3 Nh5 7. Bg3 e6 8. Nbd2 Nxg3 9. hxg3 Be7 10. e4 Bg6 11. Bd3 cxd4 12. Nc4 Qc7 13. cxd4 Nc6 | Ne3 | O-O | +0.30 | 0.7 pawns |
| 1. d4 c6 2. Bf4 d5 3. e3 Bf5 4. Nf3 e6 5. c3 Qb6 6. Qb3 h6 7. Nbd2 Nd7 8. a4 g5 9. Bg3 Ngf6 10. h3 Ne4 11. Qxb6 axb6 12. Nxe4 Bxe4 13. Be2 b5 | b3 | O-O | -0.32 | 1.0 pawns |
| 1. d4 c5 2. c3 Qb6 3. e3 d5 4. Nf3 Nf6 5. Nbd2 Bf5 6. dxc5 Qxc5 7. c4 g6 8. cxd5 Nbd7 9. Qa4 Nxd5 10. e4 Nb4 11. Nb3 Nc2+ 12. Kd1 Qxf2 13. exf5 O-O-O | Bd2 | Bd3 | -0.05 | 1.5 pawns |
| 1. d4 Nf6 2. Bf4 d6 3. e3 Nc6 4. Nf3 Bf5 5. c3 h6 6. Nbd2 a6 7. e4 Nxe4 8. Nxe4 Bxe4 9. d5 e5 10. Bg3 Bxf3 11. gxf3 Ne7 12. f4 exf4 13. Qa4+ Qd7 14. Qxf4 h5 | Qb4 | Bd3 | +0.25 | 0.6 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 Nf6 4. e3 g6 5. Nf3 c5 6. c3 Bg7 7. Nbd2 Nd5 8. Bg3 Nxc3 9. Qc2 Nd5 10. Rc1 Nb4 11. Qxc5 Qxc5 12. Rxc5 N8a6 13. Bxa6 Nxa6 14. Rc3 d6 | a3 | O-O | +0.05 | 0.5 pawns |
| 1. d4 d5 2. Bf4 Bf5 3. e3 e6 4. Nf3 Bd6 5. Bg3 c5 6. c3 Bxg3 7. hxg3 Qb6 8. Qb3 Nd7 9. Nbd2 Ngf6 10. Nh4 Qc7 11. Nxf5 exf5 12. dxc5 O-O 13. Qc2 g6 14. b4 Rfc8 15. Bd3 b6 | Ba6 | O-O | -0.17 | 0.5 pawns |
| 1. d4 Nf6 2. Bf4 e6 3. e3 c5 4. Nf3 cxd4 5. exd4 Qb6 6. Qc1 Bd6 7. Bg3 Bxg3 8. hxg3 d5 9. c3 Nc6 10. Nbd2 e5 11. Nb3 e4 12. Ne5 Nxe5 13. dxe5 Ng4 14. Qd2 e3 15. fxe3 O-O | Bd3 | Qd4 | -0.40 | 0.5 pawns |
| 1. d4 Nf6 2. Bf4 d6 3. e3 Nc6 4. Nf3 Bf5 5. c3 g6 6. Nbd2 Rb8 7. e4 Nxe4 8. Nxe4 Bxe4 9. d5 e5 10. Bg3 Bxf3 11. Qxf3 Ne7 12. Bb5+ c6 13. dxc6 bxc6 14. Qf6 Rg8 15. Bc4 Rg7 | Qf3 | O-O | -0.41 | 0.9 pawns |
| 1. d4 g6 2. Bf4 Bg7 3. e3 d6 4. Nf3 Bf5 5. c3 Nd7 6. Nbd2 Ngf6 7. h3 e5 8. Bg3 Qe7 9. Bh4 h6 10. g4 Be6 11. c4 g5 12. Bg3 exd4 13. Nxd4 a5 14. Bd3 Nc5 15. Bf5 Nfd7 | Nxe6 | O-O | +0.30 | 0.5 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 d6 4. e3 Qa5+ 5. c3 e5 6. Bg3 h5 7. h3 e4 8. Nd2 Qxc3 9. a3 h4 10. Bh2 d5 11. b4 Qb2 12. Ne2 Nf6 13. Bc7 b6 14. Nf4 Rh6 15. Be2 g5 | Nh5 | O-O | +0.53 | 0.9 pawns |
| 1. d4 c6 2. Bf4 Qb6 3. b3 Nf6 4. e3 g6 5. Nf3 c5 6. c3 Bg7 7. Nbd2 Nd5 8. Bg3 Nxc3 9. Qc2 Nd5 10. Rc1 Nb4 11. Qxc5 Qxc5 12. Rxc5 N8a6 13. Bxa6 Nxa6 14. Rc3 d6 15. a3 Kd7 | Ke2 | O-O | -0.19 | 0.7 pawns |
| 1. d4 b6 2. Bf4 Bb7 3. e3 e6 4. Nf3 Nc6 5. c3 Bd6 6. Bg3 Bxg3 7. hxg3 f5 8. Nbd2 g5 9. Bd3 Qf6 10. a4 a5 11. Ne5 g4 12. Nxc6 Bxc6 13. e4 h5 14. Qe2 Ne7 15. Qe3 O-O-O 16. b4 axb4 | a5 | O-O | +0.39 | 1.0 pawns |
| 1. d4 g6 2. Bf4 Bg7 3. e3 d6 4. Nf3 Bf5 5. c3 Nd7 6. Nbd2 Ngf6 7. h3 e5 8. Bg3 Qe7 9. Bh4 h6 10. g4 Be6 11. c4 g5 12. Bg3 exd4 13. Nxd4 a5 14. Bd3 Nc5 15. Bf5 Nfd7 16. Nxe6 fxe6 17. Bg6+ Kd8 | Rb1 | O-O | +0.21 | 0.9 pawns |

### 5. Explanations (`repertoire.json`)

1,912 positions that 2.0 also teaches, with the same move, now have a corrected explanation. By kind:

| Kind | Positions | Why it was wrong |
|---|---|---|
| Castling called the end of a complete setup when it was not complete | 1,397 | d4, e3, c3, Nf3, Nbd2 and Bd3 were not all in place (or the dark-squared bishop was gone), so "the setup is complete" was false. |
| "Recapture" after a Black move that captured nothing there | 228 | Black's last move was not a capture on that square, so there was nothing to take back. |
| "Wins material" claims that were really trades | 95 | Material was counted after Black's capture, so taking back looked like winning, or a deeper engine line shows a plain trade. |
| "Support d4" with no pawn on d4 | 59 | There was no white pawn on d4 to support. |
| ...Qb6 explanations that did not fit the board | 8 | The axb3 / axb6 clauses need a pawn on a2 / a7, and "hitting b2" needs the queen really attacking a pawn on b2. |
| "Black traded on d4" when Black had not captured | 2 | Black's last move was not a capture on d4. |
| A queen or king move called "the next plan move" | 75 | The punished move was made by a different piece than the setup move (e.g. a queen from c1 to f4 is not Bf4), so it was not the plan move. |
| Setup wording for a move the setup piece did not make | 5 | The move was made by another piece (e.g. a queen or rook), so the setup explanation did not apply. |
| Explanation pointed at a "punished" setup move that is actually fine | 31 | That setup move costs less than half a pawn at 1.5M nodes and is no longer punished, so the explanation no longer cites it. |
| Capture wording re-derived from a deeper engine line | 12 | A 1.5M-node or depth-16 line changes how much material the capture really nets. |

Every distinct correction follows. The text was quoted verbatim, with the number of positions and one example line.

| Positions | 2.0 explanation | 2.1 explanation | Example |
|---|---|---|---|
| 1360 | “King safe, rook on f1. The setup is complete.” | “King safe, rook on f1. Castling is the goal of the setup, so this line ends here.” | 1. d4 d5 2. Bf4 Nc6 3. e3 Bf5 4. Nf3 Nb4 5. Bd3 e6 → **O-O** |
| 44 | “Recapture with dxe5. Take back first, then return to the plan.” | “dxe5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | 1. d4 d5 2. Bf4 Bg4 3. Nf3 Bxf3 4. gxf3 Nc6 5. e3 e5 → **dxe5** |
| 36 | “Castle queenside: king on c1, rook on d1. Your king leaves the center and your rook joins the game. The setup is complete.” | “Castle queenside: king on c1, rook on d1. Your king leaves the center and your rook joins the game. This line ends here.” | … 4. Nf3 O-O 5. c3 Ne4 6. Nbd2 Nxd2 7. Qxd2 f5 8. Bd3 g5 9. Bg3 d6 → **O-O-O** |
| 27 | “Support d4 with the c-pawn. This helps meet Black's ...c5 break without giving up the center.” | “c3 is part of the setup: it controls d4 and b4, keeping Black's pieces off those squares.” | 1. d4 d5 2. Bf4 Nc6 3. e3 a6 4. Nf3 e5 5. dxe5 h6 → **c3** |
| 19 | “Recapture with Nxe4. Take back first, then return to the plan.” | “Nxe4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 2. Bf4 Bf5 3. e3 c5 4. Nf3 c4 5. c3 a6 6. Nbd2 Nd7 7. Nh4 Be4 → **Nxe4** |
| 17 | “Recapture with Bxa6. Take back first, then return to the plan.” | “Bxa6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 2. Bf4 e6 3. e3 Be7 4. Nf3 O-O 5. c3 b6 6. Nbd2 c5 7. Bd3 Ba6 → **Bxa6** |
| 15 | “Support d4 with a pawn and give your pieces more room to develop.” | “e3 is part of the setup: it controls d4 and f4 and opens a path for your light-squared bishop.” | 1. d4 d5 2. Bf4 c5 3. c3 Qb6 4. Qb3 cxd4 5. cxd4 Qxd4 → **e3** |
| 12 | “Recapture with Nxe5. Take back first, then return to the plan.” | “Nxe5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | 1. d4 c6 2. Bf4 Qb6 3. b3 Nf6 4. e3 Qa5+ 5. c3 Ne4 6. Nf3 e5 → **Nxe5** |
| 10 | “Recapture with Bxd7+. Take back first, then return to the plan.” | “Bxd7+ simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 2. Bf4 d6 3. e3 c5 4. Nf3 Nf6 5. c3 Qc7 6. Nbd2 e6 7. Bb5+ Bd7 → **Bxd7+** |
| 8 | “Recapture with Bxd6. Take back first, then return to the plan.” | “Bxd6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | 1. d4 c5 2. c3 Qb6 3. e3 cxd4 4. exd4 e6 5. Bf4 Bd6 → **Bxd6** |
| 7 | “Recapture with dxe5. Take back first, then return to the plan.” | “dxe5 wins a pawn. Take what Black offers; the setup can wait a move.” | 1. d4 d5 2. Bf4 Nc6 3. e3 e5 → **dxe5** |
| 6 | “Black's queen is hitting b2, which your bishop stopped guarding when it left c1. Qb3 guards it and offers a queen trade: if Black takes, axb3 doubles your b-pawns but gives your rook a half-open a-file. If you take on b6 instead, axb6 doubles Black's b-pawns.” | “Black's queen is hitting b2, which your bishop stopped guarding when it left c1. Qb3 guards it and offers a queen trade: if Black takes, axb3 doubles your b-pawns but gives your rook a half-open a-file.” | 1. d4 f5 2. Bf4 d6 3. e3 c5 4. Nf3 a6 5. c3 Qb6 → **Qb3** |
| 5 | “Recapture with Nxd7. Take back first, then return to the plan.” | “Nxd7 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 3. e3 c5 4. Nf3 Qb6 5. Nc3 e6 6. Nb5 Na6 7. c3 Nf6 8. Ne5 Nd7 → **Nxd7** |
| 5 | “Recapture with dxc5. Take back first, then return to the plan.” | “dxc5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | 1. d4 d5 2. Bf4 Bf5 3. e3 a6 4. Nf3 h6 5. c3 e6 6. Nbd2 c5 → **dxc5** |
| 5 | “Recapture with hxg4. Take back first, then return to the plan.” | “hxg4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 3. e3 Qb6 4. Qc1 g5 5. Bg3 Bg7 6. Nf3 h5 7. h3 h4 8. Bh2 g4 → **hxg4** |
| 4 | “Qxb7 wins a pawn. Take what Black offers; the setup can wait a move.” | “Qxb7 first. You win back what Black just took over the next moves, instead of recapturing at once.” | 1. d4 c5 2. c3 Nf6 3. Bf4 Qb6 4. Qb3 d6 5. e3 Be6 6. dxc5 Qxc5 → **Qxb7** |
| 4 | “Recapture with Bxe5. Take back first, then return to the plan.” | “Bxe5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | 1. d4 d5 2. Bf4 Nc6 3. e3 a6 4. Nf3 Bg4 5. c3 e5 → **Bxe5** |
| 4 | “Recapture with Bxf4. Take back first, then return to the plan.” | “Bxf4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 3. c3 Nf6 4. e3 cxd4 5. exd4 d6 6. Nf3 Nd5 7. Bg3 Bh6 8. Nbd2 Nf4 → **Bxf4** |
| 4 | “Recapture with Bxf6. Take back first, then return to the plan.” | “Bxf6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 4. Nf3 Nh5 5. Bg3 c6 6. c3 Qb6 7. Qb3 Nd7 8. Nbd2 h6 9. Be5 Nhf6 → **Bxf6** |
| 4 | “Recapture with Nxg6. Take back first, then return to the plan.” | “Nxg6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 3. e3 c5 4. Nf3 Nc6 5. c3 cxd4 6. exd4 e6 7. Nbd2 Nge7 8. Nh4 Bg6 → **Nxg6** |
| 3 | “Qxb6 wins a pawn. Take what Black offers; the setup can wait a move.” | “Qxb6 first. You win back what Black just took over the next moves, instead of recapturing at once.” | 1. d4 e6 2. Bf4 c5 3. c3 Qb6 4. Qb3 cxd4 → **Qxb6** |
| 3 | “Recapture with Bxe4. Take back first, then return to the plan.” | “Bxe4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 5. e3 Qb6 6. Qb3 Qxb3 7. axb3 Nf6 8. Nf3 Bb4+ 9. Nbd2 d5 10. Bd3 Ne4 → **Bxe4** |
| 3 | “Recapture with Bxe5. Take back first, then return to the plan.” | “Bxe5 wins a pawn. Take what Black offers; the setup can wait a move.” | … 2. Bf4 Qb6 3. b3 Nf6 4. e3 Qa5+ 5. c3 Ne4 6. Nf3 Nxc3 7. Qd2 e5 → **Bxe5** |
| 3 | “Recapture with Nxe5. Take back first, then return to the plan.” | “Nxe5 wins a pawn. Take what Black offers; the setup can wait a move.” | … 4. Nf3 h6 5. c3 Bd6 6. Bg3 Nf6 7. Nbd2 O-O 8. Bd3 Bxg3 9. hxg3 e5 → **Nxe5** |
| 3 | “Recapture with cxb4. Take back first, then return to the plan.” | “cxb4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 5. exd4 Qb6 6. Qb3 Nc6 7. Nf3 Qxb3 8. axb3 Nd5 9. Bg3 f4 10. Bc4 Ndb4 → **cxb4** |
| 3 | “cxb6 wins a piece. Take what Black offers; the setup can wait a move.” | “cxb6 first. You win back what Black just took over the next moves, instead of recapturing at once.” | 1. d4 c5 2. c3 Nf6 3. Bf4 Qb6 4. Qb3 d6 5. e3 Be6 6. dxc5 Bxb3 → **cxb6** |
| 3 | “dxc6 wins the exchange. Take what Black offers; the setup can wait a move.” | “dxc6 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 4. Bg3 h5 5. h3 Bf5 6. Nf3 h4 7. Bh2 Nf6 8. c3 e4 9. d5 exf3 → **dxc6** |
| 2 | “Bxf5 wins a piece. Take what Black offers; the setup can wait a move.” | “Bxf5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 5. c3 Nh5 6. Bg3 c6 7. Nbd2 Nxg3 8. hxg3 h6 9. Ne5 Nd7 10. Bd3 Nxe5 → **Bxf5** |
| 2 | “Nxc4 wins a pawn. Take what Black offers; the setup can wait a move.” | “Nxc4 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 6. Qc2 g6 7. Nf3 Bf5 8. Qc1 Bg7 9. Nbd2 Nc6 10. h3 Nd7 11. e4 dxe4 → **Nxc4** |
| 2 | “Qxb7 wins a piece. Take what Black offers; the setup can wait a move.” | “Qxb7 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 3. e3 Bf5 4. Nf3 e6 5. c3 Bd6 6. Bg3 h6 7. Nbd2 a5 8. Qb3 a4 → **Qxb7** |
| 2 | “Recapture with Bxb5+. Take back first, then return to the plan.” | “Bxb5+ simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 2. c3 Qb6 3. e3 d5 4. Nf3 e6 5. Nbd2 Bd7 6. Bd3 cxd4 7. exd4 Bb5 → **Bxb5+** |
| 2 | “Recapture with Bxb5. Take back first, then return to the plan.” | “Bxb5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 14. g3 hxg3 15. Bxg3 Bh6 16. Be2 a5 17. a3 a4 18. Qc2 c5 19. Nf1 b5 → **Bxb5** |
| 2 | “Recapture with Bxe4. Take back first, then return to the plan.” | “Bxe4 wins a pawn. Take what Black offers; the setup can wait a move.” | … 10. Nxe4 Nxe4 11. d5 Nxf2 12. Kxf2 Ne5 13. Nxe5 dxe5 14. Qh5 Qf6+ 15. Ke2 e4 → **Bxe4** |
| 2 | “Recapture with Bxe7. Take back first, then return to the plan.” | “Bxe7 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 2. Bf4 Nf6 3. e3 Ne4 4. Nf3 e6 5. c3 g5 6. Bg3 g4 7. Bh4 Be7 → **Bxe7** |
| 2 | “Recapture with Nxc6. Take back first, then return to the plan.” | “Nxc6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 2. Bf4 Bg4 3. Nf3 c5 4. Ne5 h5 5. c3 cxd4 6. cxd4 Nf6 7. Nd2 Nc6 → **Nxc6** |
| 2 | “Recapture with Nxd5. Take back first, then return to the plan.” | “Nxd5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 6. Nf3 Nb4 7. Bd3 Qe7+ 8. Kd2 Be6 9. Nc3 g6 10. Kc1 O-O-O 11. a3 Nd5 → **Nxd5** |
| 2 | “Recapture with Qxc2. Take back first, then return to the plan.” | “Qxc2 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 4. Nf3 Bf5 5. Nbd2 cxd4 6. exd4 Nf6 7. Nc4 Qc6 8. Bf4 Qe4+ 9. Be3 Qc2 → **Qxc2** |
| 2 | “Recapture with dxe6. Take back first, then return to the plan.” | “dxe6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 12. Nxe4 Nxe4 13. f3 Nf6 14. e4 Na5 15. Be5 Nd7 16. exd5 Nxe5 17. dxe5 e6 → **dxe6** |
| 2 | “Recapture with exf4. Take back first, then return to the plan.” | “exf4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 7. Bd3 e5 8. Bg5 Qd7 9. d5 Nb8 10. Bc2 h6 11. Bh4 g5 12. Bg3 f4 → **exf4** |
| 2 | “Recapture with fxg3. Take back first, then return to the plan.” | “fxg3 wins a pawn. Take what Black offers; the setup can wait a move.” | … 6. c3 h5 7. h3 e4 8. Nfd2 h4 9. Bf4 Nh5 10. Bh2 Qg5 11. c4 Ng3 → **fxg3** |
| 2 | “Support d4 with a pawn and give your pieces more room to develop.” | “Ke3 brings your king to e3, adding protection to e4. Keep those pieces covered while you develop.” | … 13. Ke2 b5 14. Rhc1 a5 15. Ne1 e6 16. Nc2 Nxc2 17. Rxc2 g5 18. Bg3 Be7 → **Ke3** |
| 2 | “Support d4 with a pawn and give your pieces more room to develop.” | “Your queen is under attack, so move it first with Qe3. The plan resumes next move.” | … 7. Bf4 Bd6 8. Bg3 Bxg3 9. Qe2+ Ne7 10. hxg3 Nc6 11. Nf3 Bg4 12. Nbd2 Nxd4 → **Qe3** |
| 2 | “Support d4 with the c-pawn. This helps meet Black's ...c5 break without giving up the center.” | “Qxc3 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 6. c3 Bg7 7. Nbd2 cxd4 8. exd4 Nf6 9. Bd3 Nd5 10. Bg3 Nxc3 11. Qc2 Nc6 → **Qxc3** |
| 2 | “dxc5 wins a piece. Take what Black offers; the setup can wait a move.” | “dxc5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | 1. d4 d5 2. Bf4 Bf5 3. e3 a6 4. Nf3 c5 5. Nbd2 Qb6 6. Bd3 Bxd3 → **dxc5** |
| 2 | “dxe5 wins a piece. Take what Black offers; the setup can wait a move.” | “Recapture with dxe5. Take back first, then return to the plan.” | … 6. Bg3 c6 7. Nbd2 Nxg3 8. hxg3 h6 9. Ne5 Nd7 10. Bd3 Nxe5 11. Bxf5 exf5 → **dxe5** |
| 2 | “exd5 wins a pawn. Take what Black offers; the setup can wait a move.” | “exd5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 8. Qc2 Nh5 9. Bg3 Nxg3 10. hxg3 Qa5 11. a4 e5 12. e4 exd4 13. Nxd4 Bg7 → **exd5** |
| 2 | “hxg3 wins a piece. Take what Black offers; the setup can wait a move.” | “Recapture with hxg3. Take back first, then return to the plan.” | … 2. Bf4 Nh5 3. Bg3 c5 4. c3 e6 5. e3 Qb6 6. Qb3 Nxg3 7. Qxb6 axb6 → **hxg3** |
| 1 | “Black traded on d4. Recapture with a pawn so you keep a pawn in the center.” | “cxd4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 16. Qb3 Kc8 17. Qc2 e5 18. dxe5 Nxe5 19. Nxe5 fxe5 20. Qa4 Qe7 21. b4 d4 → **cxd4** |
| 1 | “Black traded on d4. Recapture with a pawn so you keep a pawn in the center.” | “exd4 wins a pawn. Take what Black offers; the setup can wait a move.” | … 5. hxg3 e5 6. Nf3 e4 7. Nfd2 d5 8. c4 c5 9. dxc5 Bg7 10. Nc3 d4 → **exd4** |
| 1 | “Black's queen is hitting b2, which your bishop stopped guarding when it left c1. Qb3 guards it and offers a queen trade: if Black takes, axb3 doubles your b-pawns but gives your rook a half-open a-file. If you take on b6 instead, axb6 doubles Black's b-pawns.” | “Black's queen is hitting b2, which your bishop stopped guarding when it left c1. Qb3 guards it and offers a queen trade.” | … 6. Nbd2 a5 7. a4 Nbd7 8. h3 e6 9. Nc4 Nb6 10. Bd3 Nxc4 11. Bxc4 Qb6 → **Qb3** |
| 1 | “Black's queen is hitting b2, which your bishop stopped guarding when it left c1. Qc1 defends quietly and keeps your queen on the board.” | “Qc1 hits the pawn on g5. Black has to respond, so you lose no time on the plan.” | … 6. Nbd2 e6 7. Ne5 cxd4 8. exd4 Nxe5 9. dxe5 Nd7 10. Nb3 g5 11. Bg3 Qb6 → **Qc1** |
| 1 | “Bxa4 wins a piece. Take what Black offers; the setup can wait a move.” | “Bxa4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 17. a3 a4 18. Qc2 c5 19. Nf1 b5 20. Bxb5 cxd4 21. exd4 Rb8 22. Qe2 Qd8 → **Bxa4** |
| 1 | “Bxa6 wins a piece. Take what Black offers; the setup can wait a move.” | “Bxa6 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 14. fxe4 Qxg5 15. exf5 Qxe3+ 16. Kd1 Be7 17. axb5 Ng3 18. bxc6 Nf6 19. Bxg3 hxg3 → **Bxa6** |
| 1 | “Bxa6 wins the exchange. Take what Black offers; the setup can wait a move.” | “Bxa6 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 11. Na3 Ra4 12. Nc4 e5 13. Bg3 Be6 14. b3 Ra6 15. Ng5 Ke7 16. Nxd6 Kxd6 → **Bxa6** |
| 1 | “Bxb5+ wins a pawn. Take what Black offers; the setup can wait a move.” | “Bxb5+ simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 12. h4 fxg3 13. hxg5 Nd5 14. gxh6 b5 15. Ne3 Rxh6 16. Rxh6 Bxh6 17. Nxd5 Qg7 → **Bxb5+** |
| 1 | “Bxb8 wins a pawn. Take what Black offers; the setup can wait a move.” | “Bxb8 first. You win back what Black just took over the next moves, instead of recapturing at once.” | 1. d4 Nf6 2. Bf4 Nh5 3. Bg3 c5 4. c3 Qb6 5. Qb3 cxd4 6. Qxb6 axb6 → **Bxb8** |
| 1 | “Bxb8 wins the exchange. Take what Black offers; the setup can wait a move.” | “Bxb8 wins a piece. Take what Black offers; the setup can wait a move.” | … 2. Bf4 d5 3. e3 Qb6 4. Qc1 Bg4 5. Nf3 c5 6. c3 Bxf3 7. dxc5 Qf6 → **Bxb8** |
| 1 | “Bxc6+ wins a piece. Take what Black offers; the setup can wait a move.” | “Bxc6+ first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 5. Bg3 g6 6. c3 Nxg3 7. hxg3 Bg7 8. Nbd2 e5 9. Bb5 e4 10. Ne5 Bxe5 → **Bxc6+** |
| 1 | “Bxe4 wins a pawn. Take what Black offers; the setup can wait a move.” | “Bxe4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 14. Be3 Nf6 15. h3 Bc6 16. g4 d5 17. Ne5 dxe4 18. g5 Nfd5 19. Nxc6 Nxc6 → **Bxe4** |
| 1 | “Bxf4 wins a pawn. Take what Black offers; the setup can wait a move.” | “Bxf4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 7. Nbd2 Qxb3 8. axb3 cxd4 9. exd4 Nd5 10. Bg3 f4 11. Bc4 Be6 12. Bxd5 Bxd5 → **Bxf4** |
| 1 | “Bxf5 wins a pawn. Take what Black offers; the setup can wait a move.” | “Bxf5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 4. cxd4 g6 5. e3 Bg7 6. Nf3 Qa5+ 7. Nbd2 d6 8. Bd3 Bf5 9. b4 Qxb4 → **Bxf5** |
| 1 | “Bxf5 wins a piece. Take what Black offers; the setup can wait a move.” | “Bxf5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 5. c3 h6 6. Nbd2 Qb6 7. Qb3 g5 8. Bg3 e6 9. Ne5 Nbd7 10. Bd3 Nxe5 → **Bxf5** |
| 1 | “Bxf6 wins a pawn. Take what Black offers; the setup can wait a move.” | “Bxf6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 3. e3 e5 4. dxe5 f6 5. Nf3 fxe5 6. Nxe5 Nxe5 7. Bxe5 Nf6 8. c3 Bd6 → **Bxf6** |
| 1 | “Bxf6 wins a piece. Take what Black offers; the setup can wait a move.” | “Bxf6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 6. Nbd2 Nbd7 7. Nh4 Bg4 8. Qc2 h6 9. h3 Bh5 10. g4 g5 11. Be5 gxh4 → **Bxf6** |
| 1 | “Bxg3 wins a pawn. Take what Black offers; the setup can wait a move.” | “Bxg3 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 13. f3 Nh5 14. fxe4 Qxg5 15. exf5 Qxe3+ 16. Kd1 Be7 17. axb5 Ng3 18. bxc6 Nf6 → **Bxg3** |
| 1 | “Bxg7 wins a pawn. Take what Black offers; the setup can wait a move.” | “Bxg7 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 6. exd4 Nc6 7. Nbd2 d6 8. Bd3 e5 9. dxe5 dxe5 10. Nxe5 Nxe5 11. Bxe5 Qxd3 → **Bxg7** |
| 1 | “Bxh3 wins a pawn. Take what Black offers; the setup can wait a move.” | “Bxh3 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 13. Ne5 Bc8 14. h3 gxh3 15. g3 Qh6 16. Qd1 Bg7 17. Qa4+ b5 18. Qxa7 Rb6 → **Bxh3** |
| 1 | “Bxh5+ wins the exchange. Take what Black offers; the setup can wait a move.” | “Bxh5+ simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 5. c3 g5 6. Bg3 h5 7. Nbd2 Rh6 8. Nxe4 fxe4 9. Ne5 d6 10. Be2 dxe5 → **Bxh5+** |
| 1 | “Bxh7+ wins a pawn. Take what Black offers; the setup can wait a move.” | “Bxh7+ first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 11. Bd3 e5 12. Nxe5 Nxe5 13. dxe5 Qxe5+ 14. Kf1 O-O 15. Nf3 Qc7 16. Qxd5 Nxd5 → **Bxh7+** |
| 1 | “Bxh7+ wins a piece. Take what Black offers; the setup can wait a move.” | “Bxh7+ first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 14. Qd1 c6 15. Bd3 Qg5 16. Bf1 Bf5 17. Nf3 Qf6 18. Bd3 Be4 19. Qc2 Bxf3 → **Bxh7+** |
| 1 | “Bxh7+ wins a piece. Take what Black offers; the setup can wait a move.” | “Bxh7+ wins a pawn. Take what Black offers; the setup can wait a move.” | … 16. exf5 Nc6 17. Bxb5 Nd8 18. Ra5 exf5 19. Bd3 f4 20. Be4 fxg3 21. hxg3 Nb6 → **Bxh7+** |
| 1 | “King safe, rook on f1. The setup is complete.” | “Rg1 brings your rook to g1, where it controls g2, d1, e1. Keep those squares covered as you finish developing.” | … 17. Qf5 Qxf5 18. exf5 Be7 19. Ke2 c6 20. Ke3 b5 21. Ke4 Kc7 22. Rhe1 Bf6 → **Rg1** |
| 1 | “Nxa5 wins a pawn. Take what Black offers; the setup can wait a move.” | “Nxa5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 16. Nc4 Be6 17. Nfd2 Bf7 18. b3 Bf8 19. Nf3 Bd5 20. Rcd1 a6 21. Ne1 Nb8 → **Nxa5** |
| 1 | “Nxb7 wins the exchange. Take what Black offers; the setup can wait a move.” | “Nxb7 wins a pawn. Take what Black offers; the setup can wait a move.” | … 15. Bxe4 dxe4 16. Ng5 Nf6 17. Nxe6 Qxd1+ 18. Rxd1 Kf7 19. Rd8 Rxd8 20. Nxd8+ Kg6 → **Nxb7** |
| 1 | “Nxc3 wins a pawn. Take what Black offers; the setup can wait a move.” | “Recapture with Nxc3. Take back first, then return to the plan.” | 1. d4 c5 2. c3 Nf6 3. Bf4 Qb6 4. Qb3 cxd4 5. Nf3 dxc3 6. Qxb6 axb6 → **Nxc3** |
| 1 | “Nxc4 wins a pawn. Take what Black offers; the setup can wait a move.” | “Nxc4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 4. Qc1 Nd7 5. Nf3 c5 6. c4 dxc4 7. Nbd2 Ngf6 8. Be2 cxd4 9. exd4 Nd5 → **Nxc4** |
| 1 | “Nxc4 wins the exchange. Take what Black offers; the setup can wait a move.” | “Nxc4 wins a piece. Take what Black offers; the setup can wait a move.” | … 6. Nbd2 Qb6 7. Qb3 c4 8. Qxb6 axb6 9. e4 dxe4 10. d5 exf3 11. dxc6 bxc6 → **Nxc4** |
| 1 | “Nxc5 wins a pawn. Take what Black offers; the setup can wait a move.” | “Nxc5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 6. Nbd2 Nc6 7. dxc5 e5 8. Bg3 e4 9. Nd4 Nxd4 10. exd4 dxc5 11. Nb3 Be6 → **Nxc5** |
| 1 | “Nxd4 wins a pawn. Take what Black offers; the setup can wait a move.” | “Nxd4 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 2. c3 Nf6 3. Bf4 Qb6 4. Qb3 cxd4 5. Nf3 Qxb3 6. axb3 Nd5 7. Bxb8 Rxb8 → **Nxd4** |
| 1 | “Nxd5 wins a piece. Take what Black offers; the setup can wait a move.” | “Nxd5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 11. Nc4 Qc7 12. h4 fxg3 13. hxg5 Nd5 14. gxh6 b5 15. Ne3 Rxh6 16. Rxh6 Bxh6 → **Nxd5** |
| 1 | “Nxd7 wins a pawn. Take what Black offers; the setup can wait a move.” | “Nxd7 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 10. Qa4+ Bd7 11. b5 e5 12. Nxe5 Bxc5 13. Bd3 axb5 14. Qc2 Bb6 15. Qxc7 Bxc7 → **Nxd7** |
| 1 | “Nxe4 wins a pawn. Take what Black offers; the setup can wait a move.” | “Nxe4 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 5. c3 e6 6. Nbd2 e5 7. Bg3 e4 8. h3 Bf5 9. Qc2 Be7 10. d5 Nxd5 → **Nxe4** |
| 1 | “Nxe4 wins a pawn. Take what Black offers; the setup can wait a move.” | “Recapture with Nxe4. Take back first, then return to the plan.” | … 8. Qc2 Nh5 9. Bg3 Bd7 10. Bh4 Nf6 11. e4 Be7 12. Be2 Nxe4 13. Bxe7 Nxe7 → **Nxe4** |
| 1 | “Nxe6 wins a pawn. Take what Black offers; the setup can wait a move.” | “Nxe6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 11. h4 h5 12. e6 fxe6 13. Nf3 hxg4 14. Bd3 Be4 15. Bxe4 dxe4 16. Ng5 Nf6 → **Nxe6** |
| 1 | “Nxf7 wins the exchange. Take what Black offers; the setup can wait a move.” | “Nxf7 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 9. Nfd2 b5 10. Rc1 Qb4 11. Bxd6 exd6 12. Rb1 Qa4 13. Nxd6+ Kd7 14. Qxa4 bxa4 → **Nxf7** |
| 1 | “Nxf8 wins the exchange. Take what Black offers; the setup can wait a move.” | “Nxf8 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 10. Qb3 Nf6 11. dxe5 dxe5 12. Ng5 Nd5 13. Rxh7 Rxh7 14. Nxh7 Nb6 15. Qc2 Qe6 → **Nxf8** |
| 1 | “Nxg7+ wins a pawn. Take what Black offers; the setup can wait a move.” | “Nxg7+ simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 9. dxe5 Nxe5 10. Ndf3 Nxd3+ 11. Qxd3 Be7 12. Bf4 Nf6 13. Nf5 Ne4 14. Be3 Qxb2 → **Nxg7+** |
| 1 | “Qxa8 wins the exchange. Take what Black offers; the setup can wait a move.” | “Qxa8 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 9. Bd3 Nxg3 10. hxg3 g4 11. Nd4 Nxe5 12. Bf5 c5 13. Qa4+ b5 14. Nxb5 axb5 → **Qxa8** |
| 1 | “Qxb6 wins a pawn. Take what Black offers; the setup can wait a move.” | “Qxb6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | 1. d4 g6 2. Bf4 c5 3. c3 Nf6 4. e3 Qb6 5. Qb3 Nh5 → **Qxb6** |
| 1 | “Qxb6 wins a piece. Take what Black offers; the setup can wait a move.” | “Qxb6 first. You win back what Black just took over the next moves, instead of recapturing at once.” | 1. d4 Nf6 2. Bf4 Nh5 3. Bg3 c5 4. c3 e6 5. e3 Qb6 6. Qb3 Nxg3 → **Qxb6** |
| 1 | “Qxb6 wins a piece. Take what Black offers; the setup can wait a move.” | “Qxb6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 2. Bf4 d6 3. e3 c5 4. Nf3 Nf6 5. c3 Qb6 6. Qb3 Nh5 7. Bg3 Nxg3 → **Qxb6** |
| 1 | “Qxb7 wins the exchange. Take what Black offers; the setup can wait a move.” | “Qxb7 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 11. Nxe4 Qd7 12. Bd3 Ncb4 13. cxb4 Nxb4 14. Qc3 Nxd3+ 15. Qxd3 d5 16. Qb3 Bxe4 → **Qxb7** |
| 1 | “Qxd3 wins a piece. Take what Black offers; the setup can wait a move.” | “Qxd3 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 8. Qb3 O-O-O 9. Nd4 Bg6 10. Be2 Nd3+ 11. Bxd3 Bxd3 12. c4 Nh5 13. Bxd6 Qxd6 → **Qxd3** |
| 1 | “Qxd3 wins the exchange. Take what Black offers; the setup can wait a move.” | “Recapture with Qxd3. Take back first, then return to the plan.” | … 10. Nb3 c5 11. c4 Rd8 12. cxd5 b5 13. Bc3 Nf6 14. Bd3 Bxd3 15. Bxf6 gxf6 → **Qxd3** |
| 1 | “Qxd7+ wins a piece. Take what Black offers; the setup can wait a move.” | “Qxd7+ wins the exchange. Take what Black offers; the setup can wait a move.” | … 16. Qa3 Ne7 17. Qd6 Qa5 18. bxc4 g5 19. Bg3 Qxc3 20. Bxh4 Rxh4 21. Rac1 bxc4 → **Qxd7+** |
| 1 | “Qxf4 wins a pawn. Take what Black offers; the setup can wait a move.” | “Qxf4 wins a piece. Take what Black offers; the setup can wait a move.” | … 8. d5 Nf6 9. Nd4 Bg4 10. f3 Nxd5 11. fxg4 Nxf4 12. Qa4+ Nd7 13. Nb5 Qb6 → **Qxf4** |
| 1 | “Qxh5 wins a piece. Take what Black offers; the setup can wait a move.” | “Qxh5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 3. e3 Nc6 4. Nf3 Bf5 5. c3 Nh5 6. Bg3 e6 7. Nbd2 Be7 8. Nh4 Bxh4 → **Qxh5** |
| 1 | “Qxh5+ wins a pawn. Take what Black offers; the setup can wait a move.” | “Qxh5+ simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 12. g3 c6 13. Ng2 Qb6 14. b3 Nh7 15. h4 f6 16. Bf4 g5 17. hxg5 fxg5 → **Qxh5+** |
| 1 | “Recapture with Bxb5. Take back first, then return to the plan.” | “Bxb5 wins a pawn. Take what Black offers; the setup can wait a move.” | … 17. Be2 c4 18. a5 Qc6 19. Bd1 Kd8 20. Ba4 Qa6 21. b3 Qxa5 22. Ba3 b5 → **Bxb5** |
| 1 | “Recapture with Bxb6. Take back first, then return to the plan.” | “Bxb6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 6. c4 dxc4 7. Nbd2 cxd4 8. exd4 Qc6 9. d5 Qa4 10. Bc7 Ngf6 11. Bxc4 Nb6 → **Bxb6** |
| 1 | “Recapture with Bxc4. Take back first, then return to the plan.” | “Bxc4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 13. Bc7 Ra7 14. h5 b5 15. Bxa5 Bc2 16. axb5 Bxb3 17. bxc6 Nb6 18. Bd3 Nc4 → **Bxc4** |
| 1 | “Recapture with Bxc6. Take back first, then return to the plan.” | “Bxc6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 14. Kb1 f6 15. c4 Bxf3 16. Qxf3 Bg5 17. Bxg5 fxg5 18. Be4 d5 19. Bxd5 c6 → **Bxc6** |
| 1 | “Recapture with Bxd5. Take back first, then return to the plan.” | “Bxd5 wins a pawn. Take what Black offers; the setup can wait a move.” | … 13. Bh4 Bh6+ 14. Kb1 f6 15. c4 Bxf3 16. Qxf3 Bg5 17. Bxg5 fxg5 18. Be4 d5 → **Bxd5** |
| 1 | “Recapture with Bxd7+. Take back first, then return to the plan.” | “Bxd7+ wins a piece. Take what Black offers; the setup can wait a move.” | … 4. e3 Bg7 5. Nf3 cxd4 6. exd4 Nf6 7. Nbd2 Nh5 8. Bg3 Nxg3 9. Bb5+ Bd7 → **Bxd7+** |
| 1 | “Recapture with Bxe3. Take back first, then return to the plan.” | “Bxe3 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 10. Nc3 O-O 11. Qb3 c5 12. Rd1 cxd4 13. exd4 Rc8 14. cxd5 Bxd5 15. Bc4 e3 → **Bxe3** |
| 1 | “Recapture with Bxf5. Take back first, then return to the plan.” | “Bxf5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 10. hxg3 Nc6 11. Nf3 Bg4 12. Nbd2 Nxd4 13. Qe3 Nxf3+ 14. gxf3 Qxe3+ 15. fxe3 Bf5 → **Bxf5** |
| 1 | “Recapture with Bxf5. Take back first, then return to the plan.” | “Bxf5 wins the exchange. Take what Black offers; the setup can wait a move.” | … 6. c3 Nh5 7. dxc5 Qxc5 8. Nbd2 Nxf4 9. exf4 Bg4 10. Bd3 Qd6 11. h3 Bf5 → **Bxf5** |
| 1 | “Recapture with Bxg3. Take back first, then return to the plan.” | “Bxg3 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 14. Nxb7 Nf5 15. Bd3 Rg8 16. Bc7 Rc8 17. Bh2 g4 18. hxg4 hxg4 19. Nd2 g3 → **Bxg3** |
| 1 | “Recapture with Bxg5. Take back first, then return to the plan.” | “Bxg5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 11. a3 Nd5 12. Nxd5 Bxd5 13. Bh4 Bh6+ 14. Kb1 f6 15. c4 Bxf3 16. Qxf3 Bg5 → **Bxg5** |
| 1 | “Recapture with Bxh2. Take back first, then return to the plan.” | “Bxh2 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 17. Bxc4 Bh4 18. Bh2 Qf6 19. e5 Qf3 20. exd6 cxd6 21. Bxd6 Qc6 22. Be5 h2 → **Bxh2** |
| 1 | “Recapture with Bxh6. Take back first, then return to the plan.” | “Bxh6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 8. Nf3 e6 9. Bd3 Nb4 10. Kd2 Nxd3 11. Kxd3 f6 12. Nc3 h5 13. h4 Nh6 → **Bxh6** |
| 1 | “Recapture with Ndxc4. Take back first, then return to the plan.” | “Ndxc4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 3. Bf4 d5 4. e3 Bf5 5. Nf3 Nbd7 6. Nbd2 e6 7. Ne5 Qb6 8. Qb3 c4 → **Ndxc4** |
| 1 | “Recapture with Nxb4. Take back first, then return to the plan.” | “Nxb4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 16. fxg3 Bxd2 17. Kxd2 fxe3+ 18. Kxe3 Nd5+ 19. Kd2 Rf2+ 20. Kd1 d6 21. Nc2 Ndb4 → **Nxb4** |
| 1 | “Recapture with Nxb5. Take back first, then return to the plan.” | “Nxb5 wins a pawn. Take what Black offers; the setup can wait a move.” | … 8. Nbd2 Nf5 9. Bd3 Nxg3 10. hxg3 g4 11. Nd4 Nxe5 12. Bf5 c5 13. Qa4+ b5 → **Nxb5** |
| 1 | “Recapture with Nxc2. Take back first, then return to the plan.” | “Nxc2 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 17. Bxe7 Bxf1 18. Rxf1 Qd3+ 19. Nd2 Rfc8 20. b5 Rc7 21. Bd6 Rc3 22. Re1 Nc2 → **Nxc2** |
| 1 | “Recapture with Nxd4. Take back first, then return to the plan.” | “Nxd4 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 4. dxe5 Bf5 5. Nf3 Bc5 6. c3 Nge7 7. Nbd2 h6 8. b4 Bb6 9. a4 d4 → **Nxd4** |
| 1 | “Recapture with Nxe4. Take back first, then return to the plan.” | “Nxe4 wins a pawn. Take what Black offers; the setup can wait a move.” | … 6. c3 e6 7. Nbd2 Ngf6 8. Nh4 Nd5 9. Nxf5 exf5 10. Bg3 Nxc3 11. Qc2 Ne4 → **Nxe4** |
| 1 | “Recapture with Nxf5. Take back first, then return to the plan.” | “Nxf5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 18. Qd2 d5 19. Ng3 Bg4 20. Rh4 Bxf3 21. gxf3 f6 22. f4 Ne6 23. Rg4 f5 → **Nxf5** |
| 1 | “Recapture with Nxf6+. Take back first, then return to the plan.” | “Nxf6+ simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 5. c3 a6 6. Nbd2 Nc6 7. e4 Bxe4 8. Nxe4 dxe4 9. Nd2 b5 10. Nxe4 Nf6 → **Nxf6+** |
| 1 | “Recapture with Nxf7. Take back first, then return to the plan.” | “Nxf7 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 7. Nbd2 Nd5 8. Bg3 Be7 9. Bd3 f4 10. Ne5 g6 11. Qg4 Nh6 12. Qh3 Nf7 → **Nxf7** |
| 1 | “Recapture with Nxg5. Take back first, then return to the plan.” | “Nxg5 wins a pawn. Take what Black offers; the setup can wait a move.” | … 2. Bf4 Nc6 3. e3 e5 4. Bg3 h5 5. h3 Nf6 6. Nf3 exd4 7. exd4 g5 → **Nxg5** |
| 1 | “Recapture with Nxg6. Take back first, then return to the plan.” | “Nxg6 wins a pawn. Take what Black offers; the setup can wait a move.” | … 3. e3 a6 4. Nf3 e5 5. dxe5 f6 6. c3 fxe5 7. Nxe5 Bd6 8. Qh5+ g6 → **Nxg6** |
| 1 | “Recapture with Qxa5. Take back first, then return to the plan.” | “Qxa5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 6. exd4 h6 7. c4 e6 8. c5 Qc7 9. Qa4+ Nc6 10. b4 a6 11. b5 Qa5 → **Qxa5** |
| 1 | “Recapture with Qxb5. Take back first, then return to the plan.” | “Qxb5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 10. c4 e6 11. a3 Be7 12. Qc3 g5 13. Bd3 Bxd3 14. Qxd3 g4 15. c5 Qb5 → **Qxb5** |
| 1 | “Recapture with Qxb6. Take back first, then return to the plan.” | “Qxb6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 6. Nbd2 Be7 7. h3 h5 8. a4 g5 9. Bg3 a5 10. Qb3 h4 11. Bh2 Qb6 → **Qxb6** |
| 1 | “Recapture with Qxc2. Take back first, then return to the plan.” | “Qxc2 wins a piece. Take what Black offers; the setup can wait a move.” | … 5. Bf4 d6 6. Nf3 Qxb2 7. Nbd2 Bf5 8. Rc1 g6 9. Nc4 Qxa2 10. Ra1 Qc2 → **Qxc2** |
| 1 | “Recapture with Qxc7+. Take back first, then return to the plan.” | “Qxc7+ simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 17. Bxg5 fxg5 18. Be4 d5 19. Bxd5 c6 20. Bxc6 bxc6 21. Qxc6+ Kb8 22. Ka2 Qc7 → **Qxc7+** |
| 1 | “Recapture with Qxd5. Take back first, then return to the plan.” | “Qxd5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 2. c3 Nf6 3. Bf4 Qb6 4. Qb3 d6 5. e3 Be6 6. dxc5 Qxc5 7. Qxb7 Qd5 → **Qxd5** |
| 1 | “Recapture with Qxd7+. Take back first, then return to the plan.” | “Qxd7+ simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 8. Bg5 Bg7 9. f4 h6 10. Bxe7 Nxe7 11. Nd2 f6 12. exf6 Bxf6 13. Qg4 Qd7 → **Qxd7+** |
| 1 | “Recapture with Qxd7+. Take back first, then return to the plan.” | “Qxd7+ wins a pawn. Take what Black offers; the setup can wait a move.” | … 6. Nbd2 Nf6 7. Ne5 Nxe5 8. dxe5 Ne4 9. g4 Be6 10. Nxe4 dxe4 11. Qa4+ Qd7 → **Qxd7+** |
| 1 | “Recapture with Qxe2. Take back first, then return to the plan.” | “Qxe2 wins the exchange. Take what Black offers; the setup can wait a move.” | … 2. Bf4 Bf5 3. e3 a6 4. Nf3 c5 5. Nbd2 Qb6 6. Bd3 Bxd3 7. dxc5 Be2 → **Qxe2** |
| 1 | “Recapture with Rxe8+. Take back first, then return to the plan.” | “Rxe8+ simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 9. exd4 g6 10. Bd3 Qe7+ 11. Kf1 Bg7 12. Qc2 O-O 13. Re1 Qd8 14. g4 Re8 → **Rxe8+** |
| 1 | “Recapture with bxa3. Take back first, then return to the plan.” | “bxa3 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 17. Bxe5 Bc6 18. Bc7 Bb4 19. Bb5 Bxb5+ 20. axb5 Rhc8 21. b6 a4 22. Nc5 a3 → **bxa3** |
| 1 | “Recapture with bxa5. Take back first, then return to the plan.” | “bxa5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 14. Ke2 Nge7 15. Rhc1 Kd7 16. Ne1 Rhc8 17. Nd3 b6 18. b4 Nf5 19. g3 a5 → **bxa5** |
| 1 | “Recapture with cxb4. Take back first, then return to the plan.” | “cxb4 wins the exchange. Take what Black offers; the setup can wait a move.” | … 7. Bg3 e4 8. h3 Bf5 9. Qc2 Be7 10. d5 Nxd5 11. Nxe4 Qd7 12. Bd3 Ncb4 → **cxb4** |
| 1 | “Recapture with dxc6. Take back first, then return to the plan.” | “dxc6 wins a pawn. Take what Black offers; the setup can wait a move.” | … 7. e4 Nxe4 8. Nxe4 Bxe4 9. d5 e5 10. Bg3 Bxf3 11. Qxf3 Ne7 12. Bb5+ c6 → **dxc6** |
| 1 | “Recapture with dxe5. Take back first, then return to the plan.” | “dxe5 wins the exchange. Take what Black offers; the setup can wait a move.” | … 6. Nbd2 Nxd2 7. Kxd2 Bxf3 8. Qxf3 Qd7 9. Bd3 O-O-O 10. Ke1 f6 11. e4 e5 → **dxe5** |
| 1 | “Recapture with exd5. Take back first, then return to the plan.” | “exd5 wins a pawn. Take what Black offers; the setup can wait a move.” | … 9. hxg3 Be7 10. e4 Bg6 11. Bd3 cxd4 12. Nc4 Qc7 13. cxd4 Nc6 14. Ne3 d5 → **exd5** |
| 1 | “Recapture with exf6. Take back first, then return to the plan.” | “exf6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 6. dxe5 Nge7 7. c3 g6 8. Bg5 Bg7 9. f4 h6 10. Bxe7 Nxe7 11. Nd2 f6 → **exf6** |
| 1 | “Recapture with fxe3. Take back first, then return to the plan.” | “fxe3 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 9. c3 Nc6 10. Nbd2 e5 11. Nb3 e4 12. Ne5 Nxe5 13. dxe5 Ng4 14. Qd2 e3 → **fxe3** |
| 1 | “Recapture with fxg3. Take back first, then return to the plan.” | “fxg3 wins the exchange. Take what Black offers; the setup can wait a move.” | … 14. Nd6+ Bxd6 15. Bxd6 Nb6 16. Nb3 Bc8 17. Bf4 Rg6 18. Na5 Nh5 19. Bh2 Ng3 → **fxg3** |
| 1 | “Recapture with gxh3. Take back first, then return to the plan.” | “gxh3 wins a pawn. Take what Black offers; the setup can wait a move.” | … 10. c3 c5 11. Nbd2 Nf6 12. Qc2 Qc7 13. Bd3 Nbd7 14. Bf4 cxd4 15. exd4 h3 → **gxh3** |
| 1 | “Recapture with gxh6. Take back first, then return to the plan.” | “gxh6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 9. Nbd2 Nc6 10. g4 Qa5 11. g5 cxd4 12. exd4 Bd7 13. Bd3 Bg7 14. Rh4 h6 → **gxh6** |
| 1 | “Recapture with gxh6. Take back first, then return to the plan.” | “gxh6 wins a pawn. Take what Black offers; the setup can wait a move.” | … 16. Bg4 Nxc4 17. Nxc4 dxc4 18. Nf4 f5 19. Be2 b5 20. Bxc4+ bxc4 21. Qh5 h6 → **gxh6** |
| 1 | “Recapture with hxg5. Take back first, then return to the plan.” | “hxg5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 11. Bg5 d5 12. g3 c6 13. Ng2 Qb6 14. b3 Nh7 15. h4 f6 16. Bf4 g5 → **hxg5** |
| 1 | “Recapture with hxg6. Take back first, then return to the plan.” | “hxg6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 18. Bd3 Nc4 19. Bxc4 Bxc4 20. Kd2 Bb5 21. Bb6 Rxa1 22. Rxa1 Bxc6 23. b4 g6 → **hxg6** |
| 1 | “Rxa5 wins a pawn. Take what Black offers; the setup can wait a move.” | “Rxa5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 13. Nc4 b5 14. Na3 a6 15. Nc2 g6 16. Ra2 Ra7 17. Rha1 a5 18. Nxb4 Nxb4 → **Rxa5** |
| 1 | “Rxa6 wins a piece. Take what Black offers; the setup can wait a move.” | “Rxa6 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 16. Qa4 Bd6 17. Qxc6+ Kf8 18. c4 dxc4 19. b3 cxb3 20. axb3 Qd8 21. Rxe6 fxe6 → **Rxa6** |
| 1 | “Rxa7 wins a pawn. Take what Black offers; the setup can wait a move.” | “Rxa7 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 11. Bxe4 dxe4 12. Ne5 Nxe5 13. Bxe5 Bd7 14. Kd1 f6 15. Bc7 Bc6 16. Bb6 e5 → **Rxa7** |
| 1 | “Rxb1 wins a piece. Take what Black offers; the setup can wait a move.” | “Recapture with Rxb1. Take back first, then return to the plan.” | … 18. b4 Nxb4 19. Rhb1 Nd5 20. e4 Bh6+ 21. Ke1 Nc3 22. d5 Nxb1 23. dxe6 fxe6 → **Rxb1** |
| 1 | “Rxc7 wins a pawn. Take what Black offers; the setup can wait a move.” | “Rxc7 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 18. Nf3 a5 19. b3 b5 20. Bxb5 Ne4+ 21. Ke1 Nb8 22. Be2 Nxc3 23. Rc1 Nxa2 → **Rxc7** |
| 1 | “Rxd7 wins a piece. Take what Black offers; the setup can wait a move.” | “Rxd7 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 13. Nf5 Ne4 14. Be3 Qxb2 15. Nxg7+ Kf8 16. Rb1 Qxc3+ 17. Qxc3 Nxc3 18. Rxb7 Kxg7 → **Rxd7** |
| 1 | “Rxg2 wins a piece. Take what Black offers; the setup can wait a move.” | “Rxg2 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 12. Rd1 cxd4 13. exd4 Rc8 14. cxd5 Bxd5 15. Bc4 e3 16. Bxe3 Bxg2 17. Rh2 Rxc4 → **Rxg2** |
| 1 | “Rxg7 wins a pawn. Take what Black offers; the setup can wait a move.” | “Rxg7 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 8. Nbd2 Nxe5 9. Nxe5 Bd6 10. Bd3 Bh3 11. Nec4 Bxg2 12. Rg1 Bh3 13. Nxd6+ cxd6 → **Rxg7** |
| 1 | “Rxh8 wins a piece. Take what Black offers; the setup can wait a move.” | “Rxh8 wins the exchange. Take what Black offers; the setup can wait a move.” | … 10. Qe2 e4 11. Bc2 Nh5 12. Bg3 Nxg3 13. hxg3 Qe7 14. Nh4 Be6 15. Ng6 hxg6 → **Rxh8** |
| 1 | “Start the London by claiming space in the center.” | “Black wants to play ...Qg6 next. Qd4 gets in first, then the plan can continue.” | … 12. Ne5 Nxe5 13. dxe5 Ng4 14. Qd2 e3 15. fxe3 O-O 16. Bd3 h6 17. Be2 Nxe5 → **Qd4** |
| 1 | “Support d4 with a pawn and give your pieces more room to develop.” | “Black is threatening ...Qxe2+. Qe3 deals with it, then the plan can continue.” | … 5. Bd3 Nc6 6. Nf3 exd4 7. cxd4 d5 8. Bf4 Qxb2 9. Nbd2 Qa3 10. Qe2+ Qe7 → **Qe3** |
| 1 | “Support d4 with a pawn and give your pieces more room to develop.” | “Black wants to play ...Qd7 next. Qe3 gets in first, then the plan can continue.” | … 3. e3 e5 4. Bg3 exd4 5. exd4 d5 6. Nf3 Bg4 7. c3 Qe7+ 8. Qe2 O-O-O → **Qe3** |
| 1 | “Support d4 with a pawn and give your pieces more room to develop.” | “Ke3 brings your king to e3, adding protection to d3. Keep those pieces covered while you develop.” | … 14. Rd1 dxc3 15. bxc3 Nxe5 16. Bxe5 fxe5 17. Qf5 Qxf5 18. exf5 Be7 19. Ke2 c6 → **Ke3** |
| 1 | “Support d4 with a pawn and give your pieces more room to develop.” | “Ke3 brings your king to e3, adding protection to f3, d4. Keep those pieces covered while you develop.” | … 8. Nbd2 Nf6 9. Bd3 Qe7+ 10. Qe2 Qxe2+ 11. Kxe2 Bxg3 12. hxg3 O-O 13. Nf1 g6 → **Ke3** |
| 1 | “Support d4 with a pawn and give your pieces more room to develop.” | “Qe3 brings your queen to e3, adding protection to d4, e4. Keep those pieces covered while you develop.” | … 9. Bd3 Qf6 10. a4 a5 11. Ne5 g4 12. Nxc6 Bxc6 13. e4 h5 14. Qe2 Ne7 → **Qe3** |
| 1 | “Support d4 with a pawn and give your pieces more room to develop.” | “Qe3 brings your queen to e3, adding protection to f3, d4. Keep those pieces covered while you develop.” | … 6. exd4 d5 7. Nf3 Be6 8. c3 Nd7 9. Nbd2 Qf6 10. Bd3 O-O-O 11. Qe2 h5 → **Qe3** |
| 1 | “Support d4 with a pawn and give your pieces more room to develop.” | “Recapture with Kxe3. Take back first, then return to the plan.” | … 12. h3 Nge7 13. Ke2 Bd7 14. h4 g4 15. Ne1 Na5 16. Nc2 Bxd2 17. Ra3 Bxe3 → **Kxe3** |
| 1 | “Support d4 with the c-pawn. This helps meet Black's ...c5 break without giving up the center.” | “Black wants to play ...Bb4 next. Qc3 gets in first, then the plan can continue.” | … 8. Nxd2 Na6 9. Bd3 Bxg2 10. Bxa6 Bxh1 11. f3 Bg2 12. Qc2 e6 13. Ke2 Bh3 → **Qc3** |
| 1 | “Support d4 with the c-pawn. This helps meet Black's ...c5 break without giving up the center.” | “Kc3 brings your king to c3, adding protection to c4. Keep those pieces covered while you develop.” | … 9. Bd3 g5 10. Bg3 h5 11. h3 f5 12. Bh2 h4 13. c4 c6 14. Kc2 Nf6 → **Kc3** |
| 1 | “Support d4 with the c-pawn. This helps meet Black's ...c5 break without giving up the center.” | “Rc3 brings your rook to c3, where it controls c4, c5, b3. Keep those squares covered as you finish developing.” | … 16. Nc2 Nxc2 17. Rxc2 g5 18. Bg3 Be7 19. Ke3 h5 20. h3 h4 21. Bh2 Nh5 → **Rc3** |
| 1 | “Support d4 with the c-pawn. This helps meet Black's ...c5 break without giving up the center.” | “Your queen is under attack, so move it first with Qc3. The plan resumes next move.” | … 8. h3 Bf5 9. Qc2 Be7 10. d5 Nxd5 11. Nxe4 Qd7 12. Bd3 Ncb4 13. cxb4 Nxb4 → **Qc3** |
| 1 | “The next plan move, Bd3, runs into ...Bf5. Play Na3 first, then return to the plan.” | “Black wants to play ...h5 next. Na3 gets in first, then the plan can continue.” | … 4. Qc1 g5 5. Bg3 c5 6. Nf3 cxd4 7. exd4 g4 8. Nfd2 Qxd4 9. c3 Qf6 → **Na3** |
| 1 | “The next plan move, Bd3, runs into ...Bxd3. Play Bb5 first, then return to the plan.” | “Black wants to play ...Ba3 next. Bb5 gets in first, then the plan can continue.” | … 4. Nf3 cxd4 5. exd4 Bf5 6. Bf4 Qxb2 7. Nbd2 Nf6 8. Rc1 e6 9. Nb3 Nc6 → **Bb5** |
| 1 | “The next plan move, Bd3, runs into ...Nbd7. Play Na4 first, then return to the plan.” | “Black is threatening ...Rxc3. Na4 deals with it, then the plan can continue.” | … 8. e3 d6 9. Nd2 Nf6 10. Nc4 Ke7 11. Nxb6 Ra5 12. a3 Bxc3+ 13. bxc3 Rc5 → **Na4** |
| 1 | “The next plan move, Bd3, runs into ...Nge7. Play h3 first, then return to the plan.” | “h3 takes space and controls g4. That pawn control makes room for your pieces before you return to developing.” | … 4. e3 Nc6 5. Nf3 Bf5 6. Nbd2 cxd4 7. exd4 f6 8. Qb3 Qd7 9. c4 e6 → **h3** |
| 1 | “The next plan move, Bd3, runs into ...Qd7. Play Qg4 first, then return to the plan.” | “Black wants to play ...Qd7 next. Qg4 gets in first, then the plan can continue.” | … 7. c3 g6 8. Bg5 Bg7 9. f4 h6 10. Bxe7 Nxe7 11. Nd2 f6 12. exf6 Bxf6 → **Qg4** |
| 1 | “The next plan move, Bd3, runs into ...Qg4. Play Qb4 first, then return to the plan.” | “Qb4 hits the pawn on b7. Black has to respond, so you lose no time on the plan.” | … 9. d5 e5 10. Bg3 Bxf3 11. gxf3 Ne7 12. f4 exf4 13. Qa4+ Qd7 14. Qxf4 h5 → **Qb4** |
| 1 | “The next plan move, Bd3, runs into ...b5. Play h4 first, then return to the plan.” | “Black wants to play ...b5 next. h4 gets in first, then the plan can continue.” | … 8. Nf3 d6 9. Nbd2 Nh5 10. Nc4 Nxf4 11. Nb6 Bd8 12. Nxa8 a6 13. g3 Ng6 → **h4** |
| 1 | “The next plan move, Bd3, runs into ...cxd4. Play Bb5+ first, then return to the plan.” | “Black is threatening ...cxd4. Bb5+ deals with it, then the plan can continue.” | 1. d4 f5 2. Bf4 d6 3. e3 c5 4. Nf3 Nf6 5. c3 Qc7 6. Nbd2 e6 → **Bb5+** |
| 1 | “The next plan move, Kc3, runs into ...Be7. Play Qc7+ first, then return to the plan.” | “Black wants to play ...Be7 next. Qc7+ gets in first, then the plan can continue.” | … 16. Kc2 Qa4+ 17. b3 Qa3 18. c5 b6 19. g4 hxg3 20. Qxg3 bxc5 21. Qe5 Kf7 → **Qc7+** |
| 1 | “The next plan move, Kc3, runs into ...Kf7. Play g4 first, then return to the plan.” | “Black is threatening ...bxc5. g4 deals with it, then the plan can continue.” | … 13. c4 c6 14. Kc2 Nf6 15. Kc3 Qa5+ 16. Kc2 Qa4+ 17. b3 Qa3 18. c5 b6 → **g4** |
| 1 | “The next plan move, Kc3, runs into ...c4. Play Qe5 first, then return to the plan.” | “Black wants to play ...c4 next. Qe5 gets in first, then the plan can continue.” | … 15. Kc3 Qa5+ 16. Kc2 Qa4+ 17. b3 Qa3 18. c5 b6 19. g4 hxg3 20. Qxg3 bxc5 → **Qe5** |
| 1 | “The next plan move, Kc3, runs into ...c4. Play Rhg1 first, then return to the plan.” | “Black wants to play ...c4 next. Rhg1 gets in first, then the plan can continue.” | … 17. b3 Qa3 18. c5 b6 19. g4 hxg3 20. Qxg3 bxc5 21. Qe5 Kf7 22. Qc7+ Kg6 → **Rhg1** |
| 1 | “The next plan move, Kc3, runs into ...cxd4+. Play Be2 first, then return to the plan.” | “Black is threatening ...cxd4. Be2 deals with it, then the plan can continue.” | … 18. c5 b6 19. g4 hxg3 20. Qxg3 bxc5 21. Qe5 Kf7 22. Qc7+ Kg6 23. Rhg1 Rh5 → **Be2** |
| 1 | “The next plan move, Kc3, runs into ...dxc4. Play c5 first, then return to the plan.” | “c5 takes space and controls b6, d6. That pawn control makes room for your pieces before you return to developing.” | … 12. Bh2 h4 13. c4 c6 14. Kc2 Nf6 15. Kc3 Qa5+ 16. Kc2 Qa4+ 17. b3 Qa3 → **c5** |
| 1 | “The next plan move, Ke3, runs into ...Nbd5+. Play Ne1 first, then return to the plan.” | “Ne1 brings your knight to e1, where it controls d3, f3, c2. Keep those squares covered as you finish developing.” | … 9. Nbd2 Nf6 10. e4 Nb4 11. Bb5+ Bd7 12. Bxd7+ Kxd7 13. Ke2 b5 14. Rhc1 a5 → **Ne1** |
| 1 | “The next plan move, Ke3, runs into ...Nh5. Play Nc2 first, then return to the plan.” | “Nc2 brings your knight to c2, where it controls d4, b4, a3. Keep those squares covered as you finish developing.” | … 10. e4 Nb4 11. Bb5+ Bd7 12. Bxd7+ Kxd7 13. Ke2 b5 14. Rhc1 a5 15. Ne1 e6 → **Nc2** |
| 1 | “The next plan move, Ke3, runs into ...Rae8+. Play Nf1 first, then return to the plan.” | “Nf1 brings your knight to f1, where it controls e3, g3, d2. Keep those squares covered as you finish developing.” | … 7. c3 Bd6 8. Nbd2 Nf6 9. Bd3 Qe7+ 10. Qe2 Qxe2+ 11. Kxe2 Bxg3 12. hxg3 O-O → **Nf1** |
| 1 | “The next plan move, Ke3, runs into ...f4+. Play Nf3 first, then return to the plan.” | “Nf3 brings your knight to f3, where it controls d4, e5, h4. Keep those squares covered as you finish developing.” | … 18. h4 Ke7 19. Bb5 Na7 20. Be2 Rhc8 21. h5 Nxe2 22. Bh4+ Kf7 23. Kxe2 Re8 → **Nf3** |
| 1 | “The next plan move, Ke3, runs into ...g5. Play Rhc1 first, then return to the plan.” | “Rhc1 brings your rook to c1, where it controls c4, c5, c3. Keep those squares covered as you finish developing.” | … 8. Nf3 h6 9. Nbd2 Nf6 10. e4 Nb4 11. Bb5+ Bd7 12. Bxd7+ Kxd7 13. Ke2 b5 → **Rhc1** |
| 1 | “The next plan move, Nbd2, runs into ...Bf5. Play a3 first, then return to the plan.” | “Black is threatening ...Bb4+. a3 deals with it, then the plan can continue.” | … 4. c3 cxd4 5. cxd4 Nc6 6. e3 d6 7. Nf3 e5 8. Bg3 exd4 9. exd4 d5 → **a3** |
| 1 | “The next plan move, Nbd2, runs into ...e6. Play Nfd2 first, then return to the plan.” | “The next plan move, Bd3, runs into ...Nxd3. Play Nfd2 first, then return to the plan.” | … 4. Qb3 Qxb3 5. axb3 cxd4 6. cxd4 Nc6 7. e3 Nb4 8. Kd1 b6 9. Nf3 Bb7 → **Nfd2** |
| 1 | “The next plan move, O-O, runs into ...Bg4. Play a4 first, then return to the plan.” | “a4 takes space and controls b5. That pawn control makes room for your pieces before you return to developing.” | … 7. Bd3 h5 8. h4 e5 9. Bg3 e4 10. Nxe4 fxe4 11. Bxe4 d5 12. Bg6+ Kf8 → **a4** |
| 1 | “The next plan move, O-O, runs into ...Bxb2. Play Rb1 first, then return to the plan.” | “Black is threatening ...Bxb2. Rb1 deals with it, then the plan can continue.” | … 12. Bg3 exd4 13. Nxd4 a5 14. Bd3 Nc5 15. Bf5 Nfd7 16. Nxe6 fxe6 17. Bg6+ Kd8 → **Rb1** |
| 1 | “The next plan move, O-O, runs into ...Bxg3. Play a4 first, then return to the plan.” | “a4 takes space and controls b5. That pawn control makes room for your pieces before you return to developing.” | … 7. Bg3 Nxg3 8. hxg3 e5 9. dxe5 g6 10. Nbd2 Bg7 11. Bd3 Nxe5 12. Nxe5 Bxe5 → **a4** |
| 1 | “The next plan move, O-O, runs into ...Kd7. Play a3 first, then return to the plan.” | “a3 takes space and controls b4. That pawn control makes room for your pieces before you return to developing.” | … 9. Qc2 Nd5 10. Rc1 Nb4 11. Qxc5 Qxc5 12. Rxc5 N8a6 13. Bxa6 Nxa6 14. Rc3 d6 → **a3** |
| 1 | “The next plan move, O-O, runs into ...Kf8. Play c4 first, then return to the plan.” | “c4 takes space and controls b5, d5. That pawn control makes room for your pieces before you return to developing.” | … 6. Bg3 Nf6 7. Nbd2 Bxg3 8. hxg3 Nbd7 9. Nh4 h5 10. Nxf5 exf5 11. Bd3 g6 → **c4** |
| 1 | “The next plan move, O-O, runs into ...Nf5. Play Qf3 first, then return to the plan.” | “Black wants to play ...Nf5 next. Qf3 gets in first, then the plan can continue.” | … 10. Bg3 Bxf3 11. Qxf3 Ne7 12. Bb5+ c6 13. dxc6 bxc6 14. Qf6 Rg8 15. Bc4 Rg7 → **Qf3** |
| 1 | “The next plan move, O-O, runs into ...Qxf4. Play h3 first, then return to the plan.” | “Black is threatening ...Qxf4. h3 deals with it, then the plan can continue.” | … 5. Qc1 Nc6 6. c3 Nh5 7. dxc5 Qxc5 8. Nbd2 Nxf4 9. exf4 Bg4 10. Bd3 Qd6 → **h3** |
| 1 | “The next plan move, O-O, runs into ...a4. Play Ne5 first, then return to the plan.” | “Black wants to play ...a4 next. Ne5 gets in first, then the plan can continue.” | … 5. exd4 Bf5 6. Bf4 Qxb2 7. Nbd2 Nf6 8. Rc1 e6 9. Nb3 Nc6 10. Bb5 a5 → **Ne5** |
| 1 | “The next plan move, O-O, runs into ...b4. Play e4 first, then return to the plan.” | “e4 takes space and controls d5, f5. That pawn control makes room for your pieces before you return to developing.” | … 7. Qb3 Bd7 8. Nbd2 Nxg3 9. hxg3 Nc6 10. Bd3 c4 11. Qxb6 axb6 12. Bb1 b5 → **e4** |
| 1 | “The next plan move, O-O, runs into ...b6. Play Ke2 first, then return to the plan.” | “Ke2 brings your king to e2, where it controls d3, e3, f3. Keep those squares covered as you finish developing.” | … 10. Rc1 Nb4 11. Qxc5 Qxc5 12. Rxc5 N8a6 13. Bxa6 Nxa6 14. Rc3 d6 15. a3 Kd7 → **Ke2** |
| 1 | “The next plan move, O-O, runs into ...bxa4. Play b3 first, then return to the plan.” | “Black is threatening ...bxa4. b3 deals with it, then the plan can continue.” | … 8. a4 g5 9. Bg3 Ngf6 10. h3 Ne4 11. Qxb6 axb6 12. Nxe4 Bxe4 13. Be2 b5 → **b3** |
| 1 | “The next plan move, O-O, runs into ...bxc5. Play Ba6 first, then return to the plan.” | “Black is threatening ...bxc5. Ba6 deals with it, then the plan can continue.” | … 10. Nh4 Qc7 11. Nxf5 exf5 12. dxc5 O-O 13. Qc2 g6 14. b4 Rfc8 15. Bd3 b6 → **Ba6** |
| 1 | “The next plan move, O-O, runs into ...d6. Play d5 first, then return to the plan.” | “Black wants to play ...d6 next. d5 gets in first, then the plan can continue.” | … 4. Nf3 cxd4 5. exd4 Nc6 6. c3 Be7 7. Nbd2 Nh5 8. Bg3 O-O 9. Bd3 f5 → **d5** |
| 1 | “The next plan move, O-O, runs into ...e4. Play Bc4 first, then return to the plan.” | “Black wants to play ...e4 next. Bc4 gets in first, then the plan can continue.” | … 4. cxd4 Nf6 5. e3 Nc6 6. Nf3 e6 7. Nbd2 d6 8. Bd3 e5 9. Bg5 Be7 → **Bc4** |
| 1 | “The next plan move, O-O, runs into ...e4. Play Qb3 first, then return to the plan.” | “Black wants to play ...e4 next. Qb3 gets in first, then the plan can continue.” | … 3. e3 h6 4. Nf3 g5 5. Bg3 Bg7 6. c3 f5 7. Nbd2 Nc6 8. Bd3 e5 → **Qb3** |
| 1 | “The next plan move, O-O, runs into ...e6. Play Qc3 first, then return to the plan.” | “Qc3 brings your queen to c3, adding protection to b2, c4, d4. Keep those pieces covered while you develop.” | … 7. Nbd2 d5 8. c4 g5 9. Bg3 g4 10. Nh4 Bh7 11. Be2 h5 12. h3 Ngf6 → **Qc3** |
| 1 | “The next plan move, O-O, runs into ...f5. Play Qb3 first, then return to the plan.” | “Qb3 hits the pawn on b7. Black has to respond, so you lose no time on the plan.” | … 4. Nf3 Nbd7 5. c3 Nh5 6. Bg3 e5 7. Nbd2 Nxg3 8. hxg3 c6 9. Bd3 Qe7 → **Qb3** |
| 1 | “The next plan move, O-O, runs into ...g5. Play Qe2 first, then return to the plan.” | “Qe2 brings your queen to e2, where it controls d3, e3, f3. Keep those squares covered as you finish developing.” | … 4. Nf3 Bd6 5. Bg3 Ne4 6. c3 O-O 7. Nbd2 f5 8. Bd3 Nxg3 9. hxg3 Nd7 → **Qe2** |
| 1 | “The next plan move, O-O, runs into ...h4. Play a5 first, then return to the plan.” | “Black wants to play ...h4 next. a5 gets in first, then the plan can continue.” | … 11. Ne5 g4 12. Nxc6 Bxc6 13. e4 h5 14. Qe2 Ne7 15. Qe3 O-O-O 16. b4 axb4 → **a5** |
| 1 | “The next plan move, O-O, runs into ...h5. Play Bc4 first, then return to the plan.” | “Black wants to play ...e4 next. Bc4 gets in first, then the plan can continue.” | … 6. Nbd2 Qe7 7. Bg3 g5 8. Bd3 e5 9. Qa4+ Bd7 10. Qb3 b6 11. dxe5 dxe5 → **Bc4** |
| 1 | “The next plan move, O-O, runs into ...h5. Play f4 first, then return to the plan.” | “f4 takes space and controls e5, g5. That pawn control makes room for your pieces before you return to developing.” | … 6. Nbd2 e5 7. Bg3 Be7 8. Nh4 Nh6 9. Nxf5 Nxf5 10. Bd3 Nxg3 11. hxg3 g6 → **f4** |
| 1 | “The next plan move, Qc3, runs into ...Bh3. Play Ke2 first, then return to the plan.” | “Black wants to play ...Bb4 next. Ke2 gets in first, then the plan can continue.” | … 7. Nbd2 Nxd2 8. Nxd2 Na6 9. Bd3 Bxg2 10. Bxa6 Bxh1 11. f3 Bg2 12. Qc2 e6 → **Ke2** |
| 1 | “The next plan move, Qc3, runs into ...Bxc3+. Play Ne2 first, then return to the plan.” | “The next plan move, O-O, runs into ...h4. Play Ne2 first, then return to the plan.” | … 15. a5 b5 16. c4 bxc4 17. Bxc4 h5 18. Rc1 Nd7 19. Qc2 Rb8 20. Nb3 Be5 → **Ne2** |
| 1 | “The next plan move, Qc3, runs into ...Bxc3+. Play Ned4 first, then return to the plan.” | “The next plan move, O-O, runs into ...Nxb3. Play Ned4 first, then return to the plan.” | … 16. c4 bxc4 17. Bxc4 h5 18. Rc1 Nd7 19. Qc2 Rb8 20. Nb3 Be5 21. Ne2 Nc5 → **Ned4** |
| 1 | “The next plan move, Qc3, runs into ...Bxc3. Play Nb3 first, then return to the plan.” | “The next plan move, O-O, runs into ...Rxb2. Play Nb3 first, then return to the plan.” | … 14. a4 Bg7 15. a5 b5 16. c4 bxc4 17. Bxc4 h5 18. Rc1 Nd7 19. Qc2 Rb8 → **Nb3** |
| 1 | “The next plan move, Qc3, runs into ...Bxg4. Play Be2 first, then return to the plan.” | “The next plan move, Bd3, runs into ...exd3. Play Be2 first, then return to the plan.” | … 9. Ng1 Nd7 10. g4 Bg7 11. Qc2 d5 12. Nh3 O-O 13. Nf4 c6 14. c4 Nb6 → **Be2** |
| 1 | “The next plan move, Qc3, runs into ...Nxc3+. Play Qb3 first, then return to the plan.” | “Qb3 hits the pawn on b7. Black has to respond, so you lose no time on the plan.” | … 8. e3 d5 9. Nf3 Ne4 10. Qc2 Bd7 11. Bd3 Na6 12. a3 Qa5+ 13. Ke2 O-O → **Qb3** |
| 1 | “The next plan move, Qc3, runs into ...Nxc3. Play Rc1 first, then return to the plan.” | “The next plan move, Bd3, runs into ...Nb4. Play Rc1 first, then return to the plan.” | … 4. e3 g6 5. Nf3 c5 6. c3 Bg7 7. Nbd2 Nd5 8. Bg3 Nxc3 9. Qc2 Nd5 → **Rc1** |
| 1 | “The next plan move, Qc3, runs into ...Nxc3. Play a3 first, then return to the plan.” | “The next plan move, O-O, runs into ...Nb4. Play a3 first, then return to the plan.” | … 6. Nd2 Bxd2+ 7. Qxd2 Nf6 8. e3 d5 9. Nf3 Ne4 10. Qc2 Bd7 11. Bd3 Na6 → **a3** |
| 1 | “The next plan move, Qc3, runs into ...Qxc3. Play Qc1 first, then return to the plan.” | “The next plan move, O-O, runs into ...Nb4. Play Qc1 first, then return to the plan.” | … 5. c3 e6 6. Nf3 Be7 7. Nbd2 Nd5 8. Bg3 Nxc3 9. Qc2 Nb5 10. Bd3 Na6 → **Qc1** |
| 1 | “The next plan move, Qc3, runs into ...Qxc3. Play b3 first, then return to the plan.” | “The next plan move, Bd3, runs into ...cxd3. Play b3 first, then return to the plan.” | … 6. Nbd2 Bd6 7. Bg3 b5 8. a4 b4 9. Bxd6 Qxd6 10. cxb4 Qxb4 11. Qc2 O-O → **b3** |
| 1 | “The next plan move, Qc3, runs into ...Rbc8. Play Qc7 first, then return to the plan.” | “Black wants to play ...Ba6 next. Qc7 gets in first, then the plan can continue.” | … 18. a3 Be7 19. Nf3 Rfd8 20. Qd1 Bb5 21. cxb7 Rab8 22. Rc1 Qxb7 23. Qc2 f5 → **Qc7** |
| 1 | “The next plan move, Qd4, runs into ...Qxd4+. Play Bb5+ first, then return to the plan.” | “Black wants to play ...Bd7 next. Bb5+ gets in first, then the plan can continue.” | … 15. Rxh8+ Bxh8 16. Qd2 g3 17. Nf3 gxf2+ 18. Kf1 Ne3+ 19. Kxf2 Ng4+ 20. Kg1 Qf6 → **Bb5+** |
| 1 | “The next plan move, Qd4, runs into ...Qxd4+. Play Qf4 first, then return to the plan.” | “Qf4 brings your queen to f4, where it controls c4, d4, e4. Keep those squares covered as you finish developing.” | … 17. Nf3 gxf2+ 18. Kf1 Ne3+ 19. Kxf2 Ng4+ 20. Kg1 Qf6 21. Bb5+ Kf8 22. Re1 Bf5 → **Qf4** |
| 1 | “The next plan move, Qd4, runs into ...Qxd4+. Play Re1 first, then return to the plan.” | “Re1 brings your rook to e1, where it controls e4, e5, e3. Keep those squares covered as you finish developing.” | … 16. Qd2 g3 17. Nf3 gxf2+ 18. Kf1 Ne3+ 19. Kxf2 Ng4+ 20. Kg1 Qf6 21. Bb5+ Kf8 → **Re1** |
| 1 | “The next plan move, Qd4, runs into ...fxe5. Play Bg4 first, then return to the plan.” | “Black is threatening ...fxe5. Bg4 deals with it, then the plan can continue.” | … 16. Nf3 O-O-O 17. Nxe5 Qd5 18. f4 f6 19. Rd1 Qc5 20. Rxd8+ Kxd8 21. Qd2+ Kc7 → **Bg4** |
| 1 | “The next plan move, Qe3, runs into ...Bh6. Play Ne3 first, then return to the plan.” | “Ne3 brings your knight to e3, where it controls c4, d5, f5. Keep those squares covered as you finish developing.” | … 6. Nbd2 e5 7. Bg3 exd4 8. exd4 Qe7+ 9. Be2 Bd3 10. Nf1 Bxe2 11. Qxe2 f5 → **Ne3** |
| 1 | “The next plan move, Qe3, runs into ...Bxe3. Play Qb5+ first, then return to the plan.” | “Black is threatening ...Bxf3. Qb5+ deals with it, then the plan can continue.” | … 6. Bf4 Nc6 7. Nbd2 e5 8. Bxe5 Nxe5 9. dxe5 Bc5 10. Qe2 Qxb2 11. Rb1 Qxc3 → **Qb5+** |
| 1 | “The next plan move, Qe3, runs into ...Bxe3. Play b4 first, then return to the plan.” | “The next plan move, Nbd2, runs into ...Qxb2. Play b4 first, then return to the plan.” | … 3. e3 cxd4 4. exd4 d5 5. Bf4 e5 6. dxe5 Nc6 7. Nf3 Bc5 8. Qe2 Bf5 → **b4** |
| 1 | “The next plan move, Qe3, runs into ...Nxe3. Play Bb5 first, then return to the plan.” | “The next plan move, O-O, runs into ...O-O-O. Play Bb5 first, then return to the plan.” | … 14. Bf4 cxd4 15. exd4 h3 16. gxh3 Bxf3 17. Nxf3 Qc6 18. Qe2 Nd5 19. Bd2 Bh6 → **Bb5** |
| 1 | “The next plan move, Qe3, runs into ...Nxe3. Play Bd2 first, then return to the plan.” | “The next plan move, O-O, runs into ...Nxf4. Play Bd2 first, then return to the plan.” | … 13. Bd3 Nbd7 14. Bf4 cxd4 15. exd4 h3 16. gxh3 Bxf3 17. Nxf3 Qc6 18. Qe2 Nd5 → **Bd2** |
| 1 | “The next plan move, Qe3, runs into ...Nxe3. Play Qf3 first, then return to the plan.” | “The next plan move, O-O, runs into ...Rxh3. Play Qf3 first, then return to the plan.” | … 16. gxh3 Bxf3 17. Nxf3 Qc6 18. Qe2 Nd5 19. Bd2 Bh6 20. Bb5 Bxd2+ 21. Nxd2 Qc7 → **Qf3** |
| 1 | “The next plan move, Qe3, runs into ...O-O-O. Play f3 first, then return to the plan.” | “Black wants to play ...O-O-O next. f3 gets in first, then the plan can continue.” | … 11. Bc2 Nh5 12. Bg3 Nxg3 13. hxg3 Qe7 14. Nh4 Be6 15. Ng6 hxg6 16. Rxh8 Ne5 → **f3** |
| 1 | “The next plan move, Qe3, runs into ...O-O. Play Qe4 first, then return to the plan.” | “Black wants to play ...O-O next. Qe4 gets in first, then the plan can continue.” | … 7. e4 Bxe4 8. Nxe4 dxe4 9. Nd2 b5 10. Nxe4 Nf6 11. Nxf6+ exf6 12. Qe2+ Be7 → **Qe4** |
| 1 | “The next plan move, Qe3, runs into ...Qxa1+. Play Rb1 first, then return to the plan.” | “Black is threatening ...Qxa1+. Rb1 deals with it, then the plan can continue.” | … 5. exd4 Bg4 6. Bf4 Nc6 7. Nbd2 e5 8. Bxe5 Nxe5 9. dxe5 Bc5 10. Qe2 Qxb2 → **Rb1** |
| 1 | “The next plan move, Qe3, runs into ...Qxb2. Play b4 first, then return to the plan.” | “Black wants to play ...Ba6 next. b4 gets in first, then the plan can continue.” | … 18. Qc2 c5 19. Nf1 b5 20. Bxb5 cxd4 21. exd4 Rb8 22. Qe2 Qd8 23. Bxa4 Qb6 → **b4** |
| 1 | “The next plan move, Qe3, runs into ...Re6. Play Ne5 first, then return to the plan.” | “Black wants to play ...Re6 next. Ne5 gets in first, then the plan can continue.” | … 6. Nf3 d5 7. c3 h5 8. h3 Bd6 9. Nbd2 Bxg3 10. Qe2+ Kf8 11. fxg3 Rh6 → **Ne5** |
| 1 | “The next plan move, Qe3, runs into ...Rg8. Play Ng6 first, then return to the plan.” | “The next plan move, O-O, runs into ...O-O-O. Play Ng6 first, then return to the plan.” | … 9. dxe5 dxe5 10. Qe2 e4 11. Bc2 Nh5 12. Bg3 Nxg3 13. hxg3 Qe7 14. Nh4 Be6 → **Ng6** |
| 1 | “The next plan move, Qe3, runs into ...exd4. Play f4 first, then return to the plan.” | “The next plan move, O-O, runs into ...Qf7. Play f4 first, then return to the plan.” | … 11. Be3 Bd6 12. h4 f5 13. Nb3 Rc8 14. Qd1 O-O 15. Qe2 Qc7 16. Bd2 e5 → **f4** |
| 1 | “The next plan move, Qf4, runs into ...Be6. Play d5 first, then return to the plan.” | “The next plan move, O-O, runs into ...Be6. Play d5 first, then return to the plan.” | … 8. exd4 Nc6 9. c3 d5 10. Nbd2 e5 11. Bd3 e4 12. Bxe4 dxe4 13. Nxe4 Be7 → **d5** |
| 1 | “The next plan move, Qf4, runs into ...Nb4. Play Ne3 first, then return to the plan.” | “Black wants to play ...Nb4 next. Ne3 gets in first, then the plan can continue.” | … 8. Nbd2 Nxg3 9. hxg3 Be7 10. e4 Bg6 11. Bd3 cxd4 12. Nc4 Qc7 13. cxd4 Nc6 → **Ne3** |
| 1 | “The next plan move, Qf4, runs into ...O-O. Play Qd2 first, then return to the plan.” | “The next plan move, Bd3, runs into ...Qxf2+. Play Qd2 first, then return to the plan.” | … 8. hxg3 d5 9. c3 Nc6 10. Nbd2 e5 11. Nb3 e4 12. Ne5 Nxe5 13. dxe5 Ng4 → **Qd2** |
| 1 | “The next plan move, Qf4, runs into ...e5. Play Qd2 first, then return to the plan.” | “The next plan move, Bd3, runs into ...d5. Play Qd2 first, then return to the plan.” | … 10. dxc5 Qxc5 11. Nd4 Bg6 12. f3 Nbd7 13. e4 g4 14. h3 gxf3 15. gxf3 a6 → **Qd2** |
| 1 | “The next plan move, Qf4, runs into ...e5. Play h3 first, then return to the plan.” | “The next plan move, Bd3, runs into ...h5. Play h3 first, then return to the plan.” | … 8. Nbd2 Nf6 9. Nc4 Qc7 10. dxc5 Qxc5 11. Nd4 Bg6 12. f3 Nbd7 13. e4 g4 → **h3** |
| 1 | “The next plan move, Qf4, runs into ...exf3. Play d5 first, then return to the plan.” | “The next plan move, Nbd2, runs into ...exf3. Play d5 first, then return to the plan.” | … 3. e3 c5 4. Nf3 cxd4 5. exd4 Qb6 6. Qc1 Nc6 7. c3 e5 8. Bg3 e4 → **d5** |
| 1 | “The next plan move, Qf4, runs into ...fxg2. Play Qe3+ first, then return to the plan.” | “The next plan move, Nd2, runs into ...fxg2. Play Qe3+ first, then return to the plan.” | … 5. exd4 Qb6 6. Qc1 Nc6 7. c3 e5 8. Bg3 e4 9. d5 exf3 10. dxc6 Qxc6 → **Qe3+** |
| 1 | “The next plan move, Qf4, runs into ...g5. Play Nc4 first, then return to the plan.” | “The next plan move, Bd3, runs into ...exd3. Play Nc4 first, then return to the plan.” | … 10. Bg3 Nxg3 11. hxg3 e6 12. e4 dxe4 13. Nxc4 Qc7 14. Nfe5 Nxe5 15. Nxe5 O-O-O → **Nc4** |
| 1 | “The next plan move, Qf4, runs into ...gxf4. Play Nd4 first, then return to the plan.” | “The next plan move, Bd3, runs into ...Bxd3. Play Nd4 first, then return to the plan.” | … 7. Ne5 cxd4 8. exd4 Nxe5 9. dxe5 Nd7 10. Nb3 g5 11. Bg3 Qb6 12. Qc1 Be7 → **Nd4** |
| 1 | “The next plan move, Qf4, runs into ...gxf4. Play Ne3 first, then return to the plan.” | “Ne3 brings your knight to e3, where it controls c4, d5, f5. Keep those squares covered as you finish developing.” | … 11. Be2 e4 12. Ng5 h6 13. Nh3 Bd6 14. Nf4 Ne7 15. Nf1 g5 16. Nh5 f5 → **Ne3** |
| 1 | “The next plan move, Qf4, runs into ...gxf4. Play Ne3 first, then return to the plan.” | “The next plan move, Bd3, runs into ...exd3. Play Ne3 first, then return to the plan.” | … 15. Nxe5 O-O-O 16. Nc4 g5 17. a4 Kb8 18. a5 e5 19. Nxe5 f6 20. Nc4 Be6 → **Ne3** |
| 1 | “The next plan move, Qf4, runs into ...gxf4. Play a4 first, then return to the plan.” | “The next plan move, Bd3, runs into ...exd3. Play a4 first, then return to the plan.” | … 11. hxg3 e6 12. e4 dxe4 13. Nxc4 Qc7 14. Nfe5 Nxe5 15. Nxe5 O-O-O 16. Nc4 g5 → **a4** |
| 1 | “The next plan move, Qf4, runs into ...gxf4. Play a5 first, then return to the plan.” | “The next plan move, Bd3, runs into ...exd3. Play a5 first, then return to the plan.” | … 12. e4 dxe4 13. Nxc4 Qc7 14. Nfe5 Nxe5 15. Nxe5 O-O-O 16. Nc4 g5 17. a4 Kb8 → **a5** |
| 1 | “The next plan move, Qxc3, runs into ...Qxc3. Play Nc4 first, then return to the plan.” | “The next plan move, O-O, runs into ...d5. Play Nc4 first, then return to the plan.” | … 6. exd4 g6 7. Nf3 Bg7 8. Nbd2 Nf6 9. Bd3 Nd5 10. Bg3 Nxc3 11. Qc2 Nc6 → **Nc4** |
| 1 | “The next plan move, Qxc3, runs into ...dxc3. Play Nc4 first, then return to the plan.” | “The next plan move, O-O, runs into ...Bxe5. Play Nc4 first, then return to the plan.” | … 5. Nf3 Bg7 6. c3 O-O 7. Nbd2 c5 8. Bd3 Nd5 9. Be5 Nxc3 10. Qc2 cxd4 → **Nc4** |
| 1 | “The next plan move, Qxf4, runs into ...gxf4. Play h4 first, then return to the plan.” | “The next plan move, O-O, runs into ...fxg3. Play h4 first, then return to the plan.” | … 6. c3 Nf6 7. Nbd2 cxd4 8. exd4 h6 9. Bd3 g5 10. Bg3 f4 11. Nc4 Qc7 → **h4** |
| 1 | “The next plan move, Rc3, runs into ...Bxe3. Play Bf2 first, then return to the plan.” | “Black is threatening ...Bxe3. Bf2 deals with it, then the plan can continue.” | … 16. Ke2 Nc7 17. Rhc1 Nd5 18. R3c2 f5 19. Ne1 b6 20. Nd3 Ba6 21. f3 Bh6 → **Bf2** |
| 1 | “The next plan move, Rc3, runs into ...Nxc3+. Play Nd3 first, then return to the plan.” | “Nd3 brings your knight to d3, where it controls f4, c5, e5. Keep those squares covered as you finish developing.” | … 14. Rc3 d6 15. a3 Kd7 16. Ke2 Nc7 17. Rhc1 Nd5 18. R3c2 f5 19. Ne1 b6 → **Nd3** |
| 1 | “The next plan move, Rc3, runs into ...Nxc3+. Play Ne1 first, then return to the plan.” | “Ne1 brings your knight to e1, where it controls d3, f3, c2. Keep those squares covered as you finish developing.” | … 13. Bxa6 Nxa6 14. Rc3 d6 15. a3 Kd7 16. Ke2 Nc7 17. Rhc1 Nd5 18. R3c2 f5 → **Ne1** |
| 1 | “The next plan move, Rc3, runs into ...Nxc3+. Play f3 first, then return to the plan.” | “f3 takes space and controls e4, g4. That pawn control makes room for your pieces before you return to developing.” | … 15. a3 Kd7 16. Ke2 Nc7 17. Rhc1 Nd5 18. R3c2 f5 19. Ne1 b6 20. Nd3 Ba6 → **f3** |
| 1 | “The next plan move, Rc3, runs into ...Nxc3. Play Nb1 first, then return to the plan.” | “Nb1 brings your knight to b1, where it controls a3, c3, d2. Keep those squares covered as you finish developing.” | … 18. R3c2 f5 19. Ne1 b6 20. Nd3 Ba6 21. f3 Bh6 22. Bf2 Bxd3+ 23. Kxd3 Rhf8 → **Nb1** |
| 1 | “The next plan move, Reg1, runs into ...Na5. Play h4 first, then return to the plan.” | “Black wants to play ...Na5 next. h4 gets in first, then the plan can continue.” | … 12. h3 g6 13. Bd3 d6 14. Ne4 Nc6 15. Qb3 Nxe4+ 16. Bxe4 Qc7 17. Rae1 O-O → **h4** |
| 1 | “The next plan move, Rg1, runs into ...Be6. Play a3 first, then return to the plan.” | “a3 takes space and controls b4. That pawn control makes room for your pieces before you return to developing.” | … 18. Bxe4 dxe4 19. Nb3 Rhe8 20. Rhe1 b6 21. Nd4 Bd7 22. Rad1 a5 23. Nc2 a4 → **a3** |
| 1 | “The next plan move, Rg1, runs into ...Nd5. Play g3 first, then return to the plan.” | “g3 takes space and controls f4, h4. That pawn control makes room for your pieces before you return to developing.” | … 10. Kf1 Nh5 11. Kg1 Ne7 12. Bh4 c5 13. h3 Bd7 14. Kh2 Bc6 15. Re1 Qc7 → **g3** |
| 1 | “The next plan move, Rg1, runs into ...Ne5. Play Nc5 first, then return to the plan.” | “Black wants to play ...Ne3 next. Nc5 gets in first, then the plan can continue.” | … 12. g4 e5 13. Bd3 Nge7 14. f4 exf4 15. e4 dxe4 16. Nxe4 Qh6 17. Re1 Nd5 → **Nc5** |
| 1 | “The next plan move, Rg1, runs into ...Qd6. Play Qf3 first, then return to the plan.” | “Black wants to play ...Ne3 next. Qf3 gets in first, then the plan can continue.” | … 15. e4 dxe4 16. Nxe4 Qh6 17. Re1 Nd5 18. Nc5 b6 19. Bf5+ Kb8 20. Nd7+ Kb7 → **Qf3** |
| 1 | “The next plan move, Rg1, runs into ...Qxg1+. Play Qe2 first, then return to the plan.” | “Black wants to play ...Qh2 next. Qe2 gets in first, then the plan can continue.” | … 18. bxc6 Nf6 19. Bxg3 hxg3 20. Bxa6 O-O 21. Qb5 Ne4 22. Nxe4 Qxe4 23. Re1 Qxg2 → **Qe2** |
| 1 | “The next plan move, Rg1, runs into ...Rxd7. Play Ne5 first, then return to the plan.” | “Black is threatening ...Rxd7. Ne5 deals with it, then the plan can continue.” | … 16. Nxe4 Qh6 17. Re1 Nd5 18. Nc5 b6 19. Bf5+ Kb8 20. Nd7+ Kb7 21. Qf3 Qd6 → **Ne5** |
| 1 | “The next plan move, Rg1, runs into ...bxc5. Play Bf5+ first, then return to the plan.” | “Black is threatening ...bxc5. Bf5+ deals with it, then the plan can continue.” | … 13. Bd3 Nge7 14. f4 exf4 15. e4 dxe4 16. Nxe4 Qh6 17. Re1 Nd5 18. Nc5 b6 → **Bf5+** |
| 1 | “The next plan move, Rg1, runs into ...c5. Play Rad1 first, then return to the plan.” | “Rad1 brings your rook to d1, where it controls d4, d3, d2. Keep those squares covered as you finish developing.” | … 16. Be2 Nf6 17. Bf3 Ne4+ 18. Bxe4 dxe4 19. Nb3 Rhe8 20. Rhe1 b6 21. Nd4 Bd7 → **Rad1** |
| 1 | “The next plan move, Rg1, runs into ...e3+. Play Nc2 first, then return to the plan.” | “Nc2 brings your knight to c2, where it controls d4, b4, a3. Keep those squares covered as you finish developing.” | … 17. Bf3 Ne4+ 18. Bxe4 dxe4 19. Nb3 Rhe8 20. Rhe1 b6 21. Nd4 Bd7 22. Rad1 a5 → **Nc2** |
| 1 | “The next plan move, Rg1, runs into ...e3+. Play Nd4 first, then return to the plan.” | “Black wants to play ...c5 next. Nd4 gets in first, then the plan can continue.” | … 15. Kf2 O-O-O 16. Be2 Nf6 17. Bf3 Ne4+ 18. Bxe4 dxe4 19. Nb3 Rhe8 20. Rhe1 b6 → **Nd4** |
| 1 | “The next plan move, Rg1, runs into ...e5. Play Kg1 first, then return to the plan.” | “Black wants to play ...e5 next. Kg1 gets in first, then the plan can continue.” | … 11. Bxd5 fxg3 12. Bc4 gxf2+ 13. Kxf2 d5 14. Bd3 Bd6 15. Nbd2 O-O 16. Rhe1 Nc6 → **Kg1** |
| 1 | “The next plan move, Rg1, runs into ...g5. Play Qa4 first, then return to the plan.” | “Black wants to play ...Bd6 next. Qa4 gets in first, then the plan can continue.” | … 10. Kf2 d5 11. Re1 Be6 12. Bb5 a6 13. Bxc6+ bxc6 14. c3 Rb8 15. Nbd2 Qf6 → **Qa4** |
| 1 | “The next plan move, Rg1, runs into ...g5. Play b3 first, then return to the plan.” | “Black wants to play ...Qf5 next. b3 gets in first, then the plan can continue.” | … 13. Bxc6+ bxc6 14. c3 Rb8 15. Nbd2 Qf6 16. Qa4 Bd6 17. Qxc6+ Kf8 18. c4 dxc4 → **b3** |
| 1 | “The next plan move, Rg1, runs into ...g5. Play c4 first, then return to the plan.” | “Black wants to play ...g5 next. c4 gets in first, then the plan can continue.” | … 12. Bb5 a6 13. Bxc6+ bxc6 14. c3 Rb8 15. Nbd2 Qf6 16. Qa4 Bd6 17. Qxc6+ Kf8 → **c4** |
| 1 | “The signature move: get the dark-squared bishop out before e3 shuts it in.” | “Black is threatening ...Bxe4. Qf4 deals with it, then the plan can continue.” | … 9. c3 d5 10. Nbd2 e5 11. Bd3 e4 12. Bxe4 dxe4 13. Nxe4 Be7 14. d5 Bf5 → **Qf4** |
| 1 | “The signature move: get the dark-squared bishop out before e3 shuts it in.” | “Black is threatening ...Nxd4. Qf4 deals with it, then the plan can continue.” | … 10. h3 Nd7 11. e4 dxe4 12. Nxc4 Qd8 13. g4 exf3 14. gxf5 Rc8 15. Bh6 O-O → **Qf4** |
| 1 | “The signature move: get the dark-squared bishop out before e3 shuts it in.” | “Black wants to play ...f6 next. Qf4 gets in first, then the plan can continue.” | … 9. Nbd2 Nh5 10. Bg3 Nxg3 11. hxg3 Bg7 12. e4 dxe4 13. Ng5 h5 14. Nxc4 Qc7 → **Qf4** |
| 1 | “The signature move: get the dark-squared bishop out before e3 shuts it in.” | “Qf4 brings your queen to f4, adding protection to g3, d4. Keep those pieces covered while you develop.” | … 15. exd6 Qxd6 16. c5 Qc7 17. Ne5 O-O-O 18. Ndf3 f6 19. Nxg6 Nxg6 20. Rh1 Ne7 → **Qf4** |
| 1 | “axb5 wins a piece. Take what Black offers; the setup can wait a move.” | “axb5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 7. Nbd2 cxd4 8. exd4 Nf6 9. Bd3 Bb5 10. Bc2 a5 11. Ne5 Nc6 12. a4 Nxe5 → **axb5** |
| 1 | “bxa5 wins a piece. Take what Black offers; the setup can wait a move.” | “bxa5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 6. Nbd2 Qb6 7. Qb3 Qa5 8. h3 c4 9. Qc2 Nb6 10. a4 Bf5 11. b4 Bxc2 → **bxa5** |
| 1 | “bxc6 wins a pawn. Take what Black offers; the setup can wait a move.” | “bxc6 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 11. Nxb3 Nxe5 12. Bxe5 Nd7 13. Bc7 Ra7 14. h5 b5 15. Bxa5 Bc2 16. axb5 Bxb3 → **bxc6** |
| 1 | “bxc6 wins a pawn. Take what Black offers; the setup can wait a move.” | “bxc6 wins the exchange. Take what Black offers; the setup can wait a move.” | … 12. a4 a6 13. f3 Nh5 14. fxe4 Qxg5 15. exf5 Qxe3+ 16. Kd1 Be7 17. axb5 Ng3 → **bxc6** |
| 1 | “cxd3 wins a piece. Take what Black offers; the setup can wait a move.” | “Recapture with cxd3. Take back first, then return to the plan.” | … 2. Bf4 Bf5 3. e3 a6 4. Nf3 c5 5. Nbd2 Qb6 6. Bd3 Bxd3 7. dxc5 Qxc5 → **cxd3** |
| 1 | “cxd5 wins a pawn. Take what Black offers; the setup can wait a move.” | “cxd5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 9. Nfd2 h4 10. b4 Qd8 11. Bh2 d5 12. c4 Bd6 13. Bxd6 Qxd6 14. b5 cxb5 → **cxd5** |
| 1 | “dxc5 wins a pawn. Take what Black offers; the setup can wait a move.” | “dxc5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | 1. d4 g6 2. Bf4 c5 3. c3 Bg7 4. e3 Qb6 5. Qb3 d6 6. Nf3 Be6 → **dxc5** |
| 1 | “dxc6 wins a piece. Take what Black offers; the setup can wait a move.” | “dxc6 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 5. Nf3 Bf5 6. Nbd2 Qb6 7. Qb3 c4 8. Qxb6 axb6 9. e4 dxe4 10. d5 exf3 → **dxc6** |
| 1 | “dxc6 wins a piece. Take what Black offers; the setup can wait a move.” | “dxc6 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 4. Nf3 cxd4 5. exd4 Qb6 6. Qc1 Nc6 7. c3 e5 8. Bg3 e4 9. d5 exf3 → **dxc6** |
| 1 | “dxc6 wins a piece. Take what Black offers; the setup can wait a move.” | “dxc6 wins a pawn. Take what Black offers; the setup can wait a move.” | … 10. e4 Bg6 11. Bd3 cxd4 12. Nc4 Qc7 13. cxd4 Nc6 14. Ne3 d5 15. exd5 Bxd3 → **dxc6** |
| 1 | “dxe5 wins a pawn. Take what Black offers; the setup can wait a move.” | “dxe5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 5. Bg3 Nc6 6. c3 Bxg3 7. hxg3 Qe7 8. Nbd2 e5 9. Bb5 Bb7 10. Bxc6 Bxc6 → **dxe5** |
| 1 | “dxe5 wins a pawn. Take what Black offers; the setup can wait a move.” | “dxe5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 3. e3 Nc6 4. Nf3 Bg4 5. c3 a6 6. Nbd2 e5 7. Bg5 Be7 8. Bd3 d5 → **dxe5** |
| 1 | “dxe5 wins a piece. Take what Black offers; the setup can wait a move.” | “dxe5 simplifies. Make the trade now rather than let Black choose when to, then return to the plan.” | … 3. Bf4 cxd4 4. cxd4 d6 5. e3 Nc6 6. Nf3 Qa5+ 7. Nc3 e5 8. Bg3 Be7 → **dxe5** |
| 1 | “dxe6 wins a piece. Take what Black offers; the setup can wait a move.” | “dxe6 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 17. bxa5 Nc6 18. b4 Nxb4 19. Rhb1 Nd5 20. e4 Bh6+ 21. Ke1 Nc3 22. d5 Nxb1 → **dxe6** |
| 1 | “exf5 wins the exchange. Take what Black offers; the setup can wait a move.” | “exf5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 9. Ng5 h4 10. Bh2 d5 11. Qb3 b5 12. a4 a6 13. f3 Nh5 14. fxe4 Qxg5 → **exf5** |
| 1 | “fxe4 wins a piece. Take what Black offers; the setup can wait a move.” | “fxe4 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 14. Nxb5 axb5 15. Qxa8 Bxf5 16. Qxd8+ Kxd8 17. Rh5 Nd3+ 18. Ke2 Be4 19. f3 Nxb2 → **fxe4** |
| 1 | “fxg3 wins the exchange. Take what Black offers; the setup can wait a move.” | “Recapture with fxg3. Take back first, then return to the plan.” | … 16. Bc7 Rc8 17. Bh2 g4 18. hxg4 hxg4 19. Nd2 g3 20. Bxg3 Nxg3 21. Bxg6+ Rxg6 → **fxg3** |
| 1 | “fxg3 wins the exchange. Take what Black offers; the setup can wait a move.” | “fxg3 wins a piece. Take what Black offers; the setup can wait a move.” | … 5. exd4 Bf5 6. Nf3 d5 7. c3 h5 8. h3 Bd6 9. Nbd2 Bxg3 10. Qe2+ Kf8 → **fxg3** |
| 1 | “gxf3 wins a piece. Take what Black offers; the setup can wait a move.” | “Recapture with gxf3. Take back first, then return to the plan.” | … 2. Bf4 d5 3. e3 Qb6 4. Qc1 Bg4 5. Nf3 c5 6. c3 Bxf3 7. dxc5 Qxc5 → **gxf3** |
| 1 | “gxf5 wins a piece. Take what Black offers; the setup can wait a move.” | “gxf5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 8. Qc1 Bg7 9. Nbd2 Nc6 10. h3 Nd7 11. e4 dxe4 12. Nxc4 Qd8 13. g4 exf3 → **gxf5** |
| 1 | “gxh5 wins a piece. Take what Black offers; the setup can wait a move.” | “gxh5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 7. Nh4 Bg4 8. Qc2 h6 9. h3 Bh5 10. g4 g5 11. Be5 gxh4 12. Bxf6 Nxf6 → **gxh5** |
| 1 | “hxg3 wins a piece. Take what Black offers; the setup can wait a move.” | “hxg3 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 5. Nf3 cxd4 6. exd4 Nf6 7. Nbd2 Nh5 8. Bg3 Nxg3 9. Bb5+ Bd7 10. Bxd7+ Nxd7 → **hxg3** |
| 1 | “hxg3 wins a piece. Take what Black offers; the setup can wait a move.” | “hxg3 wins the exchange. Take what Black offers; the setup can wait a move.” | … 4. Nf3 Qb6 5. Qc1 Bd6 6. Bg3 Be7 7. c3 Ne4 8. Nbd2 Nxg3 9. Nc4 Qc7 → **hxg3** |
| 1 | “hxg3 wins the exchange. Take what Black offers; the setup can wait a move.” | “hxg3 wins a piece. Take what Black offers; the setup can wait a move.” | … 4. exd4 e5 5. Bd3 exd4 6. cxd4 d5 7. Bf4 Bd6 8. Bg3 Bxg3 9. Qe2+ Ne7 → **hxg3** |
| 1 | “hxg5 wins a pawn. Take what Black offers; the setup can wait a move.” | “hxg5 first. You win back what Black just took over the next moves, instead of recapturing at once.” | … 7. Nbd2 cxd4 8. exd4 h6 9. Bd3 g5 10. Bg3 f4 11. Nc4 Qc7 12. h4 fxg3 → **hxg5** |

### 6. Generator (`tools/gen_repertoire.py`)

These fixes make the next full regeneration produce the corrected wording and fewer bad moves.

1. **Setup moves must be made by the setup piece**
   - Was: plan candidates were any legal `c1f4`, `e1g1`, ... (`chess.Move.from_uci(u) in board.legal_moves`)
   - Now: `plan_ok(board, uci)`: legal, made by the plan's piece, and e1g1 must really be castling
   - Why: a queen on c1 going to f4 was taught and explained as "The signature move: get the dark-squared bishop out before e3 shuts it in."

1. **Setup explanations made true for the board (`plan_why`)**
   - Was: always `PLAN_WHY[uci]`: "Support d4 with a pawn and give your pieces more room to develop.", "Support d4 with the c-pawn. ...", "King safe, rook on f1. The setup is complete."
   - Now: no "support d4" without a white pawn on d4; "The setup is complete." only when d4, e3, c3, Nf3, Nbd2, Bd3 and the dark-squared bishop are all there, otherwise "Castling is the goal of the setup, so this line ends here."
   - Why: those claims were false in about 1,700 positions

1. **Castling chosen by the engine**
   - Was: "Castle queenside: king on c1, rook on d1. Your king leaves the center and your rook joins the game. The setup is complete." for every such castle
   - Now: side-specific text; "The setup is complete." only when it is, otherwise "This line ends here."
   - Why: wrong side possible, and completeness was false

1. **"Recapture"**
   - Was: any capture on the square of Black's last move
   - Now: only when Black captured on that square in the unbroken run of captures ending with Black's last move (`black_took`); 6...Bxd3 7.dxc5 Qxc5 8.cxd3 is a recapture, 5...e5 6.dxe5 is not
   - Why: "Recapture with dxe5. Take back first..." after a pawn push that captured nothing

1. **"Black traded on d4"**
   - Was: any Black move landing on d4
   - Now: only a capture on d4
   - Why: non-captures were called trades

1. **...Qb6 reaction**
   - Was: after any ...Qb6 with b2 undefended, always mentioning axb3 and axb6
   - Now: only when the queen on b6 attacks a pawn on b2; axb3 / axb6 clauses need pawns on a2 / a7
   - Why: clauses named pawns that weren't there

1. **Reactive moves made by the right piece**
   - Was: only legality was checked
   - Now: the moving piece is checked too (Qb3 must be the queen, Bg3 the bishop)
   - Why: same queen/bishop confusion as above

1. **"Wins material" counting (`gain`)**
   - Was: material counted from the current board
   - Now: counted from before Black's captures, walking back through any White capture Black took back on the same square; new wording "{san} first. You win back what Black just took over the next moves, instead of recapturing at once."
   - Why: taking back a piece was called "wins a piece"

1. **"The next plan move, X, runs into ..."**
   - Was: any punished entry, including queen/king moves on setup squares
   - Now: only real setup moves made by the setup piece
   - Why: "The next plan move, Qf4, ..." named a queen move as the plan

1. **Lines end at real castling**
   - Was: `castled = any(m.uci() in ("e1g1", "e1c1") for m in after.move_stack)`
   - Now: `castled = board.is_castling(move)`
   - Why: a rook going e1-g1 ended a line as if White had castled

1. **Tolerance for setup moves**
   - Was: `LOOSE = 100`: a setup move could trail the best move by a full pawn
   - Now: `LOOSE = 70`
   - Why: at 60k nodes a 70-100 cp estimate was often more than a pawn at 1.5M; 91 of the 184 errors were setup moves

### 7. Tests

- `ChessTextTest` (new, runs in CI): replays every line; setup wording needs the setup piece; recapture / "traded on" / "win back" claims checked on every move order into a position; "Support d4" needs the pawn; "setup is complete" only when complete; b2 / axb3 / axb6 claims; castling text only for real castling; `judge()` piece checks.
- `TrainerTest.nearlyEveryLineFinishesTheSetup`: was `if (n.uci == "e1g1" || n.uci == "e1c1") castled += odds[i]`, now also requires the king on e1 — a rook move e1-g1 was counted as castling.
- `ci/test_repertoire.py` (new, runs in CI without a chess library): children numbered after parents, every node reachable, no duplicate replies, positive weights, and no move in `tools/known_mistakes.json` taught or called playable.
- `tools/audit_repertoire.py`: explanation truth checks, every move order into a node, the known-mistake list, castling counted only for White.
- `tools/test_generator.py`: explanation truth tests for the generator rules above.

## Kept, noted

- 1...Nh5 against Bf4 is met by Bg3 (standard). Bg5, Be3 and the others stay accepted as "Playable".
- 1.d4 c5 is met by 2.c3 rather than the objectively stronger 2.d5: within tolerance and keeps the London structure.
- Where no setup move is within tolerance the engine's move is taught, so some repaired lines leave the London (e.g. 3.d5 against 1.d4 c5 2.c3 Nc6, because 3.Bf4 cxd4 4.cxd4 Qb6 costs material). Weighted castling share is 92.26% (was 92.63%).
- 1.d4 e6 2.Bf4 Bd6 3.Bg3 Be7 4.e3 b6 5.Nf3 c5: 6.d5 is taught. Bd3 passed the 0.70 rule once but measured 0.94 and 1.00 pawns behind in later runs, too close to the limit.
- Jobava London (2.Nc3) and 2.Nf3 move orders are not part of this repertoire; not added.
- King's Indian setups keep e3 / Nf3 / c3 / Be2-or-Bd3 with h3 when needed; sound, unchanged.
- "Costing about X pawns" figures come from the generator's 60k-node searches (1.5M for repaired positions) and are approximate. Two 1.5M searches of the same move can differ by 10-30 cp.
- 10 positions reached at different move numbers teach different moves (the app keys cards by position). Both moves are engine-checked; pre-existing behaviour.
- Realistic Black mistakes stay in the reply sets because club players play them; the app teaches the punishment.
- 153 sweep flags in 2.0 (and the unconfirmed flags in regrown lines) were within a pawn at 1.5M nodes and kept.
- Demoted setup moves get "part of the setup, but X comes first" (not "Correct"); the taught move is still the one drilled.
- "Wins the exchange" is the generator's wording for any net gain of 2 points.
- Two last regrown flags were re-checked at 1.5M and kept: 0.41 and 0.73 pawns behind best.

## Final counts

- Positions: 14,586 in 2.0, 14,839 in 2.1 (14,816 unique). Every one replayed and text-checked (python-chess and the app's Kotlin move generator).
- Engine: all 14,586 2.0 positions plus 2,264 regrown positions swept; 436 flags re-checked at 1.5M nodes across four repair rounds.
- Taught moves more than 1 pawn worse than best: 184 confirmed in 2.0 (142 replaced in place, 42 removed with their lines) plus 22 found and fixed in regrown lines. Remaining: 0.
- Explanations rewritten: 2,283 2.0 positions in total; 1,912 of them still exist and are listed above (302 distinct texts).
- False punishments removed: 108 in surviving 2.0 positions (134 found; the rest sat in removed lines), plus 32 in regrown lines.
- Known-mistake regression list: 184 entries in `tools/known_mistakes.json`; 19 had resurfaced as "Playable" alternatives during regrowth and were removed.

## Re-running the checks

```sh
python3 tools/audit_repertoire.py              # replay, explanation truths, known mistakes (needs python-chess)
python3 -m unittest discover -s tools -p "test_*.py"
python3 -I -m unittest discover -s ci -p "test_*.py"   # structure + known mistakes, no chess library (runs in CI)
./gradlew :app:testDebugUnitTest                # ChessTextTest and TrainerTest replay every line
# Engine pass (Stockfish on PATH; slow):
python3 tools/engine_audit.py --nodes 100000 --jobs 3 --out audit.json
# Re-check flags at 1.5M nodes, then apply decisions without regenerating everything:
python3 tools/repair_repertoire.py --fixes fixes.json   # replace / demote / punish
python3 tools/fix_repertoire_text.py                     # re-derive explanations
```

`tools/known_mistakes.json` lists every move this audit removed. The CI test and the audit fail if a regenerated repertoire teaches one again or calls it playable.
