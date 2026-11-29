# Audio and subtitle selection

Owner-authorized slice, 14 November 2026. Starts from verified main `b9130236bbddfa2b8cd3172cf0cbbd0e3f028c30`.

## Design and limits

Add two Cinema menus under the existing Media3 surface on phone and TV. Audio offers Auto and supported source tracks. Subtitles offers Auto, Off and supported source tracks. Show selected state and an explicit empty message; never invent tracks. Use existing English/Arabic resources, light/dark tokens and visible TV focus with Back restoring the opener.

Selection changes only the requested track type on the current player: no media replacement, seek, play/pause change or video override. Reject actions from a retired player or obsolete track groups. Keep choices through STOP/START of the same in-memory request; a new request starts with native defaults. No saved global language preference.

Keep the existing player owner, resume/checkpoint behavior, library and ViewModels. No quality controls, PiP, media-session work, driver/emulator setup, dependency upgrades or CI infrastructure changes. Reuse only the owned single-resolution HLS media from the retained recovery source.

## Implementation and verification

- [x] Add focused native tests first: real audio selection/Auto, rendered captions/Off/Auto, absent tracks and Arabic labels, stale same-player actions and real STOP/START.
- [x] Add the two menus in `core/playback/PlayerTrackControls.kt`, wire the active player through `PlayerSurface.kt` and `LifecyclePlayerSession.kt`; pass the TV flag from `LibraryActivity.kt`.
- [x] Compile native tests and run JVM tests, lint, APK builds and repository checks locally. No local device process or prohibited driver.
- [ ] Obtain independent review; open one PR. Retain all 91 baseline cases and require complete phone/API28 and TV/API36 native results plus persistence probes.
- [ ] Merge only the reviewed exact green head, sync main, remove the merged branch and verify the main run separately.

## Remembered languages and picture size (29 November 2026)

- Picking an audio or subtitle track also remembers its language; the next video starts with that language preferred (Media3 preferred languages, not a fixed track). Choosing Off keeps subtitles off for later videos; Auto forgets the language, for the current video too. A track with no language, or `und`/`mul`/`zxx`/`mis`, changes nothing.
- A new **Picture** button in the player chooses Fit (whole picture, black bars), Fill (crops the edges) or Stretch (may distort). The choice applies to every video; picture-in-picture always uses Fit.
- Settings has a Player section on phone and TV: the same three picture sizes, the remembered audio and subtitle languages, and Forget language choices.
- These choices live in the app's private settings on the device and are never sent anywhere. Tests reset them before and after each device test.
- Verification: `PlayerChoicesTest` (JVM) checks which language tags are kept; `AudioSubtitlesTest` checks that picks, Off and Auto are remembered and that a new video starts on a remembered language and picture size; `PlayerAndAccountSettingsTest` checks the Settings section on phone and TV.

Architecture and product context: [architecture](../superpowers/specs/2026-10-24-iptv-architecture-design.md), [brief](../../codex/docs/iptv-product-brief.md). Delivery evidence lives in [progress](../../progress.md).
