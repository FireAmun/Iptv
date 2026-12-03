# Platforms and TV stores plan

Agreed on 1 December 2026. Amar Iptv stays a free player with no content of its own. It ships wherever people watch TV: Android phones and Google TV first, then Fire TV, a Windows app, and LG and Samsung TVs. Hisense VIDAA comes later. iOS is not planned.

Store facts below were read from each store's public developer pages on 1 December 2026. Check them again before signing up, because stores change their terms.

## Where each platform stands

| Platform | Store | What runs there | Sign-up cost | Reuse of today's app |
| --- | --- | --- | --- | --- |
| Android phones and tablets | Google Play | Android app | Paid once (done) | The app itself |
| Google TV / Android TV | Google Play | Same Android app, TV layout | Same account | The app itself |
| Fire TV (Fire OS 7/8) | Amazon Appstore | Same Android APK | Free | The same APK. Fire OS 7 is API 28 and Fire OS 8 is API 30; the app's `minSdk` is 28 and it uses no Google Play services |
| Fire TV (Vega OS, newer sticks) | Amazon Appstore | Separate Vega app (VPKG, React Native based) | Free | A rewrite of the screens; the playlist rules can be shared only as a spec |
| Windows 10/11 | Microsoft Store and GitHub Releases | Desktop app | Check the Store's individual-developer fee before signing up | Shared Kotlin core; new desktop screens and player |
| LG (webOS) | LG Content Store | Packaged web app | No fee stated; individual sellers allowed | Shared rules only; web screens and player |
| Samsung (Tizen) | Samsung TV Apps | Packaged web app | No fee stated; an individual "Public Seller" may launch in the US only; other countries need a partner contract and company details | Same web app as LG, with a Tizen player layer |
| Hisense / Toshiba (VIDAA) | VIDAA store | Web app | Partner invitation only | Same web app; checked later |

No store states a rule about IPTV players. LG and Samsung should be asked before web work starts (see [questions for LG and Samsung](#questions-for-lg-and-samsung)).

## How the code is reused

- **Shared now (plain Kotlin on the JVM):** `core:model` and `core:data` hold the playlist and server-login parsing, categories and the import rules; `core:remote` holds the phone-remote pairing and protocol. They have no Android imports, so a JVM desktop app uses them as they are. The [Windows preview](windows-desktop.md) (`:desktop`) already opens playlists with them.
- **Android-only today:** Media3 playback (`core:playback`), Room storage and Keystore encryption (`core:storage`), and the Compose screens in `ui:mobile`, `ui:tv` and `:app`.
- **Kotlin Multiplatform:** Windows does not need it, because Compose Desktop runs on the JVM. It matters only for a non-JVM target (Kotlin/Wasm or iOS), and the TV web apps are planned in TypeScript instead (below), so the conversion is not scheduled. A non-JVM target would also need Ktor or the browser's `fetch` in place of OkHttp, and kotlinx.serialization in place of Gson.
- **Windows:** Compose Multiplatform Desktop can reuse most of the phone screens' structure and the Cinema design system once `core:designsystem` moves to Compose Multiplatform. Video needs libVLC (through vlcj) or mpv, because Media3 is Android-only. Room has a multiplatform version that can keep the saved library format. Saved passwords need Windows' own credential store in place of the Android Keystore.
- **LG and Samsung:** Most TVs in homes run Chromium builds older than WasmGC support, so Kotlin/Wasm and Compose for Web would leave many TVs out. A small TypeScript web app is the practical route, with one remote-control layout for both TVs. Playback uses the TV's own player: AVPlay on Tizen and the HTML5 video element (with the TV's media pipeline) on webOS. MPEG-TS live streams and plain `http://` servers must be proved on a real TV or emulator before building screens.

## Order

1. **Google Play release** (phone and Google TV). Closed test is running; production follows the Play requirements.
2. **Fire TV (Fire OS) on the Amazon Appstore.** The cheapest new reach: same APK, a free account and Amazon's TV review. Before submitting, check remote navigation and the player on a Fire TV stick and list Fire TV devices in the store entry. Do not add a self-updater or APK download link to any store build.
3. **Windows app.** Started 3 December 2026 as the [Windows preview](windows-desktop.md) on the shared JVM core. Next: desktop screens, libVLC/mpv playback and Windows storage. Ship through the Microsoft Store (Store builds are signed by Microsoft, which avoids SmartScreen warnings) and as a GitHub Releases installer. An installer outside the Store needs a code-signing certificate, a yearly cost to check before buying.
4. **TV web spike** once LG and Samsung have answered: one packaged app on the webOS and Tizen emulators that plays an HLS stream, an MPEG-TS stream and an `http://` stream, and moves with the remote.
5. **LG and Samsung apps**, then **VIDAA** if Hisense invites the app.
6. **Vega OS for newer Fire TVs** after the web app, since it is a separate React Native code base.

## Costs known today

- Google Play: paid once, done.
- Amazon Appstore: free.
- LG Seller Lounge: no fee stated.
- Samsung Seller Office: no fee stated; launch outside the US needs a partner contract.
- Microsoft Store and Windows code signing: check current prices before signing up.
- Test hardware: a Fire TV stick first; a recent LG or Samsung TV for the web spike if the emulators are not enough.

## Questions for LG and Samsung

The owner sends these through each store's 1:1 Q&A from their own seller account.

1. Amar Iptv is a free media player. It contains no channels, films or links. People add their own M3U playlist or their own server login from their provider. Is such a player allowed in your store, and do you need any statement or document from us (for example, that we provide no content)?
2. Can an individual developer publish a free app worldwide, or only in some countries? Which countries can an individual seller choose without a company or partner contract?
3. Are there any fees to register, submit, review or keep a free app listed?
4. People's providers often use plain `http://` addresses and MPEG-TS or HLS live streams. Can a packaged app play these, and which player API do you recommend for live TV?
5. Can a packaged app send requests to a server address the person types in, when that server sends no CORS headers?
6. Which TV model years or platform versions must a new app support?
7. Is there a review checklist or test plan (remote keys, Back key behaviour, privacy policy link, age rating) we should follow before submitting?
8. The app has Arabic and English with right-to-left layout. Can it be listed in Middle East and North Africa countries, and are there extra rules for those regions?
9. The app can send anonymous usage statistics only after the person agrees. Is that allowed, and does it need to appear anywhere in the listing?
