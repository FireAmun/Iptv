# What the player says while it waits or after it stops

Phone, TV and Windows show one card in the middle of the video whenever the picture is not simply playing. Before this, a stalled stream showed only a small word at the top (phone and TV) or nothing over the video (Windows), and a failure gave no reason.

| Card | When | Try again |
|---|---|---|
| Opening… | The stream is starting. | No |
| Loading… | It started, then waits for more of the stream. A picture whose position stops moving for 4 seconds while it should play counts as waiting too, since some streams freeze without saying so. | No |
| Taking longer than usual | Opening or loading has gone on for 10 seconds. The line under it says the internet connection or the server may be slow. | Yes |
| Connection lost. Reconnecting… (Try 1 of 3) | A live stream dropped, or a stream that had started failed. It opens again by itself after 2, 5 and 10 seconds. After 30 seconds of steady playing the count starts over. | No |
| Can't play this | It stopped for good. The line under it gives the reason (below). | Yes |

Pausing never shows the card: a paused stream that waits for data is not a problem.

## Reasons

| Reason | How it is known |
|---|---|
| No internet connection | Android: the device has no network that reaches the internet. Windows: no network other than loopback is up. |
| The server isn't responding | The connection failed or timed out. |
| The server refused this stream (ended subscription, or too many devices at once) | HTTP 401, 403, 407, 429, 451 or 458. Not tried again by itself. |
| No longer on the server | HTTP 404 or 410, or the file is missing. Not tried again by itself. |
| The server had a problem | HTTP 5xx, or another bad answer. |
| This video's format can't be played | Android: Media3 parsing or decoding errors, or a wrong content type. |
| Playback stopped | Anything else. |

Only the first three are tried again by themselves, and only for live streams or streams that had already started. A film that fails to open shows the reason at once.

Android reads the reason from Media3's error code and the HTTP status inside it (`playbackProblem` in `LifecyclePlayerSession.kt`). A live stream that falls behind what the server keeps (`BEHIND_LIVE_WINDOW`) carries on from the live edge without a card. The `PlayerView`'s own buffering wheel and error text are off, so only the card shows. The card stays hidden in picture-in-picture. On TV, Try again takes focus when the card offers it.

libVLC 3 on Windows only says that a stream failed (or ended). Once it has, `StreamProbe` asks the same address once more for its first byte (`Range: bytes=0-0`, never reading the body) and names the reason from the answer or the silence. This happens only after playback stopped, so it never takes a second connection from a provider that allows one at a time. VLC also ends a film whose connection dropped: a film that ends more than a minute before its length is treated as dropped and reopened where it was, instead of counting as finished and starting the next episode. The card is a non-focusable popup window centred on the video, because the video is a native window that Compose cannot draw over.

The shared logic is in `core/model` `PlaybackCue.kt` (`PlaybackProblem`, `PlaybackCue`, `StallWatch`, `ReconnectPlan`), and the card's look is in `core/designsystem` `PlaybackCueCard.kt`. Words are in `core/designsystem` `playback.xml` (Android, English and Arabic) and `Words.kt` (Windows).

## Tests

- JVM: `PlaybackCueTest` covers HTTP reasons, slow after 10 seconds, frozen pictures, and three reconnects that start over after steady play. `PlaybackProblemTest` covers Media3 error codes. `StreamProbeTest` (Windows) checks that the probe asks for one byte and that 403, 404, 503, a closed port and no network name the right reason, and that every cue has words.
- Device: `ContinueWatchingFlowTest` checks that a film whose server answers 503 shows the server-problem reason with Try again, then plays after it.
