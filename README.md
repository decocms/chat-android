# deco.chat Android

[![deco.chat: sala do projeto](https://chat.decocms.com/badge.svg)](https://chat.decocms.com/b/a6879c369533)

The native Android client for [deco.chat](https://chat.decocms.com): your rooms,
your teammates and the agents in them, on the phone. The Kotlin sibling of
[decocms/chat-ios](https://github.com/decocms/chat-ios).

Room for this project: https://chat.decocms.com/b/a6879c369533

## Status

Sign-in works against the server; the rest is placeholders. Honestly: the
flow is unit-tested and opens the real authorize page on the emulator, but a
full sign-in has to be confirmed by a person with a deco account.

| | |
|---|---|
| ✅ | Gradle (Kotlin DSL, version catalog), Compose, Material 3 with the web's tokens |
| ✅ | Screens wired in navigation: Login → Home → Room, Settings → Profile (placeholders) |
| ✅ | PKCE (RFC 7636) with a test against the RFC vector |
| ✅ | Sign-in: OAuth `person`, dynamic registration, Custom Tab, loopback redirect, tokens sealed with the Keystore, rotating refresh |
| ✅ | Home shows who you are (`/api/me`: name, @handle, photo); Settings › Sair revokes and forgets the session |
| 📋 | Inbox, room socket, everything else |

What each surface must do, and how far along each one is, lives in
[decocms/chat-ux](https://github.com/decocms/chat-ux) (`data/requirements.json`,
surface `android`).

## Quick start

Needs JDK 17+ and the Android SDK (API 37). Android Studio brings both.

```bash
make build        # ./gradlew assembleDebug
make lint         # Android lint
make loop         # install on the running emulator, launch, screenshot to artifacts/screen.png
```

The app talks to `https://chat.decocms.com` (same as iOS). Point a build at
another server, e.g. a local `bun run dev` seen from the emulator:

```bash
./gradlew assembleDebug -PdecoChatOrigin=http://10.0.2.2:8787
```

## CI, or a local signoff

Every PR needs the `ci-ok` commit status. GitHub Actions posts it when `.github/workflows/ci.yml` passes. You can post
it from your machine instead, with the same Gradle run ([decocms/gh-ci-ok](https://github.com/decocms/gh-ci-ok)):

```bash
gh extension install decocms/gh-ci-ok   # once
git push && gh ci-ok                    # ./gradlew assembleDebug testDebugUnitTest lintDebug (.github/ci-ok.yml)
```

It refuses uncommitted changes and an unpushed HEAD, cancels the `CI` runs for the commit, and posts `ci-ok` = success
or failure. While it runs, or after it passed, a new `CI` run skips `build`. Anyone with write access can post a
status, so `ci-ok` is a statement by a named person ("local signoff by <login>") or by Actions (with a link to the run).

## Releasing

**Merge → internal + closed testing.** Every merge to `main` builds a signed release APK +
AAB and publishes it as a GitHub prerelease
`android-0.1.<versionCode>-<run>`, plus the rolling
[`android-latest`](https://github.com/decocms/chat-android/releases/tag/android-latest)
(`.github/workflows/release.yml`; versionCode = commit count of `main`). Then its `play` job
uploads the AAB once (with `mapping.txt` for deobfuscation) and puts that versionCode on
Play's **internal** and **closed testing (alpha)** tracks in one edit. The emulator smoke test
(`scripts/smoke-release.sh`) is not on this path: it runs on pull requests that touch the build,
R8 rules or `release.yml`, so a merge reaches Play without waiting for an emulator.

**Production, by hand** (`.github/workflows/promote.yml`). It never builds or uploads: it
puts a versionCode Play already has on a track. From a terminal (or Actions › Promote):

```bash
# What main has, to 10% of production users (empty rollout = 0.1 on production)
gh workflow run promote.yml -f from=main -f to=production -f rollout=0.1
# A specific build: a release tag or a versionCode
gh workflow run promote.yml -f from=android-0.1.197-49 -f to=production -f rollout=0.1
# Check first: builds the edit, runs Play's validation, deletes it
gh workflow run promote.yml -f from=main -f to=production -f dry_run=true
gh run watch "$(gh run list -w promote.yml -L1 --json databaseId -q '.[0].databaseId')"
```

A staged rollout, afterwards:

| | |
|---|---|
| raise it | `gh workflow run promote.yml -f from=<same build> -f to=production -f rollout=0.5` |
| halt it | `gh workflow run promote.yml -f to=production -f action=halt` |
| resume it | `gh workflow run promote.yml -f to=production -f action=resume` (optional `-f rollout=…`) |
| complete it (100%) | `gh workflow run promote.yml -f to=production -f action=complete` |

- `rollout` 1.0 = completed; below = staged (`inProgress`). Play refuses a staged rollout for
  a track's first release: the first production release is `rollout=1.0`.
- `release_notes`: empty = the PR titles merged since the previous production release
  (pt-BR and en-US, 500 characters each); or `-f release_notes="pt-BR: … en-US: …"`.
- The run's summary says what changed (track before / after). The script is
  `scripts/play.mjs` (Node, stdlib only); it also runs
  locally with `PLAY_SERVICE_ACCOUNT_FILE=<key.json> node scripts/play.mjs tracks`.
- A Play track needs countries/regions before its first release; production's are set once
  in Play Console › Production › Countries/regions (the API cannot set them).

Settings (repo › Settings › Secrets and variables › Actions):

| | |
|---|---|
| secret `PLAY_SERVICE_ACCOUNT_JSON` | JSON key of `play-publisher@deco-chat-android.iam.gserviceaccount.com` (set; release permissions granted in Play Console › Users and permissions) |
| variable `PLAY_TRACKS` | `internal,alpha`: the tracks every merge goes to (empty = `PLAY_TRACK`, a single track; both empty = no Play upload) |
| variable `PLAY_RELEASE_STATUS` | `completed` (`draft` only while the app had never passed review) |
| variable `PLAY_CHANGES_NOT_SENT_FOR_REVIEW` | unset = `false`: Play sends each edit for review by itself. While an update is rejected Play refuses that ("Changes cannot be sent for review automatically"); `play.mjs` then commits the edit held, the run shows a warning, and Dex presses **Send changes for review** in Play Console › Publishing overview. `true` = always held, which Play refuses when no update is rejected ("must not be set"). promote.yml has its own switch (`changes_not_sent_for_review`, default true) |

### Android Auto

**Removed for now** (2026-12). Play rejected the first production release (versionCode 253) under
the Auto App Quality Guidelines ("Message functionality: your app is not able to receive incoming
messages"), most likely because the reviewer had no deco.chat account receiving messages. Play
checks every track: any build that declares Android Auto keeps holding back the review, so no
variant declares it anymore: no `com.google.android.gms.car.application` meta-data, no
`automotive_app_desc`, no car app. The templated car app (features/car, `app/src/car`, the
`decoCarApp` flag) and the `androidx.car.app` libraries are gone too, so the merged manifest has
no `androidx.car.app` entries either.

What stays, because it is plain phone behaviour: MessagingStyle conversation notifications with
reply and mark as read (features/notifications, `CarActions`).

To bring it back, once there is a reviewer demo setup (an account that receives messages while
Play's reviewer drives, and the review notes saying how): revert the "Remove Android Auto for the
Play production review" PR (`eaecef1` is the last `main` with Android Auto). Notifications only =
main's meta-data + `res/xml/automotive_app_desc.xml`; the car app also needs features/car,
`app/src/car`, the `car-app` libraries and the `decoCarApp` block in `app/build.gradle.kts`.
Templated messaging is beta in Play (internal and closed testing only); `scripts/play.mjs` still
refuses `beta`/`production` for a build whose `gradle.properties` says `decoCarApp=true`.

## Stack

- Kotlin, Jetpack Compose, Material 3, Navigation Compose (type-safe routes)
- AGP 9.5 (built-in Kotlin), Kotlin 2.4, Gradle 9.9, Compose BOM 2026.11
- minSdk 26, compile/target 37; application id `cx.deco.android` (iOS is `cx.deco.ios`)
- OkHttp (no cookie jar), kotlinx.serialization, Custom Tabs (androidx.browser), DataStore + Android Keystore

## Layout

```
app/src/main/java/cx/deco/android/
  core/          auth, networking, models, A11y test tags   (iOS App/Core)
  designsystem/  tokens and shared components                (iOS App/DesignSystem)
  features/
    auth/        sign-in
    home/        inbox of rooms
    room/        a room: chat, threads, panes
    account/     settings, profile
  navigation/    routes and the NavHost
```

## Backend

deco.chat (`chat.decocms.com`, decocms/chat). The app signs in as the person:
OAuth 2.1 with scope `person offline_access`, dynamic client registration, PKCE,
and a loopback redirect on 127.0.0.1. That Bearer works on `/api/*`, `/ws/<room>`,
`/ws-me`, `/auth/room` and `/auth/profile`. Realtime is the room WebSocket
(JSON-RPC 2.0), documented in decocms/chat-desktop `docs/socket.md`.

## Working on this with an agent

[`CLAUDE.md`](CLAUDE.md) (also `AGENTS.md`) is the contract.
