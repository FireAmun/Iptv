# Code signing policy

This policy covers the Windows installer of Amar Iptv (`amar-iptv-windows.exe`) published on the project's
[GitHub Releases](https://github.com/FireAmun/Iptv/releases) and download page, <https://fireamun.github.io/Iptv/>.

Free code signing provided by [SignPath.io](https://about.signpath.io/), certificate by
[SignPath Foundation](https://signpath.org/). The project has applied to the SignPath Foundation programme; until
it is approved, Windows installers are published unsigned and this line describes the planned arrangement. The
Microsoft Store version is signed by the Microsoft Store.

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
