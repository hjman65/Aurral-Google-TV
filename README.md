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
> **Unofficial project.** This app is not affiliated with or endorsed by Aurral or Aurral Pocket. All credit for Aurral goes to [lklynet](https://github.com/lklynet), and for Aurral Pocket to [dylfrancis](https://github.com/dylfrancis).

Aurral TV plays your [Aurral](https://github.com/lklynet/aurral) Library, flows and playlists on the TV, driven entirely by the remote. It works alongside [Aurral Pocket](https://github.com/dylfrancis/aurral-pocket), the phone app: plays are recorded the same way, favorites stay in sync, and both share the same saved play queue.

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

- **Home**: pick up the queue from any device, Your Radio, Shuffle Library, recently played and added albums, Made for you, your flows and playlists, and recommendations.
- **Library**: albums, artists, songs, playlists, genres and favorites. Filter by favorites or status (monitored, not monitored, missing tracks) and sort by name, artist, date added, last played, play count or release date. An A to Z strip jumps through long lists sorted by name.
- **Album and artist pages**: play, shuffle, radio and favorite. Download an album's missing songs, and see file types, bitrates and sizes. For music you don't have yet: the full discography, previews, similar artists and album requests (if your account allows them).
- **Search**: your Library first, then everything Aurral can find.
- **Discover**: your flows, and playlists by category to play or save.
- **Now Playing**: seek, repeat, shuffle, favorite and radio, with the queue and synced lyrics beside the player. Move or clear what plays next, and when the remote is left alone the screen dims to just the cover and title (after 30 seconds, or a time you pick in Settings). The song's format shows its bit depth and sample rate, such as FLAC 24/96, and the ⓘ by it turns amber when something lowers the sound quality, and says how to fix it. If the server goes away, the music waits and carries on from the same place when it's back.
- **Activity**: downloads in progress and history.
- **More than one person**: switch between users without signing out (see [below](#more-than-one-person)).
- **Background playback**, controlled by the remote's media keys, the TV's media controls and Google Assistant.
- **Remote control from Pocket and Aurral's web player**: pick the TV as the player, choose what it plays, work its queue, and move music to or from it (see [below](#playing-from-your-phone)).
- **Scrobbling** to ListenBrainz or Koito, and Now Playing shown on the server. A song counts as played after half its length or 4 minutes, whichever comes first, the same as Pocket.
- **Settings**: account and password, stream quality (original, or MP3, AAC or Opus), loudness levelling, autoplay, which rows Home shows, proxy headers, and Library scans for admins.
- **Updates** from inside the app.
- **Your files as they are**: by default each song plays at its own bit depth and sample rate, with no conversion or volume changes by the app. Android or the TV may still convert the sound on its way out.
- **Formats** Android can't play (ALAC, APE, WavPack, DSD and others) are streamed as FLAC when the server offers it.

## Requirements

- An Aurral server recent enough to offer its app API version 2, with setup finished.
- A Google TV or Android TV device running Android 7.0 or later.

## Installing

The app isn't in the Play Store, so you install it yourself ("sideload" it). The newest version is always at:

```
https://github.com/hjman65/Aurral-Google-TV/releases/latest/download/aurral-tv.apk
```

Typing on the TV is easier with the Google TV app on your phone, which works as a keyboard.

### With the Downloader app (no computer needed)

1. **Turn on Developer options.** On the TV, open **Settings → System → About**, scroll to **Android TV OS build**, and press **OK** on it seven times.
2. **Install Downloader** by AFTVnews from the Play Store.
3. **Download the app.** Open Downloader, type the link above in the address box, and press **Go**.
4. **Allow the install.** The first time, the TV says Downloader isn't allowed to install apps. Choose **Settings**, turn on **Downloader**, then press **Back**. On some TVs this is under **Settings → Apps → Security & restrictions → Unknown sources**.
5. **Install**, then open **Aurral TV** from your apps. To pin it to the home screen, hold **OK** on it and choose **Add to favorites**.

### From a computer, with adb

1. Turn on Developer options as above, then turn on **USB debugging** (or **Network debugging**) in **Settings → System → Developer options**.
2. Find the TV's IP address under **Settings → Network & Internet**.
3. With [Android platform-tools](https://developer.android.com/tools/releases/platform-tools) installed, download the APK and run the commands below. When the TV asks to allow debugging, choose **Allow**.

   ```sh
   adb connect <tv-ip>:5555
   adb install -r aurral-tv.apk
   ```

On TVs with **Wireless debugging** instead, choose **Pair device with pairing code** there. Run `adb pair <tv-ip>:<pairing-port>` with the address and code the TV shows, then `adb connect` with the IP address and port listed under Wireless debugging.

### Updating

The app checks for updates when it opens and shows a notice when one is out. To install it, go to **Settings → About** and press **Update to …**. The first time, Android asks you to allow Aurral TV to install apps: allow it, go back, and press the row again. The update keeps your sign-in and settings, and the app only installs updates from this repository that are signed with the same key.

## Signing in

1. Enter the server's address, for example `192.168.1.20:3001`, `aurral.example.com` or a Tailscale name. A path such as `example.com/aurral` works too. Addresses on your own network are tried over `http`, then `https`; anything else uses `https` only, unless you type `http://` yourself.
2. Sign in with your Aurral username and password, or with a pairing code on servers that offer it. Servers that only allow single sign-on need a pairing code.

If a proxy in front of Aurral needs its own headers, such as Cloudflare Access service tokens, add them with **Proxy headers** before connecting.

Your session is kept in the app's private storage and is sent only to your server. It isn't included in backups.

### More than one person

Several people can use the same TV. Add someone with **Switch user → Add another user**, at the bottom of the side menu or in Settings. Everyone stays signed in, so switching back needs no password. When more than one person is signed in, the app asks **Who's listening?** each time it opens, so everyone's plays and scrobbles go to their own account. Going back to the app from the now-playing card doesn't ask, so the music keeps playing.

If you run a separate Aurral server for each Library, choose **Switch user → Add user on another server** and enter the other server's address. Users on every server are listed together, with their server's address, so changing servers is the same as changing users.

## Playing from your phone

1. Open Aurral TV on the TV, signed in as the same user as on your phone.
2. In Pocket, open the output list from the player and choose the TV under your Aurral devices.

What you play in Pocket now plays on the TV, and Pocket's player works the TV: play, pause, skip, seek, shuffle, repeat, Play next, Add to queue and the queue itself. You can also move what's playing from one to the other. Aurral's web player can do the same. While a phone works the TV, Now Playing says which one.

The TV is on the list while the app is open, or while it plays in the background. The volume stays on the TV's own remote.

## Using the remote

- **OK** opens or plays. **Hold OK** on a song, album, artist or queue item for more options, such as Play next, Add to queue, Start radio and Go to artist.
- **Back** goes back; from a top-level page it returns to Home. **Left** from a page's edge opens the menu.
- On Now Playing, select the progress bar and press or hold **Left** or **Right** to find a place in the song, with its time shown above. **OK** jumps there, and **Back** cancels.
- In the lyrics, press **OK** on a line to jump to it. Press **Back** to follow the song again.

## Known limitations

- Requests, flows, playlists and server settings are created and edited in Aurral's web app. The TV app plays them, refreshes flows, saves playlists and requests music.
- English only.

## Development

You need JDK 17 and the Android SDK with platform 37 (Android Studio installs both).

```sh
./gradlew :app:assembleDebug     # debug build, installs alongside the release as com.aurral.tv.debug
./gradlew :app:assembleRelease   # release build
./gradlew :core:test             # tests
```

| Module | What it is |
| --- | --- |
| `core` | Plain Kotlin: the Aurral API client, models, server addresses and play counting. Builds and tests with only a JDK. |
| `app` | The TV app: Jetpack Compose for TV, Media3, Coil and OkHttp. |

Most tests run against a mock server. `LiveServerTest` also runs against a real server if you give it one; use a test account, since it records a play, saves the queue and toggles a favorite:

```sh
AURRAL_TEST_URL=192.168.1.20:3001 AURRAL_TEST_USER=… AURRAL_TEST_PASSWORD=… ./gradlew :core:test
```

To sign a release, create a git-ignored `keystore.properties` in the project root with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it, release builds use your debug key, and can't update a copy signed with another key.

## How this was made

Aurral TV was built with the help of AI (Anthropic's Claude), which wrote most of the code under my direction. I decide what goes in, test every change on a real Google TV before it's released, and review what ships. Automated tests run on every change. If you find a bug, please open an issue.

## License

MIT; see [LICENSE](LICENSE). To report a security problem, see [SECURITY.md](SECURITY.md).

## Credits

Aurral and its logo are by [lklynet](https://github.com/lklynet/aurral) under the MIT License. The app's icon and TV banner are made from that logo. Its licence, and those of the libraries the app uses, are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and in the app under **Settings → About → Licences**.
