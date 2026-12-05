# Windows desktop app

Part of the [platforms and TV stores plan](platforms-and-stores.md). The Windows app stays free, like the Android app.

## What exists today (preview)

`:desktop` is a Compose Multiplatform Desktop window that runs on the JVM and uses the same `core:model` and `core:data` code as the Android app. It is a developer preview, not a release:

- Paste a playlist web address (an M3U export or a server playlist link) or choose a playlist file. The same parser, size limits and server-login fallback as Android are used.
- **Server login** takes an Xtream-compatible provider's server address, user name and password, with a name for the playlist, as the Android app's form does. See [Server login](#server-login).
- The channels appear in a list with their groups on the left, and a search box filters them. A playlist with more than one kind of item is split into the Android app's **Live TV**, **Movies** and **Series** sections. See [Sections](#sections). A star next to a channel keeps it in **Favourites**, and channels you play show in **Recently watched**. See [Favourites and recently watched](#favourites-and-recently-watched). Films and episodes continue where they stopped, and a series from a server playlist opens its episodes by season. See [Watch progress and series](#watch-progress-and-series).
- Choosing a channel plays it above the list, with its title and state (opening, playing, paused, finished or could not be played, with **Try again**), Pause/Play, a seek bar with position and length (or **Live** when the stream cannot seek), **Audio** and **Subtitles** menus when the stream has a choice, Mute and volume, a **Sleep** timer, and **Full screen** (also a double-click on the video; Esc leaves it). See [Playback](#playback).
- **Settings** holds the Android app's player settings: picture size, remembered languages and the subtitle look. See [Player settings](#player-settings).
- **About and licences** lists the parts made by others and their licences, and shows the bundled VLC notice.
- A plain `http://` address shows the Android app's notice while it is typed, and the opened playlist keeps a short "Not encrypted" line. The app still accepts it, as on Android.
- Every playlist that opens is **saved on this computer, encrypted**, and the one open last comes back when the app starts, without the network. Saved playlists are listed above the groups; each can be opened, refreshed (read again from its address or file), renamed or removed. See [Saved library](#saved-library).
- No app language or appearance settings, Arabic text or TV-style remote navigation yet.

## Saved library

- `SavedPlaylists.kt` keeps the library in `%LOCALAPPDATA%\Amar Iptv\Library`, per Windows account and per computer: `library.bin` (the index: names, where each playlist came from, which one is open), one `playlist-<id>.bin` per playlist with its channels, and `key.bin`.
- Every file is gzip-compressed, then encrypted with **AES-256-GCM** under a random key, with the file's purpose as associated data so files cannot be swapped. The key is sealed with **Windows DPAPI** for the current user (`Dpapi.kt`, `CryptProtectData` through JNA, no prompts), in place of the Android Keystore. No address, login, file path, name or channel title is stored in the clear; a test checks the files for them.
- Opening the same address, file or server login again updates its saved copy and keeps its name (a login takes the name typed in the form). A new playlist is named after the address's host or the file's name. Names follow the Android rules (up to 128 characters). Writes go to a temporary file first and then replace the old one.
- If only the saving fails, the channels still show, with a message. One damaged saved playlist shows a message when opened and can be removed on its own. If the index or key cannot be read (damaged files, or DPAPI can no longer open the key, for example after an administrator reset the Windows password), the app says so and offers **Clear saved playlists**, which deletes every saved file after a confirmation so saving works again.
- Uninstalling the app does not delete the library folder. Not yet: the TV guide, or importing the Android app's library.

## Sections

- A playlist that holds more than one kind of item shows the Android app's tabs as chips above the search box: **Live TV**, **Movies** and **Series**, each with how many items it holds (`LibrarySection` in `DesktopLibrary.kt`). The kinds follow the Android rule (`CategoryLocks.tabKind`): items without a kind are Live TV and episodes belong to Series. Sections with nothing in them are left out.
- A plain M3U playlist says nothing about kinds, so everything is Live TV and no chips are shown, as before. Server playlists and server logins carry their kinds.
- The groups on the left and the search follow the chosen section; choosing another section starts from **All**. **Favourites** and **Recently watched** still cover the whole playlist, and no section is marked while they are shown. A playlist opens (and refreshes) on its first section, Live TV when it has one, as Android starts on Live.
- Differences from Android: there is no separate Search tab (search looks inside the section shown), groups stay in playlist order instead of alphabetical order, and there is no start-page setting yet.

## Server login

- **Server login** (next to **Choose file**) opens the Android app's form: **Playlist name**, **Server address**, **User name** and **Password** (hidden as it is typed), with the same length limits. **Connect** waits until every field is filled. An `http://` server shows the Android notice under the address. A login the Android app would refuse (an address that is not `http://` or `https://`, or one that carries its own query or login) stays in the form with a message. **Cancel** forgets what was typed.
- The login goes straight to the server's catalogue (`player_api.php`) through the Android `XtreamLoader`, as on Android, never through a playlist export. Live channels, films and series come with their kinds and groups; series open their episodes from the same login. A login the server refuses shows "The server did not accept the login."
- It is saved like any playlist (origin type 3 in the encrypted index: the server, user name and password). The same server and user name is the same playlist, so entering a new password updates it. **Refresh** loads it again from the server. Older preview builds cannot read a library that holds a login.
- Not yet: a way to change a saved login's details other than entering it again, and showing the account's expiry date (Android's subscription status).

## Favourites and recently watched

- Each saved playlist has its own **Favourites** and **Recently watched** (`PlaylistMarks.kt`), shown above the groups. The star next to a channel adds or removes it; the Favourites row shows how many there are. Recently watched lists the last 20 channels played, newest first, and **Clear recently watched** empties it. Search works inside both.
- A channel is known by the Android app's rule: its provider key, or else its address, with a repeat number for duplicates. Only a SHA-256 of that is kept, so a refresh (reading the address or file again) keeps favourites and history on the same channels, even when channels are added or moved. Channels that are no longer in the playlist are left out of both lists.
- They are kept in `marks-<id>.bin` next to the playlist, encrypted the same way, and deleted with it (and by **Clear saved playlists**). Changes show at once and are written one after another, in order. If the file cannot be read, the playlist still opens with a message, and new favourites replace the damaged file. A playlist that could not be saved keeps them only until it closes.
- Not yet: favourites across playlists, and syncing with the Android app.

## Watch progress and series

- **Where it stopped:** the player reports how far a film or episode got every 10 seconds, when it pauses, when it ends and when the player closes or moves to another channel. Only streams that can seek and have a length are reported; live channels never are. Choosing it again asks, as on Android, **Continue watching?** with **Continue** or **Start over**. A video that ended counts as watched and starts at the beginning without asking; under a second is not kept (the Android rules). Rows show "Stopped at 12:34" or "Watched".
- **Which items count:** films and episodes, as on Android. Plain M3U playlists do not say what an item is, so on Windows an item also counts when its address looks like a film or episode: a `/movie/` or `/series/` path, as server playlists use, or a video file name such as `.mp4` or `.mkv`.
- **Resuming:** libVLC ignores a seek while a stream is still opening (HLS especially), so the player seeks once the picture moves and repeats it (up to five times) until the position holds. Nothing is reported before that, so a position from before the seek is never kept. Each start reports to its own entry, so a closing report never lands on the next channel.
- Where each video stopped (the 500 most recently watched) is kept with the playlist's favourites in `marks-<id>.bin`, encrypted (format version 2; files from the first preview still open). **Clear recently watched** also forgets where videos stopped; favourites stay.
- **Series:** a series from a server playlist (an Xtream playlist address that falls back to the server login) opens its episodes, loaded from the server when it opens, as on Android, and kept while the playlist is open. Seasons are chips; episodes are named "S1 E2 · Title". **Continue** at the top resumes the episode watched last when it stopped part way. Playing an episode puts its series in Recently watched. Other playlists list episodes as items of their own.

## Next episode

- `NextEpisode.kt` follows the Android app's rule: the next item in the series' episode list, if it is an episode with something to play and, when both are numbered, a later episode of the same season or the first of the next season. Unnumbered episodes follow the list order. Live channels and films never autoplay.
- When an episode of a series opened from a server playlist ends, a card under the player says **Next episode in 10 s** with the next episode's name, **Play now** and **Cancel**. When the count reaches zero the next episode starts, from where it stopped if it was part-watched. Cancel leaves the finished episode on screen. The card sits under the player because VLC's video window covers anything Compose draws over it.
- The player reports the end once per start (`PlaybackHooks.onEnded`), only after the video has played, so a stream that fails to open never counts.
- **Settings → Next episode:** **Play it automatically** (the default, as on Android) or **Stop at the end**. Kept as `autoplay_next` in `settings.properties`.
- Not yet: autoplay for episodes in plain M3U playlists, which do not say which series an item belongs to.
## Player settings

- `PlayerSettings.kt` and `SettingsDialog.kt` bring the Android app's Player settings to Windows. They are kept in `%LOCALAPPDATA%\Amar Iptv\settings.properties`, which holds no addresses or logins.
- **Picture:** Fit (the whole picture), Fill (crops the edges) or Stretch (may distort), for every video. Fill sets libVLC's crop geometry to the video area's shape; Stretch sets its aspect ratio to it. Both follow the window as it is resized.
- **Languages:** picking an audio or subtitle track remembers its language (as on Android, a track without a language changes nothing, and choosing Off keeps subtitles off). The next videos start with them through libVLC's `:audio-language` and `:sub-language` media options. Track languages come from `libvlc_media_tracks_get`. **Forget languages** goes back to automatic.
- **Subtitle look:** Standard (VLC's own look, keeping a stream's own colours) or Custom: size, white or yellow, no background, outline or box, and normal or raised. These are libVLC start-up options (`--sub-text-scale`, `--freetype-*`, `--sub-margin`), so a new look starts a new player, carrying on from the same place in a video that can seek. They apply to text subtitles; picture-based subtitles are drawn as they come.
- **Sleep timer:** 15 minutes to 2 hours from the player's **Sleep** menu, which shows the minutes left. It keeps counting when the channel changes; when it runs out, the player closes and full screen ends. Closing the player turns it off.
- Dialogs and menus are drawn as their own windows (`compose.layers.type=WINDOW`). VLC draws the video in a native window, which covered dialogs drawn inside the app's window over the video area.

## Playback

- Video plays through **libVLC 3** (VLC's engine, LGPL 2.1), called directly through **JNA** (Apache 2.0) in `LibVlc.kt` and `VlcPlayer.kt`. The vlcj wrapper is **not** used: it is GPL 3, and the app's own licence is still open.
- **VLC is bundled with the installer** (owner decision, 3 December 2026). `bundleVlc` in `desktop/build.gradle.kts` downloads VideoLAN's official `vlc-3.0.24-win64.zip` into the Gradle cache, checks its SHA-256 and keeps `libvlc.dll`, `libvlccore.dll` and the plugins playback needs. Left out: VLC's own interface, visualisations, encoders, streaming output, discs and capture devices. That is about 87 MB of the 197 MB build, and it makes the installer about 103 MB instead of 61 MB. The copy goes into the app's resources folder (`app/resources/vlc`).
- The app looks for libVLC in `-Damar.vlc.dir` or `AMAR_VLC_DIR` first (tests, or someone replacing the bundled copy), then in the bundled copy, then in an installed VLC (`Program Files\VideoLAN\VLC`, for `:desktop:run` without the bundle). If none is found, the player asks people to reinstall Amar Iptv.
- **Licences:** the bundle carries `NOTICE.txt` (desktop/vlc), the LGPL 2.1 text (`COPYING.LIB.txt`), VLC's `COPYING.txt` (GPL 2) and `AUTHORS.txt`. libVLC and libVLCcore are LGPL 2.1 or later; some plugins are GPL 2 or later. The files are unmodified and can be replaced, as the LGPL requires. **Every release that ships the Windows installer must also attach VLC's matching source archive** (`vlc-3.0.24.tar.xz`, SHA-256 `e7cab503d1d7d5849b89d2cf0e1ee60d0ef6d012407791b644b9cfc0cc225fdf`), because NOTICE.txt promises it; there is no Windows release yet. When VLC is updated, change the version, both checksums and NOTICE.txt together. The app's **About and licences** dialog lists the bundled parts; the Apache License 2.0 text is bundled in `app/resources/licences`, and the Java runtime carries its own in `runtime/legal`.
- VLC 3 loads `D3D11.dll` for hardware decoding and frees it again. Inside a JVM nothing else holds it, so it unloaded under a running decoder thread and crashed the app on MPEG-TS and HLS. `VlcRuntime` keeps `d3d11` and `dxgi` loaded for the life of the app.
- VLC 3 reports a stream it could not open (a 404, say) as *ended*, not *failed*. The player treats "ended before it ever played" as a failure and says the channel could not be played.
- The video is drawn by libVLC into a native AWT canvas inside the Compose window. The canvas never takes keyboard focus, so Esc reaches the window; with VLC's own mouse handling off, a double-click on the video reaches the app. State (position, length, tracks, volume) is read every 250 ms instead of through native callbacks.
- Every libVLC call for a player runs in order on that player's own thread (`VlcPlayer`), so starting or stopping a slow stream no longer holds the window. Only closing the player (leaving the channel list or closing the window) waits for VLC to stop, so the video window outlives the playback that draws into it.
- Full screen keeps the same player: the library parts are hidden around it, so playback carries on instead of starting again.
- Like the Android app, a failed channel offers **Try again**; there is no automatic reconnect on either.
- Not yet: the TV guide, keyboard shortcuts beyond Esc.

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

- `DesktopLibraryTest`: the Android section rule (no kind is Live TV, episodes are Series, empty sections left out), opening a playlist file, a playlist address and a server login (its catalogue and a series' episodes from the API, and a refused login), group and search filters, and the messages for input that is not a playlist.
- `DesktopAppTest`: drives the window with Compose's desktop UI test (choose a file, pick a group, search, choose a channel; the player is replaced by a stand-in), full screen hiding the library while keeping the same player, the `http://` notice, the licences dialog, a saved playlist coming back after a restart (from disk, with its file gone), renaming, reading again, removing and switching saved playlists, clearing a library that cannot be read, favourites and recently watched surviving a restart and a refresh (with search and clearing), a film continuing where it stopped or starting over (and a live channel never kept), and a server playlist's series opening its episodes by season with Continue, the Live TV, Movies and Series sections (groups, search and the lists following the section, none on a plain M3U file), the server-login form (Connect waiting for every field, a refused address staying in the form, the `http://` notice, the playlist opening under its name with its series, Refresh, and Cancel forgetting what was typed), the settings dialog keeping its choices for the next launch, the sleep timer closing the player, and the next episode starting after its countdown (and Cancel, the setting turned off, and nothing after the last episode). Every test keeps its library and settings in temporary places. With `-Ddesktop.screenshots=<folder>` it saves `desktop-preview.png` and `desktop-favourites.png` for review.
- `PlaylistMarksTest`: the channel-identity rule (provider key first, repeats numbered, no readable address in a key), favourites and the 20-channel history, both lists leaving out channels no longer in the playlist, the Android resume rules, which items keep progress, and the marks file format (including version 1 files).
- `PlayerSettingsTest`: picture modes and the subtitle look as libVLC settings, remembered languages as media options, the Android language-tag rule, choices kept across launches (the next-episode setting too, and strange or unreadable files falling back to the defaults), and the sleep timer's minutes.
- `NextEpisodeTest`: the Android next-episode rule (the following episode, a new season, nothing after the last, list order without numbers, and never another series, an earlier episode, a skipped season, an episode with nothing to play, a film or a live channel).
- `SavedPlaylistsTest`: every entry field survives a restart, a server login kept and updated by a new password (and the logins the Android app refuses), the same address updates one saved copy and keeps its name, switching and removing move the open playlist, name checks, nothing readable on disk, damaged files and a key sealed for something else are refused (and clearing recovers), favourites and history kept per playlist across a refresh and removed with it, a damaged favourites file not stopping the playlist, and a real DPAPI round trip on Windows.
- `VlcPlayerTest`: plays the repository's synthetic MP4, HLS (separate audio) and MPEG-TS fixtures over loopback `http://` through libVLC without a window. It also checks pause and resume, seeking in the MP4, switching the HLS audio track and turning its captions on and off, a missing stream that ends without playing, and closing twice. It also checks that the HLS tracks carry their languages (English and Arabic), that remembered languages choose Arabic audio and English subtitles by themselves, and that every picture mode and a custom subtitle look are accepted while playing. A volume and mute check uses the real sound output. It runs on computers with sound and is skipped, with a reason, on GitHub's Windows runners: they list a device but the volume does not change there. Skipped when VLC is missing, unless `AMAR_REQUIRE_VLC=true`.
- `PlayerWindowTest` (opt-in, needs a visible desktop and VLC): `./gradlew.bat :desktop:test --tests '*PlayerWindowTest*' -Ddesktop.window=true` opens a real window, plays the HLS fixture, checks that the video area shows the test pattern and that a double-click on the video asks for full screen. A second check plays with remembered English subtitles in a custom yellow, boxed look and finds yellow text on a dark box in the picture (it fails with the standard look), then switches to Stretch and finds the picture reaching the edge where Fit left a black bar. A third starts the HLS fixture at 8 seconds and checks the first report comes from past that point, and that moving to another entry sends the closing report to the film, not the next entry. A fourth starts the 30-second MP4 at 25 seconds and checks the end is reported exactly once, with a final report marked ended. With `-Ddesktop.screenshots=<folder>` it saves `desktop-player.png`, `desktop-subtitles.png` and `desktop-stretch.png`.
- On Windows, `:desktop:test` runs the playback tests on the same trimmed VLC that the installer bundles. CI job **Windows preview package** runs them with `AMAR_REQUIRE_VLC=true` (a missing VLC fails instead of skipping), builds the `.msi` and keeps it for 7 days as the `amar-iptv-windows-preview` artifact, with the desktop test reports as `windows-test-reports`.

## Next steps

1. **Library:** the account's subscription status, a start-page setting and alphabetical groups like Android's.
2. **Player:** keyboard shortcuts and the TV guide.
3. **Shared screens:** move `core:designsystem` to Compose Multiplatform so the desktop uses the Cinema colours, fonts and both languages from one place, then the library, player and settings screens.
4. **Distribution:** Microsoft Store (Microsoft signs Store builds) and a GitHub Releases installer, which needs a code-signing certificate to avoid SmartScreen warnings. Check both costs before signing up.
