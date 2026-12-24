package com.fitpal.app.data.repository

import android.content.Context
import com.fitpal.app.data.local.dao.LandDao
import com.fitpal.app.data.local.entity.LandEntity
import com.fitpal.app.game.LandFacts
import com.fitpal.app.game.LandStory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * FitLand's lands (docs/redesign/game/spec.md): what the page gets when it opens, and where it keeps its state. The
 * page owns the state's JSON; here only its dates are read, and what the widget and Home show.
 */
@Singleton
class LandRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: LandDao,
    private val meals: com.fitpal.app.data.local.dao.MealLogDao,
    private val facts: LandFacts,
    private val story: LandStory
) {
    private val lock = Mutex()

    /** A picture of the land without any signs, for the widget. Redrawn by the page whenever the land changed. */
    val portrait: File get() = File(folder, "land.jpg")
    private val folder: File get() = File(context.filesDir, "fitland").apply { mkdirs() }
    fun finishedPicture(year: Int): File = File(folder, "$year.jpg")

    fun observe(): Flow<LandEntity?> = dao.observeCurrent()
    suspend fun current(): LandEntity? = dao.current()

    /** Everything the page needs to open: `{save, env}`. */
    suspend fun open(): JSONObject = withContext(Dispatchers.IO) {
        val land = dao.current()
        JSONObject().put("save", land?.let { runCatching { JSONObject(it.state) }.getOrNull() } ?: JSONObject.NULL).put("env", env(land))
    }

    suspend fun env(land: LandEntity? = null): JSONObject = withContext(Dispatchers.IO) {
        facts.collect(land ?: dao.current()).put("worlds", JSONArray(dao.finished().map { l ->
            JSONObject().put("title", "Your land of ${l.year}").put("picture", "land/${l.year}.jpg")
        }))
    }

    /** Which land a page holds, as it was last written. After a restore or a wipe the stored one is another. */
    data class Held(val id: Long, val stamp: Long)

    suspend fun held(): Held? = dao.current()?.let { Held(it.id, it.updatedAt) }

    /** Keep the page's state. A page that is still open after a restore or a wipe must not bring its old land back: [held] says which one it holds. */
    suspend fun save(held: Held?, state: String): Held? = lock.withLock {
        val o = runCatching { JSONObject(state) }.getOrNull() ?: return held
        val next = o.optString("next")
        val played = o.optString("date")
        if (o.optInt("v") < 1 || next.isBlank() || played.isBlank()) return held
        val current = dao.current()
        when {
            current != null && held != null && current.id == held.id && current.updatedAt == held.stamp -> {
                // Always later than the last one, even within the same millisecond.
                val now = maxOf(System.currentTimeMillis(), held.stamp + 1)
                dao.save(current.id, state, next, played, now)
                Held(current.id, now)
            }
            current == null && held == null -> {
                val land = LandEntity(year = yearOf(o), state = state, nextDate = next, playedDate = played)
                Held(dao.insert(land), land.updatedAt)
            }
            else -> held
        }
    }

    /** The year is over: the land goes into the notebook, with its picture. */
    suspend fun finish(held: Held?, state: String, picture: ByteArray?) = lock.withLock {
        val current = dao.current() ?: return@withLock
        if (held != null && current.id != held.id) return@withLock
        val file = picture?.let { bytes -> finishedPicture(current.year).also { f -> withContext(Dispatchers.IO) { f.writeBytes(bytes) } } }
        dao.finish(current.id, state, file?.path, System.currentTimeMillis())
    }

    suspend fun savePortrait(bytes: ByteArray) = withContext(Dispatchers.IO) {
        val tmp = File(folder, "land.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(portrait)) { portrait.writeBytes(bytes); tmp.delete() }
    }

    /** How the land stands right now, or null when there is none yet. */
    suspend fun glanceNow(today: LocalDate = LocalDate.now()): Glance? = withContext(Dispatchers.IO) {
        val y = today.minusDays(1).toString()
        val eaten = meals.getDailyNutritionRange(y, y).first().sumOf { it.calories.toDouble() }
        glance(dao.current(), today, eaten >= com.fitpal.app.game.DayFacts.LOGGED_MIN_KCAL)
    }

    suspend fun writeStory(ask: JSONObject): JSONObject? = story.write(ask)

    private fun yearOf(o: JSONObject): Int = o.optString("until").take(4).toIntOrNull() ?: LocalDate.now().year

    /** What the widget says next to the picture. */
    data class Glance(val tiles: Int, val waiting: Boolean, val foes: Int, val biggest: String?, val rank: String?)

    companion object {
        private val RANKS = listOf(240 to "capital", 100 to "big city", 40 to "city", 16 to "town", 6 to "village", 1 to "settlement")

        /** Pure, from the saved state: how the land stands. A tile waits when a day has passed since the last visit, or one is still in hand. */
        fun glance(land: LandEntity?, today: LocalDate, loggedYesterday: Boolean): Glance? {
            val o = runCatching { JSONObject(land?.state ?: return null) }.getOrNull() ?: return null
            val tiles = o.optJSONObject("tiles") ?: return null
            var foes = 0
            tiles.keys().forEach { k -> tiles.optJSONObject(k)?.let { if (it.has("bad") && !it.has("guard")) foes++ } }
            val cities = o.optJSONObject("cities")
            val big = cities?.keys()?.asSequence()?.mapNotNull { cities.optJSONObject(it) }?.maxByOrNull { it.optInt("sides") }
            val inHand = (o.optJSONArray("queue")?.length() ?: 0) > 0
            return Glance(
                tiles = tiles.length(),
                waiting = inHand || (o.optString("date") < today.toString() && loggedYesterday),
                foes = foes,
                biggest = big?.optString("name")?.takeIf { it.isNotBlank() },
                rank = big?.optInt("sides")?.let { s -> RANKS.firstOrNull { s >= it.first }?.second }
            )
        }
    }
}
