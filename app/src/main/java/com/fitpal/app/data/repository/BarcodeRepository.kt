package com.fitpal.app.data.repository

import com.fitpal.app.data.local.dao.NutritionDao
import com.fitpal.app.data.local.entity.UsdaFoodEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Open Food Facts access: barcode lookup, text search, and country browsing (~4M products,
 * strong European / Central-European coverage — Horalky, Kofola, …). Results are cached locally
 * so re-finding the same product later works offline. Uses the v2 API (the legacy search.pl
 * endpoint returns 503 for bulk use) and retries transient 503s where it's worth waiting.
 */
@Singleton
class BarcodeRepository @Inject constructor(
    private val nutritionDao: NutritionDao
) {
    /** A scanned barcode → product (local cache first, then Open Food Facts). */
    suspend fun lookup(barcode: String): UsdaFoodEntity? = withContext(Dispatchers.IO) {
        val cacheId = offId(barcode)
        nutritionDao.getFoodById(cacheId)?.let { return@withContext it }

        val url = "https://world.openfoodfacts.org/api/v2/product/$barcode.json" +
            "?fields=$PRODUCT_FIELDS"
        val body = httpGet(url, retries = 2) ?: return@withContext null
        val product = runCatching { JSONObject(body).optJSONObject("product") }.getOrNull()
            ?: return@withContext null
        val entity = parseProductObject(barcode, product)?.copy(fdcId = cacheId) ?: return@withContext null
        nutritionDao.insertAll(listOf(entity))
        entity
    }

    /**
     * Free-text search of Open Food Facts (online). Fails fast (no retries) so typing stays
     * snappy; returns [] if offline / rate-limited. Caches what it finds.
     */
    suspend fun searchOpenFoodFacts(query: String, limit: Int = 12): List<UsdaFoodEntity> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.length < 2) return@withContext emptyList()
            // The newer search service (spec 22, bug 4): the closest names and the most scanned ones, side by side.
            suspend fun ask(text: String, popular: Boolean, size: Int) = httpGetQuick(
                "https://search.openfoodfacts.org/search?q=${URLEncoder.encode(text, "UTF-8")}&page_size=$size" +
                    (if (popular) "&sort_by=-unique_scans_n" else "") + "&fields=$PRODUCT_FIELDS"
            )?.let { parseProductsArray(it, "hits") }.orEmpty()
            val (closest, popular) = kotlinx.coroutines.coroutineScope {
                val a = async { ask(q, popular = false, size = limit) }
                val b = async { ask(q, popular = true, size = limit * 3) }
                a.await() to b.await()
            }
            // "cocacola" as one word: the products it finds name the brand "Coca-Cola", so ask for that as well.
            val split = splitSpelling(q, closest + popular)
            val results = (closest + popular + (split?.let { ask(it, popular = true, size = limit * 3) }.orEmpty())).distinctBy { it.fdcId }
            if (results.isNotEmpty()) runCatching { nutritionDao.insertAll(results) }
            results
        }

    /** The two-word spelling the found products use for a query typed as one word, or null. */
    private fun splitSpelling(query: String, found: List<UsdaFoodEntity>): String? {
        val one = FoodResults.fold(query).trim()
        if (one.length < 6 || !one.all { it.isLetterOrDigit() }) return null
        val pairs = found.flatMap { f -> FoodResults.fold(f.description).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }.zipWithNext() }
        return pairs.firstOrNull { (a, b) -> a + b == one }?.let { (a, b) -> "$a $b" }
    }

    /** Result of one country page: the products, plus whether the request actually succeeded. */
    data class CountryPage(val products: List<UsdaFoodEntity>, val ok: Boolean)

    /**
     * One page of a country's products from Open Food Facts (v2), most-popular first.
     * [ok] = false means the request failed (vs. a genuinely empty / past-the-end page).
     */
    suspend fun fetchByCountry(country: String, page: Int, pageSize: Int = 100): CountryPage =
        withContext(Dispatchers.IO) {
            val url = "https://world.openfoodfacts.org/api/v2/search" +
                "?countries_tags_en=${URLEncoder.encode(country, "UTF-8")}" +
                "&sort_by=popularity_key&page_size=$pageSize&page=$page" +
                "&fields=$PRODUCT_FIELDS"
            val body = httpGet(url, retries = 2) ?: return@withContext CountryPage(emptyList(), ok = false)
            CountryPage(parseProductsArray(body), ok = true)
        }

    private fun parseProductsArray(body: String, key: String = "products"): List<UsdaFoodEntity> = runCatching {
        val arr = JSONObject(body).optJSONArray(key) ?: return@runCatching emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val product = arr.optJSONObject(i) ?: return@mapNotNull null
            val code = product.optString("code").ifBlank { return@mapNotNull null }
            parseProductObject(code, product)?.copy(fdcId = offId(code))
        }
    }.getOrDefault(emptyList())

    private fun offId(code: String): Int = cacheIdFor(code)

    /** The stable local-DB id used to cache a barcode's product, so a saved custom food with this
     *  id is found on the next scan. Public so a manually-added product can reuse it. */
    fun cacheIdFor(barcode: String): Int = ("off:$barcode").hashCode()

    /**
     * GET as text. Retries transient 5xx/timeouts up to [retries] times (back-off); never
     * retries a 4xx (e.g. "product not found"). Returns null on failure.
     */
    /** For typing: one try, a few seconds at most. */
    private suspend fun httpGetQuick(url: String): String? = httpGet(url, retries = 0, timeoutMs = 5_000)

    private suspend fun httpGet(url: String, retries: Int = 2, timeoutMs: Int = 12_000): String? {
        repeat(retries + 1) { attempt ->
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "FitPal/0.1 (Android)")
                }
                connection.connect()
                val code = connection.responseCode
                when {
                    code in 200..299 -> return connection.inputStream.bufferedReader().use { it.readText() }
                    code in 400..499 -> return null  // definitive — don't retry
                    // else: 5xx / other → fall through and retry
                }
            } catch (e: Exception) {
                // network / timeout → retry
            } finally {
                connection?.disconnect()
            }
            if (attempt < retries) delay(800L * (attempt + 1))
        }
        return null
    }

    /** Convert one Open Food Facts product object into our food entity (null if no nutrition). */
    private fun parseProductObject(code: String, product: JSONObject): UsdaFoodEntity? {
        val nutriments = product.optJSONObject("nutriments") ?: return null

        val rawName = product.optString("product_name").trim()
        // A list in the new search ("xx:coca-cola"), a comma-separated string elsewhere.
        val brand = (product.optJSONArray("brands")?.optString(0)?.substringAfter(":") ?: product.optString("brands")).trim().substringBefore(",").trim()
        val name = when {
            rawName.isNotEmpty() && brand.isNotEmpty() -> "$rawName ($brand)"
            rawName.isNotEmpty() -> rawName
            else -> "Product $code"
        }

        val protein = nutriments.optDouble("proteins_100g", 0.0).toFloat()
        val fat = nutriments.optDouble("fat_100g", 0.0).toFloat()
        val carbs = nutriments.optDouble("carbohydrates_100g", 0.0).toFloat()
        val fiber = nutriments.optDouble("fiber_100g", 0.0).toFloat()
        // Many products give energy only in kJ (the 16 Dec review, #5); then the macros.
        val kcal = com.fitpal.app.domain.FoodEnergy.kcalPer100g(
            kcal = nutriments.optDouble("energy-kcal_100g", 0.0).toFloat(),
            protein = protein, fat = fat, carbs = carbs, fiber = fiber,
            kj = nutriments.optDouble("energy-kj_100g", nutriments.optDouble("energy_100g", 0.0)).toFloat()
        )

        // A drink by Open Food Facts' own categories, or sold by volume ("500 ml", "1,5 l").
        val drink = isBeverage(product)
        // A product with no calories at all is usually missing data — except a drink: water, diet
        // sodas and plain tea really are ~0 kcal, and used to come back as "not found".
        if (kcal <= 0f && protein <= 0f && fat <= 0f && carbs <= 0f && !(drink && rawName.isNotEmpty())) return null

        val serving = product.optDouble("serving_quantity", 0.0).toFloat().takeIf { it > 0f }

        return UsdaFoodEntity(
            fdcId = 0, // replaced with the cache id by the caller
            description = name,
            caloriesPer100g = kcal,
            proteinPer100g = protein,
            fatPer100g = fat,
            carbsPer100g = carbs,
            commonServingGrams = serving,
            foodCategory = "Open Food Facts",
            fiberPer100g = com.fitpal.app.data.NutritionImporter.fiberWithinCarbs(fiber, carbs),
            isDrink = drink,
            scans = product.optInt("unique_scans_n", 0).coerceAtLeast(0)
        )
    }

    private fun isBeverage(product: JSONObject): Boolean {
        val tags = product.optJSONArray("categories_tags")
        if (tags != null) {
            for (i in 0 until tags.length()) {
                val t = tags.optString(i)
                if (t in BEVERAGE_TAGS || t.startsWith("en:waters") || t.endsWith("-beverages") || t.endsWith("-drinks")) return true
            }
        }
        val unit = product.optString("product_quantity_unit").trim().lowercase()
        if (unit == "ml" || unit == "l" || unit == "cl") return true
        val quantity = product.optString("quantity").lowercase()
        return VOLUME.containsMatchIn(quantity)
    }

    private companion object {
        const val PRODUCT_FIELDS =
            "code,product_name,brands,nutriments,serving_quantity,categories_tags,quantity,product_quantity_unit,unique_scans_n"
        val BEVERAGE_TAGS = setOf(
            "en:beverages", "en:drinks", "en:waters", "en:carbonated-drinks", "en:sodas", "en:juices",
            "en:fruit-juices", "en:energy-drinks", "en:coffees", "en:teas", "en:milks", "en:plant-based-milks",
            "en:alcoholic-beverages", "en:beers", "en:wines", "en:iced-teas", "en:sports-drinks"
        )
        /** "330 ml", "1,5 l", "0.5L", "33 cl" — sold by volume. */
        val VOLUME = Regex("[0-9] *(ml|cl|l)([^a-z]|$)")
    }
}
