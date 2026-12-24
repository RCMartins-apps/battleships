# Migration progress

[Architecture](PLAN.md) · [Legacy inventory](REFERENCE.md) · [Agent workflow](../../AGENTS.md)

## Current handoff

**Next work is 1A.** Create modern/project/build.properties and modern/build.sbt with Java 21 and Scala 3 LTS. Use a launcher that does not force Java 11. Verify shared tests on JVM and JS, compile the ZIO server and Laminar client, then add CI. Keep production deployment manual.

**Commands** — Run the inspection commands in REFERENCE.md from the repository root. Add exact modern setup, development, test and production commands here as each is verified. Record working directory, runtime versions and expected readiness signal.

## Backlog and acceptance checks

Run in order unless a dependency is blocked. 1A can proceed independently of 0B. Each checkbox needs evidence in this file or the linked inventory. If splitting an item, keep its original ID and acceptance criteria.

- [x] 0A Pin both baselines, map legacy services and inventory RPC names.
- [x] 0B Record fixtures and expected behaviour for bot turns, invalid moves, invite acceptance, timer expiry and puzzle decoding. Distinguish source-derived expectations from observed results.
- [ ] 1A Create isolated modern sbt build and CI compile job. Show shared JVM and JS tests actually run and both server and Laminar client compile under Java 21.
- [ ] 1B Add Vite, pinned JS tooling and health route. Prove a browser displays the response from ZIO HTTP through the dev proxy. Document clean startup and hot reload.
- [ ] 2A Port board, ships, rules, turns, bonuses and puzzle models. Run both targets against placement, rotation, collision, boundary and puzzle fixtures.
- [ ] 2B Define protocol, typed errors and safe player views. Cross-decode JVM/JS golden messages, reject malformed input and verify hidden cells stay private.
- [ ] 3A Add guest and named sessions, restoration, logout and authenticated sockets. Test expired sessions, duplicate names and unauthorized upgrades.
- [ ] 3B Implement registry, chat, event delivery and reconnection. Verify two clients, history, slow consumer handling and stale disconnect cleanup.
- [ ] 4A Extract pure game transitions. Verify placement cancellation, invalid turns, special attacks, bonus turns, marks, victory and quit.
- [ ] 4B Add match queues, timers and bots. Test duplicate attacks, simultaneous timeout, independent games and resource cleanup. Finish a bot game through the protocol.
- [ ] 5A Implement Laminar shell, routing, state, sessions, dialogs, chat and both languages. Verify refresh, logout and remounts.
- [ ] 5B Recreate mode menus, rules and fleet presets. Verify saved presets and start a configurable bot game from the browser.
- [ ] 6A Port canvas rendering and input. Test resizing, rotation, pointer selection, touch, marks, previews and cleanup.
- [ ] 6B Finish the bot journey in Playwright including timers, results and rematch. Check both desktop and mobile layouts against the redesign.
- [ ] 7A Finish multiplayer. Test two isolated browser contexts through invite, rule changes, placement, requests, time adjustments, reconnection, completion and quit. Inspect each player's network payloads for leaks.
- [ ] 7B Restore puzzle generator, files, solutions and progress. Play a legacy fixture and a new puzzle. Verify repeated completion cannot inflate counts.
- [ ] 8A Fill every parity evidence cell. Run all three modes against production assets, review packaging, rollback, CI and deployment configuration.
- [ ] 8B After parity, retire legacy modules, promote modern build, remove obsolete plugins, globals and dependencies. Verify clean build, tests, production startup, dependency reports and source imports free of Udash. Update README, cloud instructions and AGENTS.md.

## Updating the handoff

Replace the current handoff after each increment. Keep a compact evidence entry per completed ID below, moving earlier evidence here when replacing the handoff. Include exact commands, results, test paths and any unverified assumptions. For blocked items record the failure, attempted fixes and what changes the outcome. Set the next action to a specific file and expected result. When 8B passes, record final verification and close the migration.

## Completed work log

- **0A** Compared the pinned revisions with git diff and git grep. The [reference](REFERENCE.md) covers 39 unique RPC method names. Full legacy startup was blocked by plugin resolution.
- **0B** [Fixture guide](fixtures/README.md) covers six bot-game steps, six invite steps and four clock boundaries. Source-derived only. Checked JSON consistency and shell syntax. From the repository root, `SBT=/workspace/.scala-tools/sbt bash docs/migration/fixtures/check-puzzle.sh` compiled the isolated legacy model on Java 11 and passed fixture decoding, round-trip and malformed-object rejection. Full service tests remain unrun.
