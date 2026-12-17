package io.github.sms2ntfy.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.text.DateFormat
import java.util.Date

@Entity
data class Settings(
    @PrimaryKey val id: Int = 1,
    @Embedded val topics: Topics = Topics(),
    val enabled: Boolean = false,
    val showCarrier: Boolean = false,
    val status: String = ""
)

@Entity(indices = [Index("slot", "id")])
data class Pending(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val slot: Int,
    val topic: String,
    val body: String
)

data class Dashboard(@Embedded val settings: Settings, val pendingCount: Int)

@Dao
abstract class SmsDao {
    @Query("SELECT *, (SELECT COUNT(*) FROM Pending) AS pendingCount FROM Settings WHERE id = 1")
    abstract fun observe(): Flow<Dashboard?>

    @Query("SELECT * FROM Settings WHERE id = 1")
    abstract suspend fun settings(): Settings?

    @Upsert
    protected abstract suspend fun save(settings: Settings)

    @Query("UPDATE Settings SET enabled = :enabled WHERE id = 1")
    abstract suspend fun setEnabled(enabled: Boolean)

    @Query("UPDATE Settings SET showCarrier = :show WHERE id = 1")
    abstract suspend fun setShowCarrier(show: Boolean)

    @Query("UPDATE Settings SET status = :status WHERE id = 1")
    protected abstract suspend fun setStatus(status: String)

    suspend fun report(message: String) {
        setStatus("${DateFormat.getDateTimeInstance().format(Date())}\n$message")
    }

    @Query("SELECT DISTINCT slot FROM Pending")
    abstract suspend fun pendingSlots(): List<Int>

    @Query("SELECT * FROM Pending ORDER BY id LIMIT 50")
    abstract suspend fun preview(): List<Pending>

    @Query("SELECT * FROM Pending WHERE slot = :slot ORDER BY id LIMIT 1")
    abstract suspend fun oldest(slot: Int): Pending?

    @Insert
    protected abstract suspend fun insert(parts: List<Pending>)

    @Query("DELETE FROM Pending WHERE id = :id")
    abstract suspend fun delivered(id: Long): Int

    @Query("DELETE FROM Pending WHERE slot = :slot")
    protected abstract suspend fun discard(slot: Int)

    @Query("DELETE FROM Pending")
    protected abstract suspend fun clearQueue()

    @Transaction
    open suspend fun reset() {
        clearQueue()
        save(Settings())
    }

    // Never reroute a queued SMS after an edit. Prompt before dropping affected messages.
    @Transaction
    open suspend fun saveTopics(topics: Topics, discardChanged: Boolean = false): Boolean {
        require(topics.configured)
        require(listOf(topics.sim1, topics.sim2).all { it.isEmpty() || Topics.valid(it) })
        val previous = settings() ?: Settings()
        val changed = pendingSlots().filter { previous.topics.forSlot(it) != topics.forSlot(it) }
        if (changed.isNotEmpty() && !discardChanged) return false
        for (slot in changed) discard(slot)
        save(previous.copy(topics = topics))
        return true
    }

    @Transaction
    open suspend fun enqueue(slot: Int, body: String): Boolean {
        val current = settings()?.takeIf { it.enabled } ?: return false
        val topic = current.topics.forSlot(slot)
        if (topic == null) {
            report(if (slot == UNKNOWN_SLOT) "Skipped SMS. Could not identify the receiving SIM."
                   else "Skipped SMS. No topic for ${simLabel(slot)}.")
            return false
        }
        insert(Ntfy.parts(body).map { Pending(slot = slot, topic = topic, body = it) })
        report("${simLabel(slot)} • Queued for delivery")
        return true
    }
}

@Database(entities = [Settings::class, Pending::class], version = 1, exportSchema = false)
abstract class SmsDatabase : RoomDatabase() {
    abstract fun dao(): SmsDao

    companion object {
        @Volatile private var instance: SmsDatabase? = null

        fun dao(context: Context): SmsDao = (instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, SmsDatabase::class.java, "sms.db"
            ).build().also { instance = it }
        }).dao()
    }
}
