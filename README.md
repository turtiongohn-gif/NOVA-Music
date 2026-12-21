# NOVA Music

NOVA Music is an Android music player prototype built with Kotlin, Jetpack Compose and AndroidX Media3.

## Implemented in this starter

- Dark NOVA interface with home, search and library tabs.
- Device audio discovery using Android MediaStore.
- Runtime audio permission handling (Android 13+ and older versions).
- Local playback, pause/resume, next track and seek slider using ExoPlayer.
- Search by title or artist.
- Favorite toggles and basic in-memory playlist creation.

## Current limitations

This is an early prototype. Favorites and playlists currently live only in app memory and reset when the app process is restarted. The player is not yet a foreground media service, so persistent background playback/notification controls are a future task. No YouTube or Spotify streaming is included; those services require their own permitted APIs and authentication.

## Build

Open in Android Studio with JDK 17 and Android SDK 35, then run the `:app` module. A GitHub Actions workflow builds a debug APK on pushes to `main` and on manual dispatch, then uploads it as an artifact.
