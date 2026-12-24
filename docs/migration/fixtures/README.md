# Behaviour fixtures for the migration

## Source-derived cases

[scenarios.json](scenarios.json) is a compact test specification, independent of any wire format. Replay the two sequences in order with fresh state for each sequence. Coordinates are zero-based [x, y]. Use an existing match and authenticated actors. Compare the specified fields only. A rejection leaves game and invitation state unchanged. Legacy system message strings identify outcomes that can become typed errors.

- **Bot game** — Fix both placements and the starter after ship confirmation. Script the bot shot to isolate turn resolution from random targeting. Each player starts at Turn(1, None). Submit one Simple attack per step. Check wrong actor, stale turn and already targeted water separately. A submarine occupies one cell. The final attack sinks the only enemy ship. See GameService.sendTurnAttacks, updateGameWithTurnAttacksUnsafe, ServerEnemyBoard.updateMarks and Ship.Submarine.
- **Invitation** — Use distinct connected client IDs. Append the top-level rules to each startPreGameWithPlayer call. Ben answers in responder-first order. One acceptance permits one pre-game and sends both players their views. Compare GameServiceTest invitation tests and GameService.playerInviteAnswer and startPreGameWithPlayer. The replay check follows the removal of the acceptance.
- **Clock** — Evaluate each case independently with a fixed last update instant. GameService.updateGameTime consumes the turn allowance before the total, clamps at zero and awards the opponent a win at exact expiry. Keep the inactive clock unchanged. Use nanoseconds when porting to TestClock.

These expectations come from the pinned service source. They have not been executed against a live server. Convert them to executable tests in 4A, 4B and 7A.

## Executable puzzle compatibility check

[submarine.json](submarine.json) is a minimal version 1.0 persistence example for PuzzlesUtils.load. The filename supplies the puzzle ID. The 1×1 board intentionally exercises the codec independently of generator limits. Expect one unrotated submarine at the origin, an empty mark without a turn, no history and a CorrectShipBoardMarks solution. Keep the solution server-side.

From the repo root, with Java 11, sbt and the baseline Git object available, run

```sh
bash docs/migration/fixtures/check-puzzle.sh
```

Set SBT to an absolute launcher path if needed. The script extracts only the pinned game and utility sources to a temporary directory. It uses Scala 2.13.8 and ZIO JSON 0.1.5 with AVSystem commons-core 2.2.9 supplied directly for the legacy annotations. [CheckPuzzle.scala](CheckPuzzle.scala) checks the saved JSON against a constructed Puzzle, round-trips the encoder and rejects an empty object. It does not exercise file discovery, the full sbt build or the generator. Reuse this JSON on JVM and JS in 2A.
