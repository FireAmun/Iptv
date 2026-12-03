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
- **VLC is bundled with the installer** (owner decision, 3 December 2026). `bundleVlc` in `desktop/build.gradle.kts` downloads VideoLAN's official `vlc-3.0.24-win64.zip` into the Gradle cache, checks its SHA-256 and keeps `libvlc.dll`, `libvlccore.dll` and the plugins playback needs. Left out: VLC's own interface, visualisations, encoders, streaming output, discs and capture devices. That is about 87 MB of the 197 MB build, and it makes the installer about 103 MB instead of 61 MB. The copy goes into the app's resources folder (`app/resources/vlc`).
- The app looks for libVLC in `-Damar.vlc.dir` or `AMAR_VLC_DIR` first (tests, or someone replacing the bundled copy), then in the bundled copy, then in an installed VLC (`Program Files\VideoLAN\VLC`, for `:desktop:run` without the bundle). If none is found, the player asks people to reinstall Amar Iptv.
- **Licences:** the bundle carries `NOTICE.txt` (desktop/vlc), the LGPL 2.1 text (`COPYING.LIB.txt`), VLC's `COPYING.txt` (GPL 2) and `AUTHORS.txt`. libVLC and libVLCcore are LGPL 2.1 or later; some plugins are GPL 2 or later. The files are unmodified and can be replaced, as the LGPL requires. **Every release that ships the Windows installer must also attach VLC's matching source archive** (`vlc-3.0.24.tar.xz`, SHA-256 `e7cab503d1d7d5849b89d2cf0e1ee60d0ef6d012407791b644b9cfc0cc225fdf`), because NOTICE.txt promises it; there is no Windows release yet. When VLC is updated, change the version, both checksums and NOTICE.txt together. The desktop app has no licences screen yet; add one before the first release.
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

`packageMsi` writes `desktop/build/compose/binaries/main/msi/Amar Iptv-<version>.msi` (about 103 MB, with its own Java runtime and the bundled VLC; Gradle downloads the WiX tools and VLC the first time). The installer is unsigned, so Windows SmartScreen warns before it runs. `packageVersion` in `desktop/build.gradle.kts` is kept in step with the Android `versionName` by hand.

The runtime modules are listed in `desktop/build.gradle.kts`. `jdk.crypto.ec` is added by hand: HTTPS playlists need it, but `suggestRuntimeModules` cannot see it.

## Tests and CI

- `DesktopLibraryTest`: opening a playlist file and a playlist address, group and search filters, and the messages for input that is not a playlist.
- `DesktopAppTest`: drives the window with Compose's desktop UI test (choose a file, pick a group, search, choose a channel; the player is replaced by a stand-in). With `-Ddesktop.screenshots=<folder>` it saves `desktop-preview.png` for review.
- `VlcPlayerTest`: plays the repository's synthetic MP4, HLS (separate audio) and MPEG-TS fixtures over loopback `http://` through libVLC without a window or sound card, pauses and resumes, checks that a missing stream ends without playing, and that closing is safe to repeat. Skipped when VLC is missing, unless `AMAR_REQUIRE_VLC=true`.
- `PlayerWindowTest` (opt-in, needs a visible desktop and VLC): `./gradlew.bat :desktop:test --tests '*PlayerWindowTest*' -Ddesktop.window=true` opens a real window, plays the HLS fixture and checks that the video area shows the test pattern; with `-Ddesktop.screenshots=<folder>` it saves `desktop-player.png`.
- On Windows, `:desktop:test` runs the playback tests on the same trimmed VLC that the installer bundles. CI job **Windows preview package** runs them with `AMAR_REQUIRE_VLC=true` (a missing VLC fails instead of skipping), builds the `.msi` and keeps it for 7 days as the `amar-iptv-windows-preview` artifact.

## Next steps

1. **Player:** add the `http://` notice, seeking, tracks, full screen, the Android retry rules and a licences screen.
2. **Saved library:** the Room multiplatform version can keep the Android library format; saved server passwords need the Windows credential store (DPAPI) in place of the Android Keystore.
3. **Shared screens:** move `core:designsystem` to Compose Multiplatform so the desktop uses the Cinema colours, fonts and both languages from one place, then the library, player and settings screens.
4. **Distribution:** Microsoft Store (Microsoft signs Store builds) and a GitHub Releases installer, which needs a code-signing certificate to avoid SmartScreen warnings. Check both costs before signing up.
