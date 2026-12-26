# AGENTS.md — iNNerd Music Player (Rust core)

> **For any AI assistant working on this project: read this file first.**
> It contains every decision the owner (Parsa) has made. Do not re-ask
> questions answered here, and do not change fixed decisions without
> Parsa's explicit approval. **After every work session, update the
> "Current status" and "Changelog" sections** so the next AI (Parsa may
> switch AIs at any time) can continue without losing context.

## What this project is

A simple, lightweight, fast Android music player — a separate app from
iNNerd Files (innerd-files), following all the same rules.

- Owner: Parsa. Test phone: Xiaomi 14T (arm64). Dev laptop: Windows.
- Built step by step with AI help; message limits matter: be efficient,
  complete files, no placeholders. Basics first, then features one step
  at a time, in the order and bundles Parsa chooses. No phases.
- UI style: like Samsung Music (Parsa's reference screenshots, saved
  locally as `reference/samsung-music-tracks.png` and
  `reference/samsung-music-now-playing.png`; do not copy Samsung
  branding/assets). Just the look in the first version:
  - Tracks screen: black/dark background, big bold title, search and
    overflow icons top-right, song list inside a dark rounded-top card,
    grey rounded-square cover thumbnails (music-note placeholder when no
    cover), white title, grey artist, overflow icon per row, A–Z index
    on the right edge, and a full-width rounded pill mini-player at the
    bottom (circular cover, title/artist, previous, play/pause, next,
    queue icon). Samsung's Favorites/Playlists/Tracks/Albums/Artists
    tabs are NOT in the first version — basic songs only.
  - Now-playing: background tinted/gradient from the cover art, big
    rounded cover, centered title with grey artist below, thin seek bar
    with round thumb and elapsed/total times, and one control row:
    shuffle, previous, play/pause, next, repeat. No dead buttons:
    Samsung's heart/plus/equalizer/volume icons wait until those
    features are actually added.
- First version, ONLY these:
  1. First-run page explaining why the audio permission is needed,
     shown before the system permission screen, then ask
  2. Songs list (cover art, title, artist, duration) from the phone's
     music library, including SD card if indexed
  3. Tap a song to play; mini-player at the bottom
  4. Now-playing: play/pause, next/previous, seek, shuffle, repeat
  5. Background playback with notification / lock-screen controls
  6. Search and sort
- NOT in first version (later, only if Parsa asks): Albums / Artists /
  Playlists / Folders tabs, favorites, lyrics, equalizer, sleep timer.

## Fixed architecture decisions (do not change without asking)

- **Rust core does the heavy work**: song library index, search, sort,
  grouping. Compiled to a native library (`.so`), never translated to
  Kotlin.
- **UI: Kotlin + Jetpack Compose**, like a normal Android app, in the
  Samsung Music style above. Keep it simple.
- **Playback stays Android** (Media3/ExoPlayer + media session service,
  or equivalent Android playback): background play, notification,
  lock-screen and Bluetooth controls cannot be done by Rust alone.
- **Bridge: UniFFI** generates Kotlin bindings that call Rust, same as
  innerd-files.
- Names (package is permanent once released, never change it after):
  repo `innerd-music`, app label **Music**, package
  `io.github.parsainnerd.musicplayer`.
  GitHub username: parsaiNNerd. minSdk 26. arm64-v8a only for now.
- Project layout:
  - `app/` — Android app (Kotlin/Compose)
  - `rust/` — Rust crate (pure Rust, no Android/UI code, testable with
    `cargo test` on a PC)
  - `.github/workflows/build-apk.yml` — CI (see below)
- **Gradle compiles Rust itself** (cargo-ndk) and generates UniFFI Kotlin
  bindings during the build, identically on Windows and Linux CI.
  Generated files live under `build/` and are never committed.
- Permission: audio/media permission only (`READ_MEDIA_AUDIO`, older
  Android equivalent as needed). No all-files access for a music player.

## Performance rules (Parsa wants the fastest way, all optimizations)

1. One bridge call per operation. Never cross Kotlin<->Rust per song.
   The whole library/search result crosses in one call.
2. Release Rust profile: opt-level 3, LTO, codegen-units 1, strip.
   Judge speed only on release builds.
3. Keep dependencies minimal; add a crate/library only when a feature
   needs it. No Tokio. Media3: only the modules actually used
   (ExoPlayer + session; no media3-ui for a Compose UI).
4. Album art: downsample to thumbnail size, memory + disk cache with a
   size limit, placeholder first, never decode full-size covers in the
   list and never block scrolling. Cover-color extraction off the main
   thread, cached per album, no heavy palette library.
5. Startup/list: MediaStore query off the main thread; show the first
   chunk of songs immediately, then the rest (large-list chunking, like
   innerd-files). LazyColumn with stable keys/content types; playback
   position updates must not recompose the whole list.
6. APK size/speed: R8 minify + resource shrinking on, arm64-v8a only,
   vector icons only (no PNGs), Baseline Profile + profileinstaller.
7. Battery: no polling loops; position updates only while a player UI
   is visible; gapless playback with next-track preload for local files.

## Build & CI

- GitHub Actions builds on every push to `main` (and manually): JDK 17,
  Android SDK/NDK, Rust, cargo-ndk; `cargo test --locked` in `rust/`;
  signed release APK if the signing secrets exist (else debug).
- Version: automatic `0.1.<GitHub Actions run number>`, shown in the app.
- Release: on push to main, publish tag/title `v0.1.<run number>` with
  the signed APK attached as `Music.apk`, with changelog/release notes
  (What's new from the latest AGENTS.md changelog entry, download note).
  A re-run replaces the asset. Without signing secrets, no release.
- Signing secrets: KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS,
  KEY_PASSWORD. Never commit a keystore or password; never share them
  with any AI. The keystore is created/backed up by Parsa himself on
  his laptop; no AI ever creates, receives, or handles it or its password.
- Libraries and frameworks: always the latest stable versions (never
  alpha/beta/RC), pinned exact and mutually compatible — Gradle, AGP,
  Kotlin, Compose, Media3, UniFFI, JNA, AndroidX, Rust crates, NDK,
  and GitHub Actions. No dynamic versions. If the newest of one breaks
  compatibility with another, use the newest compatible set and record
  why in "Current status". UniFFI version in Cargo.toml, the bindgen,
  and the JNA dependency must match. Record every chosen version in
  "Current status".
- Workflow rules learned from innerd-files: never use `secrets.*` in a
  step `if:` (pass through `env:` and test in shell); `chmod +x gradlew`
  in the workflow; keep the build command identical locally and in CI.

## Rules for AI assistants

- Read this file before doing anything. Continue from "Current status";
  do not restart or re-decide.
- No phases. Add only the feature Parsa asks for, one step at a time.
  When he lists issues, collect them all before drafting a fix.
- Complete files only: no placeholders, no TODOs, no "..." omissions.
- Project code is delivered as one ZIP only, never pasted in chat. If
  the builder cannot produce a ZIP (e.g. Gemini app), it outputs only
  changed/new complete files and Lorax merges them with a full unescape
  check before making the ZIP.
- Prompts for the builder are always the complete full prompt with every
  addition integrated inside it, never separate blocks for Parsa to
  insert. No CONTINUE/stop-and-resume rule; shrink the bundle instead
  so the AI finishes in one reply.
- Avoid re-uploading the project ZIP every time (it consumes tokens):
  update the ZIP in the builder's project context once per version,
  then send prompts with nothing attached. AGENTS.md alone cannot
  replace the code ZIP. A new chat gets the latest ZIP attached with an
  attached-ZIP first line.
- Extracting a ZIP over the repo never deletes removed files; push
  commands must explicitly delete removed files (`git rm`).
- If you cannot run code, say so; never claim a build/test passed.
- When Parsa reports an error, fix that error; do not rewrite the project.
- Keep explanations short; Parsa prefers simple, direct answers.
- **Update this file at the end of every session** and commit it with
  the code changes.

## Current status

- Date: 2026-12-26. **Steps 1 and 2 of 3 (basic first version) are written;
  the APK has NOT been built yet.** Next: push and let CI build it, fix any
  errors, test on the Xiaomi 14T. Then **step 3: now-playing screen** (seek
  bar, shuffle, repeat).

### Built
- Step 1: welcome and denied screens, song list from MediaStore, cached cover
  thumbnails, Rust search and sort, empty states, About, light/dark, icon.
- Step 2: `playback/PlaybackService` (ExoPlayer + MediaSessionService,
  audio-only renderers, audio focus, pause on unplug, small local-file
  buffers, next-track preload, skips an unplayable file), notification and
  lock-screen controls with cover, notification permission on Android 13+
  (asked once), tap a song to play the shown list as the queue, teal pill
  mini-player, queue sheet with jump to song.
- The controller connects only while the app is visible. There is no position
  polling: nothing shows a position yet. Step 3 must add it only while the
  now-playing screen is visible, outside the song list's recomposition.
- Playback keeps going when the app is swiped away. If it is paused at that
  moment, the service stops (Media3 default). The queue is not restored after
  the service stops.
- No extra R8 rules for Media3: its libraries include their own.

### Tested (on Linux, without the Android SDK)
- `cargo test --locked`: 13 tests passed (Rust unchanged since step 1).
- Step 1 bridge test: Kotlin to Rust on the JVM with 20,000 songs.
- Playback package, `LibraryViewModel.kt`, `MediaLibrary.kt` and
  `ArtworkLoader.kt` type-check against Media3 1.11.2 sources and an API 36
  `android.jar`, with stand-ins for Compose state, lifecycle and `R`.
- XML parses.

### NOT tested
The Gradle build, cargo-ndk cross-compile, all Compose UI and `MainActivity`,
R8/shrinking, baseline profile, and everything at run time on Android:
playback, background, notification, lock screen, Bluetooth, headphone unplug,
audio focus, gapless, very large queues.

### Phone checklist for step 2
Tap a song; screen off; swipe the app away while playing; notification and
lock-screen buttons and cover; Bluetooth buttons; unplug headphones; take a
call; deny notifications; queue jump; last list row above the mini-player;
search with the keyboard open while playing.

### Versions (checked 2026-12-26)
| Item | Version |
| --- | --- |
| Gradle (wrapper, checksum pinned) | 9.9.4 |
| Android Gradle plugin | 9.5.3 |
| Kotlin + Compose compiler plugin | 2.5.0 |
| Compose BOM | 2026.06.01 (Compose 1.11) |
| activity-compose | 1.13.1 |
| lifecycle-viewmodel-ktx | 2.10.0 |
| profileinstaller | 1.4.1 |
| JNA | 5.19.1 |
| Media3 (exoplayer, session) | 1.11.2 |
| UniFFI (crate and bindgen) | 0.33.0 |
| NDK | 30.0.16248370 (r30) |
| cargo-ndk (CI installs latest) | 4.1.2 |
| compile/target SDK, minSdk | 36, 36, 26 |
| JDK | 17 |
| Actions | checkout v7, setup-java v6, setup-android v4, rust-cache v2, install-action v2, setup-gradle v6, upload-artifact v7 |

### Why some versions are not the newest
- Compose 1.12 and lifecycle 2.11 require compileSdk 37; SDK 36 is fixed, so
  Compose stays on 1.11 and lifecycle on 2.10. Revisit if Parsa approves 37.
- AGP 9.6, activity 1.14 and Media3 1.12 are still pre-release.
- `thiserror` is not used: no Rust call can fail yet. Add it with the first
  fallible call.

### Build notes
- Local build needs JDK 17, Android SDK 36, the NDK above, rustup with
  `aarch64-linux-android`, and `cargo install cargo-ndk`.
- Debug builds also compile the phone library with the Rust release profile.
- Bindings are generated from a host debug build, because the phone library
  is stripped. A host C linker is therefore needed (on Windows, the MSVC
  build tools).
- `app/src/main/baseline-prof.txt` is hand-written, not measured on a device.
- The A-Z index from the UI style was not in the step 1 or 2 lists and is not
  built.

## Changelog

- 2026-12-26: Project defined with Parsa (separate app, same rules as
  iNNerd Files, Rust core, Samsung Music style, basic songs only first;
  this handoff file created by Lorax).
- 2026-12-26: First step of the app: song list with covers, search, sorting,
  permission screens, light and dark themes. Playback is not included yet.
- 2026-12-26: Music playback. Tap a song to play it, with background play,
  notification and lock-screen controls, a mini-player and a queue list.
