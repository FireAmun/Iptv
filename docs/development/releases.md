# Website and releases

The project website is <https://fireamun.github.io/Iptv/>. Its home page is the APK download page; it also publishes the Privacy Policy, Terms of Use (English and Arabic) and open-source notices. Google Play Console uses <https://fireamun.github.io/Iptv/privacy/> as the privacy policy address, and the app shows the same address in Settings > Legal & About.

## Website

- Source: `site/` (stylesheet, download script, icon, screenshots) and [`scripts/build_site.py`](../../scripts/build_site.py). The legal pages are generated from the Markdown the app bundles under `core/designsystem/src/main/assets/legal`, so edit those files, not HTML. Fonts come from `core/designsystem/src/main/res/font`.
- Build locally: `python scripts/build_site.py --out build/site`. To preview with the `/Iptv/` path, build into `build/preview/Iptv` and serve `build/preview` with `python -m http.server`.
- Tests: `tests/test_build_site.py` (run by CI's repository checks) builds every page and checks local links, language/direction, the Content Security Policy, that every legal heading appears, and that the app's privacy address matches a built page.
- Publishing: [`.github/workflows/pages.yml`](../../.github/workflows/pages.yml) rebuilds and deploys the site when a change to the site, its builder or the legal text reaches `main` (or when run manually). Repository Settings > Pages must use **GitHub Actions** as the source.
- The pages load nothing from other sites. The download script asks `api.github.com` for the latest release's version, size, date and SHA-256; without it the buttons still link to `releases/latest/download/amar-iptv.apk` and `releases/latest/download/amar-iptv-windows.exe`. While the latest release has no Windows installer, the Windows box says it comes with the next release. The website section of the Privacy Policy describes this.
- Set `PLAY_URL` in `scripts/build_site.py` once the Play listing is public to show the Google Play link.

Play policy: the Play build must never link to the download page, offer APK downloads or update itself. The app links only to the privacy page.

## Signing key (one-time, owner only)

One key signs every GitHub APK. Use the same key as the **app signing key** in Google Play App Signing (before the first Play upload, choose to export and upload your own key with Play's PEPK tool instead of a Google-generated key), so the Play and GitHub versions can update each other. If the key is lost, the GitHub APK can never be updated again: keep two offline backups of the keystore file and its passwords, outside this repository.

1. Create the keystore (run in a private folder, not in the repository; `keytool` asks for the passwords):

   ```bash
   keytool -genkeypair -v -keystore amar-release.jks -alias amar -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Amar Elshaer"
   ```

2. Record the certificate fingerprint:

   ```bash
   keytool -list -v -keystore amar-release.jks -alias amar
   ```

3. In GitHub, Settings > Secrets and variables > Actions, add these **repository secrets**:
   - `AMAR_UPLOAD_KEYSTORE_BASE64`: the keystore as one line of Base64. PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("amar-release.jks")) | Set-Clipboard`
   - `AMAR_UPLOAD_STORE_PASSWORD`, `AMAR_UPLOAD_KEY_ALIAS` (`amar`), `AMAR_UPLOAD_KEY_PASSWORD`
   - Optional `POSTHOG_API_KEY`: without it, GitHub APKs send no usage statistics.
4. Add the **repository variable** `AMAR_SIGNING_CERT_SHA256` with the SHA-256 fingerprint from step 2. The release fails if an APK is ever signed with a different certificate. Optional variable `POSTHOG_HOST` (`https://eu.i.posthog.com` for an EU project; it defaults to `https://us.i.posthog.com`, matching the Privacy Policy).
5. For local release builds, `keystore.properties` (ignored by Git) or `AMAR_UPLOAD_*` environment variables supply the same values; see `app/build.gradle.kts`.

## Making a release

1. In a normal PR, raise `versionCode` and `versionName` in `app/build.gradle.kts`, and merge it after CI passes.
2. Tag that merged `main` commit and push the tag:

   ```bash
   git tag v0.13.0 && git push origin v0.13.0
   ```

3. [`.github/workflows/release.yml`](../../.github/workflows/release.yml) then:
   - refuses tags that differ from `versionName` or are not on `main`;
   - stops if a signing secret is missing (it never publishes an unsigned APK);
   - builds the signed APK and AAB, checks 64-bit/16 KB native libraries and verifies the signing certificate;
   - publishes the GitHub Release with `amar-iptv.apk` and `amar-iptv.apk.sha256`, and keeps the AAB as the `play-bundle-<tag>` workflow artifact for 30 days for the Play Console upload;
   - keeps R8's `mapping.txt` as the `r8-mapping-<tag>` artifact for 90 days (see below);
   - then, on a Windows runner, runs the desktop tests on the bundled VLC, builds the installer (its version is `versionName`), has it signed through SignPath when that is set up (below), and adds `amar-iptv-windows.exe`, `amar-iptv-windows.exe.sha256` and VLC's matching source archive (`vlc-3.0.24.tar.xz`, checked against its SHA-256) to the same release. If that job fails, the release keeps the APK and the job can be re-run;
   - when the Microsoft Store identity is set up (below), also builds the Store package and keeps it as the `msstore-package-<tag>` workflow artifact for 30 days.

The download page picks up the new APK automatically; no website change is needed. Its Windows button opens the [Microsoft Store listing](https://apps.microsoft.com/detail/9PNSCT7GKH66) (`MS_STORE_URL` in `scripts/build_site.py`), because the Store install shows no warning. The Windows installer is unsigned until signing is set up, so SmartScreen warns on first run; it is offered only on GitHub Releases, and the page's Windows card says so. With `MS_STORE_URL` set to `None` the button downloads the newest installer instead.

## Code shrinking (R8)

The release build runs R8: it removes unused code and resources and shortens names, which Google Play asks for. Debug builds are not shrunk.

- Rules: `app/proguard-rules.pro`. Libraries bring their own, and the app reads its JSON field by field, so app code needs none. Code that is found by name at run time (reflection, or Gson filling a class) would need a `-keep` rule.
- Test: `:release-check` installs the `minified` build (the release build with a debug signature) on the CI phone and TV and uses it from outside: agree to the Terms, add an account, play an episode, restart the app and, on TV, pair a phone. The other device tests run on the unshrunk debug app, so only this one shows what R8 breaks. It runs from `scripts/release-check.sh`, on disposable emulators only, because it uninstalls the app first.
- Crash reports from a shrunk build show short names. Google Play translates them with the mapping inside the AAB. For the GitHub APK, use the `r8-mapping-<tag>` artifact with `retrace` from the Android SDK command-line tools.

## Windows signing (SignPath Foundation)

The code is open source under the Apache License 2.0 ([LICENSE](../../LICENSE)), which makes the project eligible for free signing by the [SignPath Foundation](https://signpath.org/). The rules the project follows are in the [code signing policy](../../CODE_SIGNING_POLICY.md). The owner does the sign-up; nothing secret goes into the repository.

**Status:** the owner applied on 14 December 2026 and the Foundation declined the same day: it looks for outside signs of adoption (stars, forks, contributors, articles or discussions) that the project does not have yet. It invites a new application once the project is better known; a paid SignPath plan is the other route. The workflow steps below stay off until the variables exist, so releases keep publishing the unsigned installer.

1. Apply at signpath.org with the repository and the policy link. Turn on two-factor sign-in for GitHub and SignPath.
2. After approval, in SignPath: install the SignPath GitHub app on the repository, create the project with a signing policy (the release slug SignPath suggests), an artifact configuration for a zip file holding one `.exe` signed with Authenticode (GitHub hands artifacts over zipped), and an API token for a CI user that may submit to that policy.
3. In the repository's **Settings > Secrets and variables > Actions**, add the secret `SIGNPATH_API_TOKEN` and the variables `SIGNPATH_ORGANIZATION_ID`, `SIGNPATH_PROJECT_SLUG` and `SIGNPATH_SIGNING_POLICY_SLUG`.

From then on the Windows job uploads the installer, waits up to an hour for the owner to approve the signing request on SignPath, checks the Authenticode signature and publishes the signed file. Without the variables it publishes the unsigned installer, as before. A signature does not silence SmartScreen at once: the warning fades as the signed installer is downloaded, and the reputation then carries over to later versions.

## Microsoft Store

Store installs never show SmartScreen warnings, and the Store signs the package itself. The package (`:desktop:packageMsix`, see [Windows desktop](windows-desktop.md#build-and-run)) is the same app folder as the installer, with a package manifest ([`desktop/msix/AppxManifest.xml`](../../desktop/msix/AppxManifest.xml)) and logos.

1. The owner opens a free individual developer account in [Partner Center](https://partner.microsoft.com/dashboard/apps-and-games/overview) (identity check with an ID and a selfie) and reserves the name **Amar Iptv** as an MSIX app.
2. From **Product management > Product identity**, add three repository variables: `MSSTORE_PACKAGE_NAME` (Package/Identity/Name), `MSSTORE_PUBLISHER` (Package/Identity/Publisher, `CN=...`) and `MSSTORE_PUBLISHER_NAME` (Package/Properties/PublisherDisplayName).
3. The next version tag keeps the `.msix` as the `msstore-package-<tag>` artifact. The owner uploads it in the submission's Packages page, with the listing (English and Arabic), the Windows privacy policy address, the age rating and screenshots, as with Play. The package asks for `runFullTrust` (a normal desktop app); after the upload, Submission options asks why: "Amar Iptv is a desktop (Win32) app packaged as MSIX. It needs runFullTrust to run as a standard desktop program: it plays video through the bundled libVLC library and, when the user turns on the phone remote, accepts connections from the user's paired phone on the local network." The reviewer notes go on **Supplemental info > Additional Testing Information**: how to add the sample playlist `https://fireamun.github.io/Iptv/samples/amar-demo.m3u`.

The first submission (0.13.2, built locally with the Store identity) was published on 14 December 2026: <https://apps.microsoft.com/detail/9PNSCT7GKH66>. For each later version, the owner starts a new submission from the published one and replaces the package with that tag's artifact; the listing carries over.

The Store build is the same app as the installer. It does not update itself; the Store updates it.

Release APKs are signed with the owner's key, not the debug key. A debug or CI test build already installed on a device cannot be updated by a release APK (Android reports a signature conflict): uninstall it first, which removes its local sources and progress. The first public release is v0.12.0 (versionCode 14).
