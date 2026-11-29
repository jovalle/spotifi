# SpotiFi on Android

The private **SpotiFi track controls** patch extends the Spicetify Android
bundle for Spotify **9.2.4.2644** (build **148916300**, ARM64).

- **Love** in the track menu toggles membership in your owned **Loved Songs**
  playlist. Create it in Spotify first if it does not already exist. A newly
  loved track also goes to Liked Songs. Unliking clears
  Love, while unloving preserves the Like.
- **Now Playing** places a red Love heart and yellow Like star to the left of
  Spotify's Saved In button. The X beside the three-dot menu asks before removing
  the current song from an editable playlist and moving to the next song. This
  also works for tracks in the source playlist of a radio session. If a playlist
  has duplicate copies, use the playlist itself to select the copy to remove.
  The output-device control is icon-only, and Switch to video is hidden.
- **Inline lyrics** show the previous, current, and next entries in Now Playing
  when Spotify supplies synced lyrics.
- **Saved In** defaults to Recently updated. Folders start expanded with their
  playlists indented. Tap a folder to collapse or expand it, or choose
  **Sort → Flatten folders** for a single list. Search ranks title matches
  first and also finds folder names, mixed title and folder words, and fuzzy
  matches. Each matching playlist appears once. During playlist radio, the
  source playlist appears at the top of the picker.
- **Full-screen Lyrics** follows the active track while open. It displays
  synced lyrics when Spotify supplies them and stays open when lyrics are
  unavailable. Lyrics scroll without showing a scrollbar.

## Build and apply

Use Python 3.12+, Java 21, Git, and Android SDK platform 36 with build-tools
36.0.0. Set `JAVA_HOME` and `ANDROID_HOME` if the tools are installed
outside their standard locations.

```sh
python3 android/build.py test
python3 android/build.py build
python3 android/build.py apply /path/to/spotify.apk
```

The build produces `build/android/spotifi.mpp`. To patch on the phone, import
it via **Morphe Manager → Sources → + → Select patch source files**, select the
stock Spotify APK,
and enable **SpotiFi track controls** in Expert mode. The bundle includes the
Spicetify patches and uses their existing menu and player hooks.

The `apply` command builds the bundle and uses Morphe Desktop to produce
`build/android/spotify.apk` and `build/android/result.json`. It accepts the
universal APK from the [Spicetify installation guide](https://github.com/spicetify/morphe-patches/tree/v1.3.0#install)
and checks its SHA-256. Keep the stock APK outside Git.

Desktop creates `build/android/cache/morphe-data/morphe.keystore`. Keep it for
in-place Desktop updates. When deploying through Manager, keep using the
same Manager signing key. Moving from the Play Store install to the
same-name patched APK requires uninstalling Spotify, which clears local
data and downloads.

The build downloads checksum-pinned Spicetify source and public build
artifacts, overlays this directory's changes, and leaves the generated
bundle, test artifacts, and signing key under the ignored build directory.
The combined patch bundle carries upstream's GPL-3.0 license.
