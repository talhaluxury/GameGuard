package com.gameguard

import android.app.Application
import android.content.*
import androidx.room.*
import androidx.room.Entity
import java.util.concurrent.Executors

/** Records are never deleted: unblocking only sets blocked=false. */
@Entity(tableName = "apps")
data class BlockedApp(@PrimaryKey val pkg: String, val name: String, val blocked: Boolean)

@Dao
interface AppDao {
    @Query("SELECT * FROM apps") fun all(): List<BlockedApp>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun save(apps: List<BlockedApp>)
}

@Database(entities = [BlockedApp::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() { abstract fun apps(): AppDao }

/** Room is the durable record; the "blocked" preference is the fast cache the service reads. */
object Store {
    private val io = Executors.newSingleThreadExecutor()
    private var db: Db? = null

    fun sync(c: Context, then: () -> Unit = {}) = io.execute {
        val p = c.prefs()
        try {
            val dao = (db ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "guard.db").build().also { db = it }).apps()
            val old = dao.all().associateBy { it.pkg }
            if (!p.contains("blocked")) {
                p.edit().putStringSet("blocked", old.values.filter { it.blocked }.map { it.pkg }.toSet()).commit()
            } else {
                val blocked = p.blocked()
                dao.save((blocked + old.keys).map { pkg ->
                    val name = runCatching {
                        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
                    }.getOrNull()
                    BlockedApp(pkg, name ?: old[pkg]?.name ?: pkg, pkg in blocked)
                })
            }
            p.edit().putString("db", "Saved").apply()
        } catch (e: Exception) {
            p.edit().putString("db", "Error").apply()
        }
        then()
    }
}

class GuardApp : Application() {
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == "blocked") Store.sync(this) }
    override fun onCreate() {
        super.onCreate()
        prefs().registerOnSharedPreferenceChangeListener(listener)
        Store.sync(this)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED) return
        val result = goAsync()
        Store.sync(c) { result.finish() }
    }
}
