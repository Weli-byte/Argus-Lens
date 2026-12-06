package glass.app

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import glass.core.AuditEntry
import glass.core.AuditKind
import glass.core.AuditLog
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** SPEC 6.4/S3: kalıcı denetim kaydı (Room/SQLite). Yalnızca karar özetleri; kare, ses ya da soru metni yok. */
@Entity(tableName = "audit")
data class AuditRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeMs: Long,
    val kind: String,
    val summary: String,
    val decision: String,
    val how: String?,
    val actionType: String?,
    val value: Long?,
) {
    fun toEntry() = AuditEntry(timeMs, AuditKind.valueOf(kind), summary, decision, how, actionType, value)

    companion object {
        fun from(e: AuditEntry) = AuditRow(0, e.timeMs, e.kind.name, e.summary, e.decision, e.how, e.actionType, e.value)
    }
}

@Dao
interface AuditDao {
    @Insert fun insert(row: AuditRow)
    @Query("SELECT * FROM audit ORDER BY timeMs, id") fun all(): List<AuditRow>
    @Query("DELETE FROM audit WHERE timeMs < :cutoff") fun prune(cutoff: Long)
    @Query("DELETE FROM audit") fun clear()
}

@Database(entities = [AuditRow::class], version = 1, exportSchema = false)
abstract class GlassDb : RoomDatabase() {
    abstract fun audit(): AuditDao
}

/**
 * Çekirdeğin `AuditLog`'u: bellekte önbellek + arka planda Room'a yazma. Açılışta eski kayıtlar (son 30 gün) yüklenir,
 * böylece günlük ve "bugün ekran açık süresi" uygulama kapanıp açılınca korunur.
 */
class RoomAuditLog(context: Context, private val retentionMs: Long = 30L * 24 * 3600 * 1000) : AuditLog {
    private val dao = Room.databaseBuilder(context, GlassDb::class.java, "argus_glass.db").build().audit()
    private val io = Executors.newSingleThreadExecutor()
    private val cache = CopyOnWriteArrayList<AuditEntry>()
    @Volatile var loaded = false
        private set

    init {
        io.execute {
            dao.prune(System.currentTimeMillis() - retentionMs)
            val old = dao.all().map { it.toEntry() }
            cache.addAll(0, old)
            loaded = true
        }
    }

    override fun add(entry: AuditEntry) {
        cache.add(entry)
        io.execute { dao.insert(AuditRow.from(entry)) }
    }

    override fun all(): List<AuditEntry> = cache.toList()

    fun clear() {
        cache.clear()
        io.execute { dao.clear() }
    }
}
