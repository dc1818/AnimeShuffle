package com.animeshuffle.app

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.animeshuffle.app.data.*
import com.animeshuffle.app.domain.*
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountSyncTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun callbackUsesOriginalSessionAndCanOnlyBeUsedOnce() {
        var linked = false
        val cookie = "__Host-as_session=" + "a".repeat(43)
        val start = "https://myanimelist.net/v1/oauth2/authorize?state=test"
        fun client() = AccountApi(context) { url ->
            object: HttpURLConnection(url) {
                override fun disconnect() {}
                override fun connect() {}
                override fun usingProxy() = false
                override fun getResponseCode(): Int {
                    assertFalse(instanceFollowRedirects)
                    if(url.path.startsWith("/auth/")) {
                        assertEquals(cookie,getRequestProperty("Cookie"))
                        if(url.path=="/auth/callback") linked=true
                        return 302
                    }
                    return 200
                }
                override fun getHeaderField(name:String) = when(name) {
                    "Location" -> if(linked) "/?connected=1" else start
                    "Set-Cookie" -> if(url.path=="/api/session") "$cookie; Secure" else null
                    else -> null
                }
                override fun getInputStream() = (if(linked)
                    """{"account":{"name":"Tester","provider":"mal","id":"17"},"connected":true,"csrf":"two"}"""
                    else """{"csrf":"one"}""").byteInputStream()
            }
        }
        val api=client()
        api.clear()
        try {
            assertEquals(start,api.startMal())
            val restored=client().apply { restore() }
            val base="https://animeshuffle.com/auth/callback?"
            assertFalse(restored.matches(Uri.parse(base+"state=wrong")))
            assertFalse(restored.matches(Uri.parse("https://example.com/auth/callback?state=test")))
            val cancel=Uri.parse(base+"state=test&error=access_denied")
            assertTrue(runCatching { restored.finishMal(cancel) }.exceptionOrNull() is AccountError)
            assertNull(restored.identity())
            assertFalse(restored.matches(cancel))
            restored.startMal()
            val ok=Uri.parse(base+"state=test&code=sample")
            assertEquals(Identity("17","Tester","mal",true),restored.finishMal(ok))
            assertFalse(restored.matches(ok))
            assertEquals(restored.identity(),client().apply { restore() }.identity())
        } finally { api.clear() }
    }

    @Test fun syncRetriesAndPlansNeverReplaceExistingEntries() = runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,LocalDatabase::class.java).build()
        try {
            val repo=ReactionRepository(db)
            val profile=ProfileKey("account:one")
            val guest=repo.guestProfile()
            var conflict=true
            val requests=mutableListOf<Long>()
            val reactions=JSONObject("""{"10":{"anime":{"id":10,"title":"Existing"},"action":"watch","at":1}}""")
            val api=object:CloudClient {
                override fun request(path:String,body:JSONObject?):JSONObject {
                    when(path) {
                        "/api/profile" -> return JSONObject("""{"name":"Tester"}""")
                        "/api/list?offset=0" -> return JSONObject("""{"data":[{"id":10,"title":"Existing","listStatus":{"status":"completed"}}],"nextOffset":1}""")
                        "/api/list?offset=1" -> return JSONObject("""{"data":[{"id":11,"title":"Plan","listStatus":{"status":"plan_to_watch"}}],"nextOffset":null}""")
                        "/api/plan" -> {
                            requests.add(requireNotNull(body).getLong("id"))
                            return JSONObject().put("added",true)
                        }
                        else -> assertEquals("/api/account/state",path)
                    }
                    if(body!=null) {
                        if(conflict) { conflict=false; throw AccountError("Retry",409) }
                        val change=body.getJSONArray("changes").getJSONObject(0)
                        val id=change.getString("id")
                        if(change.isNull("reaction")) reactions.remove(id)
                        else reactions.put(id,change.getJSONObject("reaction"))
                    }
                    return JSONObject().put("revision",if(conflict) 1 else 2).put("reactions",reactions)
                }
            }
            val sync=AccountSync(db,api)
            val anime=AnimeSummary(12,"Saved","TV",12,"finished_airing","",.72f)
            repo.react(guest,anime,Reaction.Bad)
            val receipt=repo.react(profile,anime,Reaction.Watch)
            assertTrue(db.localDao().pending(guest.value).isEmpty())
            assertEquals(1,db.localDao().pending(profile.value).size)
            sync.reconcile(profile.value,listOf(anime))
            assertFalse(conflict)
            assertTrue(db.localDao().pending(profile.value).isEmpty())
            assertEquals("bad",db.localDao().reaction(guest.value,12)?.action)
            assertEquals("watch",db.localDao().reaction(profile.value,10)?.action)
            val library=sync.readList(profile.value)
            assertEquals(11L,library.plans.single().animeId)
            assertTrue(requests.isEmpty())
            assertEquals(1,sync.sendPlans(profile.value,library,setOf(10L,12L)))
            assertEquals(listOf(12L),requests)
            assertTrue(repo.undo(receipt))
            sync.reconcile(profile.value,emptyList())
            assertFalse(reactions.has("12"))
        } finally { db.close() }
    }
}
