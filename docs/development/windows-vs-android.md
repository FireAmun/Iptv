# Windows and Android: what is still different

Checked against the code on 11 December 2026, after the Windows app took over the Android design. Mark each row **Make** or **Skip**; the last column is a suggestion, not a decision.

Sizes: **S** about one small change, **M** one full pull request, **L** several.

## Missing on Windows

| # | What the Android app has | On Windows today | Size | Make or skip | Suggestion |
|---|---|---|---|---|---|
| 1 | **Arabic**, with the whole app laid out right to left, and a language switch | Made in December 2026 | M | **Make** (owner, December 2026) | Done |
| 2 | **First-launch Terms**, and Terms, Privacy and the support contact inside the app | Made in December 2026 | S | **Make** (owner, December 2026) | Done |
| 3 | **Hidden categories**: leave categories out of every list | Made in December 2026 | S | **Make** (owner, December 2026) | Done |
| 4 | **Parental PIN** that locks chosen categories | No locks | M | Not now (owner, 11 December 2026) | |
| 5 | **Picture-in-picture**: a small player that stays in view | Made in December 2026 | M | **Make** (owner, December 2026) | Done |
| 6 | **TV guide** in lists and the player, with a schedule per channel | None | L | **Skip** (owner, December 2026) | |
| 7 | **Quality** menu for streams that offer several | Made in December 2026 | M | **Make** (owner, December 2026) | Done |
| 8 | **Phone remote**: pair by QR code or number, move, type, send a playlist | Made in December 2026, with the PC as the TV; the phone scans the code or types the address, because the PC does not announce itself on the Wi-Fi yet | L | **Make** (owner, December 2026) | Done |
| 9 | **Favourites and Continue Watching sync** between a paired phone and TV | Made in December 2026: a paired phone shares them with the PC while connected | L | **Make** (owner, December 2026) | Done |
| 10 | **Anonymous usage statistics**, with a switch to turn them off | Nothing is collected | S | | **Skip.** Collecting nothing is simpler to explain |

## Same on both now

- **Language:** Arabic and English with a switch on the first screen and in Settings, right to left in Arabic, with the same wording and the same Arabic font.
- **Look:** colours, font, icons, wordmark, welcome animation, light and dark, the five highlight colours and the four text sizes. Both apps compile the same files.
- **Library:** Live TV, Movies, Series, Favourites, Settings and Search pages; category chips and the searchable category list; posters with year, rating and heart; live channels as a list or a grid, with or without logos; film and series details; Continue Watching; seasons and episodes; hidden categories for each playlist.
- **Playlists:** web address, file and server login; several saved, encrypted playlists; refresh, rename, edit login, remove; subscription status; the `http://` notice.
- **Player:** continue where it stopped, seek, audio and subtitle tracks, remembered languages, picture size, subtitle look, sleep timer, next episode, the quality of HLS and DASH streams, and a small player that stays in front.

## Done differently on Windows, on purpose

- Live channels start as a **grid**; a window has more room than a phone. Settings changes it.
- Light or dark, and the language, follow **Windows** until their switches are pressed.
- The **Privacy Policy** is a separate one for Windows: no usage statistics, no camera, and saved playlists stay after uninstalling.
- In Arabic the **player's bar** still runs from left to right: it matches the ← and → keys.
- The **Quality** menu shows one choice for each picture height, and picking one starts the stream again for a moment (from the same place in a film).
- The **small player** is the app's own window made small, so the library waits until it is closed or brought back. Closing it leaves the app in the taskbar.
- The list a channel was chosen from (or the series' episodes) stays **beside the player**.

## Only on Windows

- A page whose categories are all hidden says so, and where to bring them back.
- Keyboard shortcuts, a volume slider, and double-click for full screen.
- **Recently watched**, next to Favourites.
- Categories from A to Z or in the playlist's own order.
