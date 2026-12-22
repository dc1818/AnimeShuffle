package com.animeshuffle.app.data

import androidx.room.Dao
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "profiles")
data class ProfileRow(
    @androidx.room.PrimaryKey val profileKey: String,
)

@Entity(tableName = "reactions", primaryKeys = ["profileKey", "animeId"])
data class ReactionRow(
    val profileKey: String,
    val animeId: Long,
    val action: String,
    val selectedAt: Long,
    val title: String,
    val format: String,
    val episodes: Int,
    val status: String,
)

@Entity(tableName = "skips", primaryKeys = ["profileKey", "animeId"])
data class SkipRow(val profileKey: String, val animeId: Long, val until: Long)

@Entity(tableName = "cloud_edits", primaryKeys = ["profileKey", "animeId"])
data class CloudEdit(val profileKey: String, val animeId: Long, val stamp: String)

@Entity(tableName = "catalog_pages")
data class CatalogPage(
    @androidx.room.PrimaryKey val offset: Int,
    val payload: String,
    val nextOffset: Int?,
)

@Dao
interface LocalDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun queue(edit: CloudEdit)

    @Query("SELECT * FROM cloud_edits WHERE profileKey=:key LIMIT 50")
    suspend fun pending(key: String): List<CloudEdit>

    @Query("DELETE FROM cloud_edits WHERE profileKey=:key AND animeId=:id AND stamp=:stamp")
    suspend fun acknowledge(key: String, id: Long, stamp: String)

    @Query("DELETE FROM reactions WHERE profileKey=:key")
    suspend fun clearRows(key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceRows(rows: List<ReactionRow>)

    @Query("SELECT * FROM profiles LIMIT 1")
    suspend fun profile(): ProfileRow?

    @Insert
    suspend fun insertProfile(profile: ProfileRow)

    @Query("SELECT * FROM reactions WHERE profileKey = :profileKey ORDER BY selectedAt DESC, animeId ASC")
    fun observeReactions(profileKey: String): Flow<List<ReactionRow>>

    @Query("SELECT * FROM reactions WHERE profileKey = :profileKey AND animeId = :animeId")
    suspend fun reaction(profileKey: String, animeId: Long): ReactionRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(reaction: ReactionRow)

    @Query("DELETE FROM reactions WHERE profileKey = :profileKey AND animeId = :animeId")
    suspend fun delete(profileKey: String, animeId: Long)

    @Query("SELECT * FROM skips WHERE profileKey = :profileKey")
    suspend fun skips(profileKey: String): List<SkipRow>

    @Query("SELECT * FROM skips WHERE profileKey = :profileKey AND animeId = :animeId")
    suspend fun skipFor(profileKey: String, animeId: Long): SkipRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun skip(row: SkipRow)

    @Query("DELETE FROM skips WHERE profileKey = :profileKey AND animeId = :animeId")
    suspend fun removeSkip(profileKey: String, animeId: Long)

    @Query("DELETE FROM skips WHERE until <= :now")
    suspend fun expireSkips(now: Long)

    @Query("SELECT * FROM catalog_pages ORDER BY offset")
    suspend fun catalogPages(): List<CatalogPage>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun cachePage(page: CatalogPage)
}

@Database(
    entities = [ProfileRow::class, ReactionRow::class, SkipRow::class, CatalogPage::class, CloudEdit::class],
    version = 3, exportSchema = true, autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class LocalDatabase : RoomDatabase() {
    abstract fun localDao(): LocalDao
}
