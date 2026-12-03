# Windows desktop app

Part of the [platforms and TV stores plan](platforms-and-stores.md). The Windows app stays free, like the Android app.

## What exists today (preview)

`:desktop` is a Compose Multiplatform Desktop window that runs on the JVM and uses the same `core:model` and `core:data` code as the Android app. It is a developer preview, not a release:

- Paste a playlist web address (an M3U export or a server playlist link) or choose a playlist file. The same parser, size limits and server-login fallback as Android are used.
- The channels appear in a list with their groups on the left, and a search box filters them.
- No playback, saved library, settings, Arabic text or TV-style remote navigation yet. Choosing a channel says that playback comes next.
- Plain `http://` addresses open without the notice Android shows; the full app must show the same notice before it saves or plays one.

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
- `DesktopAppTest`: drives the window with Compose's desktop UI test (choose a file, pick a group, search, choose a channel). With `-Ddesktop.screenshots=<folder>` it saves `desktop-preview.png` for review.
- CI job **Windows preview package** runs both on a Windows runner, builds the `.msi` and keeps it for 7 days as the `amar-iptv-windows-preview` artifact.

## Next steps

1. **Playback:** vlcj with libVLC (LGPL; bundle the VLC libraries with the installer or ask for an installed VLC) or mpv. Prove HLS, MPEG-TS and `http://` live streams first.
2. **Saved library:** the Room multiplatform version can keep the Android library format; saved server passwords need the Windows credential store (DPAPI) in place of the Android Keystore.
3. **Shared screens:** move `core:designsystem` to Compose Multiplatform so the desktop uses the Cinema colours, fonts and both languages from one place, then the library, player and settings screens.
4. **Distribution:** Microsoft Store (Microsoft signs Store builds) and a GitHub Releases installer, which needs a code-signing certificate to avoid SmartScreen warnings. Check both costs before signing up.
