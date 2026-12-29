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

## Parsa's chosen feature list and order (after the first version)

1. Tabs (Tracks | Artists | Folders), Artists and Folders: done in code.
2. Favorites + playlists: done in code.
3. Lyrics: embedded lyrics only for now: done in code.
4. Settings page: done in code.

These replace the "later, only if Parsa asks" note above for these features.

## Parsa's new chosen list and order (2026-12-27)

Albums, lyrics tap, sleep timer, Persian, website, Recently/Most played,
Play next / Add to queue, playlist reorder and cover, open audio from other
apps and song details are **all done in code**. Next step: **Parsa decides**.
Equalizer, tag editing, deleting songs and anything online are not on the list.

**2026-12-28, asked by Parsa (replaces "equalizer is not on the list"):** a
"Previous button" replay threshold, and an Equalizer screen: speed and pitch
first, then (same day) five bands, built-in and saved presets, bass boost,
virtualizer and loudness enhancer.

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

- Date: 2026-12-29. **Clear voice, crossfade/gapless and README.md done in
  code.** No AI has built this APK or run it on a phone.
- Next step: push, let CI build, then run the phone checklists just below.

### Clear voice
- Switch in the Equalizer screen under the bands (`clear_voice`). Five extra
  peaking filters in `EqDsp`, added to the bands, same limiter:
  150 Hz -4 dB (Q 0.8), 600 Hz +2 (Q 0.8), 1500 Hz +3 (Q 0.9),
  3200 Hz +3 (Q 1.0), 8500 Hz -3 (Q 1.2) (`CLEAR_VOICE_FILTERS`).
- The equalizer switch turns it off too. Switching it does not change the
  marked chip; built-in presets leave it as it is. Saved presets hold it (older
  saved presets load with it off). Reset turns it off.

### Crossfade and gapless
- Settings > Crossfade: 0-12 s, default 0 = off (`crossfade_seconds`).
- Off: ExoPlayer's playlist is gapless and preloads the next song (5 s).
  Silence recorded inside a file is not removed. `EqProcessor` now keeps its
  filters across flushes of the same format, so boundaries stay clean.
- On: `Crossfader.kt` (timing in `CrossfadePlan.kt`, tested). 4 s ahead, a
  second ExoPlayer (same audio session, own EQ processor, no audio focus) is
  prepared at the fade's start. Then the main player moves to the next song and
  fades in while the second one finishes the old song. Equal-power curves,
  40 ms steps. The screen and notification show the new song when it starts.
- Seconds are listening time at any speed. A fade is at most half of either
  song. Manual next/previous, seeking and a new queue are instant. Pause, call,
  unplugging headphones, sleep timer pause or Stop end the fade at once; the
  old song's tail is not resumed.
- No crossfade: repeat one, last song with repeat off, a queue of one, sleep
  "End of current song", seeking into the last seconds, or the second player
  not ready in time (then it is gapless).
- During a fade, previous follows its usual rule on the new song, so within the
  threshold it goes back to the song that was fading out.
- Known limit: the handover between the two players can leave a tiny hiccup in
  the outgoing song; judge it on the phone. During a fade, ducking for a
  notification sound lowers only the new song.

### README
`README.md` with `docs/logo.svg` ("iNN"). No screenshots section: the repo has
no screenshots.

### Tested for this step (on Linux, without the Android SDK)
- 43 Kotlin unit tests passed with kotlinc 2.5.0 and JUnit 4.13.2, not through
  Gradle (`LanguageTest` used a copy of the pure part of `Language.kt`).
- XML and SVG parse; Kotlin files have no syntax errors (parse only).

### NOT tested for this step
Gradle build, Android/Compose type check, R8, anything on a phone, and the
README as shown on GitHub. No unit test covers `Crossfader` or the service.

### Phone checklist: crossfade, gapless, clear voice
Crossfade 0 with a gapless album; 3 and 12 s: screen off, notification,
Bluetooth; next/previous/seek during and just before a fade; pause, call and
unplug during a fade; repeat one and all, shuffle, Play next, short songs, last
song; sleep timer minutes and End of current song; speed 0.5x and 2x; EQ and
effects during a fade; off again while fading; restart keeps the value. Clear
voice on and off while playing, with +12 dB bands, saved preset, Reset, Persian.

### Equalizer
- Equalizer icon at the top of now-playing (`ui/EqualizerScreen.kt`,
  `PresetChips.kt`, `BandSlider.kt`).
- **Bands: our own audio processor, not `android.media.audiofx.Equalizer`**,
  whose band count, frequencies and range differ between phones. Five peaking
  filters (60, 230, 910, 3600, 14000 Hz, Q 0.9), -12..+12 dB in 1 dB steps:
  `playback/EqDsp.kt` (pure Kotlin, tested), placed in ExoPlayer's
  `DefaultAudioSink` by `EqProcessor.kt`, before speed and pitch. A limiter
  stops boosts from clipping; gains glide; flat is bit-exact. A change is heard
  after the audio already buffered (a fraction of a second). A band too high
  for a file's sample rate is skipped.
- **Effects: Android's `BassBoost`, `Virtualizer`, `LoudnessEnhancer`** on a
  fixed audio session id (`DeviceEffects.kt`). The service tries each at start;
  missing ones are not shown, and a fixed-strength one has no slider. An effect
  is created only while on. Loudness is 0-10 dB.
- The switch at the top covers bands and effects (their controls and the
  presets are dimmed when off). Speed and pitch are not affected by it.
- Speed 0.50x-2.00x, pitch -12..+12 semitones, as before.
- Built-in presets set bands only. Moving any slider or effect switch marks
  Custom. The Custom chip brings back the bands last set by hand.
- Saved presets hold bands, the three effects, speed and pitch. Tap applies;
  long press: overwrite, rename, delete. Names are unique (40 characters).
  Saving or overwriting with the same sound as another preset warns first
  (the intensity of an effect that is off is ignored).
- Reset: bands flat, all three effects off (loudness too), 1.00x, pitch 0.
  Intensities and saved presets are kept; the switch is not changed.
- Stored in the "settings" preferences (`eq_*`, `bass_*`, `virtualizer_*`,
  `loudness_*`, `speed_percent`, `pitch_semitones`). The screen only saves; the
  service watches the file and applies.
- Band sliders stay low-to-high from the left in Persian too. They move by
  dragging; double-tap returns to 0 dB.
- Other controllers cannot change speed or pitch.

### Previous button
- Settings > Previous button: slider 0-30 s, default 5 s (`replay_seconds`).
- Position **before** the threshold: previous song. **At or after**: the current
  song from 0. The position is read at the press, so seeking back works.
- **0 s always restarts** (nothing is before 0), so the button then never goes
  back; the screen says so.
- Nothing before the current song (first in queue or in the shuffled order with
  repeat off, or a queue of one with repeat off): restart.
- Repeat all: previous of the first song is the last one. Repeat one: previous
  still goes to the previous song (Media3 ignores repeat one for skipping).
  Shuffle: follows the shuffled order.
- Restarting keeps play/pause as it was. Seconds are song time, at any speed.
- One rule, `playback/PreviousRule.kt`, applied by `PreviousRulePlayer` (a
  `ForwardingPlayer` given to the session). It overrides both `seekToPrevious`
  (app, lock screen, headset, Bluetooth) and `seekToPreviousMediaItem` (the
  Media3 notification button uses this one). Do not hand the bare ExoPlayer to
  the session.

### Tested for the equalizer (on Linux, without the Android SDK)
- 32 Kotlin unit tests passed (presets, custom, reset, storage, filter
  response, limiter, previous rule and the earlier ones) with kotlinc 2.5.0 and
  JUnit 4.13.2, not through Gradle. `LanguageTest` used a copy of the pure part
  of `Language.kt`.
- XML parses; Kotlin files have no syntax errors (parse only).
- Media3 interfaces checked against the 1.11.2 source.
- Rust is unchanged.

### NOT tested for the equalizer
Gradle build, Android/Compose type check, R8, the screen's layout and gestures,
and any sound on a phone. No unit test covers `EqProcessor`, `DeviceEffects`,
the service or the screens: they need Android classes.

### Phone checklist: equalizer
Each band and preset while playing; double-tap; page scroll versus slider drag;
switch off and on; each effect with speaker, wired and Bluetooth headphones (and
with Dolby Atmos on/off on the 14T); save, apply, overwrite, rename, delete,
duplicate warning; restart the app; seek, next, previous, repeat, gapless album;
speed and pitch at both ends with +12 dB; background and notification; a file
from another app; narrow screen, large font, landscape, Persian.

### Phone checklist: previous button
Before and after the threshold from now-playing, mini-player, notification, lock
screen, headset and Bluetooth; 0, 5, 30 s kept after restart; seek back under
the threshold then press; first song with repeat off and all; repeat one;
shuffle; paused.

### Bug: tapping a song did nothing (after sleep timer + all-five update)
- Root cause: `PlaybackService.SessionCallback.onConnect` (added with the sleep
  timer) built its result from `super.onConnect()`. In Media3 1.11.2 that is a
  placeholder with **empty** commands which only tells the library to call
  `onConnectAsync`. The app's controller connected with no player commands, so
  `setMediaItems`, `prepare` and `play` returned silently. The notification
  controller had no commands either.
- Fix: override `onConnectAsync`; own app gets `DEFAULT_PLAYER_COMMANDS` and
  `DEFAULT_SESSION_COMMANDS` plus the two app commands. **Never build on
  `super.onConnect`.**
- Failures now show a message: command not available, connection failed, song
  missing from its list, session command failed, player error. A dropped
  connection is discarded so the next tap reconnects.

### Tabs setting
- Settings > Shown tabs: a checkbox per tab; the last one is disabled. Stored as
  `hidden_tabs`; logic in `Tabs.kt`. A hidden current tab moves to the first
  visible one. Queue, playback and external files do not depend on tabs.

### Tested for this fix (on Linux, without the Android SDK)
- Root cause checked by reading the Media3 1.11.2 source (`MediaSession`,
  `MediaSessionImpl`, `MediaControllerImplBase`), not by running it.
- Unit tests for tabs, sleep timer, play counter, shuffle insert and language
  passed (kotlinc and JUnit 4.13.2, not through Gradle). `cargo test`: 54 passed.
- All Kotlin files parse; XML parses.
- No unit test covers the session callback itself: it needs Android classes.

### NOT tested for this fix
Gradle build, Android type check, and everything on a phone.

### Phone checklist for this fix
Tap a song in Tracks, an artist, folder, album, playlist, Favorites, Recently
and Most played (mini-player, sound, queue is that list); notification and lock
screen buttons; Play next and Add to queue; sleep timer off, set and cancelled;
a file from another app; English and Persian; hide tabs, including the open
one, try the last one, restart.

### Persian (this step)
- `values-fa/strings.xml`; `localeFilters` keeps `en` and `fa`. Settings >
  Language: System / English / فارسی. System means Persian on a Persian phone,
  else English.
- `Language.kt` wraps the activity context; a change recreates the activity
  (playback and ViewModel stay). Dialogs and menus get the same direction.
- The launcher label stays "Music"; the in-app title is a separate string.
- RTL: layout mirrors. Seek bar and previous/play/next stay left to right (media
  convention). Back, queue and lyrics icons mirror. Numbers use Persian digits;
  dates in details use the Persian calendar.
- The notification is Android's/Media3's and follows the phone's language.

### Website
- `index.html` at the repo root. **Parsa must enable GitHub Pages** (Settings >
  Pages > Deploy from a branch > `main`, `/ (root)`).

### Recently / Most played, queue actions
- A play counts after 10 s of actual playback, or half of a song under 20 s
  (`PlayCounter.kt`, recorded by the service, also with the app swiped away).
- Rust `history.rs`, file `history.txt` in `noBackupFilesDir`; matched like
  playlist entries. Keeps 1000 songs, shows 100 per list. Pinned after Favorites.
- `MusicCore` is the one `SongLibrary` of the process (screen and service).
- Play next / Add to queue go through a session command; the service keeps the
  chosen place in the shuffled order. **With an empty queue either one starts
  the song.** The queue sheet lists timeline order, also when shuffled.

### Playlist reorder and cover
- User playlists only: long-press the handle and drag; saved on release
  (`reorder_playlist`, hidden missing songs keep their places). TalkBack has
  Move up / Move down.
- Cover: one cover, or a 2x2 collage when there are at least two albums (two or
  three repeat). Favorites and smart lists keep an icon tile in the tab.

### Open from other apps, details
- VIEW intent for `audio/*`, Ogg and FLAC; the activity is now `singleTask`.
  A recognised library song plays with its folder, anything else alone (negative
  id, no favorite, not in history). Works without the library permission.
- The read grant belongs to the activity: after swiping the app away, an
  outside file may stop being readable.
- Details reads size, bitrate and sample rate from the file on demand
  (`SongDetails.kt`); unknown values say so. No new dependencies.

### Tested for this step (on Linux, without the Android SDK)
- `cargo test --locked`: 54 passed; `cargo clippy --all-targets` clean.
- 13 Kotlin unit tests (sleep timer, play counter, shuffle insert, language)
  passed with kotlinc and JUnit 4.13.2, not through Gradle.
- All Kotlin files parse; XML parses; Persian has every translatable string with
  matching placeholders.

### NOT tested
Gradle build, UniFFI bindings, Android Kotlin type check, the website in a
browser, and everything on a phone.

### Phone checklist for this step
Language switch from Settings and from the phone, both directions, all screens
and dialogs, A-Z index on the left, seek bar; play counts and both lists after
restart and update; Play next / Add to queue playing, paused, shuffled, empty;
drag in a long playlist with auto-scroll, restart; collage; open files from
Files, a chat app and a file manager, cold and while playing, a broken file, no
permission; details for MP3, FLAC, M4A, Ogg; website on phone and desktop.

### Sleep timer
- Moon button at the top of now-playing, left of Lyrics (`ui/SleepTimerUi.kt`):
  Off, 5, 10, 15, 30, 45, 60 min, End of current song. Minutes left (rounded up)
  show beside the moon and in the picker.
- Decisions are in `playback/SleepTimer.kt` (pure Kotlin, unit tested); the
  service only applies them. It is in Kotlin because it drives the Android
  player; no Rust or bridge calls.
- Screen and service talk through one session command and session extras
  (`SleepSession.kt`). Only this app's controllers get the command.
- Minutes: 4 s volume fade ending at the deadline, then pause. One delayed
  Handler message, no alarm, no own wake lock, **no new permissions** (the
  player's wake lock keeps the phone awake while playing).
- A time that runs out while paused or during a call clears "play when ready",
  so nothing resumes by itself. If the phone slept past it, a later play press
  is not stopped.
- End of current song: ExoPlayer `pauseAtEndOfMediaItems`, so it also stops
  with repeat all or one. Skipping to another song moves the wait to that song.
- Not kept after a restart, or if the service stops (swiped away while paused,
  when nothing is playing anyway).
- New test-only dependency: JUnit 4.13.2 (latest JUnit 4; runs as Android local
  unit tests, `gradlew testDebugUnitTest`). CI does not run it, since the
  workflow was not changed.

### Tested for the sleep timer
- `SleepTimerTest`: 9 tests passed (kotlinc 2.5.0 and JUnit 4.13.2, not
  through Gradle).
- `cargo test --locked`: 49 passed (Rust unchanged).
- All Kotlin files have no syntax errors (parse only); XML parses.

### NOT tested for the sleep timer
Gradle build, Kotlin type check of the service, connection and UI changes
(Media3 and Compose calls), and everything on a phone.

### Phone checklist for the sleep timer
Set 5 min: countdown, fade, pause; change and cancel, also during the fade
(volume returns); screen off; swipe away while playing; rotate with the picker
open; reopen the app and see the time left; End of current song with repeat off,
all and one, on the last song, and after skipping; let it expire during a call
and while paused, then check nothing resumes; play works afterwards from the
app, notification and Bluetooth.

### Albums and lyrics tap (this step)
- Fifth tab, Albums: Tracks | Artists | Folders | Playlists | Albums. The row
  shares the width evenly when it fits, else scrolls, keeping the selected tab
  in view.
- Rust `groups.rs`: one group per (normalized album, normalized song artist),
  sorted by album then artist; one "Unknown" album for all songs without an
  album, last. Search matches album or artist. New calls `albums` and
  `album_songs`.
- Order inside an album: disc and track number, then songs without a number by
  title (the same rule in the Unknown album). The first song gives the cover.
- `Song` gained `track` (MediaStore `TRACK`, disc * 1000 + track, 0 unknown).
- MediaStore names the parent folder as the album of an untagged file. This is
  treated as no album only in standard top-level folders (Music, Download,
  etc., and the storage root). Untagged files in other folders (for example
  app folders such as Telegram) show as an album named like the folder.
- The song artist is used, not the album artist tag, so a compilation or an
  album with featured artists appears once per artist. Changing this would need
  `ALBUM_ARTIST` (Android 11+); only if Parsa asks.
- Now-playing: tapping the cover opens lyrics (small lyrics mark in its corner);
  tapping the lyrics area goes back. Scrolling is not a tap. The lyrics button,
  Back and the back arrow still work.
- No new dependencies.

### Tested for this step (on Linux, without the Android SDK)
- `cargo test --locked`: 49 tests passed (Rust 1.100.1). `cargo clippy
  --all-targets` reported nothing; `cargo fmt` applied.
- All app Kotlin files have no syntax errors (kotlinc 2.5.0 parse only); XML
  parses.

### NOT tested for this step
Gradle build, cargo-ndk, UniFFI binding generation, Kotlin type check of the
changed files, and everything on a phone.

### Phone checklist for this step
Five tabs on the 14T and with large font (selected tab visible, also after
returning from an album and restarting); album list, covers, Persian names,
same album name by two artists, Unknown album; search per tab; open an album,
order by track and disc, tap a song (queue is the album), Back; cover tap to
lyrics and back, portrait and landscape; tap versus scroll in lyrics; swipe
down on the cover still closes; a song without lyrics; playback never pauses.

### Built
- First version: welcome and denied screens, song list from MediaStore, cached
  cover thumbnails, Rust search and sort, A-Z index, empty states, About,
  light/dark, icon, background playback with notification and lock-screen
  controls, mini-player, queue sheet, now-playing with seek, shuffle, repeat.
- Tabs under the title (the title is now the app name): the last tab is saved.
  A search belongs to one tab; changing tabs ends it. The sort menu shows only
  on Tracks.
- Artists and Folders lists, and a song list for each one (title order, that
  list is the queue; Back returns). UI in `ui/GroupScreens.kt`.
- Rust `groups.rs`, built once per library: artist and folder groups. Artists
  merge by the search normalization; songs without an artist form "Unknown",
  listed last. The cover comes from the group's first song by title.
- Folders are identified by volume + relative path (`Folder.kt`). Volumes other
  than the main storage are prefixed with their id (e.g. `1A2B-3C4D/Music`).
  Android 9 and older derive the same from the `DATA` file path. Only the
  folder that directly holds a song is listed (no tree). The path is shown when
  two folders share a name.
- Playlists tab (fourth): Favorites pinned first, then "New playlist", then
  playlists A to Z with rename and delete (with confirm). Search by name.
  A playlist plays in the order songs were added; no reordering yet.
- Hearts: now-playing screen and every song row menu; "Add to playlist" picker
  in every song row menu; "Remove from playlist" inside a playlist.
- Rust `store.rs` + `collections.rs`: favorites and playlists in one text file,
  `noBackupFilesDir/collections.txt` (survives updates; deliberately not in
  cloud backup, so uninstalling or clearing data removes it). Written through a
  temporary file; a damaged file is copied to `collections.bak`.
- Saved songs are matched by folder + file name (checked against title or
  duration), else by title + artist + duration (moved or renamed files).
  MediaStore ids only break ties. Entries without a song are hidden and kept,
  so they return with the SD card. A file both renamed and retagged is lost.
- `Song` gained `file_name` (MediaStore `DISPLAY_NAME`).
- No new dependencies.

### Embedded lyrics
- Lyrics button at the top right of now-playing. The view (`ui/LyricsView.kt`)
  keeps the seek bar and controls; chevron or Back returns. Swipe-down to close
  the player is off while it is open.
- `LyricsLoader.kt` opens the file and passes the descriptor to Rust
  (`read_lyrics`), which reads only the tag areas: one bridge call per song, no
  whole-file copy. This is why the byte reading happens in Rust although Parsa's
  step prompt put it on the Kotlin side. Only the last song's lyrics are cached.
- Read: ID3v2.2-2.4 USLT, SYLT, TXXX (also inside WAV/AIFF), FLAC and Ogg
  Vorbis/Opus comments, MP4 `©lyr` and freeform LYRICS, APEv2. LRC timestamps
  in any text are synced. Synced wins over plain.
- Not read: WMA, Matroska, Lyrics3, separate `.lrc` files, compressed or
  encrypted ID3 frames, SYLT timed in MPEG frames (shown as plain). Old tags in
  Windows-1256 (some Persian MP3s) show garbled.
- Synced highlight uses the seek bar's position reads (the only position
  reader), which now also wakes at the next line while lyrics are open.
- Persian lines are laid out right to left; text is not altered beyond removing
  control characters and outer spaces.
- No new dependencies.

### Settings
- Overflow menu, "Settings" (`ui/SettingsScreen.kt`). It replaces the About
  menu entry; About is now a section of the page.
- Theme System/Light/Dark (default System), applied at once, including status
  and navigation bar icons. Android 12+ also gets
  `setApplicationNightMode`, so the starting window matches; it recreates the
  activity on a change. On Android 11 and older the starting window follows the
  phone for a moment.
- Default sort: the list starts with it on each launch, and choosing it sorts
  the list at once. A sort chosen from the list now lasts only until the app
  closes (before, it was remembered). The sort saved by earlier versions
  becomes the default.
- Storage: SharedPreferences (`Settings.kt`, file "settings"). The app already
  uses it, it needs no dependency (DataStore would add one plus coroutine
  plumbing), and reading two small values does not delay startup.

### Audio focus (checked in the Media3 1.11.2 source, not on a phone)
- Media3 resumes after a temporary loss only while "play when ready" is still
  true. Pausing (also during a call) clears it; a permanent loss clears it.
- Stop, which dismissing the notification sends, does not clear it, so the
  service now clears it when the player goes idle without an error.
- While a call suppresses playback the UI shows Play. To cancel the automatic
  resume then, dismiss the notification or use a headset pause button.
- A queue of only unplayable files now stops instead of looping with repeat.

### Playback notes
- The controller connects only while the app is visible. The position is read
  about twice a second, only by the seek bar, while playing and visible.
- Playback keeps going when the app is swiped away. If it is paused at that
  moment, the service stops. The queue is not restored after that.
- No extra R8 rules for Media3: its libraries include their own.

### Tested before this step (on Linux, without the Android SDK)
- `cargo test --locked`: 45 tests passed (before albums).
- `Settings.kt`, `LibraryViewModel.kt` and the other non-UI files type-check
  with Kotlin 2.5.0 against hand-written stand-ins for Android, Compose state
  and the UniFFI classes. `Settings` run on the JVM: 14 checks passed.
- All app Kotlin files have no syntax errors; XML parses.

### NOT tested before this step
The Gradle build, cargo-ndk cross-compile, compile of all Compose UI and
`MainActivity`, lyrics of real song files, R8, and everything at run time on
Android.

### Phone checklist
Settings: each theme with the phone light and dark; status and navigation bar
icons; restart in a forced theme; change theme while playing; default sort, then
change sort in the list, restart; Back; rotate; landscape scrolling.
Lyrics: a file with plain, synced (LRC and SYLT), Persian and no lyrics; MP3,
FLAC, M4A, OGG; highlight follows play and seek; scroll by hand while synced;
next song with the view open; Back; landscape; light and dark; screen off.
Favorites and playlists: heart on now-playing and in row menus (both stay in
step); picker; add the same song twice; create, rename, delete; remove a song;
play from the middle of a playlist; restart the app and update over it; move
and rename a file, then rescan; eject the SD card; rotate with a dialog open;
four tab labels fit, also with large font.
Tabs: switch while playing, tab kept after restart, artist and folder queues,
Back, search per tab, Persian names, same-named folders, "Unknown" artist.
Earlier: play, now-playing, seek, shuffle/repeat, rotate, light/dark, A-Z index,
screen off, swipe away, notification/lock-screen/Bluetooth buttons, unplug
headphones, calls, deny notifications, last row above the mini-player.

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

## Changelog

- 2026-12-26: Project defined with Parsa (separate app, same rules as
  iNNerd Files, Rust core, Samsung Music style, basic songs only first;
  this handoff file created by Lorax).
- 2026-12-26: First step of the app: song list with covers, search, sorting,
  permission screens, light and dark themes. Playback is not included yet.
- 2026-12-26: Music playback. Tap a song to play it, with background play,
  notification and lock-screen controls, a mini-player and a queue list.
- 2026-12-26: Basic first version complete. New now-playing screen with cover
  colours, seek bar, shuffle and repeat; A-Z index in the song list; music no
  longer stays ready to restart after the notification is dismissed.
- 2026-12-27: New Tracks, Artists and Folders tabs. Browse and search your music
  by artist or folder, and play just that artist's or folder's songs.
- 2026-12-27: Favorites and playlists. Tap the heart or use a song's menu, make
  your own playlists in the new Playlists tab, and play them.
- 2026-12-27: Lyrics stored in your song files, opened from the now-playing
  screen. Timed lyrics follow the music.
- 2026-12-27: New Settings page: choose a light or dark theme and the default
  sort order of your songs. About now lives there.
- 2026-12-27: New Albums tab: browse and search your albums and play one in
  track order. Tap the cover on the now-playing screen to show or hide lyrics.
- 2026-12-27: Sleep timer: pause the music after 5 to 60 minutes or at the end
  of the current song. Find the moon button on the now-playing screen.
- 2026-12-27: Persian language with right-to-left layout; Recently and Most
  played; Play next and Add to queue; drag to reorder playlists, with covers;
  open audio files from other apps; full song details; a website.
- 2026-12-27: Fixed: tapping a song did nothing. Playback problems now show a
  message. New in Settings: choose which tabs are shown.
- 2026-12-28: New Previous button setting: after a chosen time (5 seconds at
  first) it restarts the current song instead. New Equalizer screen on
  now-playing to change playback speed and pitch.
- 2026-12-28: A real 5-band equalizer with built-in and your own presets, plus
  bass boost, surround and loudness where the phone supports them.
- 2026-12-29: Clear voice in the equalizer, a crossfade setting (0 to 12
  seconds) with gapless playback when off, and a README.
