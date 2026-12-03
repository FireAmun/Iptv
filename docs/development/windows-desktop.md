# Windows desktop app

Part of the [platforms and TV stores plan](platforms-and-stores.md). The Windows app stays free, like the Android app.

## What exists today (preview)

`:desktop` is a Compose Multiplatform Desktop window that runs on the JVM and uses the same `core:model` and `core:data` code as the Android app. It is a developer preview, not a release:

- Paste a playlist web address (an M3U export or a server playlist link) or choose a playlist file. The same parser, size limits and server-login fallback as Android are used.
- The channels appear in a list with their groups on the left, and a search box filters them.
- Choosing a channel plays it above the list, with its title, its state (opening, playing, paused, finished or could not be played) and Pause/Play. See [Playback](#playback).
- No saved library, settings, Arabic text, full-screen player or TV-style remote navigation yet.
- Plain `http://` addresses open without the notice Android shows; the full app must show the same notice before it saves or plays one.

## Playback

- Video plays through **libVLC 3** (VLC's engine, LGPL 2.1), called directly through **JNA** (Apache 2.0) in `LibVlc.kt` and `VlcPlayer.kt`. The vlcj wrapper is **not** used: it is GPL 3, and the app's own licence is still open.
- The app looks for a 64-bit VLC 3 in `AMAR_VLC_DIR` (or `-Damar.vlc.dir`), then in `Program Files\VideoLAN\VLC`. Without one, the player says that VLC media player 3 (64-bit) from videolan.org is needed. **Open decision:** bundle VLC's libraries with the installer (about 80–100 MB more, and the LGPL notices and source offer go with it) or keep asking people to install VLC.
- VLC 3 loads `D3D11.dll` for hardware decoding and frees it again. Inside a JVM nothing else holds it, so it unloaded under a running decoder thread and crashed the app on MPEG-TS and HLS. `VlcRuntime` keeps `d3d11` and `dxgi` loaded for the life of the app.
- VLC 3 reports a stream it could not open (a 404, say) as *ended*, not *failed*. The player treats "ended before it ever played" as a failure and says the channel could not be played.
- The video is drawn by libVLC into a native AWT canvas inside the Compose window; state is read every 250 ms instead of through native callbacks.
- Not yet: seeking, audio/subtitle tracks, full screen, volume, the `http://` notice, and the Android player's retry and reconnect rules.
- libVLC is called from the window's thread. Stopping a slow network stream (when switching channels or closing) can hold the window for a moment; move those calls off that thread before the first release.

## Build and run

On Windows with JDK 21 (`JAVA_HOME` set):

```powershell
./gradlew.bat :desktop:run
```

```powershell
./gradlew.bat :desktop:packageMsi
```

`packageMsi` writes `desktop/build/compose/binaries/main/msi/Amar Iptv-<version>.msi` (about 60 MB, with its own Java runtime; Gradle downloads the WiX tools the first time). The installer is unsigned, so Windows SmartScreen warns before it runs. `packageVersion` in `desktop/build.gradle.kts` is kept in step with the Android `versionName` by hand.

The runtime modules are listed in `desktop/build.gradle.kts`. `jdk.crypto.ec` is added by hand: HTTPS playlists need it, but `suggestRuntimeModules` cannot see it.

## Tests and CI

- `DesktopLibraryTest`: opening a playlist file and a playlist address, group and search filters, and the messages for input that is not a playlist.
- `DesktopAppTest`: drives the window with Compose's desktop UI test (choose a file, pick a group, search, choose a channel; the player is replaced by a stand-in). With `-Ddesktop.screenshots=<folder>` it saves `desktop-preview.png` for review.
- `VlcPlayerTest`: plays the repository's synthetic MP4, HLS (separate audio) and MPEG-TS fixtures over loopback `http://` through libVLC without a window or sound card, pauses and resumes, checks that a missing stream ends without playing, and that closing is safe to repeat. Skipped when VLC is missing, unless `AMAR_REQUIRE_VLC=true`.
- `PlayerWindowTest` (opt-in, needs a visible desktop and VLC): `./gradlew.bat :desktop:test --tests '*PlayerWindowTest*' -Ddesktop.window=true` opens a real window, plays the HLS fixture and checks that the video area shows the test pattern; with `-Ddesktop.screenshots=<folder>` it saves `desktop-player.png`.
- CI job **Windows preview package** downloads the official VLC 3.0.24 64-bit zip (pinned by SHA-256), runs the tests above with `AMAR_REQUIRE_VLC=true`, builds the `.msi` and keeps it for 7 days as the `amar-iptv-windows-preview` artifact.

## Next steps

1. **Player:** decide whether to bundle VLC; add the `http://` notice, seeking, tracks, full screen and the Android retry rules.
2. **Saved library:** the Room multiplatform version can keep the Android library format; saved server passwords need the Windows credential store (DPAPI) in place of the Android Keystore.
3. **Shared screens:** move `core:designsystem` to Compose Multiplatform so the desktop uses the Cinema colours, fonts and both languages from one place, then the library, player and settings screens.
4. **Distribution:** Microsoft Store (Microsoft signs Store builds) and a GitHub Releases installer, which needs a code-signing certificate to avoid SmartScreen warnings. Check both costs before signing up.
