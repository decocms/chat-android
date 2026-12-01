# deco.chat Android

The native Android client for [deco.chat](https://chat.decocms.com): your rooms,
your teammates and the agents in them, on the phone. The Kotlin sibling of
[decocms/chat-ios](https://github.com/decocms/chat-ios).

Room for this project: https://chat.decocms.com/b/a6879c369533

## Status

Skeleton. Honestly: the project builds on the toolchain below, and it has
navigation between placeholder screens. Nothing talks to the server yet.

| | |
|---|---|
| ✅ | Gradle (Kotlin DSL, version catalog), Compose, Material 3 with the web's tokens |
| ✅ | Screens wired in navigation: Login → Home → Room, Settings → Profile (placeholders) |
| ✅ | PKCE (RFC 7636) with a test against the RFC vector |
| 📋 | Sign-in (OAuth `person`, loopback redirect), inbox, room socket, everything else |

What each surface must do, and how far along each one is, lives in
[decocms/chat-ux](https://github.com/decocms/chat-ux) (`data/requirements.json`,
surface `android`).

## Quick start

Needs JDK 17+ and the Android SDK (API 36). Android Studio brings both.

```bash
make build        # ./gradlew assembleDebug
make test         # unit tests
make lint         # Android lint
make loop         # install on the running emulator, launch, screenshot to artifacts/screen.png
```

Debug builds let you past the login button without signing in, so the other
screens are reachable while sign-in is being built.

## Stack

- Kotlin, Jetpack Compose, Material 3, Navigation Compose (type-safe routes)
- AGP 9.5 (built-in Kotlin), Kotlin 2.4, Gradle 9.9, Compose BOM 2026.11
- minSdk 26, compile/target 36; application id `cx.deco.android` (iOS is `cx.deco.ios`)
- Planned: OkHttp (REST + WebSocket), kotlinx.serialization, Custom Tabs for sign-in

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
