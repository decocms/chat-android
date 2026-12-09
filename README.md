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
make test         # unit tests
make lint         # Android lint
make loop         # install on the running emulator, launch, screenshot to artifacts/screen.png
```

The app talks to `https://chat.decocms.com` (same as iOS). Point a build at
another server, e.g. a local `bun run dev` seen from the emulator:

```bash
./gradlew assembleDebug -PdecoChatOrigin=http://10.0.2.2:8787
```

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
  `scripts/play.mjs` (Node, stdlib only; `node --test scripts/*.test.mjs`); it also runs
  locally with `PLAY_SERVICE_ACCOUNT_FILE=<key.json> node scripts/play.mjs tracks`.
- A Play track needs countries/regions before its first release; production's are set once
  in Play Console › Production › Countries/regions (the API cannot set them).

Settings (repo › Settings › Secrets and variables › Actions):

| | |
|---|---|
| secret `PLAY_SERVICE_ACCOUNT_JSON` | JSON key of `play-publisher@deco-chat-android.iam.gserviceaccount.com` (set; release permissions granted in Play Console › Users and permissions) |
| variable `PLAY_TRACKS` | `internal,alpha`: the tracks every merge goes to (empty = `PLAY_TRACK`, a single track; both empty = no Play upload) |
| variable `PLAY_RELEASE_STATUS` | `completed` (`draft` only while the app had never passed review) |

### Android Auto

Two parts, both in the same build:

- **Messaging notifications** (`car.notifications`, features/notifications): a conversation per room
  thread, read aloud, voice reply, mark as read. Generally available: fine on every track (open
  testing and production go through Play's car review).
- **The car app** (`car.app`, features/car): deco.chat in Android Auto's launcher, a list of
  conversations (`ConversationItem`) with "Novo prompt…" first. It is Android Auto's **templated
  messaging, which is beta**: Play takes a build that declares it on **internal and closed testing
  only**, and rejects the submission on open testing (beta) or production (which also holds back
  every later update until it is fixed).

The car app is behind the Gradle flag `decoCarApp` in `gradle.properties` (`false` today): on, the
build merges `app/src/car` (the `CarAppService`, `minCarApiLevel` 7 and the `template`
`automotive_app_desc`); off, Android Auto is notifications only. Every merge still goes to internal
+ alpha, which is allowed. **Production promotion is blocked while the flag is on**:
`scripts/play.mjs promote` reads `gradle.properties` at the build's commit and refuses `beta` and
`production` (dry runs too), and `publish` refuses them in `PLAY_TRACKS`. To ship to production:
merge `decoCarApp=false`, promote that build, then turn it back on for testers. When Google opens
templated messaging to production, drop the flag and the guard.

Desktop Head Unit: a debug build accepts any host (`HostValidator.ALLOW_ALL_HOSTS_VALIDATOR`); a
release build only the library's allowlist of Android Auto hosts. Car app builds installed outside
Play do not show in a real car (only in the DHU): Dex uses the internal testing track.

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
app/src/test/    unit tests
```

## Backend

deco.chat (`chat.decocms.com`, decocms/chat). The app signs in as the person:
OAuth 2.1 with scope `person offline_access`, dynamic client registration, PKCE,
and a loopback redirect on 127.0.0.1. That Bearer works on `/api/*`, `/ws/<room>`,
`/ws-me`, `/auth/room` and `/auth/profile`. Realtime is the room WebSocket
(JSON-RPC 2.0), documented in decocms/chat-desktop `docs/socket.md`.

## Working on this with an agent

[`CLAUDE.md`](CLAUDE.md) (also `AGENTS.md`) is the contract.
