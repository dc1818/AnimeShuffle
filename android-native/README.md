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

In 0.8.1, Discover has a full-width reaction bar with separate outlined Undo and Skip buttons beneath the four reactions. Settings is the last bottom tab. The signed-in name and initials appear beside the app name, and the reaction count appears on the artwork. Watch trailer plays the first available trailer on the card. Back to cover stops playback. More details → Trailers opens the full selection. Only the embedded YouTube player uses a WebView. External playback is optional.

Swipe between the header and bottom navigation, including over a button or the playing video. The bottom 76 dp of the active player are reserved for seeking. Button taps confirm once for half a second on the original card. For you shows this feedback only on the selected recommendation. Swipes show only the pre-release preview. Left records Good, right records Bad, up saves to Watchlist and down records Won’t watch. The artwork, details, reaction buttons, Undo and Skip move together. Horizontal drags tilt the panel by one degree per 20 dp up to 10 degrees. The choice and Release to confirm appear at 72 dp when the dominant axis is at least 1.25 times the other axis. Pull back below the threshold to clear the prompt and release to cancel. A canceled panel returns in 180 ms. A confirmed panel exits in 160 ms. Settings can turn swiping off.

On first use the guide demonstrates all four directions and disappears automatically. Tap Swipe guide to replay it. A tap dismisses the animation, and a swipe can record a reaction immediately. Android 12 and later blur and dim the full app behind the guide. Earlier versions use a darker overlay.

The live Watchlist supports search by original or English title, format filtering, ordering by best match, date saved, title, runtime, score or episode count, and JSON transfer. Export includes every saved title even when filters are active. Imported entries outside the cached catalog have limited metadata. The details dialog loads synopsis, attributes, trailers and images from the public service.

The live catalog uses the public popular endpoint and initial content exclusions. Settings includes a local guest profile and genre and theme preferences. After 50 reactions, For you ranks eligible cached titles using shared interests and signed reaction weights. This local ranking differs from the website model. Broader viewing preferences remain open.

## Accounts and MyAnimeList

Open Settings and choose Account & MyAnimeList. Use Sign in with MyAnimeList for a direct login. To link a username account, sign in to Anime Shuffle first and choose Connect MyAnimeList. The system browser opens the provider consent screen. The app checks the return state and submits the code to the existing Anime Shuffle server with the original session. Only the server exchanges provider credentials. The Android Keystore protects the local session.

Reactions and saves use the website account. Pending edits are stored in Room and retried on sync. Guest data stays separate until Copy guest choices is confirmed. Sync now also refreshes the linked library. Watchlist includes Plan to Watch titles. Send missing saves requires confirmation and skips existing entries. Local interests stay on the device. Website favorite genres contribute to ranking.

## Internal testing

The release bundle uses package `com.animeshuffle.app` and version code 10. Sign it outside the repository with the existing upload key. Install through Google Play internal testing to exercise the verified HTTPS return link at `https://animeshuffle.com/auth/callback`. The preview package names do not match the website association. If the browser stays open after authorization, enable supported links for Anime Shuffle and start the sign-in flow again.

Verify both direct login and account linking on a Play-installed build. Compare reactions and plans with the website, check that a canceled login leaves guest choices intact, and verify that sign-out returns to the guest profile.
