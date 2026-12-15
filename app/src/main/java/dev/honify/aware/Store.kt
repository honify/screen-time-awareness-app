package dev.honify.aware

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(primaryKeys = ["time","kind","pkg","activity"], indices = [Index("kind","time")])
data class Entry(val time: Long, val kind: String, val pkg: String = "", val activity: String = "") {
    fun signal() = Signal(time, Kind.valueOf(kind), pkg, activity)
}

@Entity(primaryKeys = ["start","name"], indices = [Index("end"), Index("name","start")])
data class Session(val name: String, val start: Long, val end: Long, val state: String) {
    fun span() = Span(name, start, end, state)
}

@Entity(primaryKeys = ["name","first","last","bucket"])
data class Historical(val name: String, val first: Long, val last: Long, val duration: Long, val bucket: Int)
@Entity
data class Coverage(@PrimaryKey val id: Int = 1, val installed: Long, val first: Long, val synced: Long, val zone: String)
@Entity
data class Gap(@PrimaryKey val first: Long, val last: Long, val reason: String)
data class Ranked(val name: String, val duration: Long, val count: Int)

@Dao
interface Journal {
    @Insert(onConflict = OnConflictStrategy.IGNORE) fun append(rows: List<Entry>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun save(rows: List<Session>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun saveCoverage(row: Coverage)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun gap(row: Gap)
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun archive(rows: List<Historical>)

    @Query("SELECT * FROM Coverage WHERE id = 1") fun coverage(): Coverage?
    @Query("SELECT * FROM Coverage WHERE id = 1") fun changes(): Flow<Coverage?>
    @Query("SELECT * FROM Gap ORDER BY first DESC") fun gaps(): List<Gap>
    @Query("SELECT * FROM Historical ORDER BY first DESC, duration DESC") fun history(): List<Historical>
    @Query("SELECT * FROM Entry WHERE time >= :since ORDER BY time, rowid") fun entries(since: Long): List<Entry>
    @Query("SELECT MAX(time) FROM Entry WHERE kind = 'OFF' AND time < :before") fun boundary(before: Long): Long?
    @Query("DELETE FROM Session WHERE start >= :since") fun clearSuffix(since: Long)
    @Query("SELECT * FROM Session WHERE (end > :a OR start >= :a) AND start < :b AND (:pkg='' OR name=:pkg) ORDER BY start DESC")
    fun period(a: Long, b: Long, pkg: String = ""): List<Session>

    @Query("""SELECT name, SUM(MAX(0, MIN(end,:b)-MAX(start,:a))) AS duration,
           SUM(CASE WHEN start >= :a THEN 1 ELSE 0 END) AS count FROM Session
           WHERE (end > :a OR start >= :a) AND start < :b GROUP BY name ORDER BY duration DESC""")
    fun rank(a: Long, b: Long): List<Ranked>

    @Transaction
    fun rebuild(from: Long, now: Long) {
        val since = boundary(from) ?: 0L
        val rows = reconstruct(entries(since).map { it.signal() }, now)
        clearSuffix(since)
        save(rows.map { Session(it.name, it.start, it.end, it.state) })
    }
}

@Database(entities = [Entry::class, Session::class, Historical::class, Coverage::class, Gap::class], version = 1)
abstract class AwareDb : RoomDatabase() {
    abstract fun journal(): Journal
}
