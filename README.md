# Aurral for Google TV

A native Android TV and Google TV app for [Aurral](https://github.com/lklynet/aurral), the self-hosted music server. It plays your Aurral Library, flows and playlists on the TV and is driven entirely by the remote.

It is a companion to [Aurral Pocket](https://github.com/dylfrancis/aurral-pocket), the phone app, and follows the same rules: the same plays are recorded, favorites stay in sync, and both read and write the same saved play queue.

## Features

- **Home**: resume the queue saved by any device, Your Radio, Shuffle Library, recently played and recently added albums, Made for you, your flows and playlists, recommended artists, and playlists to explore.
- **Library**: albums, artists, songs, genres and favorites, with sorting, in grids that load as you scroll.
- **Album and artist pages**: play, shuffle, radio and favorite. For music that isn't in your Library you get the full discography, popular-song previews and similar artists, and you can request an album (if your account is allowed).
- **Search**: your Library first, then everything Aurral's metadata service can find.
- **Playlists**: flows (you can refresh one now), static playlists, and Browse playlists, which you can save to your Library.
- **Now Playing**: full-screen player with a progress bar you can seek, synced lyrics, an editable queue, repeat, shuffle-up-next and radio from the current song.
- **Activity**: downloads in progress and history, refreshed every 10 seconds.
- **Background playback** through a Media3 `MediaSession`, so the TV's system media controls, Google Assistant transport commands and the remote's media keys all work.
- **Settings** like Pocket's, for what applies on a TV:
  - **Account**: your role and permissions, and changing your password.
  - **Listening**: connect ListenBrainz or Koito for scrobbling, and set the listening history Aurral uses for recommendations.
  - **Playback**: Autoplay (similar music from your Library when the queue runs out), stream quality (original, or MP3, AAC or Opus at a chosen bitrate on servers that convert), loudness levelling, and keeping the screen on while lyrics show.
  - **Home screen**: which Discover rows Home shows, shared with the web app and Pocket.
  - **Server**: Library scans (admins), and proxy headers.
- **Play reporting** like Pocket: a song counts as played after half its length or 4 minutes, whichever comes first, as source `google-tv`. Now Playing is shown on the server.
- **Format fallback**: ALAC, APE, WavPack, DSD and other formats Android can't decode are streamed as FLAC copies when the server offers them.

## Requirements

- An Aurral server new enough to serve the app contract v2 (`GET /api/health/bootstrap` reports `api.version: 2`), with onboarding finished.
- An Android TV or Google TV device running Android 7.0 (API 24) or later.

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

Without this file, a release build is signed with the debug key, which is fine for sideloading but not for the Play Store.

## Signing in

1. Enter the server's address, for example `192.168.1.20:3001`, `aurral.example.com` or a Tailscale name. Addresses on your network are tried over `http` first; anything else is tried over `https` first. A reverse-proxy path such as `example.com/aurral` works too.
2. Sign in with your Aurral username and password. Typing is easier with the Google TV app on your phone, which acts as a keyboard.
3. On servers with pairing turned on, you can enter a pairing code instead. Pairing is also the way to sign in to servers that only allow single sign-on (OIDC).

If a proxy in front of Aurral needs its own headers, such as Cloudflare Access service tokens, add them with **Proxy headers** before connecting. They go only to that server, and never follow a redirect to another host.

The session token is sent only to the server you signed in to. The app keeps it in its private storage.

## Using the remote

- **OK** opens or plays. **Hold OK** on a song, album, artist or queue item for more: Play next, Add to queue, Start radio, favorites, Go to album or artist, and Add to Library.
- **Back** goes back. From a top-level page, Back returns to Home. **Left** from a page's edge opens the menu.
- On Now Playing, select the progress bar, then press **Left** or **Right** to skip 10 seconds.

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

## Credits

Aurral and its logo are by [lklynet](https://github.com/lklynet/aurral) under the MIT License. The launcher icon and TV banner are made from that logo. This is an unofficial client and isn't endorsed by the Aurral project.
