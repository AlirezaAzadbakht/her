# Her

Text-only Android assistant. Start with [wiki/Home.md](wiki/Home.md) for the product rules, architecture, and workflows.

## Changelog and capabilities

Keep these in step with the code, in the same commit as the change:

- **Every user-visible feature, change, or fix** gets a line under `## [Unreleased]` in [CHANGELOG.md](CHANGELOG.md), under Added, Changed, or Fixed. Write it for the person using the app, not in code terms. Internal refactors and test-only changes don't need an entry.
- **Every feature added, changed or removed, and every setting that moves or is renamed,** updates Her's own guide in [AppGuide.kt](app/src/main/java/com/her/agent/tools/AppGuide.kt) (the `get_app_guide` tool), so she can explain the app correctly. If people would ask her about it, add or update a `scenarios/guide-*.json` too.
- **A major feature** (a new capability someone would notice and talk about) is also listed as a capability:
  - a row in the `## Features` table in [README.md](README.md)
  - a card in the "What she can do" section of [docs/index.html](docs/index.html) and [docs/fa/index.html](docs/fa/index.html), the website
  - its wiki page, if it has one, linked from the README Documentation table and [wiki/Home.md](wiki/Home.md)
- **On release:** rename `[Unreleased]` to `[x.y.z] - YYYY-MM-DD`, start a new empty `[Unreleased]`, update the compare links at the bottom, commit, then push the tag (see [wiki/CI-and-release.md](wiki/CI-and-release.md)).

## Development rules

Branches: day-to-day work lands in `dev` (the default branch); `main` only gets batched `dev → main` PRs.

- **`dev`** (ruleset `dev-protection`): PRs only, **squash-merge**, review threads resolved, **no build check**. No force-push, no deleting it.
- **`main`** (ruleset `basic-protection`, no bypass): PRs only, required status check `build` passing (branch must be up to date), threads resolved, 0 approvals. Merge `dev → main` with a **merge commit**, never squash, or `dev` and `main` drift apart. No force-push, no deleting it.
- Tags (`v*`) are not covered; push them after the release has been merged to `main`.

Working here:

- Several sessions share this checkout: never switch branches in it. Use a worktree off `dev` (`git worktree add ../her-<topic> -b <branch> origin/dev`) and open the PR into `dev`.
- Once the branch is pushed and its PR is open, remove the worktree (`git worktree remove ../her-<topic>`). Only `her` stays on disk; branches live on GitHub.
- Commit each verified step by explicit path (not `git add -A`), as you go.
- Push over SSH port 443 if port 22 is blocked (see [wiki/CI-and-release.md](wiki/CI-and-release.md)).
- CI never runs live tests: no workflow in `.github/workflows/` may call a real model or need a model key. Live scenarios are run by hand on this machine (`make scenarios`, `make scenario ID=…`). CI only replays the offline `ci-core` cassettes.
- Close any emulator you start once your checks and tests are done (`adb emu kill`), so none is left running in the background.
