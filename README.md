# Battleships

Play against a bot, invite another player or solve a fleet puzzle. The server uses Scala 3 and ZIO HTTP. The browser uses Scala.js, Laminar and Canvas. Both share the rules and JSON protocol.

## Play on Windows 10 or 11 (64-bit)

1. Sign in to GitHub and open [Battleships builds](https://github.com/RCMartins-apps/battleships/actions/workflows/verify.yml?query=branch%3Amaster). Select a successful master run with the Windows job.
2. Under **Artifacts**, download **Battleships-Windows-x64**. Use **Extract All** to unpack the ZIP into a folder.
3. Double-click **Play.cmd** and leave the console open. If the browser does not open automatically, visit http://127.0.0.1:5183 once the console says the game is ready.

The ZIP includes a Java 21 runtime and the compiled game. You can play without installing Node, npm, sbt or Java. Close the console to stop the server. Sessions and active games end when the server stops. Puzzle files stay in `%LOCALAPPDATA%\Battleships\puzzles`.

The launcher accepts connections only from this PC. Use a private browser window as a second player for local multiplayer. For network play see the release package instructions below.

## Development

From the repository root use Java 21, sbt and Node 24. Cloud checkouts with /workspace/.scala-tools/sbt.jar can substitute ./cloud-sbt for sbt to use system Java and a writable cache.

1. Run `sbt clean test server/compile client/fastLinkJS`.
2. Run `sbt server/run` and leave it running on port 8080.
3. In web/ run `npm ci` and `npm run dev`. Vite on port 5173 proxies /health, /api and /ws. Expect “Server ready”.
4. For Scala.js edits run `sbt '~client/fastLinkJS'` from the root in a separate terminal. Vite reloads generated modules. Restart server/run after server changes.
5. In web/ run `CHROMIUM=/usr/bin/chromium npm test` with both services running. Alternatively install Playwright Chromium with `npx playwright install chromium` and run `npm test`. For a production bundle run `sbt client/fullLinkJS` from the root, then `npm run build` in web/. Vite uses web/optimized for builds and web/generated for development.

Use the exact browser origin http://localhost:5173 in development. Set BATTLESHIPS_ORIGIN for another origin. HTTPS enables Secure cookies. Session tokens, names, chat and rooms are memory-only and reset on process restart. Sessions expire after 24 hours. Run `CHROMIUM=/usr/bin/chromium node sessions.mjs` in web/ against a fresh server to test three isolated contexts.

### Windows development troubleshooting

Keep `sbt server/run` running from the repository root. Wait for **Server started** before loading the page. If Vite reports an HTTP proxy reset, compare the direct and proxied health checks in PowerShell.

```powershell
curl.exe -i http://127.0.0.1:8080/health
curl.exe -i http://localhost:5173/health
```

Both should return HTTP 200 with `{"status":"ready"}`. A 401 from `/api/session` before login is expected. If the first check fails, inspect the sbt console and check which process owns the port with `Get-NetTCPConnection -LocalPort 8080 -State Listen`. To switch ports, stop both services and set `$env:BATTLESHIPS_PORT = "8181"` in **both** PowerShell windows before starting `sbt server/run` and `npm.cmd run dev` respectively. Keep the browser at http://localhost:5173.

## Phase 5 browser checks

With the server and Vite running, run `CHROMIUM=/usr/bin/chromium node phase5.mjs` in web/. This opens two isolated Chromium contexts and exercises the UI through both languages, session restoration, invitation and private chat, saved setup, match creation, room exit and guest login. The test stops at the fleet placement screen.

Choose a session name or play as a guest. Language and named rule presets persist in local storage on this browser. Saving an existing name replaces that preset. On first use the editor also looks for legacy fleets-N cookies. Session credentials stay in an HttpOnly cookie. The three menu routes use #bots, #players and #puzzles.

## Playing a bot match

Choose a fleet and rules, then start a bot game. Select a ship and tap its bounding box's top-left cell, or use Auto-place. Ships require one cell of separation, including diagonals. Dots mark the water that must stay clear around each ship. Press **R** to rotate the selected ship clockwise or **Shift+R** to rotate counterclockwise. The Rotate button also turns it clockwise. Undo removes the last ship. Confirm starts the clock.

Tap enemy cells to select targets, tap a selection again to remove it, then fire the complete salvo. A radar bonus reveals a mark without spending a normal shot. For mixed salvos the server gives aggregate hints. Fleet shapes match the pieces in the turn report. A multiplier counts hits on that shape during the turn. Hover over a shape for its name. Select a turn in Turn history to outline its shots. Mark mode cycles personal notes through ship, water and clear. The server decides expiry and the winner. Rematch creates a fresh bot game with the same rules.

Run `CHROMIUM=/usr/bin/chromium node phase6.mjs` from web/ against the running server and Vite. The browser test uses mouse and touch contexts, checks canvas sizing and cleanup, restores marks across refresh and plays through results and rematch. Unconfirmed placement drafts and unsubmitted shots are local to the page.

## Playing another person

Open Multiplayer and invite a connected player by name. After acceptance either player can select Set up match. That player goes first. Proposing changes clears both confirmations. Both players must confirm the current rules to begin placement.

You can cancel placement until the other fleet is ready. Reopening rules during placement requires the other player's consent and resets both fleets. In timed matches you can give your opponent 30 seconds. Chat stays available throughout the match. Refreshing restores confirmed placements and chat. Accepting a rematch resets the boards and switches who starts.

Run `CHROMIUM=/usr/bin/chromium node multiplayer.mjs` in web/ with the server and Vite running. This exercises a complete match and checks the WebSocket messages received by both browsers.

## Playing puzzles

Choose Puzzles and mark every ship cell. Dots are confirmed water. Ships may rotate and must stay separated, including diagonally. Tap an unconfirmed cell to cycle through ship, water and blank. For imported games with turn history, each group of hints applies to the whole salvo. A question mark shows a shot whose result is still uncertain. Select a turn to outline its cells. Check answer compares the full set of ship cells on the server. Reveal shows the answer and prevents future credit for that puzzle in this session. Next puzzle prefers unsolved, unrevealed puzzles.

Progress counts unique puzzle IDs for the current session. Refreshing keeps that count and draws a puzzle again. Draft marks are local to the screen. Logging out, session expiry or restarting the server clears progress.

The server reads version 1.0 CorrectShipBoardMarks JSON files from `puzzles/` relative to the working directory. Set `BATTLESHIPS_PUZZLES` to an absolute path to reuse an existing collection. The filename stem is the ID. Keep this directory private and writable, outside the web root. At startup the server skips invalid files and adds generated puzzles until there are at least 12. Generated files persist across restarts. The new generator uses 6×6 to 8×8 boards with three random small ships and removes water clues while preserving a unique solution.

For the browser test, use a temporary collection. From the repository root run

```sh
export BATTLESHIPS_PUZZLES="$(mktemp -d)"
cp docs/migration/fixtures/submarine.json "$BATTLESHIPS_PUZZLES/"
echo "$BATTLESHIPS_PUZZLES"
./cloud-sbt test client/fastLinkJS server/run
```

With Vite running, in another shell from web/ run `BATTLESHIPS_PUZZLES=/path/printed/above CHROMIUM=/usr/bin/chromium node puzzles.mjs`. Only the test runner reads the answer files. It submits an incorrect answer and two correct answers per puzzle, checks progress after refresh, requests a reveal and switches to Portuguese.

## Release package

On Linux with Java 21, Node 24, sbt and tar, run `scripts/package` from the build root. In Cloud use `SBT=./cloud-sbt scripts/package`. This runs clean tests, links the optimized Scala.js client, prints dependency trees and creates `target/battleships.tar.gz`. Run `CHROMIUM=/usr/bin/chromium scripts/verify` to unpack and test this exact archive with an isolated puzzle directory on port 5183. Without CHROMIUM, install the matching browser first from web/ with `npx playwright install --with-deps chromium`.

Extract the archive into a new release directory on a Java 21 host. Run its `./start` from a writable working directory. Try http://localhost:8080 locally. Set BATTLESHIPS_PORT to change the listener and BATTLESHIPS_ORIGIN to the exact public origin including scheme and any non-default port, without a trailing slash. For public access use an HTTPS reverse proxy forwarding the original Origin header, cookies and WebSocket upgrades on /ws. Restrict direct access to the listener. Set BATTLESHIPS_PUZZLES to a private persistent directory outside the release. Use one process because sessions and games are in memory.

### Cutover and rollback

CI verifies the archive without deploying. Before any release, retain the previous working archive and configuration, back up puzzle data and drain matches. Test the candidate on a separate port with a copy of the puzzles. Check /health, login and WebSocket connectivity through the proxy before switching traffic. To roll back, restore the previous process and origin configuration and switch traffic back. Restarting loses sessions, active matches and progress. Keep the prior puzzle backup for incompatible changes. The legacy source is preserved at Git revision 6a83b41. Historical build plugins may be unavailable, so keep a runnable artifact for rollback.

## Cloudflare Tunnel

Use the release archive and run cloudflared on the same host as the game. With the package extracted, set the exact public hostname and a private puzzle directory before starting the process.

```sh
export BATTLESHIPS_HOST=127.0.0.1
export BATTLESHIPS_PORT=8080
export BATTLESHIPS_ORIGIN=https://battleships.example.com
export BATTLESHIPS_PUZZLES=/var/lib/battleships/puzzles
./start
```

Replace the example hostname and make the puzzle path writable by the service account. Point the tunnel to `http://127.0.0.1:8080`. The default bind address is now IPv4 loopback. If cloudflared runs in another container, configure a reachable private interface and restrict the listener to the tunnel. Keep the public Origin header and WebSocket upgrade intact. The game uses the configured HTTPS origin for Secure cookies, HSTS and the WSS content security policy. It ignores forwarded IPs for rate limiting.

Allow Cloudflare to cache only fingerprinted files under `/assets/`. Revalidate the HTML entry point. Bypass caching for `/api/*`, `/ws` including query strings and `/health`. Disable script injection or HTML rewriting on this hostname. Check the public URL for a secure session cookie, WebSocket upgrade, compressed assets and working reconnection after deployment. Use edge rate limits for per-client HTTP traffic.

### Server limits

These are single-process defaults for a small deployment. The session cap includes disconnected players until logout or 24-hour expiry. The server allows 512 sessions, one current socket per session and 128 rooms. Rooms close after every participant has been disconnected for 15 minutes, checked once per minute. Players can have 16 pending outgoing invitations. Match boards are limited to the editor maximum of 20×20. Bot placement and turn calculations share two permits. HTTP bodies are limited to 64 KiB and WebSocket frames to 16 KiB.

| Budget | Burst | Refill per second |
| --- | ---: | ---: |
| Registration attempts across the process | 32 | 3 |
| WebSocket upgrades per session | 8 | 1 |
| Text frames per session | 40 | 12 |
| Chat, invitations, history and sync combined per session | 8 | 2 |
| Bot starts per session | 4 | 0.2 |
| Bot starts across the process | 8 | 2 |
| Puzzle requests per session | 15 | 5 |

Throttled HTTP requests return 429. Specific socket operations return Busy. Exceeding the overall frame budget closes the socket. Budgets survive reconnection. These limits bound application work but do not guarantee availability under sustained abuse.

### Dependency maintenance

Scala Steward runs Saturdays at 09:00 UTC and supports manual dispatch. It opens update PRs without auto-merge. An optional `SCALA_STEWARD_TOKEN` can trigger normal PR checks. The fallback `GITHUB_TOKEN` needs permission to create pull requests and may require manually running CI on the update branch.

The dependency audit checks pushes to master, pull requests and a weekly schedule. Run locally with authenticated GitHub CLI using `sbt server/dependencyTree client/dependencyTree | scripts/audit-maven` and `npm audit --audit-level=moderate` in web/. The Maven check covers resolved application coordinates reported by sbt and GitHub's reviewed advisories. Review build plugins, operating system and runtime updates separately.

### Performance checks

The game client opts into incremental updates with `/ws?updates=1`. Each connection keeps its own last private snapshot. Consecutive updates reuse rules and placements, sending only new history entries and changed marks alongside current turn state. Sync, new rounds and reconnects use complete snapshots. Legacy connections to `/ws` still receive complete snapshots. The packaged browser tests compare update bytes to reconstructed full snapshots and check that pointer movement reuses the cached canvas layer. The renderer caps its backing resolution at 2× CSS size.
