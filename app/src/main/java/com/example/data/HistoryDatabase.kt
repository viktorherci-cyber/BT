package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "report_history")
data class ReportHistoryEntity(
    @PrimaryKey val queueId: String,
    val nick: String,
    val playerId: Int,
    val text: String,
    val status: String,
    val lastCommand: String?,
    val timestampMs: Long
)

@Dao
interface ReportHistoryDao {
    @Query("SELECT * FROM report_history ORDER BY timestampMs DESC LIMIT 200")
    fun observeHistory(): Flow<List<ReportHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ReportHistoryEntity)

    @Query("DELETE FROM report_history")
    suspend fun clearAll()
}

@Database(
    entities = [ReportHistoryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class BaranDatabase : RoomDatabase() {
    abstract fun reportHistoryDao(): ReportHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: BaranDatabase? = null

        fun getInstance(context: Context): BaranDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    BaranDatabase::class.java,
                    "baran_tools.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
