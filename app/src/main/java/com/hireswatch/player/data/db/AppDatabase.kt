package com.hireswatch.player.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.hireswatch.player.data.model.Playlist
import com.hireswatch.player.data.model.PlaylistTrackCrossRef
import com.hireswatch.player.data.model.Track
import com.hireswatch.player.data.model.TrackSource
import kotlinx.coroutines.flow.Flow

class Converters {
    @TypeConverter
    fun fromSource(source: TrackSource): String = source.name

    @TypeConverter
    fun toSource(value: String): TrackSource = runCatching { TrackSource.valueOf(value) }.getOrDefault(TrackSource.LOCAL)
}

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY addedAtMs DESC")
    fun observeAll(): Flow<List<Track>>

    @Query("SELECT * FROM tracks ORDER BY addedAtMs DESC")
    suspend fun getAll(): List<Track>

    @Query("SELECT * FROM tracks WHERE source = :source ORDER BY addedAtMs DESC")
    suspend fun getBySource(source: TrackSource): List<Track>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): Track?

    @Query("SELECT * FROM tracks WHERE loudnessLufs IS NULL AND (uri LIKE 'content://%' OR uri LIKE 'file://%' OR matchedLocalUri IS NOT NULL)")
    suspend fun getUnanalyzedLocalTracks(): List<Track>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(track: Track)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tracks: List<Track>)

    @Query("UPDATE tracks SET loudnessLufs = :lufs, truePeak = :peak, replayGainDb = :rgDb, sampleRateHz = CASE WHEN :sr > 0 THEN :sr ELSE sampleRateHz END, bitDepth = CASE WHEN :bitDepth > 0 THEN :bitDepth ELSE bitDepth END WHERE id = :id")
    suspend fun updateLoudness(id: String, lufs: Float, peak: Float, rgDb: Float?, sr: Int, bitDepth: Int)

    @Query("UPDATE tracks SET matchedLocalUri = :localUri, isLossless = :isLossless, codecFormat = :codec WHERE id = :id")
    suspend fun updateLocalMatch(id: String, localUri: String, isLossless: Boolean, codec: String)

    @Query("DELETE FROM tracks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM tracks WHERE source = :source")
    suspend fun deleteBySource(source: TrackSource)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<Playlist>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(playlist: Playlist)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCrossRefs(refs: List<PlaylistTrackCrossRef>)

    @Query("SELECT t.* FROM tracks t INNER JOIN playlist_tracks pt ON t.id = pt.trackId WHERE pt.playlistId = :playlistId ORDER BY pt.position ASC")
    suspend fun getTracksForPlaylist(playlistId: String): List<Track>
}

@Database(
    entities = [Track::class, Playlist::class, PlaylistTrackCrossRef::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "hires_watch.db"
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
        }
    }
}
