package com.widgetai.app.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import com.widgetai.app.runtime.WidgetEngine
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "widgets")
data class SavedWidget(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    /** JavaScript, or V1 JSON in designs saved before 0.5. The column keeps its old name so no saved design has to be migrated. */
    @ColumnInfo(name = "specJson") val code: String,
    val prompt: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Dao
internal interface WidgetDao {
    @Query("SELECT * FROM widgets ORDER BY updatedAt DESC, id DESC")
    fun observeAll(): Flow<List<SavedWidget>>

    @Query("SELECT * FROM widgets WHERE id = :id")
    fun observe(id: Long): Flow<SavedWidget?>

    @Query("SELECT * FROM widgets WHERE id = :id")
    suspend fun get(id: Long): SavedWidget?

    @Insert
    suspend fun insert(widget: SavedWidget): Long

    @Query("""UPDATE widgets SET title = :title, specJson = :code,
        prompt = COALESCE(:prompt, prompt), updatedAt = MAX(updatedAt, :updatedAt) WHERE id = :id""")
    suspend fun update(id: Long, title: String, code: String, prompt: String?, updatedAt: Long): Int

    @Query("DELETE FROM widgets WHERE id = :id")
    suspend fun delete(id: Long): Int
}

@Database(entities = [SavedWidget::class], version = 1, exportSchema = true)
internal abstract class WidgetDatabase : RoomDatabase() {
    abstract fun widgetDao(): WidgetDao
}

class WidgetRepository private constructor(private val database: WidgetDatabase) {
    private val dao = database.widgetDao()
    val widgets: Flow<List<SavedWidget>> = dao.observeAll()

    fun observe(id: Long): Flow<SavedWidget?> = dao.observe(id)

    suspend fun get(id: Long): SavedWidget? = dao.get(id)

    suspend fun create(title: String, code: String, prompt: String = ""): Long {
        val name = validate(title, code, prompt)
        val now = System.currentTimeMillis()
        return dao.insert(SavedWidget(title = name, code = code, prompt = prompt, createdAt = now, updatedAt = now))
    }

    /** Null prompt preserves the stored prompt. Pass an empty string to clear it. */
    suspend fun update(id: Long, title: String, code: String, prompt: String? = null): Boolean {
        val name = validate(title, code, prompt)
        return dao.update(id, name, code, prompt, System.currentTimeMillis()) != 0
    }

    suspend fun delete(id: Long): Boolean = dao.delete(id) != 0

    suspend fun duplicate(id: Long): Long? = database.withTransaction {
        val original = dao.get(id) ?: return@withTransaction null
        val suffix = " (copy)"
        val count = minOf(original.title.codePointCount(0, original.title.length), MAX_TITLE - suffix.length)
        val name = original.title.substring(0, original.title.offsetByCodePoints(0, count)).trimEnd() + suffix
        val now = System.currentTimeMillis()
        dao.insert(original.copy(id = 0, title = name, createdAt = now, updatedAt = now))
    }

    private fun validate(title: String, code: String, prompt: String?): String {
        val name = title.trim()
        require(name.isNotEmpty() && name.codePointCount(0, name.length) <= MAX_TITLE &&
            name.none { Character.isISOControl(it) || it == '\u2028' || it == '\u2029' }
        ) { "Enter a single-line title of 1–$MAX_TITLE characters." }
        require(prompt == null || prompt.length <= 16_384) { "Prompt is too long." }
        require(code.isNotBlank() && code.length <= WidgetEngine.MAX_CODE_CHARS) { "Widget code must have 1–${WidgetEngine.MAX_CODE_CHARS} characters." }
        return name
    }

    companion object {
        private const val MAX_TITLE = 120
        @Volatile private var instance: WidgetRepository? = null

        fun get(context: Context): WidgetRepository = instance ?: synchronized(this) {
            instance ?: WidgetRepository(
                Room.databaseBuilder(context.applicationContext, WidgetDatabase::class.java, "widgets.db").build(),
            ).also { instance = it }
        }
    }
}
