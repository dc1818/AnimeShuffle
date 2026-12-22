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

In 0.5.0, Discover has a full-width reaction bar with separate outlined Undo and Skip buttons beneath the four reactions. Settings is the last bottom tab. Tap Trailer to see links that open externally in YouTube or the default browser.

Swipe anywhere between the header and bottom navigation, including over a button. Left records Good, right records Bad, up saves to Watchlist and down records Won’t watch. A directional drag of 16 dp previews the choice. Release to confirm once the drag reaches 20% of the available width, clamped to 64–88 dp. The same distance applies vertically. Slide back below that distance to cancel. Settings can turn swiping off.

On first use the guide demonstrates all four directions and disappears automatically. Tap Swipe guide to replay it. A tap dismisses the animation, and a swipe can record a reaction immediately. Android 12 and later blur and dim the full app behind the guide. Earlier versions use a darker overlay.

The live Watchlist supports search by original or English title, format filtering, ordering by best match, date saved, title, runtime, score or episode count, and JSON transfer. Export includes every saved title even when filters are active. Imported entries outside the cached catalog have limited metadata. The details dialog loads synopsis, attributes, trailers and images from the public service.

The live catalog uses the public popular endpoint and initial content exclusions. Settings includes a local guest profile and genre and theme preferences. After 50 reactions, For you ranks eligible cached titles using shared interests and signed reaction weights. This local ranking differs from the website model. Account and MyAnimeList connections, broader viewing preferences and embedded playback remain open. The release bundle uses package `com.animeshuffle.app` and version code 6. Sign it outside the repository with the existing upload key.
