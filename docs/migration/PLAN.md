# Replacing Udash in Battleships

[Progress and acceptance checks](PROGRESS.md) · [Source and behaviour inventory](REFERENCE.md)

## Final architecture

The Scala 3 build now lives at the repository root. See the [README](../../README.md) for supported commands. The following delivery plan records the migration history. Git revision `7cc6d6f` is the tested pre-cutover package baseline under modern/. The final build separates optimized and development linker output so a local development rebuild cannot replace the production input.

The archive contains Java runtime dependencies, compiled application jars, a launcher and the optimized Vite bundle. ZIO HTTP serves the in-memory asset map and the API on one origin. CI unpacks and tests this archive on a fresh port before uploading it. Obsolete SSH deployment jobs were removed. Deployment requires separate operator action.

## Delivery strategy

Build a working bot game first. A guest should be able to choose a default fleet, place ships, take turns, finish and play again. This exercises the server, shared protocol, canvas and client lifecycle before adding multiplayer complexity. Keep the legacy implementation available for comparison. Add multiplayer and puzzles, then switch packaging and remove Udash.

The required destination is ZIO on the server and Scala.js with Laminar in the browser. The following are engineering defaults. Record changes and their reasons here when implementation evidence warrants them.

## Build and ownership

Start with a standalone sbt build under `modern/` so legacy project plugins cannot prevent new tasks from loading. Use Java 21, a supported Scala 3 LTS line, compatible sbt and Scala.js versions and pinned dependencies. Verify a clean build before committing version choices. Use the existing package prefix `pt.rmartins.battleships`. At cutover promote the new build to the repository root and update commands, CI and cloud setup instructions together.

| Proposed module | Owns | Dependency boundary |
| --- | --- | --- |
| shared | Domain, safe player views, protocol, errors, ZIO JSON codecs | Cross-build JVM and JS. No DOM, JVM IO or network |
| server | ZIO 2, ZIO HTTP, sessions, game execution, bots, puzzles, chat | Depends on shared JVM |
| client | Scala.js, Laminar, Airstream, routing, canvas | Depends on shared JS |
| web | Vite, CSS, assets, translations and development proxy | Load Scala.js ES modules, lock Node dependencies |
| e2e | Playwright browser journeys | Exercise the packaged app as well as development mode |

Use explicit constructors and ZLayer for server composition. Keep in-memory storage initially and preserve file-based puzzle compatibility. Document what resets on process restart. Avoid adding persistence or changing game balance during the port.

## Server execution

- Replace Jetty and Udash endpoints with ZIO HTTP. Start with GET /health. Use HTTP for session creation, restoration and logout, puzzle selection, solution, completion and statistics. Authenticate the /ws upgrade and validate browser origins. Prefer same-origin, HttpOnly session cookies with appropriate Secure and SameSite settings. Derive the player from the session on every operation.
- Keep SessionService, ConnectionRegistry, LobbyService, ChatService, GameService, BotService and PuzzleService focused. Use Ref or STM for atomic registry and membership changes across games. Prevent two simultaneous invitations from putting a player in multiple matches.
- Serialize player, bot and timeout commands through one bounded queue per match. A scoped consumer calls a pure transition from state and command to typed rejection or new state and events. Pass time and random choices explicitly. Validate turn and membership before applying any action. Discard stale bot and timeout results. Release queues, timers and registrations when games end.
- Replace global locks and sleeping threads with scoped fibers, ZIO Clock and schedules. Keep expensive bot decisions and puzzle generation outside critical sections. Isolate blocking file IO. Use ZIO Test and TestClock for timing and race cases.

## Transport contract

Define versioned ClientCommand and ServerEvent ADTs with explicit JSON discriminators and golden JVM/JS fixtures. Preserve each operation in REFERENCE.md. Include a command ID for retries, match ID where applicable, expected turn or revision and correlated success or typed failure. Reject malformed, oversized and unauthorized requests. Never accept a client-supplied identity as authority.

Start with complete player-specific snapshots. Separate internal Game from outbound views. Exclude hidden enemy ships and unrevealed puzzle solutions from every outgoing path including errors and reconnects. Deduplicate commands per session and match across reconnects. Publish monotonic revisions. Ignore stale updates and resynchronize on gaps. Give each connection a bounded outbound queue and disconnect slow consumers with a resync path. A stale connection closing must not unregister its replacement.

## Client and visual direction

Use Waypoint for routes if needed. Keep session, connectivity, menu, chat, puzzle and server snapshots separate from ephemeral hover, selected attacks, placement previews, modal and chat state. Feed user actions and decoded events into state transitions. Derive Signals from Vars, render dynamic children with Laminar and use keyed lists for chat. Avoid copying presenter listeners into global observers.

Compose navigation, session controls, bot setup, multiplayer lobby, puzzles, fleet and rules editor, board pair, status, timer, attack controls, chat and dialogs. Preserve English and Portuguese keys. Migrate Udash CSS to ordinary CSS and variables. Bootstrap styles can help during transition. Replace global modal, collapse and cookie scripts. Preserve valid saved fleet presets independently of session credentials.

Keep Canvas 2D. Extract layout, coordinate mapping, ship and attack drawing, board marks and fleet previews from BoardView. Derive immutable render inputs from state and viewport. Use ResizeObserver, device pixel ratio, pointer events and batched animation frames. Test cell boundaries, rotations and resize on desktop and touch. Unmounting and remounting must leave one set of handlers.

## Cutover

Use the [tracker](PROGRESS.md) as the release checklist. Run packaged browser journeys, review protocol privacy and compare all legacy workflows before retiring old modules. Preserve a known working release reference for rollback. Validate packaging and CI without deploying to production. Keep deployment credentials outside the build and separate deployment jobs from tests.

## Puzzle generation and scoring (7B)

Keep version 1.0 CorrectShipBoardMarks files and their filename IDs. Generate a small collection on startup with three small ships on 6–8 cell square boards. Use a legal placement search to remove redundant water clues and guarantee unique occupied cells. This replaces the legacy bot simulation for new clues. Imported puzzles retain their original salvo history. WinInXTurns had no implemented legacy generator and remains unsupported.

The authenticated puzzle endpoint accepts Next, Check and Reveal. Credit an exact answer once per session and puzzle ID. Revealing an unsolved answer makes that puzzle ineligible for credit in that session. Once the collection is exhausted, allow replay. The collection survives restarts on a persistent filesystem. Keep it outside public assets.
