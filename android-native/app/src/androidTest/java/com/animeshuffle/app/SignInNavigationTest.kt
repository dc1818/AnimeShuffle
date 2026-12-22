package com.animeshuffle.app

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.animeshuffle.app.data.*
import java.net.HttpURLConnection
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SignInNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlySuccessfulInteractiveSyncDismissesSettings() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, LocalDatabase::class.java).build()
        var linked = false
        val api = AccountApi(context) { url ->
            object : HttpURLConnection(url) {
                override fun disconnect() {}
                override fun connect() {}
                override fun usingProxy() = false
                override fun getResponseCode(): Int {
                    if (url.path == "/auth/callback") linked = true
                    return if (url.path.startsWith("/auth/")) 302 else 200
                }
                override fun getHeaderField(name: String) = when {
                    name != "Location" -> null
                    url.path == "/auth/start" -> "https://myanimelist.net/v1/oauth2/authorize?state=test"
                    else -> "/?connected=1"
                }
                override fun getInputStream() = when (url.path) {
                    "/api/session" -> if (linked)
                        """{"account":{"name":"Sky","provider":"mal","id":"7"},"connected":true,"csrf":"two"}"""
                        else """{"csrf":"one"}"""
                    "/api/account/state" -> """{"revision":1,"reactions":{}}"""
                    "/api/profile" -> """{"name":"Sky"}"""
                    "/api/list" -> """{"data":[{"id":42,"title":"Example","listStatus":{"status":"plan_to_watch"}}]}"""
                    else -> error("Unexpected route")
                }.byteInputStream()
            }
        }
        api.clear()
        try {
            val vm = compose.runOnUiThread {
                ShuffleViewModel(ReactionRepository(database), PublicCatalog(database.localDao()),
                    api, AccountSync(database,api), accountsEnabled = true)
            }
            compose.setContent { AnimeShuffleTheme { AnimeShuffleApp(vm) } }
            compose.waitUntil(5000) { vm.state.value.ready }
            compose.onNodeWithTag("settings").performClick()
            val base = "https://animeshuffle.com/auth/callback?state=test&"
            api.startMal()
            compose.runOnIdle { vm.callback(Uri.parse(base+"error=access_denied")) }
            compose.waitUntil(5000) { !vm.state.value.syncing }
            compose.onNodeWithTag("settings").assertIsSelected()
            api.startMal()
            compose.runOnIdle { vm.callback(Uri.parse(base+"code=example")) }
            compose.waitUntil(5000) { vm.state.value.mal.name == "Sky" && !vm.state.value.syncing }
            compose.onNodeWithTag("discover").assertIsSelected()
            assertEquals(42L,vm.state.value.watchlist.single().animeId)
            compose.onNodeWithTag("settings").performClick()
            compose.runOnIdle { vm.syncNow() }
            compose.waitUntil(5000) { !vm.state.value.syncing }
            compose.onNodeWithTag("settings").assertIsSelected()
        } finally {
            api.clear()
            database.close()
        }
    }
}
