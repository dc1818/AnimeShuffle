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
    internal val api by lazy { com.animeshuffle.app.data.AccountApi(this) }
    internal val cloud by lazy { com.animeshuffle.app.data.AccountSync(database,api) }
    val repository by lazy { ReactionRepository(database) }
    val catalog by lazy { PublicCatalog(database.localDao()) }
}
