# Modern Battleships

From modern/ use Java 21, sbt and Node 24. Cloud checkouts with /workspace/.scala-tools/sbt.jar can substitute ./cloud-sbt for sbt to use system Java and a writable cache.

1. Run `sbt clean test server/compile client/fastLinkJS`.
2. Run `sbt server/run` and leave it running on port 8080.
3. In web/ run `npm ci` and `npm run dev`. Vite on port 5173 proxies /health, /api and /ws. Expect “Server ready”.
4. For Scala.js edits run `sbt '~client/fastLinkJS'` in modern/ in a separate terminal. Vite reloads generated modules. Restart server/run after server changes.
5. In web/ run `CHROMIUM=/usr/bin/chromium npm test` with both services running. Alternatively install Playwright Chromium with `npx playwright install chromium` and run `npm test`. Run `npm run build` for a Vite bundle in dist/ using the current linked client. Release optimization is pending.

Use the exact browser origin http://localhost:5173 in development. Set BATTLESHIPS_ORIGIN for another origin. HTTPS enables Secure cookies. Session tokens, names, chat and rooms are memory-only and reset on process restart. Sessions expire after 24 hours. Run `CHROMIUM=/usr/bin/chromium node sessions.mjs` in web/ against a fresh server to test three isolated contexts.

## Phase 5 browser checks

With the server and Vite running, run `CHROMIUM=/usr/bin/chromium node phase5.mjs` in web/. This opens two isolated Chromium contexts and exercises the UI through both languages, session restoration, invitation and private chat, saved setup, match creation, room exit and guest login. The test stops at the fleet placement screen.

Choose a session name or play as a guest. Language and named rule presets persist in local storage on this browser. Saving an existing name replaces that preset. On first use the editor also looks for legacy fleets-N cookies. Session credentials stay in an HttpOnly cookie. The three menu routes use #bots, #players and #puzzles. Puzzle mode is still pending.

## Playing a bot match

Choose a fleet and rules, then start a bot game. Select a ship and tap its bounding box's top-left cell, or use Auto-place. Ships require one cell of separation, including diagonals. Rotate changes the preview. Undo removes the last ship. Confirm starts the clock.

Tap enemy cells to select targets, tap a selection again to remove it, then fire the complete salvo. A radar bonus reveals a mark without spending a normal shot. For mixed salvos the server gives aggregate hints. Use Turn history to review the cells and hints together. Mark mode cycles personal notes through ship, water and clear. The server decides expiry and the winner. Rematch creates a fresh bot game with the same rules.

Run `CHROMIUM=/usr/bin/chromium node phase6.mjs` from web/ against the running server and Vite. The browser test uses mouse and touch contexts, checks canvas sizing and cleanup, restores marks across refresh and plays through results and rematch. Unconfirmed placement drafts and unsubmitted shots are local to the page.

## Playing another person

Open Multiplayer and invite a connected player by name. After acceptance either player can select Set up match. That player goes first. Proposing changes clears both confirmations. Both players must confirm the current rules to begin placement.

You can cancel placement until the other fleet is ready. Reopening rules during placement requires the other player's consent and resets both fleets. In timed matches you can give your opponent 30 seconds. Chat stays available throughout the match. Refreshing restores confirmed placements and chat. Accepting a rematch resets the boards and switches who starts.

Run `CHROMIUM=/usr/bin/chromium node multiplayer.mjs` in web/ with the server and Vite running. This exercises a complete match and checks the WebSocket messages received by both browsers.
