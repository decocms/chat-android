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

## Release

Every merge to `main` builds a signed release APK + AAB, smoke-tests it on an emulator
and publishes it as a GitHub prerelease, plus the rolling
[`android-latest`](https://github.com/decocms/chat-android/releases/tag/android-latest)
(`.github/workflows/release.yml`; versionCode = commit count of `main`).

Google Play (internal testing) is wired but off until Play is set up. The `play` job
uploads the AAB + `mapping.txt` when both exist:

| Setting (repo › Settings › Secrets and variables › Actions) | Value |
|---|---|
| secret `PLAY_SERVICE_ACCOUNT_JSON` | JSON key of `play-publisher@deco-chat-android.iam.gserviceaccount.com` (set) |
| variable `PLAY_TRACK` | `internal` (empty = skip) |
| variable `PLAY_RELEASE_STATUS` | `draft` (default, while the app is a draft) → `completed` after the first review |

The service account needs release permissions for the app in Play Console › Users and
permissions, and the first AAB has to be uploaded by hand (the API cannot create an app's
first release). To send an already published build to Play: Actions › Release › Run
workflow, `play_from` = a release tag such as `android-latest`.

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
