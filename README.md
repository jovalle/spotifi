<div align="center">
  <img src="assets/spotifi.png" alt="SpotiFi" height="240">

  <h1>SpotiFi</h1>

  <p><strong>HiFi UX enhancements for Spotify.</strong></p>

  <p>
    <a href="https://www.spotify.com/"><img src="https://img.shields.io/badge/Spotify-1DB954?style=for-the-badge&amp;logo=spotify&amp;logoColor=white" alt="Spotify"></a>
    <a href="https://spicetify.app/"><img src="assets/spicetify-badge.svg" alt="Spicetify"></a>
    <a href="https://www.elgato.com/us/en/p/stream-deck"><img src="https://img.shields.io/badge/Stream_Deck-111111?style=for-the-badge&amp;logo=elgato&amp;logoColor=white" alt="Stream Deck"></a>
  </p>
</div>

---

## Contents

- [Features](#features)
  - [Love and Like](#love-and-like)
  - [Album Artwork Viewer](#album-artwork-viewer)
  - [Mini Player](#mini-player)
  - [Add to Playlist Overlay](#add-to-playlist-overlay)
  - [Lyrics Viewer](#lyrics-viewer)
  - [Stream Deck](#stream-deck)
- [Quick start](#quick-start)
- [Commands](#commands)
- [License](#license)

## Features

SpotiFi brings an assortment of features and controls that will have you questioning Spotify's priorities. 🤭

### Love and Like

Love a song? Adds to your Loved Songs playlist.

Like a song? Stars and adds to your Liked Songs playlist.

The adjacent Spotify control keeps its native add and playlist-menu behavior.

The X below the playing track's add button marks it for removal from the playing playlist when the track changes. Click again to cancel. In supported personalized playlists, it hides the track in that playlist instead; the control is hidden where neither action is available.

![Love/Like/Add](assets/traffic-light-controls.png)

### Album Artwork Viewer

Hover over or Tab to the cover in the Now Playing sidebar or bottom bar, then choose the expand icon. The cover fits the Spotify window and stays open when playback moves on. Scroll or use **−** and **+** to zoom, and drag to pan. Use the fit icon to reset the view, or close with **×** or **Escape**.

### Mini Player

A resizable, square macOS player with artwork, metadata, curation controls, and global shortcuts.

![Mini Player](assets/mini-player.png)

### Add to Playlist Overlay

A searchable playlist overlay for tracks and albums.

<img src="assets/add.png" alt="Adder" width="480">

### Lyrics Viewer

Standalone window for live lyrics.

<img src="assets/lyrics.png" alt="Lyrics Viewer" height="480">

### Stream Deck

Dedicated page of controls.

![Stream Deck](assets/stream-deck.jpeg)

# Episodes Begone

I don't care about podcasts, Spotify. I **just** want music. The fact that Your Episodes is immutable is infuriating. We address that by hiding the item altogether.

![Sidebar](assets/sidebar.png)

## Quick start

On macOS, install [Homebrew](https://brew.sh/) and run:

```sh
brew install just node uv
xcode-select --install  # if Xcode Command Line Tools are not installed
uv sync --extra dev
just configure          # installs missing dependencies
open -a Spotify         # sign in, then run just configure again
```

### Android

<img src="assets/android.png" alt="Android" height="480">

Spotify patching through Morphe is automated by `just configure`; there is no separate manual patch step. Run it after signing in, and rerun it after Spotify updates to reconcile the installation. Use `just check` to inspect whether the installed setup matches the project configuration.

## Commands

| Command                             | Purpose                                                                                                                                            |
| ----------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------- |
| `just configure`                    | Reconcile dependencies, Spotify, the mini player and an installed Stream Deck                                                                      |
| `just check`                        | Show differences between installed Spotify/Spicetify and the defined modules; returns zero when differences are found; nonzero if inspection fails |
| `make check`                        | Run lint, formatting checks and regression tests                                                                                                   |
| `make fmt`                          | Format and fix Python code                                                                                                                         |
| `make lint`, `make test`            | Run individual maintenance checks                                                                                                                  |
| `make build`                        | Build a source archive and wheel                                                                                                                   |
| `make build-mini`, `make test-mini` | Build and test the macOS companion                                                                                                                 |

Enhancement modules live in `modules/`; `modules/manifest.json` defines their extension files and load order. `just check` reports missing or retired extensions, configuration paths, bundle wiring and file diffs without changing the installation.

The CLI is available at `bin/spotifi`:

```sh
bin/spotifi play
bin/spotifi play liked --shuffle
bin/spotifi play 180g --smart-shuffle
bin/spotifi mini status
bin/spotifi mini stop
bin/spotifi apply       # explicitly reapply and reload the companion
bin/spotifi update      # explicitly update and reconcile
```

## License

[MIT](LICENSE)

Spotify, Elgato, Stream Deck, and related names and logos are trademarks or registered trademarks of their respective owners. References to these products are for identification only and do not imply affiliation with or endorsement by their owners.
