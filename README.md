# NOVA Music

NOVA Music is an Android music-player prototype built with Kotlin, Jetpack Compose and AndroidX Media3.

## Current features

- NOVA dark interface with Home, Search and Library tabs.
- Reads audio tracks from the device after the user grants audio access.
- Imports audio files through Android's system file picker; selected URI access is persisted when Android permits it.
- Plays local audio through ExoPlayer hosted by a Media3 playback service.
- Playback can continue outside the screen; the MediaSession service provides Android media-session integration.
- Play/pause, next track, seek bar, search by title/artist, favorite toggles and in-memory playlists.
- YouTube and Yandex Music search shortcuts open those services; they do not stream those services inside NOVA.

## Known limitations

- Favorites and playlists are currently stored only in app memory and reset when the app process is restarted.
- Online service playback is not integrated. NOVA currently plays local audio files only.
- Test the generated APK on a real device before treating background playback and notification controls as verified.

## Build

Open in Android Studio with JDK 17 and Android SDK 35, then run the `:app` module. GitHub Actions builds a debug APK on pushes to `main` and on manual dispatch, then uploads it as an artifact.