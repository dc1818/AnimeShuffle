package com.animeshuffle.app

import android.app.Application
import androidx.room.Room
import com.animeshuffle.app.data.LocalDatabase
import com.animeshuffle.app.data.ReactionRepository
import com.animeshuffle.app.data.PublicCatalog

class AnimeShuffleApplication : Application() {
    private val database by lazy {
        Room.databaseBuilder(this, LocalDatabase::class.java, "anime-shuffle.db").build()
    }
    val repository by lazy { ReactionRepository(database) }
    val catalog by lazy { PublicCatalog(database.localDao()) }
}
