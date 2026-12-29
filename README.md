<p align="center">
  <img src="docs/logo.svg" width="96" height="96" alt="iNN logo">
</p>

<h1 align="center">Music (iNNerd Music Player)</h1>

<p align="center">A simple, lightweight, offline music player for Android, in English and Persian.</p>

<p align="center">
  <a href="https://github.com/parsaiNNerd/innerd-music/releases/latest/download/Music.apk"><b>Download Music.apk</b></a>
  &nbsp;·&nbsp;
  <a href="https://parsainnerd.github.io/innerd-music/">Website</a>
</p>

## Features

- Tracks, Artists, Folders, Playlists and Albums tabs, with search, sorting and a choice of shown tabs
- Favorites, your own playlists (reorder by dragging), Recently played and Most played
- Queue with Play next and Add to queue, shuffle and repeat
- Background playback with notification, lock screen, Bluetooth and headset controls
- 5-band equalizer with built-in and saved presets, Clear voice, speed and pitch
- Bass boost, virtualizer and loudness, where the phone supports them
- Gapless playback, or a crossfade of up to 12 seconds
- A Previous button that restarts the song after a time you choose
- Sleep timer
- Embedded lyrics, synced when the file has timestamps
- Song details, and opening audio files from other apps
- Light and dark themes, English and Persian with right-to-left layout

## Install

1. Download [Music.apk](https://github.com/parsaiNNerd/innerd-music/releases/latest/download/Music.apk) on your phone.
2. Open it. If Android asks, allow your browser or file manager to install apps.
3. Play Protect may show a warning on the first install.
4. Open Music and allow access to your audio files.

Needs Android 8.0 or newer on a 64-bit (arm64) phone. A newer release installs over the old one.

## Permissions and privacy

- **No ads and no tracking.** The app does not ask for internet access.
- **Your songs stay on your phone.** Favorites, playlists, history and settings stay with the app.
- **Audio access** (`READ_MEDIA_AUDIO`, or storage read access on Android 12 and older): to find and play your songs.
- **Notifications:** for the playback controls.
- **Foreground service and wake lock:** to keep playing with the screen off.
- **Lyrics** are read only from inside your song files. Nothing is looked up online.

## Building

GitHub Actions builds the app on every push to `main` (see `.github/workflows/build-apk.yml`).
A signed release is published when the repository has its signing secrets. Project decisions and
local build notes are in [AGENTS.md](AGENTS.md).

---

<div dir="rtl">

## فارسی

پخش‌کنندهٔ موسیقی ساده، سبک و آفلاین برای اندروید، به فارسی و انگلیسی.

- فهرست آهنگ‌ها، خواننده‌ها، پوشه‌ها، آلبوم‌ها و فهرست‌های پخش
- اکولایزر پنج‌بانده، وضوح صدای خواننده، تغییر سرعت و زیروبمی
- پخش بدون مکث یا محو متقاطع، زمان‌سنج خواب و متن آهنگِ داخل فایل
- بدون تبلیغ و ردیابی؛ آهنگ‌ها روی گوشی خودتان می‌مانند

**نصب:** فایل [Music.apk](https://github.com/parsaiNNerd/innerd-music/releases/latest/download/Music.apk) را
دانلود و باز کنید، اجازهٔ نصب بدهید و سپس دسترسی به فایل‌های صوتی را تأیید کنید.

</div>
