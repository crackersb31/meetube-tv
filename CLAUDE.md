# MeeTube TV: Claude Code context

MeeTube TV is a YouTube app for Android TV and Google TV: app id `io.yash.meetube.tv`, name "MeeTube TV".
Since 2.0.0 it is a TypeScript web app (`src/youtube/`, built into `apps/meetube/`) in a small Android shell
(`android/`, Java in `io.yash.meetube.tv`: WebView, native player, SABR, updater). License GPL-3.0.

**This repo is TV only.** The phone app is a separate repo (github.com/yashoncode/meetube, its own
folder and CLAUDE.md). Never change it from here.

## Repos
- `origin` = github.com/yashoncode/meetube-tv, branch `main`.
- `legacy` = yashoncode/meetube branch `tv`, where the TV app lived until 2026-11-14 (releases tv-v0.0.1-beta
  to tv-v1.1.0 are there). The 1.x app (Java) is in history only: tag `tv-v1.1.7`.
- `web` (local remote, the web app credited in the README): its new commits are synced in by hand. Last synced:
  `efe8ccd` (its 0.1.401), on 2026-12-16. Method: `.git/web-sync/maptree.py` maps each new commit's tree to our
  package and names, the mapped commits are chained on the last one, and each is cherry-picked with `--no-commit`.
  Ours always wins for the updater (`api/update.ts`, `Updater.java`), logos, banner, theme and version; the
  web app's own updater, Homebrew and GitHub texts never come in. No commit, changelog or comment names it.

## Build
```
npx tsc --noEmit -p .        # typecheck (there are no tests)
npm run build                # the web app into apps/meetube and the Android assets
cd android && ./gradlew :app:assembleRelease
# -> android/app/build/outputs/apk/release/app-release.apk (one APK for every TV)
```
- With `keystore.properties` in the repo root the release build is signed with the release key. Every TV
  release must use that key or installed TVs refuse the update.
- Install: `adb -s <serial> install -r <apk>`, force-stop, then launch with
  `monkey -p io.yash.meetube.tv -c android.intent.category.LEANBACK_LAUNCHER 1`.

## Releases
- Bump `version` in apps/meetube/appinfo.json and package.json, put `## X.Y.Z` on top of CHANGELOG.md and,
  for a stable release, bump meetube_tv.json (version, versionCode x*10000+y*100+z, tv-vX.Y.Z APK links).
- Release commit subject is exactly `MeeTube TV X.Y.Z` (`MeeTube TV X.Y.Z Beta` for a beta).
- Tag `tv-vX.Y.Z` (or `-beta`) on main: release-tv.yml builds the signed APK and publishes the release with
  `MeeTubeTV_X.Y.Z_universal.apk` and `MeeTubeTV.apk` (the fixed name the Downloader code 1355347 points at:
  releases/latest/download/MeeTubeTV.apk). Repo secrets: SIGNING_KEY, KEY_STORE_PASSWORD, ALIAS, KEY_PASSWORD.
- TVs on 1.1.0 or older read `raw.githubusercontent.com/yashoncode/meetube/tv/meetube_tv.json`: each stable
  release also bumps that file on `legacy/tv` to the new APK links.

## Rules
- Wording: MeeTube TV is its own app. Never "SmartTube with..." or "a fork of" in README, changelog,
  release notes or commits.
- No `--` or em dashes in README, changelog or docs.
- Keep the TV UI light: no live per-frame blur (the reference TV is Android 14, armeabi-v7a, 1280x720).
- logcat dumps contain NUL bytes: always `grep -a`. Always pin the adb serial (`adb -s <serial>`).
