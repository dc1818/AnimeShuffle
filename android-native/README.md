# Anime Shuffle native Android preview

This Android Studio / Kotlin / Jetpack Compose project uses the original mobile website's artwork, icons, compact navigation and reaction colors. The launcher is `MainActivity`; reactions, skips and cached public catalog pages use Room.

## Build and run

Use Android SDK 36 and JDK 17 or later. From this directory on Windows:

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleLiveDebug
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:lintLiveDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

| Variant | Package | Content |
| --- | --- | --- |
| debug | com.animeshuffle.app.debug | Eight synthetic offline titles |
| liveDebug | com.animeshuffle.app.live | Public Anime Shuffle catalog, title details and cover artwork |

The preview variants have independent local storage and debug signing. The live preview supports the original four swipe directions, reaction buttons, Skip and Undo, a local Watchlist and version 1 Watchlist JSON import/export.

The live catalog uses the public popular endpoint and initial content exclusions. Native account and MAL connections, full ranking and candidate selection, settings/preferences, trailer playback and release signing remain implementation milestones.
