package com.fitpal.app.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RectF
import android.net.Uri
import com.fitpal.app.data.local.MealJson
import com.fitpal.app.data.local.entity.PlannedMealEntity
import com.fitpal.app.domain.model.DetectedFood
import com.fitpal.app.domain.model.EatenAt
import com.fitpal.app.domain.model.LogDecision
import com.fitpal.app.domain.model.PlannedRecipe
import com.fitpal.app.ml.AiSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Logging a recipe (spec 22): the same from its page, "Log again" and the collection. A recipe can be logged as often as
 * it's cooked; each log links back to it, and those links are what "Recipes you've cooked" counts.
 */
@Singleton
class RecipeLogger @Inject constructor(
    @ApplicationContext private val context: Context,
    private val planner: PlannerRepository,
    private val meals: MealRepository,
    private val settings: SettingsRepository
) {
    /** [ate] portions of [r] as one dish. */
    fun asFood(r: PlannedRecipe, ate: Float): DetectedFood {
        val ingredients = r.ingredients.map { it.ingredient.withGrams(it.ingredient.grams * ate) }
        return DetectedFood(
            label = r.name, confidence = 1f, boundingBox = RectF(),
            estimatedGrams = ingredients.sumOf { it.grams.toDouble() }.toFloat(), ingredients = ingredients
        )
    }

    /** Its planned day when that's today or earlier and it wasn't cooked yet (a late log); else today. */
    fun dateFor(e: PlannedMealEntity): LocalDate =
        e.date?.takeIf { e.status != PlannedMealEntity.LOGGED }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?.takeIf { !it.isAfter(LocalDate.now()) } ?: LocalDate.now()

    suspend fun log(id: Long, ate: Float, decision: LogDecision, date: LocalDate? = null): Long? {
        val e = planner.get(id) ?: return null
        val r = MealJson.decodeRecipe(e.recipeJson)?.takeIf { it.ingredients.isNotEmpty() } ?: return null
        val again = e.status == PlannedMealEntity.LOGGED
        val day = date ?: dateFor(e)
        val mealLogId = meals.logMeal(
            foods = listOf(asFood(r, ate)),
            // Cooked before: it's whatever meal it is now, not the one it was first planned for.
            mealType = if (again) settings.mealTypeForNow() else e.mealType ?: r.mealType,
            photoPath = e.photoPath?.takeIf { File(it).exists() },
            date = day.toString(),
            source = AiSource.fromName(e.aiSource, e.aiModel),
            meta = mealLogMeta(day, EatenAt(), decision, emptySet()).copy(plannedMealId = e.id)
        )
        planner.markLogged(e.id, mealLogId)
        return mealLogId
    }

    /** Keep the user's photo in the app's own storage, upright and at a sensible size, and show it everywhere. */
    suspend fun setPhoto(id: Long, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            val raw = context.contentResolver.openInputStream(uri)!!.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }!!
            val turn = context.contentResolver.openInputStream(uri)!!.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1).let { o ->
                    when (o) { 3 -> 180; 6 -> 90; 8 -> 270; else -> 0 }
                } }
            val upright = if (turn == 0) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
            val file = File(File(context.filesDir, "recipes").apply { mkdirs() }, "recipe_${id}_${UUID.randomUUID()}.jpg")
            file.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            planner.setPhoto(id, file.absolutePath)
            true
        }.getOrDefault(false)
    }

    private companion object { const val MAX_SIDE = 1600 }
}
