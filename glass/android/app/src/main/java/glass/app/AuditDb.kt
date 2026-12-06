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
import glass.core.LensMemoryStore
import glass.core.MemoryEntry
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

/** Lens Belleği (SPEC 6.6): yalnızca nesne adı, yer, zaman, "belki". Kare/görüntü yok; telefonda kalır. */
@Entity(tableName = "lens_memory")
data class LensRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val objectName: String,
    val place: String,
    val timeMs: Long,
    val maybe: Boolean,
) {
    fun toEntry() = MemoryEntry(objectName, place, timeMs, maybe)
}

@Dao
interface LensDao {
    @Insert fun insert(row: LensRow)
    @Query("SELECT * FROM lens_memory ORDER BY timeMs") fun all(): List<LensRow>
    @Query("DELETE FROM lens_memory WHERE timeMs < :cutoff") fun deleteOlderThan(cutoff: Long)
    @Query("DELETE FROM lens_memory") fun clear()
}

@Database(entities = [AuditRow::class, LensRow::class], version = 2, exportSchema = false)
abstract class GlassDb : RoomDatabase() {
    abstract fun audit(): AuditDao
    abstract fun lens(): LensDao

    companion object {
        private val V1_TO_V2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS lens_memory (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "objectName TEXT NOT NULL, place TEXT NOT NULL, timeMs INTEGER NOT NULL, maybe INTEGER NOT NULL)"
                )
            }
        }
        @Volatile private var instance: GlassDb? = null
        fun get(context: Context): GlassDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, GlassDb::class.java, "argus_glass.db")
                .addMigrations(V1_TO_V2)
                // Lens Belleği ilk açılışta yüklenir (çekirdek eşzamanlı okur); tablo küçük.
                .allowMainThreadQueries()
                .build().also { instance = it }
        }
    }
}

/** Çekirdeğin `LensMemoryStore`'u: yazma/silme arka planda, okuma açılışta bir kez. */
class RoomLensStore(context: Context) : LensMemoryStore {
    private val dao = GlassDb.get(context).lens()
    private val io = Executors.newSingleThreadExecutor()
    override fun loadAll(): List<MemoryEntry> = dao.all().map { it.toEntry() }
    override fun insert(entry: MemoryEntry) { io.execute { dao.insert(LensRow(0, entry.objectName, entry.place, entry.timeMs, entry.maybe)) } }
    override fun deleteOlderThan(cutoffMs: Long) { io.execute { dao.deleteOlderThan(cutoffMs) } }
    override fun clear() { io.execute { dao.clear() } }
}

/**
 * Çekirdeğin `AuditLog`'u: bellekte önbellek + arka planda Room'a yazma. Açılışta eski kayıtlar (son 30 gün) yüklenir,
 * böylece günlük ve "bugün ekran açık süresi" uygulama kapanıp açılınca korunur.
 */
class RoomAuditLog(context: Context, private val retentionMs: Long = 30L * 24 * 3600 * 1000) : AuditLog {
    private val dao = GlassDb.get(context).audit()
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
