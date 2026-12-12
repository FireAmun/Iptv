# Device-test playback stalls (December 2026)

The cloud device jobs sometimes failed with Compose `waitUntil` timeouts while waiting for "Playing" or a picture-in-picture state, then passed on a rerun. The reports for the three known occurrences show three separate causes. Only the TV one is a playback stall, and it is an emulator fault, not an app race or slow media.

## TV (API 36): the emulator's host H.264 decoder stops serving new sessions

PR #77 run 48882899468, attempt 1: six `PlaylistFlowTest` and `XtreamFlowTest` cases timed out waiting for "Playing".

- The API 36 TV image boots with `androidboot.qemu.hwcodec.avcdec=2`. That line is added by the emulator feature `HardwareDecoder`, which is on by default. So ExoPlayer gets `c2.goldfish.h264.decoder`, which sends its work to a decoder in the emulator process on the runner (ffmpeg; `cuInit` fails, so cuvid is not used).
- The emulator log prints two `[h264 @ …] no frame!` lines for every host decoder session. In the failing job these lines stop at 22:06:13, during the first playback of `PlaylistFlowTest.tvImportsUrlAndRemotePlaybackRestoresEntryFocus`. The suite then ran until 22:11:07. During that time the guest created six more `c2.goldfish.h264.decoder` instances (one after the test's stop/resume, then one per later test), and none of them reached the host.
- In every playback after that point, the decoders are configured but receive no input. `C2SoftAacDec: Reconfiguring decoder` normally appears 0.04 to 0.38 s after the video decoder is allocated (34 passing playback tests in the same job). It never appears again. The player never reaches READY, and each later playback test fails at its 20-second wait.
- The fault persists across tests even though each test starts a new Activity, a new player and a new MockWebServer. Only the emulator stays the same. A fresh emulator (the rerun) passes, and in the passing rerun host decoding continues until 22:29:17, 20 s before the suite ends.
- Nothing in the app differs at the moment of failure. The surface switch and release that come before it (`work form old generation`) also happen in about 40 tests in every passing TV run.

Waiting longer would not help: no playback recovers once the host decoder stops. **Fix:** the device job now starts the emulator with `-feature -Vulkan,-HardwareDecoder`. The guest then decodes H.264 with the Codec2 software decoder instead of the host path. The API 28 phone image already decodes in software (`OMX.google.h264.decoder`, no `hwcodec` boot parameter), so it is unaffected. The fixture is 320×180 Baseline, so software decoding costs almost nothing. The app's `c2.goldfish.h264.decoder` workaround in `PlaybackCodecs.kt` is no longer exercised in CI. It still applies on local emulators that keep the default.

## Phone (API 28): picture-in-picture left over from the previous test

main run 48846038851: `PlayerPictureInPictureTest.playingHomeEntersNativePipAndSystemCloseFinalizesProgressWithoutReopeningPlayback` timed out at `awaitPip(fixture, true)`. Playback was fine: the player was playing at the fixture's own check, and the AAC decoder was fed within 80 ms. When Home was pressed, the Activity went PAUSED → STOPPED and never entered picture-in-picture.

The previous test, `manualNativePipKeepsOneAdvancingPlayerAndFullscreenRestoresChrome`, leaves picture-in-picture by returning to full screen and then closes. SystemUI then displayed its `PipMenuActivity` 0.4 s into the next test (18:37:14.29), before that test's Activity had finished starting. In passing runs this menu appears only after the new test has entered picture-in-picture. So the cause is the API 28 SystemUI's picture-in-picture state from the previous test overlapping the next test's entry. Recommendation, not yet changed: before launching, the picture-in-picture fixture should wait until no pinned task or `PipMenuActivity` is left. Raising the 15-second wait would not help.

## Phone (API 28): import never showed the channel list

PR #76 run 48869332201, attempt 1: `PlaylistFlowTest.mobileImportsUrlAndPlaysThenReturnsToItsLibrary` timed out at the first `waitForChannel()` (line 99), right after the URL import was submitted. This is before any playback. The app process logged nothing for the 21 seconds, so the reports cannot say whether the import request never ran or never finished. This is the only occurrence. If it happens again, a synthetic preview at that timeout would show the screen.

The same run's TV attempt 1 failed earlier, at emulator boot (`adb: device offline`). That was an infrastructure fault, not a test failure.

## Checking a future failure

1. Download `device-reports-<device>` for the failing attempt (`gh api repos/FireAmun/Iptv/actions/runs/<run>/artifacts`, then the artifact `zip`). Artifacts from earlier attempts stay listed after a rerun.
2. Order the per-test logcat files by their first timestamp. A stall that starts at one test and continues through every later playback test points to emulator state, not to that test.
3. In the job log, compare the emulator's codec lines (`[h264 @`) with the guest's decoder allocations. With this fix there should be no `hwcodec` boot parameters, and the TV logcat should show `c2.android.avc.decoder`.
