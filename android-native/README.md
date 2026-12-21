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

## Mobile layout and controls

The 0.3.0 preview uses a compact card on short screens and wraps navigation at larger font scales. Swipe anywhere in the artwork area. Left records Good, right records Bad, up saves to Watchlist and down records Won’t watch. Settings can turn swiping off. Tap the artwork to see trailer links. These open externally in YouTube or the default browser.

The live Watchlist supports search by original or English title, format filtering, ordering by date saved, title or episode count, and JSON transfer. Export includes every saved title even when filters are active. Imported entries outside the cached catalog have limited metadata. The details dialog loads synopsis, attributes, trailers and images from the public service.

The live catalog uses the public popular endpoint and initial content exclusions. Account and MyAnimeList connections, personalized ranking, broader viewing preferences, embedded playback and release signing remain open.
