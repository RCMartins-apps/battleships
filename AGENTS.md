# Battleships development guide

The migration is complete. Use Java 21, sbt 1.11.7 and Node 24 from the repository root. See [README](README.md) for development and release commands. In Cloud use `./cloud-sbt` when /workspace/.scala-tools/sbt.jar is available. Avoid the old Java 11 launcher. Run `SBT=./cloud-sbt scripts/package` and `CHROMIUM=/usr/bin/chromium scripts/verify` to validate a clean archive.

Use master as the integration base. CI builds and tests without deploying. Keep releases separate from code changes. Preserve game rules, bot behaviour, puzzle files and both languages. Use redesign_frontend as a design reference. The pre-cutover source is available at 6a83b41.

## Working in this repository

1. Run `git status -sb` and `git log -5 --oneline`. Reconcile the tracker with actual files, recent work and tests. Preserve unrelated edits. Use the existing checkout. Cloud tasks are isolated, so avoid creating worktrees unless explicitly requested.
2. Review [migration evidence](docs/migration/PROGRESS.md) and [parity inventory](docs/migration/REFERENCE.md) when changing behaviour. Reference the pinned legacy revisions using git show.
3. Run relevant checks and add regression tests. Document changed commands, decisions and outstanding risks.
4. Review `git diff --check`, the diff and untracked files. Report what changed, verification and outstanding work. Keep secrets, private sessions, build outputs and generated puzzle collections out of Git.

## Engineering boundaries

- Keep rules deterministic and usable on JVM and Scala.js. Keep server secrets, full boards and authoritative validation on the server. Test serialized messages for information leaks.
- Use scoped resources for ZIO fibers and sockets. Use Laminar ownership for subscriptions and clean up timers, observers and canvas listeners on unmount.
- Keep the root build free of Udash. Avoid adding legacy plugins and deployment credentials.
