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
> **Unofficial project.** This app is not affiliated with, endorsed by or partnered with Aurral or Aurral Pocket in any way. All credit for Aurral goes to its developer, [lklynet](https://github.com/lklynet), and for Aurral Pocket to [dylfrancis](https://github.com/dylfrancis).

> **Sources**
> - **Aurral** (the music server): [github.com/lklynet/aurral](https://github.com/lklynet/aurral)
> - **Aurral Pocket** (the phone app): [github.com/dylfrancis/aurral-pocket](https://github.com/dylfrancis/aurral-pocket)

A native Android TV and Google TV app for [Aurral](https://github.com/lklynet/aurral), the self-hosted music server. It plays your Aurral Library, flows and playlists on the TV and is driven entirely by the remote.

It is a companion to [Aurral Pocket](https://github.com/dylfrancis/aurral-pocket), the phone app, and follows the same rules: the same plays are recorded, favorites stay in sync, and both read and write the same saved play queue.

## Screenshots

<p align="center">
  <img src="docs/screenshots/now-playing.png" alt="Now Playing: album art, song details, progress bar and playback buttons" width="860" />
</p>

<table>
  <tr>
    <td><img src="docs/screenshots/home.png" alt="Home: Start listening and Recently played" /></td>
    <td><img src="docs/screenshots/library.png" alt="Library: albums with filters and sorting" /></td>
  </tr>
  <tr>
    <td align="center">Home</td>
    <td align="center">Library</td>
  </tr>
</table>

## Features

- **Home**: resume the queue saved by any device, Your Radio, Shuffle Library, recently played and recently added albums, Made for you (daily mixes and discovery playlists), your flows and playlists, recommended artists, and playlists to explore.
- **Library**: albums, artists, songs, playlists, genres and favorites, in grids that load as you scroll. Albums, artists and songs can be filtered to favorites and by status (monitored, not monitored, missing tracks) and sorted by name, artist, date added, last played, play count or release date; each tab keeps its choice between launches.
- **Album and artist pages**: artist pages show the artist's picture over a banner, with what you own split into albums and singles and EPs. Play, shuffle, radio and favorite. An album with songs missing has a **Download missing** button, and **About** (ⓘ) shows file types, bitrates, quality and size. For music that isn't in your Library you get the full discography, popular-song previews and similar artists, and you can request an album (if your account is allowed).
- **Search**: your Library first, then everything Aurral's metadata service can find.
- **Discover**: your flows at the top (you can refresh one now), then Browse playlists by category, which you can play or save to your Library. Playlists you keep yourself are under Library → Playlists.
- **Now Playing**: full-screen player with a progress bar you can seek, repeat, shuffle (on and off), favorite and radio from the current song. Lyrics and the queue open beside the player. Synced lyrics follow the song; you can scroll through them and jump the song to any line. The menu is hidden here and opens with **Left**.
- **Activity**: downloads in progress and history, refreshed every 10 seconds.
- **Background playback** through a Media3 `MediaSession`, so the TV's system media controls, Google Assistant transport commands and the remote's media keys all work.
- **Settings** like Pocket's, for what applies on a TV:
  - **Account**: your role and permissions, and changing your password.
  - **Listening**: connect ListenBrainz or Koito for scrobbling, and set the listening history Aurral uses for recommendations.
  - **Playback**: Autoplay (similar music from your Library when the queue runs out), stream quality (original, or MP3, AAC or Opus at a chosen bitrate on servers that convert), loudness levelling, and keeping the screen on while lyrics show.
  - **Home screen**: which Discover rows Home shows, shared with the web app and Pocket.
  - **Server**: Library scans (admins), and proxy headers.
  - **About**: check for updates and install them from GitHub, and the licences of what the app is built with.
- **Play reporting** like Pocket: a song counts as played after half its length or 4 minutes, whichever comes first, as source `google-tv`. Now Playing is shown on the server.
- **Format fallback**: ALAC, APE, WavPack, DSD and other formats Android can't decode are streamed as FLAC copies when the server offers them.

## Requirements

- An Aurral server new enough to serve the app contract v2 (`GET /api/health/bootstrap` reports `api.version: 2`), with onboarding finished.
- An Android TV or Google TV device running Android 7.0 (API 24) or later.

## Installing on a Google TV

The app isn't in the Play Store, so you install it yourself ("sideload" it). This works on Google TV devices (Chromecast with Google TV, Google TV Streamer, TVs with Google TV) and on Android TV 7.0 or later. The newest version is always at:

```
https://github.com/hjman65/Aurral-Google-TV/releases/latest/download/aurral-tv.apk
```

### Option 1: with the Downloader app (no computer needed)

1. **Turn on Developer options.** On the TV, open **Settings → System → About**, scroll to **Android TV OS build**, and press **OK** on it seven times, until it says you are a developer.
2. **Install Downloader.** Open the Play Store on the TV (or the **Apps** tab), search for **Downloader** by AFTVnews, and install it.
3. **Download the app.** Open Downloader, allow it to access files if asked, select the address box and type the link above. Typing is easier with the Google TV app on your phone, which works as a keyboard. Press **Go**.
4. **Allow the install.** The first time, the TV says Downloader isn't allowed to install apps. Choose **Settings**, turn on **Downloader**, then press **Back**.
5. **Install.** Choose **Install**, then **Done**. Downloader offers to delete the downloaded file; you can.
6. **Open it.** **Aurral TV** is now in your apps. To pin it to the home screen, go to **Apps**, hold **OK** on Aurral TV and choose **Add to favorites**.

If your TV's menus differ, the setting from step 4 is usually under **Settings → Apps → Security & restrictions → Unknown sources** (or **Install unknown apps**).

### Option 2: from a computer, with adb

1. Turn on Developer options as in step 1 above, then in **Settings → System → Developer options** turn on **USB debugging** (on some TVs, **Network debugging** or **Wireless debugging**).
2. Find the TV's IP address under **Settings → Network & Internet**, tapping your network.
3. On the computer, with [Android platform-tools](https://developer.android.com/tools/releases/platform-tools) installed, download the APK from the link above and run:

   ```sh
   adb connect <tv-ip>:5555
   adb install -r aurral-tv.apk
   ```

4. The first time, the TV asks whether to allow USB debugging from this computer: choose **Allow**.

On TVs with Wireless debugging, pair first with the code the TV shows: `adb pair <tv-ip>:<pairing-port>`, then `adb connect` with the port it lists.

### Updating

From 0.2.2 on, go to **Settings → About → Check for updates**. If there's a newer release, the row changes to **Update to …**: press it to download the update from GitHub and open Android's installer. The first time, Android asks you to allow Aurral TV to install apps: allow it, go back, and press the row again. From 0.2.6 on, the app also checks when it opens and every few hours while it runs, and shows a short notice in the top-left corner when an update is out; it downloads only when you press the row, only this repository's release, and refuses a file that isn't Aurral TV, isn't newer or isn't signed with the same key.

You can also install a newer version the same way as the first time, from the same link. Either way it replaces the old one and keeps your sign-in and settings.

## Building

You need JDK 17 and the Android SDK with platform 37 (Android Studio installs both).

```sh
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease        # minified release build
```

To install it on a TV, turn on Developer options and network debugging on the TV, then run:

```sh
adb connect <tv-ip>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug build installs alongside a release build as `com.aurral.tv.debug`.

### Signing a release

Create `keystore.properties` in the project root. It is git-ignored.

```properties
storeFile=release.jks
storePassword=…
keyAlias=…
keyPassword=…
```

Without this file, a release build is signed with the debug key of the computer that built it. It installs, but a later build from another computer won't install over it. Keep `release.jks` and its passwords safe: every future release must be signed with the same key to update the app in place.

## Signing in

1. Enter the server's address, for example `192.168.1.20:3001`, `aurral.example.com` or a Tailscale name. Addresses on your network (and Tailscale names) are tried over `http`, then `https`. Anything else is tried over `https` only, so your password is never sent unencrypted across the internet by accident; to use plain `http` with such a server anyway, type `http://` before the address. A reverse-proxy path such as `example.com/aurral` works too.
2. Sign in with your Aurral username and password. Typing is easier with the Google TV app on your phone, which acts as a keyboard.
3. On servers with pairing turned on, you can enter a pairing code instead. Pairing is also the way to sign in to servers that only allow single sign-on (OIDC).

If a proxy in front of Aurral needs its own headers, such as Cloudflare Access service tokens, add them with **Proxy headers** before connecting. They go only to that server, and never follow a redirect to another host.

### More than one person

Several people can use the same TV. Add someone with **Settings → Switch user → Add another user**. Everyone stays signed in, so switching back needs no password. When more than one person is signed in, the app asks **Who's listening?** each time it opens, so everyone's plays and scrobbles go to their own account. Going back to the app from the now-playing card doesn't ask, so the music keeps playing.

The session token is sent only to the server you signed in to. The app keeps it in its private storage. It isn't included in backups or copied to a new device, and other apps on the TV can control playback but can't change what plays.

## Using the remote

- **OK** opens or plays. **Hold OK** on a song, album, artist or queue item for more: Play next, Add to queue, Start radio, favorites, Go to album or artist, Add to Library, Download missing songs, and About (file type, bitrate, sample rate, bit depth and how it streams). Preview only appears when a song has one.
- **Back** goes back. From a top-level page, Back returns to Home. **Left** from a page's edge opens the menu, on Now Playing too.
- On Now Playing, select the progress bar, then press **Left** or **Right** to skip 10 seconds. **OK** on the playing song in a list pauses or resumes it.
- In the lyrics, move onto a line to stop them following the song, and press **OK** to jump the song to that line. To follow the song again, press **Right** to the sync button beside the line, or press **Back**.

## Project layout

| Module | What it is |
| --- | --- |
| `core` | Plain Kotlin/JVM: the Aurral API client, models, the mapping from Library and playlist rows to playable tracks, server-address handling and the play-counting rule. It builds and tests with only a JDK. |
| `app` | The Android TV app: Jetpack Compose for TV, Media3 (ExoPlayer and MediaSession), Coil 3 and OkHttp. |

## Tests

```sh
./gradlew :core:test
```

Most tests run against a mock server. `LiveServerTest` also runs against a real Aurral server when you give it one, and is skipped otherwise. Use a test account: it records a play, saves the play queue and toggles a favorite.

```sh
AURRAL_TEST_URL=192.168.1.20:3001 AURRAL_TEST_USER=… AURRAL_TEST_PASSWORD=… ./gradlew :core:test
```

## Known limitations

- Requests, flows, playlists and server settings are created and edited in Aurral's web app. The TV app plays them, refreshes flows, saves Browse playlists and requests albums or songs.
- Activity refreshes by polling rather than over Aurral's live socket.
- English only.

## How this was made

Aurral TV was built with the help of AI (Anthropic's Claude), which wrote most of the code under my direction. I decide what goes in, test every change on a real Google TV before it's released, and review what ships. Automated tests run on every change. If you find a bug, please open an issue.

## License

MIT; see [LICENSE](LICENSE). To report a security problem, see [SECURITY.md](SECURITY.md).

## Credits

Aurral and its logo are by [lklynet](https://github.com/lklynet/aurral) under the MIT License. The launcher icon and TV banner are made from that logo; its licence notice, and those of the libraries the app is built with, are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and in the app under **Settings → About → Licences**. This is an unofficial client and isn't endorsed by the Aurral project.
