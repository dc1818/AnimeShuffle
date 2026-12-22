package com.animeshuffle.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchlistVisitsTest {
    @Test fun onlyUnseenCurrentTitlesCountAcrossVisitsAndRestarts() {
        val prefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("watchlist-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        fun count(saved: String, open: Boolean = false, profile: String = "guest", plans: String? = ""): Int {
            val visits = WatchlistVisits(prefs, profile)
            val snapshot = visits.snapshot(saved.map { it.toString() }.toSet(),
                plans?.map { it.toString() }?.toSet(), open, profile != "guest")
            visits.persist(snapshot)
            return snapshot.count
        }
        assertEquals(0, count("12"))
        assertEquals(2, count("1234"))
        assertEquals(1, count("123"))
        assertEquals(1, count("13"))
        assertEquals(0, count("13", open = true))
        assertEquals(0, count("13"))
        assertEquals(1, count("123"))
        assertEquals(0, count("7", profile = "user", plans = null))
        assertEquals(0, count("7", profile = "user", plans = "78"))
        assertEquals(1, count("79", profile = "user", plans = "789"))
        assertEquals(0, count("7", profile = "user", plans = null, open = true))
        assertEquals(1, count("7", profile = "user", plans = "789"))
        assertEquals(0, count("7", profile = "user", plans = "789", open = true))
        assertEquals(1, count("123"))
        assertEquals(0, count("12345", open = true))
        assertEquals(1, count("123456"))
    }
}
