# Legacy reference and parity inventory

[Plan](PLAN.md) · [Tracker](PROGRESS.md)

## Reproduce the review

The reviewed master is `2f0017ea964e76beddd5dd779946c1acd61a472a`. The design reference is `redesign_frontend` at `e7b50db5bc1f2dc9a3f481b4a936449dd6526456`. The latter has 31 unique commits and lacks the master CI action update. Keep that update. Inspect the design revision directly without replacing the working tree. If missing, fetch the branch and verify the pinned object. Record any upstream drift before adopting newer behaviour.

```sh
design=e7b50db5bc1f2dc9a3f481b4a936449dd6526456
git cat-file -e "$design^{commit}" || git fetch origin redesign_frontend
git diff --stat 2f0017e..."$design"
git grep -n 'def ' "$design" -- 'shared/*RPC.scala'
git show "$design:frontend/src/main/scala/pt/rmartins/battleships/frontend/views/game/BoardView.scala"
```

The redesign is unfinished. Use master tests and service behaviour to resolve gaps. In particular LoginPagePresenter generates player names for guests, PlayerVsPlayerView reads textContent during construction and GamePresenter.setPlayerName only updates chat state. Implement explicit submit, read the input value and confirm identity on the server. Test invalid or duplicate names. Preserve Fleet.shipAmount semantics through the redesign rename to shipsAmount.

## Source map

Paths under each module start at src/main/scala/pt/rmartins/battleships. Use `git ls-files '*GameService.scala'` to distinguish same-named services.

| Area | Inspect | Preserve or extract |
| --- | --- | --- |
| shared | shared/model/game, shared/model/auth, shared RPC traits | Board, Ship, Rotation, Fleet, Rules, BonusReward, Turn, GameState, PreGameRulesPatch, PlayerPuzzle. Remove Udash UserCtx, permissions and exception codecs |
| backend | backend/services/GameService.scala, AuthService.scala, RpcClientsService.scala | Rules, player projections, invite and reconnect behaviour. Replace mutable maps, synchronization and three thread loops |
| backend | BotHelper, PuzzlesGenerator, PuzzlesUtils | Bot decisions, puzzle generation and JSON files under ignored puzzles/. Use small sanitized test fixtures |
| frontend | frontend/views/game/BoardView, CanvasUtils, MousePresenter, GamePresenter, GameViewFactory | Geometry, rendering, input, orchestration and lifecycle |
| redesign | frontend/views/menu/PlayerVsUtils, ChatUtils, PlayerVsBotsView, PlayerVsPlayerView, PuzzlesView | Menu states, progress bars, action selectors, chat and fleet previews |
| assets | frontend/src/main/assets/index.html, shared CSS and i18n, backend/src/main/resources/i18n | Styles, icons, English and Portuguese bundles, globals and saved presets |

## Legacy RPC checklist

These are source method names, grouped by function. Record replacement test paths in the last column as each group is covered. Verify signatures and payloads against the pinned source. An em dash means unverified.

| Group | Calls and notifications | Evidence |
| --- | --- | --- |
| Service access | auth, secure, game, chat, translations | [HTTP and socket checks](../../modern/web/sessions.mjs) cover authentication, protected rooms and chat. [Bilingual UI](../../modern/web/phase5.mjs) checks local translations. |
| Session | loginUsername, loginToken, logout (both auth and secure game paths) | HTTP cookie restoration replaces loginToken in [UI](../../modern/web/phase5.mjs) and [protocol tests](../../modern/web/sessions.mjs) |
| Lobby | startGameWithBots, invitePlayer, sendPlayerInviteAnswer, sendInviteRequest, sendInviteResponse, startPreGameWithPlayer | [Invites](../../modern/web/phase5.mjs) and [two-player setup](../../modern/web/multiplayer.mjs) |
| Rules | confirmRules, cancelRules, sendRulesPatch, sendPreGameState, sendPreGameConfirmState, sendPreGameRulesPatch | [MultiplayerSpec](../../modern/server/src/test/scala/MultiplayerSpec.scala) and browser negotiation cover proposals, withdrawal and mutual confirmation. |
| Gameplay | confirmShips, cancelShipsPlacement, sendTurnAttacks, sendBoardMarks, addToEnemyTimeSeconds | [Bot UI](../../modern/web/phase6.mjs) covers shots and marks. [Multiplayer](../../modern/web/multiplayer.mjs) covers placement cancellation and time gifts. |
| Requests | sendPlayerRequest, sendPlayerRequestAnswer (both directions) | [Multiplayer](../../modern/web/multiplayer.mjs) covers accepting and declining edits and accepting a rematch. |
| Updates | gameStateUpdate, gameModeUpdate, newUserErrorMessage, quitCurrentGame, sendQuitGame | [Multiplayer](../../modern/web/multiplayer.mjs) checks private snapshots, reconnect, results and quit. [Bot UI](../../modern/web/phase6.mjs) checks bot matches. |
| Chat | sendMsg, getAllMessages, newMessage | Private rooms and history in [UI](../../modern/web/phase5.mjs) and [protocol tests](../../modern/web/sessions.mjs) |
| Puzzles | getRandomPuzzle, getPuzzleSolution, setPuzzleSolved, getPuzzlesSolvedCount | [PuzzleSpec](../../modern/server/src/test/scala/PuzzleSpec.scala) covers generation, files, session isolation and concurrent submissions. [Puzzle UI](../../modern/web/puzzles.mjs) plays legacy and new boards, checks counts and reveals. |

## Validation sources

Review GameServiceTest, BotHelperTest, AuthServiceTest and RpcClientsServiceTest first. Check UserContextTest, UserContextServiceTest, LoginPageTest, ChatPageTest and ChatServiceTest for stale starter assumptions. Preserve meaningful assertions. Use fixtures for state transitions, wire payloads and puzzle files. Never commit live sessions or a user's puzzle directory.

Legacy commands from the repository root are `sbt test` and `sbt compileStatics run` with stdin open for Jetty on port 8080. Legacy CI uses JDK 11. Master pins sbt 1.6.2 and Scala 2.13.8, redesign pins sbt 1.8.0 and Scala 2.13.10. Onboarding reached sbt under Java 11 but plugin resolution for sbt-dynver 4.1.1 and sbt-ide-settings 1.1.0 returned HTTP 403 at scala.jfrog.io. No legacy tests or browser journeys were verified. This is historical evidence, not a requirement to fix legacy tooling. Check java -version and launcher configuration before building modern code. The optional cloud wrapper /workspace/.scala-tools/sbt forces Java 11.
