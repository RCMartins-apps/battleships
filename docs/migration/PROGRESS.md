# Migration progress

[Architecture](PLAN.md) · [Legacy inventory](REFERENCE.md) · [Agent workflow](../../AGENTS.md)

## Current handoff

**Migration complete through 8B.** The root build is authoritative. Consult README.md for development, packaged verification and rollback. Any deployment is a separate operator decision.

**Commands** — See [root build](../../README.md).

Entries through 8A use the historical modern/ paths. Since 8B run those commands from the repository root.

## Backlog and acceptance checks

Run in order unless a dependency is blocked. 1A can proceed independently of 0B. Each checkbox needs evidence in this file or the linked inventory. If splitting an item, keep its original ID and acceptance criteria.

- [x] 0A Pin both baselines, map legacy services and inventory RPC names.
- [x] 0B Record fixtures and expected behaviour for bot turns, invalid moves, invite acceptance, timer expiry and puzzle decoding. Distinguish source-derived expectations from observed results.
- [x] 1A Create isolated modern sbt build and CI compile job. Show shared JVM and JS tests actually run and both server and Laminar client compile under Java 21.
- [x] 1B Add Vite, pinned JS tooling and health route. Prove a browser displays the response from ZIO HTTP through the dev proxy. Document clean startup and hot reload.
- [x] 2A Port board, ships, rules, turns, bonuses and puzzle models. Run both targets against placement, rotation, collision, boundary and puzzle fixtures.
- [x] 2B Define protocol, typed errors and safe player views. Cross-decode JVM/JS golden messages, reject malformed input and verify hidden cells stay private.
- [x] 3A Add guest and named sessions, restoration, logout and authenticated sockets. Test expired sessions, duplicate names and unauthorized upgrades.
- [x] 3B Implement registry, chat, event delivery and reconnection. Verify two clients, history, slow consumer handling and stale disconnect cleanup.
- [x] 4A Extract pure game transitions. Verify placement cancellation, invalid turns, special attacks, bonus turns, marks, victory and quit.
- [x] 4B Add match queues, timers and bots. Test duplicate attacks, simultaneous timeout, independent games and resource cleanup. Finish a bot game through the protocol.
- [x] 5A Implement Laminar shell, routing, state, sessions, dialogs, chat and both languages. Verify refresh, logout and remounts.
- [x] 5B Recreate mode menus, rules and fleet presets. Verify saved presets and start a configurable bot game from the browser.
- [x] 6A Port canvas rendering and input. Test resizing, rotation, pointer selection, touch, marks, previews and cleanup.
- [x] 6B Finish the bot journey in Playwright including timers, results and rematch. Check both desktop and mobile layouts against the redesign.
- [x] 7A Finish multiplayer. Test two isolated browser contexts through invite, rule changes, placement, requests, time adjustments, reconnection, completion and quit. Inspect each player's network payloads for leaks.
- [x] 7B Restore puzzle generator, files, solutions and progress. Play a legacy fixture and a new puzzle. Verify repeated completion cannot inflate counts.
- [x] 8A Fill every parity evidence cell. Run all three modes against production assets, review packaging, rollback, CI and deployment configuration.
- [x] 8B After parity, retire legacy modules, promote modern build, remove obsolete plugins, globals and dependencies. Verify clean build, tests, production startup, dependency reports and source imports free of Udash. Update README, cloud instructions and AGENTS.md.

## Updating the handoff

Replace the current handoff after each increment. Keep a compact evidence entry per completed ID below, moving earlier evidence here when replacing the handoff. Include exact commands, results, test paths and any unverified assumptions. For blocked items record the failure, attempted fixes and what changes the outcome. Set the next action to a specific file and expected result. When 8B passes, record final verification and close the migration.

## Completed work log

- **0A** Compared the pinned revisions with git diff and git grep. The [reference](REFERENCE.md) covers 39 unique RPC method names. Full legacy startup was blocked by plugin resolution.
- **0B** [Fixture guide](fixtures/README.md) covers six bot-game steps, six invite steps and four clock boundaries. Source-derived only. Checked JSON consistency and shell syntax. From the repository root, `SBT=/workspace/.scala-tools/sbt bash docs/migration/fixtures/check-puzzle.sh` compiled the isolated legacy model on Java 11 and passed fixture decoding, round-trip and malformed-object rejection. Full service tests remain unrun.
- **1A and 1B** Java 21, Node 24. Ran the documented clean build with the cloud launcher settings. HealthTest passed 2 tests per target. ZIO HTTP served /health, npm ci and Vite build succeeded and Playwright verified the response and Laminar text in Chromium. CI configured, remote result unverified.
- **2A and 2B** From modern/ ran `./cloud-sbt test`. Eight tests passed on each target. DomainTest checks legacy puzzle decoding, rotations and placement. WireTest verifies identical JSON, malformed requests and the live view shape. Repeat privacy checks against real per-player projections in 7A.
- **3A and 3B** From modern/ ran `./cloud-sbt server/test server/run` (3 GatewaySpec tests passed). From web/ ran `CHROMIUM=/usr/bin/chromium node sessions.mjs` with Vite. Three contexts verified HTTP sessions, unauthorized sockets, invitations, private chat, deduplication, replacement connections and logout. Chat rooms start on acceptance. Match start and client retry logic remain for later phases.
- **4A** From modern/ ran `./cloud-sbt server/test`. Seven server tests passed including MatchSpec placement, invalid turn, hit, bonus radar, clock boundaries and win scenarios. BotHelper compiles with its original algorithms.
- **4B** From modern/ ran `./cloud-sbt server/test` (10 passed). TableSpec covers clock races, stale requests, bot decisions, isolation and cleanup. Ran `server/run` and the sessions.mjs command with Vite. Completed a 1×1 bot game through the socket including placement, fire, victory and quit. Limits in Match.validRules are provisional. Larger games and multiplayer still need browser checks.
- **5A and 5B** From modern/ ran `./cloud-sbt test client/fastLinkJS` (8 JVM, 8 JS, 10 server tests passed). With server/run and Vite running, in modern/web set CHROMIUM=/usr/bin/chromium and ran `node phase5.mjs`, `npm test`, `node sessions.mjs` and `npm run build`. All passed. Two browser contexts tested language remounts, invite dialog, chat history after refresh, saved rule changes, a 9×9 four-ship bot match restored at placement, logout and guest login. Vite warns about the fast-linked chunk size. Legacy preset cookie import remains unverified.
- **6A** Added SeaGrid, Deployment and GameScreen. Compared against the pinned BoardView placement, own/enemy charts and turn hints by source inspection. Checked desktop and touch screenshots. From modern/ ran `./cloud-sbt test client/fastLinkJS` (8 JVM, 8 JS, 10 server tests passed). MatchSpec checks clock projections and turn boundaries.
- **6B** With server/run and Vite running, in modern/web exported CHROMIUM=/usr/bin/chromium and ran `node phase6.mjs`, `node sessions.mjs`, `node smoke.mjs`, `node phase5.mjs` and `npm run build`. All passed. Playwright checked rotation, invalid cells, undo, auto-place, DPR resizing, persisted notes, clock countdown, salvo revisions, turn history, results, rematch and observer disposal. Final run took 2 desktop and 10 touch turns. Vite still warns about the fast-linked chunk size. Touch coverage uses Chromium emulation.
- **7A** Gateway and Table now run two-player matches with negotiated rules, private views and chat. From modern/ ran `./cloud-sbt test server/run` and `./cloud-sbt client/fastLinkJS` (8 JVM, 8 JS, 14 server tests passed). With Vite and server running, in modern/web exported CHROMIUM=/usr/bin/chromium and ran `node multiplayer.mjs`, `node smoke.mjs`, `node sessions.mjs`, `node phase5.mjs`, `node phase6.mjs` and `npm run build`. All passed. Two isolated Chromium contexts checked a timed 6×6 game, both recipients' WebSocket payloads, rule negotiation, edit consent, placement cancellation, chat, gifts, refresh, result, rematch and exit. Coverage is local and uses a single ship per player. Vite still warns about bundle size.
- **7B** Implemented Puzzles, authenticated HTTP requests, session progress, PuzzleScreen and puzzle browser coverage. From modern/ ran `./cloud-sbt test server/run` with BATTLESHIPS_PUZZLES set to a temporary directory seeded with submarine.json, and `./cloud-sbt client/fastLinkJS`. Passed 8 JVM, 8 JS and 17 server tests. PuzzleSpec checks unique solutions, file reload, malformed input, concurrent retries, reveal and session isolation. From modern/web with Chromium and the same directory ran `node puzzles.mjs`. Fixed a duplicate load on session sync. Final run passed all 12 puzzles (legacy and 11 new three-ship boards across 6×6, 7×7 and 8×8), wrong answers, repeated submissions, refresh, reveal and Portuguese UI. Also passed `node smoke.mjs`, `node phase5.mjs`, `node multiplayer.mjs` and `npm run build`. Vite warns about the fast-linked chunk size. No historical puzzle collection was available beyond the fixture. The generator and session limits are documented in PLAN.md.
- **8A** Verified the release before cutover. From modern/ ran `./cloud-sbt client/fullLinkJS`, `./cloud-sbt server/stageServer`, Vite build in web/, archived dist, lib and start, then ran `CHROMIUM=/usr/bin/chromium scripts/verify`. Six browser suites passed against the unpacked ZIO server on 5183, including desktop and touch bots, two-player privacy, legacy and generated puzzles. Verified private files and development JS return 404. Reviewed parity inventory, rollback and old SSH workflows. Replace obsolete Java 11 deployment jobs in 8B. No deployment.
- **8B** Promoted the build, removed legacy modules, plugins and deployment workflows, updated Cloud instructions, AGENTS.md, README and CI. The tested pre-cutover checkpoint is `7cc6d6f`. From root ran `SBT=./cloud-sbt scripts/package` with Java 21 and Node 24, including clean tests (8 JVM, 8 JS, 17 server), fullLinkJS, both dependency trees, npm ci and Vite. Ran `./cloud-sbt client/fastLinkJS` separately. No Udash references in application sources, build definitions, lockfile, dependency trees or archive library names. Checked npm ls, script syntax and local documentation links. `CHROMIUM=/usr/bin/chromium scripts/verify` passed all six browser suites against the extracted archive including legacy fleets-0 import, desktop and touch (3 and 8 turns), multiplayer and 12 puzzles. Production JS is 392 kB gzipped with a Vite chunk warning. Verification was local. Hosted CI and live deployment were not tested.
