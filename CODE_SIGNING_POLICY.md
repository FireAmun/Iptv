# Code signing policy

This policy covers the Windows installer of Amar Iptv (`amar-iptv-windows.exe`) published on the project's
[GitHub Releases](https://github.com/FireAmun/Iptv/releases) and download page, <https://fireamun.github.io/Iptv/>.

**Current status: the installer is not signed.** The project applied to the free
[SignPath Foundation](https://signpath.org/) programme in December 2026. The Foundation declined for now because
the project is not yet widely known, and the project may apply again later. Until a signing service is set up,
Windows installers on GitHub Releases are published unsigned, and Windows SmartScreen warns before they run. The
[Microsoft Store version](https://apps.microsoft.com/detail/9PNSCT7GKH66) is signed by Microsoft and installs
without a warning.

The rest of this policy applies once signing is set up.

## What is signed

- Only files built from this repository's source by GitHub Actions: the release workflow
  ([`.github/workflows/release.yml`](.github/workflows/release.yml)) builds the installer on a GitHub-hosted Windows
  runner from a version tag on `main` and submits that build output for signing. Nothing built on a personal
  computer is signed.
- Third-party components inside the installer (libVLC and its plugins, the OpenJDK runtime) are included unchanged
  from their official releases and keep their own licences (see [NOTICE](NOTICE)). They are not signed as this
  project's own work.

## Team roles

The project has one maintainer, [FireAmun](https://github.com/FireAmun), who holds all three roles:

- **Committers and reviewers:** changes reach `main` only through pull requests that pass CI.
- **Approvers:** every signing request is approved by the maintainer.

All accounts used for the repository and for signing use multi-factor authentication.

## Privacy

This program will not transfer any information to other networked systems unless specifically requested by the
user or the person installing or operating it. Amar Iptv for Windows sends nothing to the developer: it connects
only to the playlists, files and servers the user adds, and, when the user pairs a phone, to that phone on the
local network. See the [Windows privacy policy](https://fireamun.github.io/Iptv/windows/privacy/).

## Reporting a problem

If you believe a signed file from this project is malicious or was not built from this repository, open an issue
on [GitHub](https://github.com/FireAmun/Iptv/issues) or use the contact address in the privacy policy.
