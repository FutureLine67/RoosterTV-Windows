<div align="center">

  # Rooster TV

  <p>
    A free, open-source IPTV media app for Windows, macOS, and Linux.
    <br />
    Bring your own sources. Rooster TV turns them into a library with artwork, ratings, subtitles, and your place saved on every screen.
  </p>

  [Website](https://roostertv.nolanslab.cc) · [Releases](https://github.com/FutureLine67/roostertv/releases/latest)

</div>

## ⚠️ Beta Software - Testers Only

Rooster TV Desktop is in beta and is intended only for testers. It is under development and is not suitable for daily use.

Expect breaking changes with every update. Features, settings, stored data, and compatibility may change or stop working without notice. Do not rely on this build as your primary media app, and report any issues you encounter during testing.

## Get Rooster TV

Download the latest build from [GitHub Releases](https://github.com/FutureLine67/roostertv/releases/latest).

- Windows: MSI installer
- macOS: DMG installer
- Linux: DEB, RPM, Flatpak, or AppImage

## Build from source

```bash
git clone https://github.com/FutureLine67/roostertv.git
cd roostertv/apps/iptv-windows
```

### Run the app

```bash
./gradlew :composeApp:run
```

On Windows PowerShell:

```powershell
.\gradlew.bat :composeApp:run
```

### Package the app

Build a release package for the current host:

```bash
./gradlew :composeApp:packageReleaseDistributionForCurrentOS
```

For platform-specific packaging:

Windows PowerShell:

```powershell
.\gradlew.bat :composeApp:packageReleaseMsi --rerun-tasks
```

macOS:

```bash
./scripts/build-macos-release-dmgs.sh --package-only
```

Linux:

```bash
./gradlew :composeApp:packageReleaseDeb
```

The shared app is built with Kotlin Multiplatform and Compose Multiplatform.

### macOS

The app targets macOS 13 and later, Apple Silicon and Intel. The DMG build runs on a Mac:

```bash
./scripts/build-macos-release-dmgs.sh --package-only
```

The release workflow builds, signs and notarizes both DMGs on GitHub's macOS runners. Signing
needs `NUVIO_MACOS_SIGNING_IDENTITY` and the notary values; with no certificate it builds an
unsigned DMG. The app bundle is `RoosterTV.app` with bundle ID `cc.nolanslab.roostertv.desktop`.

## License

[GNU General Public License v3.0](./LICENSE)

## Rooster TV IPTV build

This repository is the IPTV build of Nuvio Desktop for Windows, macOS and Linux. It installs as **Rooster TV** (its own app data and installer identity) and adds a **Live TV** tab for the user's own sources:

- Xtream Codes logins and M3U playlists, with groups, logos and channel numbers
- live channels, favorites, recently played, search, now/next and a guide grid
- XMLTV guides, including the guide each Xtream panel serves
- the provider's movies and series with details, seasons and episodes
- playback through the normal Nuvio player, with a live TS/HLS format option and the M3U user agent forwarded
- settings for sources, guides, hidden groups/channels and a clipboard backup of the setup

Only the IPTV overlay lives in `features/iptv`; the rest stays upstream, so a new Nuvio Desktop release is merged in and the overlay re-checked. Accounts, profiles, sync and Live TV sync use the Rooster TV backend at `https://roostertv-api.nolanslab.cc`. The in-app updater points at this fork's releases, not upstream Nuvio. See [PORT_PLAN.md](PORT_PLAN.md) for the touch points and the update checklist.
