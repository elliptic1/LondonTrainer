# Opening data format (version 1)

London Trainer ships every course as local JSON assets under `app/src/main/assets/openings/`. One registration, one application ID and one analytics setup serve all courses.

## Registry and manifest

Add the opening ID to `app/src/main/assets/openings/index.json`. The index contains `format: 1`, `default: "london"` and an ordered array of IDs at `openings`. The picker groups by the side the user plays and preserves registry order within each group. Use a lowercase ID made of letters and optional hyphen separators. Once shipped, keep the ID stable because progress, reminders and analytics use it.

Put `opening.json` in the matching folder. Its required fields are:

| Field | Type and meaning |
| --- | --- |
| `format` | Integer `1`. |
| `id`, `name`, `short` | Stable folder ID, full picker name and short name for use in sentences. |
| `side` | `"white"` or `"black"`, the side the user plays. Black is displayed at the bottom when the user plays Black. |
| `complete` | Boolean. Debug builds offer every registered opening. Release builds offer completed courses. Keep London complete. |
| `accent` | Opaque RGB color as `"#RRGGBB"`. |
| `summary` | One sentence for the picker. |
| `tree` | JSON filename in the same folder, normally `"repertoire.json"`. |
| `plan` | Ordered array of `{"uci":"e7e6","label":"e6","piece":"P","why":"Prepare …d5."}`. UCI is lowercase. Labels use SAN without move numbers. Use uppercase `PNBRQK` for either side. The generator uses the order to break ties among sound plan moves. Include `why` for every new plan move. |
| `guide` | Object with `setup` (coach text) and `line` (a full, legal UCI sequence from the standard initial position). The player's moves must be the manifest's plan moves in order. The board shows the position after the selected player move. |

Optional manifest fields:

- `orderNotes` is an array of `{"played":"e2e3","expected":"c1f4","text":"…"}`. The coach uses the note when a user attempts a setup move out of order.
- `guide.tests` is an array of `{"move":"…","answer":"…","why":"…"}` and `guide.ideas` is an array of `{"title":"…","text":"…"}`.
- `guide.traps` is an array of objects with `title`, `why` and `line` (an array of `[uci,san]` pairs). Each starts from the standard initial position. Include the conditions that make the tactic work and any important defense.
- `legacy` is London's existing v1 node-ID map. London can omit `guide.line` for its original setup-only diagram and get its move explanations from the repertoire.

## Repertoire tree

The root is an object with `format: 1`, a nonempty `nodes` array and a `groups` array. London's original tree without the `format` key is accepted for compatibility. `source` records the origin of the reply weights. The generator also writes `engine` with the engine name, per-analysis node budget and maximum player moves.

- A node is a position with the user to move. Its ID is its zero-based index in `nodes`.
- For White, node 0 is the standard initial position. Omit `first`.
- For Black, add a nonempty `first` array of replies from the standard initial position, for example `[["e2e4","e4",1,0]]` for the French. The app plays one of these moves before asking for the user's first move.

| Node field | Type and meaning |
| --- | --- |
| `u`, `s` | Recommended move in UCI and SAN, respectively. Include SAN check and mate suffixes where applicable. |
| `t`, `w` | Move tag and a nonempty, board-specific explanation. Use `plan` for a setup move and `react` for a response to a specific threat. The generator can produce other tags for engine-selected moves. |
| `b` | Array of opponent replies after `u`, using the same `[uci,san,weight,next]` tuples as `first`. `[]` ends the line. |
| `a` | Optional array of distinct playable UCI alternatives. |
| `r` | Optional map from a legal but rejected UCI move to `[replySan,lossCp,replyUci]`. The reply is played after the rejected move. Both reply fields can be null. `lossCp` is the positive centipawn loss versus the best move for the player. |
| `h` | Optional `[san,uci]` for an opponent threat. Evaluate it from the same board with the opponent to move and en passant cleared. |

Reply weights are positive integers relative to the other replies at that position. Use a weight of 1 for a single curated reply. Use unique reply moves per position and keep weights small. Point every regular reply to a higher node ID so the graph stays acyclic. Every node must be reachable. Paths sharing a node must reach the same board, side, castling rights and usable en passant square.

A practice shortcut is `{"n":"Advance Variation","d":"Challenge the pawn chain.","p":["e2e4","d2d4","e4e5"]}`. Its prefix consists only of opponent moves, with the repertoire's move interleaved automatically. With Black, the first entry is White's first move. Every prefix must resolve to a player node. Use `groups: []` for a course with no shortcuts.

## Generator and audits

Run from the repository root with a Python environment containing `python-chess` and Stockfish on PATH. For each non-London opening, edit `tools/openings/<id>.json`. Its only required field is `source`, an object describing where the weights came from. Optional controls:

- `book` supplies reply overrides as `{"after":["e2e4","e7e6"],"replies":[["d2d4",1]]}`. `after` contains all plies from the standard initial position up to an opponent turn. Use `after: []` to choose White's first moves for a Black opening. Supply positive integer weights.
- `tests` maps opponent UCI moves to SAN. The generator can include a legal, engine-checked test when it is absent from the ordinary replies.
- `groups` contains objects with `name`, `blurb` and `prefix` as described for shortcuts above. Verify every prefix after generation, especially if the engine changes a player move earlier in the line.
- `width` is an array of positive reply caps after the player's first, second and subsequent moves. Its last value repeats. `max_moves` caps the number of player moves. `stop_at_castle` defaults to true and can be set to false for a line that continues after the player castles.
- To use game counts, supply `tools/frequencies/<id>.json.gz`, an EPD-to-`{uci:count}` map. An optional `tools/frequencies/<id>-source.json` supplies its provenance. Without counts the generator uses the curated book and engine replies.
- Optional functions in `tools/openings/<id>.py` customize `reactive(board)` (returns legal UCI and explanation pairs), `setup_complete(board)` (returns a boolean), or `plan_why(board, uci)` (returns context-sensitive lesson text). The default generator uses London's existing rules for `--opening london`.

Generate and audit a French candidate without overwriting the checked-in tree:

```sh
python3 -I tools/gen_repertoire.py --opening french --nodes 60000 --output /tmp/lt22-french-candidate.json
python3 -I tools/audit_repertoire.py --opening french --tree /tmp/lt22-french-candidate.json
python3 -I tools/engine_audit.py --opening french --tree /tmp/lt22-french-candidate.json --nodes 500000 --jobs 2 --out /tmp/lt22-french-candidate-audit.json
```

Use the venv's Python path if it is not activated. The generator writes the explanation review list next to the candidate as `<output>.review.json`. It resumes from a local checkpoint and caches analysis in SQLite. `--limit N` is a quick tooling check and requires `--output`. The legality audit replays the tree and checks SAN. The Stockfish audit streams results to `<out>.jsonl` and records the inputs beside it so a resume cannot mix different trees or node selections. Use a fresh `--out` after changing the candidate. Without `--tree`, both audit scripts read the manifest's asset. Use `--only 0,1` on the engine audit to spot-check specific nodes.

## Add or finish an opening

1. Add the manifest, registry entry and generator configuration. Keep `complete: false` during content development.
2. Build a draft with at least one real line, then expand coverage to the relevant opponent replies and traps. Audit the candidate and read the move explanations on their boards. Review the generator's explanation list and investigate Stockfish's largest reported drops.
3. Copy the reviewed candidate to the manifest's tree path. Verify the guide setup, trap notes, practice shortcuts and both the drill and explorer from the selected side.
4. Run `./gradlew :app:testDebugUnitTest :app:lintDebug`. The data test checks every registered tree, including preview openings, using the Android app's chess engine. Set `complete: true` once the course is ready for release and rerun these checks.

London keeps its existing `trainer` progress file and its existing reminder keys. Other courses use `trainer-<id>` for progress and separate reminder settings. Cards use board-position keys so node IDs may change when a tree is rebuilt.
