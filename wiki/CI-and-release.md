# CI and release

Workflow: `.github/workflows/android.yml`.

## When it runs

| Trigger | What happens |
|---------|----------------|
| Pull request into `main` | `build` only (required to merge) |
| Pull request into `dev` | nothing |
| Push to `main` or `dev` | nothing from this workflow |
| `workflow_dispatch` | `build` only (run it on `dev` by hand if you want a check before the `dev → main` PR) |
| Tag `v*` | `release` only, and only for a commit merged to `main` |
| Push to `dev` that changes the Gradle setup, and twice a week | `gradle-cache.yml` (see [Gradle cache](#gradle-cache)) |

In-progress runs on the same ref are cancelled, **except** tag pushes.

A merge to `main` is not rebuilt: `build` is a strict required check, so the PR already built the exact tree that lands.

## Live scenarios

`.github/workflows/live-scenarios.yml` runs the `ci-core` scenarios against a real model every Saturday at 01:00 UTC on `dev`. Start it by hand from the Actions tab for the whole pool, or part of it with `filter`; do that before a release. Each scenario gets up to two attempts and stops at its first pass (`attempts` changes that). The cassette replay in `build` cannot see a prompt change, because its fingerprints leave system text out; this run can. It costs tokens and never gates a merge. The results are listed on the run's page, and the full HTML report is the `scenario-report` artifact.

It needs three repository secrets, the same names as the local `.env`: `LLM_API_BASE_URL`, `LLM_MODEL_IDENTIFIER`, `LLM_API_SECRET_KEY`. Without them the job fails at its first step.

## Build job

Three jobs run side by side, each on JDK 17 (Temurin) with `gradle/actions/setup-gradle@v6` and the Android SDK:

| Job | Runs |
|-----|------|
| Tests and scenario replay | `testDebugUnitTest`, and `scenarioTest` replaying the `ci-core` cassettes (`-Pscenario.mode=replay -Pscenario.filter=ci-core -Pscenario.requireCassettes=true`) |
| Lint and debug APK | `lintDebug assembleDebug`, then uploads the artifact `her-debug` |
| Release APK | `assembleRelease`, unsigned |

`build` then passes only if all three did. It is the name the `main` ruleset requires, so keep it, and keep its `always()`: without that a failed job would leave `build` skipped, which GitHub accepts as passing.

CI uses the **wrapper**. That is fine on GitHub runners (`services.gradle.org` works there). Locally, prefer `gradle` after `source scripts/env.sh` — see [Local development](Local-development.md).

Unit tests must stay offline for Robolectric (prefetch task in `app/build.gradle.kts`). Simulation reports must not use a machine-specific path (`user.dir` + `build/reports`). Both of those failed the first `main` builds and are why **v0.1.1** exists.

`android-actions/setup-android@v4` defaults to installing `tools platform-tools`. `sdkmanager` no longer has `tools`, so CI passes `packages: ''` (licenses and cmdline-tools only). That is why **v0.1.6** exists.

### Gradle cache

PRs into `main` and tags can only read caches saved on the default branch, `dev`. `.github/workflows/gradle-cache.yml` builds there to save one: when the Gradle setup changes, on Mondays and Thursdays (GitHub drops a cache unused for 7 days), and by hand. It gates nothing.

## Version tags

Before tagging, move the `[Unreleased]` notes in [CHANGELOG.md](../CHANGELOG.md) under `[x.y.z] - YYYY-MM-DD`, start a new empty `[Unreleased]`, update the compare links, and commit that on a branch. Merge it into `dev`, open a `dev → main` PR, wait for `build`, merge it with **Create a merge commit**, then tag that merge commit on `main`.

```bash
git tag -a v0.1.2 -m "Her 0.1.2

Why this release exists."
git push origin v0.1.2
```

Tag shape: **`vMAJOR.MINOR.PATCH`**, optional suffix after a hyphen (`v1.2.3-beta`). CI parses the numeric triple:

- `VERSION_NAME` = tag without the leading `v`
- `VERSION_CODE` = `major * 10000 + minor * 100 + patch`

Examples: `v0.1.0` → code `100`, `v0.1.1` → code `101`.

Default `versionName` in `app/build.gradle.kts` is still `0.1.0` when those env vars are unset. Signed CI builds always take the tag.

If the tag commit was not merged to `main`, the release job refuses it: merge it first, then tag the merge commit.

Every published tag and what it shipped is in [CHANGELOG.md](../CHANGELOG.md).

## Release job

Runs only for `refs/tags/v*`. It doesn't repeat the tests, because the PR into `main` already ran them on the same tree.

1. Stop unless the tagged commit is one `main` itself pointed to (`git rev-list --first-parent origin/main`)
2. Decode the keystore from secrets
3. `./gradlew assembleRelease` with `VERSION_NAME` / `VERSION_CODE` and signing env
4. Publish `her-{VERSION_NAME}.apk` on a GitHub Release titled `Her {VERSION_NAME}`
   - If the release already exists, upload `--clobber`
   - Otherwise `gh release create --generate-notes`

### Secrets

`Settings → Secrets and variables → Actions`:

| Secret | Value |
|--------|--------|
| `RELEASE_KEYSTORE_BASE64` | `base64 -w 0 her-release.jks` |
| `RELEASE_STORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Usually `her` |
| `RELEASE_KEY_PASSWORD` | Key password |

Keep **one** keystore for every update. The `.jks` is gitignored.

```bash
keytool -genkeypair -v \
  -keystore her-release.jks \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -alias her
```

`GITHUB_TOKEN` is enough to create the release. It does **not** replace the signing secrets.

## Pushing from this machine

Two rulesets, both with no bypass:

- `dev-protection` on `dev` (the default branch): PRs only, squash-merge, threads resolved, no status checks, no force-push or deletion.
- `basic-protection` on `main`: PRs only, squash or merge commit, required strict `build` check, threads resolved, no force-push or deletion. Use a **merge commit** for `dev → main`; a squash gives `main` a commit `dev` doesn't have, and the next `dev → main` PR conflicts.

Branch off `origin/dev`, push the branch and open a PR into `dev`; only tags go straight to GitHub.

Port 22 to `github.com` is often closed here. Tag and branch pushes that worked used SSH on **443**:

```bash
GIT_SSH_COMMAND='ssh -o BatchMode=yes -o StrictHostKeyChecking=accept-new' \
  git push ssh://git@ssh.github.com:443/AlirezaAzadbakht/her.git HEAD:<branch>
```

A GitHub OAuth token without the `workflow` scope will reject commits that touch `.github/workflows/`. Use SSH (or a token that includes `workflow`) for those.

## What “green” means

- `build` green: unit tests, lint, debug APK artifact and unsigned release build
- `build` red: open the job beside it that failed
- Tag + `release` green: signed APK on the GitHub Release
- `release` skipped on ordinary `main` pushes is expected
