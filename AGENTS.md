# Agent Usage Bar

A Mac menu-bar app (SwiftUI, in `macos/`) with an Android port (Kotlin/Compose, in `android/`) that shows how much of my AI subscriptions is left. Other people install it from the public GitHub releases.

- **Credentials stay on this machine.** They go only to the provider that issued them, never into a widget, the usage snapshot, a log or a commit. `.env` holds live keys.
- **A merge to `main` that touches `macos/`, `android/`, the `Makefile`, `scripts/resolve-bump.sh`, `scripts/platform-changes.sh` or a build, bump or release workflow is a public release.** Every installed Mac copy is offered it, and it can't be rolled back. The `skip-release` label merges without releasing.
- Ask me before pushing a `v*` tag by hand, rerunning or cancelling a Release run, or changing the signing key, repo secrets, `ENABLE_SPARKLE_UPDATES` or Pages settings.
- `main` needs the `build` check, which never runs on a PR that touches only docs or `skills/`. That merge needs my yes for `--admin`.
- Gate for Mac: `cd macos && swift test --disable-keychain`, then `make app` (the tests don't build the widgets). Packaging or workflow changes also need `make release-artifacts`. Gate for Android: `make android-apk`, with the exports from `android/README.md`; there are no tests, so a build proves only that it compiles.
- Every refresh is a real call to my accounts. One per round of work, never a loop, and never from a subagent. `python3 scripts/mock-server.py --scenario <name>` is free; revert the edits that point the app at it before you commit.
- Provider APIs are undocumented and drift: a parsing change ships with a test over the response that caused it.
- Never rename `macos/Sources/ClaudeUsageBar`, its tests folder or `~/.config/claude-usage-bar/`. That orphans everyone's saved logins and history.
- Local builds have no `SUFeedURL` on purpose, so they don't auto-update. Sparkle stays the only dependency.
- Run `make install` before judging a widget, or the old copy in `/Applications` is the one you see.
- `skills/ai-usage` is the source for the copy every repo's agents use (`make install-skill`).
- PRs follow `.github/pull_request_template.md`. Anything rendered needs screenshots.
