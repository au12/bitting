# Development

```sh
swift test                 # core tests (works on Linux too)
./build.sh                 # build/Bitting.app, universal, ad-hoc signed
ARCHS=arm64 ./build.sh     # faster, one architecture
./install.sh               # build, pack dist/Bitting.pkg, open the installer
open build/Bitting.app --args --demo            # made-up values, never runs gh or keytool
open build/Bitting.app --args --demo --review   # …and opens the review sheet
```

`BittingCore` is plain Foundation (secret catalog, gh/keytool command builders, repo parsing, the process runner) and is
where logic and tests go. `BittingApp` is SwiftUI and exists only on macOS.

## CI

| Workflow | When | What |
|---|---|---|
| `build.yml` | Push to `main` that changes `VERSION` or `CHANGELOG.md`; by hand | Core tests on Linux, then `mac.yml`, then the tag and GitHub release |
| `mac.yml` | Called by `build.yml`; by hand | Tests, universal build, Developer ID signing, notarizing, `.pkg`, install on the runner, demo launch |
| `screens.yml` | By hand | Demo screenshots pushed to the `app-screens` branch |

Signing uses the same secrets as the other au12 Mac repos, and skips itself when they're missing (the build is then ad-hoc signed).

## Releases

One commit on `main`: bump `VERSION`, add `## vX.Y.Z — YYYY-MM-DD` to `CHANGELOG.md`, update `ROADMAP.md`.
