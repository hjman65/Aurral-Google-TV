<p align="center">
  <img src="docs/banner.svg" alt="Aurral TV" width="420" />
</p>

<h1 align="center">Aurral TV</h1>

<p align="center">An unofficial Google TV and Android TV app for <a href="https://github.com/lklynet/aurral">Aurral</a></p>

<p align="center">
  <a href="https://github.com/hjman65/Aurral-Google-TV/releases/latest"><img src="https://img.shields.io/github/v/release/hjman65/Aurral-Google-TV?label=release&color=84cc16" alt="Latest release" /></a>
  <a href="https://github.com/hjman65/Aurral-Google-TV/actions/workflows/tests.yml"><img src="https://github.com/hjman65/Aurral-Google-TV/actions/workflows/tests.yml/badge.svg?branch=main" alt="Tests" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/hjman65/Aurral-Google-TV" alt="License: MIT" /></a>
</p>

> [!IMPORTANT]
> **Unofficial project.** Not affiliated with or endorsed by Aurral or Aurral Pocket. All credit for Aurral goes to [lklynet](https://github.com/lklynet), and for Aurral Pocket to [dylfrancis](https://github.com/dylfrancis).

Aurral TV plays your Aurral Library, flows and playlists on the TV, all from the remote. It works alongside [Aurral Pocket](https://github.com/dylfrancis/aurral-pocket): plays are counted the same way, favorites stay in sync, and both share one saved play queue.

<p align="center">
  <img src="docs/screenshots/now-playing.png" alt="Now Playing: album art, song details, progress bar and playback buttons" width="860" />
</p>

<table>
  <tr>
    <td><img src="docs/screenshots/home.png" alt="Home: Pick up where you left off, Your Radio and Shuffle, then Recently played albums" /></td>
    <td><img src="docs/screenshots/library.png" alt="Library: songs with Play, Shuffle, filters and sorting, over the playing cover blurred" /></td>
    <td><img src="docs/screenshots/lyrics.png" alt="Now Playing with synced lyrics beside the player" /></td>
  </tr>
  <tr>
    <td align="center">Home</td>
    <td align="center">Library</td>
    <td align="center">Lyrics</td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/search.png" alt="Search: a microphone button and a search field" /></td>
    <td><img src="docs/screenshots/idle.png" alt="Idle screen: the playing song's cover, title and artist, dimmed on black" /></td>
    <td></td>
  </tr>
  <tr>
    <td align="center">Search by voice or text</td>
    <td align="center">Idle screen</td>
    <td></td>
  </tr>
</table>

## Features

- **Home**: continue the queue from any device, Your Radio (with new songs you don't have mixed in, if you like), Shuffle Library, recent albums, Made for you, flows, playlists and recommendations.
- **Library**: albums, artists, songs, playlists and genres, with filters (favorites, also of songs you don't have, and status), sorting and an A to Z strip for long lists.
- **Albums and artists**: play, shuffle, radio and favorite; file types and bitrates; download missing songs. For music you don't have yet: discographies, previews (whole songs when Aurral has yt-dlp), what else an artist appears on, similar artists and requests. Hide an album the catalogue puts under the wrong artist.
- **Voice search**: choose the microphone in Search and say a song, album or artist, or "play Kid A by Radiohead" to start it straight away. The first time, the TV asks to let Aurral TV use the microphone.
- **Playlists**: make, rename, reorder and delete them on the TV, sort by when songs were added, start radio from one, and add songs or whole albums from the hold-OK menu.
- **Search** as you type, your Library first. Songs you don't have play as previews. **Discover** playlists to play or save, by mood, genre, scene, label or decade.
- **Now Playing**: queue you can reorder, synced lyrics, an idle screen, and the song's real format (such as FLAC 24/96). If the server drops out, the music waits and picks up where it left off.
- **Activity**: follow downloads, and cancel one song, a whole album or everything queued; retry songs that failed.
- **Original sound**: songs play at their own bit depth and sample rate, with no conversion by the app. Formats Android can't play (ALAC, APE, WavPack, DSD…) stream as FLAC.
- **Crossfade** between songs, if you turn it on. Albums playing in order keep their own joins.
- **Keeps going offline for a while**: the playing song and the next few are kept on the TV, so a server or Wi-Fi drop doesn't stop the music. Plays are saved and sent once the server is back.
- **Phone control**: Pocket and Aurral's web player can play to the TV and run its queue.
- **Your look**: dark or light mode, any primary color, backgrounds such as the playing cover blurred, and a wavy or standard progress bar, in **Settings → Appearance**. **Settings → Idle screen** sets when Now Playing dims, how far, and how much the cover drifts.
- **Several users and servers**, switched without signing out. Each keeps their own settings.
- **Background playback** with the remote's media keys, the TV's media controls and Google Assistant.
- **Scrobbling** to ListenBrainz or Koito. A song counts after half its length or 4 minutes, like Pocket.
- **Recent problems**: **Settings → Recent problems** says which songs wouldn't play and why, and when the server was lost.
- **Updates** from inside the app.

## Installing

You need a Google TV or Android TV running Android 7.0 or later, and an Aurral server that offers app API version 2. The app isn't in the Play Store, so you sideload it.

### Downloader code: `4049513`

**With the Downloader app** (no computer needed):

1. On the TV, open **Settings → System → About** and press **OK** on **Android TV OS build** seven times to turn on Developer options.
2. Install **Downloader** by AFTVnews from the Play Store, open it, enter **4049513** and press **Go**. A page opens, then the download starts by itself after a few seconds. The code always gets the latest release.
3. When the TV says Downloader can't install apps, choose **Settings**, turn **Downloader** on and go back. (On some TVs: **Settings → Apps → Security & restrictions → Unknown sources**.)
4. Install, then open **Aurral TV**. To pin it, hold **OK** on it and choose **Add to favorites**.

If the code doesn't work, enter the full link instead:

```
https://github.com/hjman65/Aurral-Google-TV/releases/latest/download/aurral-tv.apk
```

<details>
<summary><b>From a computer, with adb</b></summary>

Turn on **USB debugging** or **Network debugging** in **Settings → System → Developer options**, [download the APK](https://github.com/hjman65/Aurral-Google-TV/releases/latest/download/aurral-tv.apk), then:

```sh
adb connect <tv-ip>:5555
adb install -r aurral-tv.apk
```

On TVs with **Wireless debugging** instead, choose **Pair device with pairing code**, run `adb pair <tv-ip>:<pairing-port>` with the code shown, then `adb connect` to the address listed under Wireless debugging.
</details>

**Updating:** the app tells you when an update is out. Install it from **Settings → About → Update to …**, and allow Aurral TV to install apps the first time. Your sign-in and settings are kept, and only updates from this repository signed with the same key are accepted.

## Getting started

**Sign in** with your server's address, such as `192.168.1.20:3001`, `aurral.example.com` or a Tailscale name, then your username and password or a pairing code (needed for single sign-on). If a proxy such as Cloudflare Access needs its own headers, add them under **Proxy headers** first. Your session stays in the app's private storage and goes only to your server.

**More than one person:** add people with **Switch user → Add another user**, or **Add user on another server** for a second Aurral server. Everyone stays signed in, and the app asks **Who's listening?** when it opens, so plays go to the right account. To take someone off this TV, choose **Switch user → Remove a user…**

**Play from your phone:** with the TV app open (or playing in the background) and signed in as the same user, choose the TV from Pocket's output list. Pocket then controls playback and the queue, and you can move music between phone and TV. Volume stays on the TV remote.

**Remote:**

| Button | Does |
| --- | --- |
| **OK** | Open or play. **Hold** for Play next, Add to queue, Add to playlist, Start radio, Go to artist and more |
| **Back** | Go back, or to Home from a top-level page |
| **Left** at a page's edge | Open the menu |
| **Left / Right** on the progress bar | Find a place in the song; **OK** jumps there |
| **Right** on a song in the queue | Close or clear the queue, or move the song: **Up / Down** carry it, **OK** drops it |
| **OK** on a lyric line | Jump to it; **Back** follows the song again |

## Known limitations

- Flows, smart playlists and server settings are created in Aurral's web app. Approving a download or choosing one by hand is also web-only.
- Playlists that sync from another service can't have their songs changed.
- English only.

## Development

JDK 17 and the Android SDK with platform 37 (Android Studio installs both).

```sh
./gradlew :app:assembleDebug     # debug build, installs beside the release as com.aurral.tv.debug
./gradlew :app:assembleRelease   # release build
./gradlew :core:test :app:testDebugUnitTest   # tests
```

`core` is plain Kotlin (API client, models, play counting) and tests with just a JDK; `app` is the TV app (Compose for TV, Media3, Coil, OkHttp). Most tests use a mock server; `ScreensTest` runs the whole app against one, without a TV, and works it with the remote's keys. `LiveServerTest` also runs against a real one if you set `AURRAL_TEST_URL`, `AURRAL_TEST_USER` and `AURRAL_TEST_PASSWORD`; use a test account, as it records a play, saves the queue and toggles a favorite.

To sign releases, add a git-ignored `keystore.properties` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it, release builds use your debug key.

`scripts/release.sh prepare 0.6.6` raises the version, tests, builds and checks a release without publishing anything; `scripts/release.sh publish 0.6.6 notes.md` then pushes and publishes it.

## How this was made

Built with the help of AI (Anthropic's Claude), which wrote most of the code under my direction. I decide what goes in, test every change on a real Google TV before release, and review what ships. Found a bug? Please open an issue.

## License and credits

MIT; see [LICENSE](LICENSE). Security problems: see [SECURITY.md](SECURITY.md).

Aurral and its logo are by [lklynet](https://github.com/lklynet/aurral) (MIT); the app's icon and banner are made from that logo. Third-party licences are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and in the app under **Settings → About → Licences**.
