# Battleships development guide

The migration goal is a ZIO server and Scala.js/Laminar client with zero Udash dependencies. Preserve game rules, bot behaviour, puzzle data and both languages. Use the redesign for visual direction.

Use the latest default branch (currently `master`) as the integration base for small migration increments. Intermediate revisions may be incomplete. Keep `redesign_frontend` as a reference. Check .github/workflows before publishing changes. At baseline, pushes to master deploy to production and pull requests can deploy to development. Keep releases separate from migration work.

## Resuming the migration

1. Read [progress](docs/migration/PROGRESS.md) first, then the relevant sections of the [plan](docs/migration/PLAN.md) and [legacy reference](docs/migration/REFERENCE.md). These files carry context across sessions. A narrow user request takes priority over the backlog.
2. Run `git status -sb` and `git log -5 --oneline`. Reconcile the tracker with actual files, recent work and tests. Preserve unrelated edits. Use the existing checkout. Cloud tasks are isolated, so avoid creating worktrees unless explicitly requested.
3. For “continue the migration”, resume unfinished work or pick the first unblocked item. Implement a coherent, testable increment. Follow dependencies and keep working through the scope requested. For a single increment, leave a reviewable change with its tests and handoff. For a larger request, checkpoint at each completed item and continue.
4. Run relevant checks from the documented working directory. Add regression tests for changed behaviour. Distinguish failures, skipped checks and checks that never ran. Resolve setup issues where feasible. If blocked, record the exact blocker and continue independent work within scope.
5. Update PROGRESS.md in the same change. Record item ID, files or tests, commands, results, remaining risks and the next concrete action. Mark complete only with evidence for the acceptance check. Keep one current handoff. Update PLAN.md when decisions change and REFERENCE.md as parity is verified.
6. Review `git diff --check`, the diff and untracked files. Report what changed, verification and outstanding work. Keep secrets, private sessions, build outputs and generated puzzle collections out of Git.

## Engineering boundaries

- Keep rules deterministic and usable on JVM and Scala.js. Keep server secrets, full boards and authoritative validation on the server. Test serialized messages for information leaks.
- Use scoped resources for ZIO fibers and sockets. Use Laminar ownership for subscriptions and clean up timers, observers and canvas listeners on unmount.
- Retain the legacy source as a reference through parity. Avoid dependencies from new modules to Udash. The starter README describes an older chat template. See REFERENCE.md for actual build caveats.
- For documentation changes, verify relative links, referenced paths and task IDs. For code, use the commands recorded in PROGRESS.md and extend them as tooling lands.
