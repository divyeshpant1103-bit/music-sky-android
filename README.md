# Music Sky for Android

A native Kotlin port of the Spotify music constellation wallpaper (`Wallpaper.swift`) and mini sky (`Sky.swift`) from **Desktop Buddy**.

## What's Included
- **Live Wallpaper (`ConstellationWallpaperService.kt`)**
  - Exact visual port: night sky gradient (`#0A0B1E` -> `#1A1540`), 260 background stars, soft cluster clouds, quadratic curved links, circular album-cover stars, green playing rings, 14-dot shooting star animation, 14-day fade for older artists, and floating now-playing pill.
  - **Keep your current wallpaper:** Tap *Choose Your Wallpaper Photo* in the app to draw the animated constellation directly over your existing photo (with an adjustable dark tint slider).
  - Battery-friendly: pauses when hidden (`onVisibilityChanged(false)`), throttles to 10 FPS idle drift / 30 FPS shooting star, and pauses motion during Android Power Saver mode.
- **Transparent Home Screen Widget (`MiniSkyWidgetProvider.kt`)**
  - Leaves your Home & Lock screen wallpapers 100% untouched.
  - Shows your current (or most-played) artist and up to 3 linked stars, with dashed green line for the latest jump.
  - Tap the widget to open the interactive full Music Sky.
- **Interactive Full Sky (`SkyActivity.kt` + `SkyCanvasView.kt`)**
  - Force-directed constellation view ported from `SkyView`.
  - Tap 1 star to inspect its Album -> Song (play count) tree; tap 2 stars to highlight the shortest BFS path in gold (`#FFD700`).
- **Mac `sky.json` Import / Export**
  - Bring your existing Mac history from `~/Library/Application Support/DesktopBuddy/sky.json`.
  - Handles Swift `JSONEncoder` dates (seconds since Jan 1, 2001) as well as Unix timestamps.

## Build & Install (Mac + Android Phone)
1. Unzip this folder.
2. Open **Android Studio** -> **Open** -> select the `MusicSkyAndroid` folder.
   - Android Studio will generate/sync the Gradle wrapper and download Gradle 9.6.0 (AGP 9.5.3 with built-in Kotlin; requires JDK 17+).
   - If you only have SDK 37 (or SDK 35) installed, update `compileSdk` and `targetSdk` in `app/build.gradle.kts` to match.
   - If you are running an older Android Studio version that does not support AGP 9.5, use Android Studio's Gradle upgrade prompt or lower the AGP version in `build.gradle.kts` and Gradle version in `gradle/wrapper/gradle-wrapper.properties`.
3. On your phone:
   - Enable **Developer options** (*Settings -> About phone -> Software information -> tap Build number 7 times*).
   - Enable **USB debugging**.
   - On Samsung One UI devices, if installing an APK directly is blocked, check **Auto Blocker** in *Settings -> Security and privacy*.
4. Plug your phone into your Mac and press **Run (▶)** in Android Studio.

## Setup Inside the App
1. Tap **Enable Spotify Access** and turn on **Music Sky**.
   - *If the toggle is greyed out (Android 13+ sideloaded restriction):* open *Settings -> Apps -> Music Sky -> top-right three dots (⋮) -> Allow restricted settings*, then try Notification Access again.
2. Pick whichever mode you prefer:
   - **Live Wallpaper:** optionally tap *Choose Your Wallpaper Photo*, adjust the dark tint slider, then tap **Set Live Wallpaper**.
   - **Transparent Widget (no wallpaper change):** tap **Add MiniSky Widget** (or long-press your Home Screen -> *Widgets -> Music Sky*).
3. Play a song on Spotify — your first star lights up automatically!

## Project Files
| File | Mac Equivalent | Role |
|---|---|---|
| `SkyStore.kt` | `SkyData`, `Star`, `Link`, `Day` | Thread-safe graph, album-song tree, BFS, cluster colors, atomic `sky.json` & cover cache |
| `SpotifyListener.kt` | AppleScript polling | `NotificationListenerService` + `MediaSessionManager` real-time Spotify listener |
| `DrawHelpers.kt` | `coverStar`, `shootingStar` | Shared procedural Canvas drawing helpers |
| `ConstellationWallpaperService.kt` | `WallView` | Live wallpaper engine (gradient or custom photo + animated sky) |
| `MiniSkyWidgetProvider.kt` | `MiniSky` | Transparent Home Screen widget |
| `SkyCanvasView.kt` + `SkyActivity.kt` | `SkyView` | Interactive force-directed constellation, album tree, BFS shortest path |
| `MainActivity.kt` | Right-click menu | Permissions, photo picker, tint slider, widget pinner, import/export/reset |
