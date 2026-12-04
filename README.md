# SaifNote — Android app

Free, open-source floating-notes app. Package: `bd.info.saif.note`.
Developer: saif.info.bd. Version 1.0.0.

## What it is

Write a note once and keep it floating over any app — read and edit it
without switching away. Dock notes to the screen edge, turn notes into
checklists, set reminders that appear on time, organise with colours and
icons, and add a home-screen widget. No ads, no subscriptions, no account:
notes stay on your device (Room, local-first). Sync is Phase 3, not built.

## Build

### Android Studio (recommended)

1. Open this `app/` folder in Android Studio (Hedgehog or newer, JDK 17).
2. Let Gradle sync (it downloads AGP 8.5.2, Kotlin 2.0.21, Compose BOM
   2024.09.00, Room 2.6.1 from Google/Maven Central).
3. Run on a device or emulator (Android 8.0+, API 26+).
4. Grant "Display over other apps" when asked — floating notes need it.

### Command line (this VM)

```bash
./build.sh assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

`build.sh` uses the local toolchain in `~/workspace/tools` (JDK 17,
Gradle 8.7, Android SDK 35) and passes the VM's egress proxy to Gradle
at runtime. No Android SDK is bundled here; `local.properties` points at
`~/workspace/tools/android-sdk`.

## Structure

- `app/src/main/java/bd/info/saif/note/`
  - `SaifNoteApp.kt` — app entry, Room + seed data
  - `MainActivity.kt` — Compose NavHost (list, editor, full-screen, settings, about)
  - `data/` — Room entities/DAO, `NotesRepository`, seed data, no-op sync stub
  - `design/` — `SaifTokens` + Compose primitives (NoteCard, pickers, buttons)
  - `ui/screens/` — S01 list, S02/S06 editor, S10 settings, About
  - `overlay/` — `FloatingService` (S03 floating window, S04 dock, S05 menu)
  - `reminders/` — exact alarms, receiver, boot restore (S07)
  - `widget/` — home-screen widget (S09)

## Permissions

- `SYSTEM_ALERT_WINDOW` — floating notes over other apps
- `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM` — reminders on time
- `POST_NOTIFICATIONS` — reminder notifications
- `RECEIVE_BOOT_COMPLETED` — re-schedule reminders after reboot
- Foreground service (`specialUse`) — keeps floating windows alive

## Clean-room note

Every line here was written from `replica/recon.md`, `replica/architecture.md`
and `replica/design/` — public Play-listing behaviour only. No code, assets,
or copy from the original app; the user-supplied `.apks` was never opened.
