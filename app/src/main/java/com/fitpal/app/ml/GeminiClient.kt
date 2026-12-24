package com.fitpal.app.ml

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.fitpal.app.data.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** Thrown when Gemini's daily/per-minute free quota is used up (HTTP 429). */
class GeminiQuotaException(message: String) : Exception(message)

/** Thrown for any other reason the online model can't answer (no key, network, 4xx/5xx, blocked). */
class GeminiUnavailableException(message: String) : Exception(message)

/**
 * Minimal REST client for Google's Gemini API (generativelanguage v1beta), used by
 * [RemoteIngredientEngine]. Plain [HttpURLConnection] — no SDK, no extra Gradle deps —
 * mirroring the style of [com.fitpal.app.data.repository.BarcodeRepository].
 *
 * The API key is the user's own (pasted in Settings, stored by [SettingsRepository]); it's
 * read fresh on every call so changing it takes effect without restarting the app.
 *
 * Failures are deliberately typed so the router ([RoutingIngredientEngine]) can tell
 * "out of quota for today" (→ stop trying till tomorrow) apart from a one-off hiccup.
 */
@Singleton
class GeminiClient @Inject constructor(
    private val settingsRepository: SettingsRepository
) {

    /** True when the user has pasted a key — cheap pre-check before attempting a call. */
    fun hasKey(): Boolean = !settingsRepository.geminiApiKey.value.isNullOrBlank()

    /**
     * Send one prompt (plus optional images) and return the model's text reply.
     * When [jsonMode] is true we ask Gemini for strictly-JSON output (responseMimeType),
     * which is far more reliable than coaxing JSON out of a small on-device model.
     *
     * @throws GeminiQuotaException on HTTP 429 (free quota exhausted)
     * @throws GeminiUnavailableException on any other failure (no key, network, 4xx/5xx, empty/blocked reply)
     */
    suspend fun generate(
        prompt: String,
        images: List<Bitmap> = emptyList(),
        temperature: Float = 0.2f,
        jsonMode: Boolean = true,
        // Gemini 3 is a "thinking" model whose default ("medium") is slow. Food extraction doesn't
        // need deep reasoning, so default to "low" for much faster replies. null = leave it default.
        thinkingLevel: String? = "low",
        // Reports the live stage (encoding / sending / waiting / retrying) for the UI tooltip.
        onProgress: (String) -> Unit = {},
        // Reports WHICH model finally answered — the cascade below may have moved past the first
        // one — so the UI can name it on the badge instead of just saying "online".
        onModel: (String) -> Unit = {},
        // Which models to cascade through. Null = the main analysis models; the dietary-rule check
        // passes its own dedicated fast trio so it never eats the analysis models' free quota.
        models: List<String>? = null,
        // Fast mode for the lightweight dietary-rule check: a single attempt and short socket
        // timeouts, so a slow network can't stall a log (it falls back to the offline heuristic).
        fast: Boolean = false,
        // Hedging for the calls a person sits and watches (photo / description analysis): if the
        // model hasn't answered after this long, ask the next model in parallel and take whichever
        // answers first. A stalled request on a busy preview model used to hold the screen for up
        // to 3 minutes; a second, fresh request usually lands in seconds. Null = no hedging.
        hedgeAfterMs: Long? = null,
        // Overrides the socket read timeout (default: 180 s, or 12 s in fast mode).
        readTimeoutMs: Int? = null,
        // Other inline files sent after the images, e.g. a menu PDF (spec 20 §4).
        files: List<InlineFile> = emptyList()
    ): String {
        val key = settingsRepository.geminiApiKey.value?.trim()
        if (key.isNullOrBlank()) throw GeminiUnavailableException("No Gemini API key set")

        // Try each configured model in order, skipping ones already out of quota today. On a 429
        // mark that model spent and move to the next; only when all are spent do we report quota.
        val candidates = (models ?: settingsRepository.activeModels()).filter { !settingsRepository.isModelQuotaExhaustedToday(it) }
        if (candidates.isEmpty()) throw GeminiQuotaException("All AI models are out of free quota for today")

        // One clock for the whole call (the 16 Dec review, #1): retries and backup models used to
        // start their own count from 0, so a 180 s stall read as "(178s)… (2s)".
        val clock = WaitClock()

        if (hedgeAfterMs != null) {
            val first = candidates.first()
            val (model, text) = raceModels(candidates, hedgeAfterMs, onProgress, settingsRepository::markModelQuotaExhausted) { model, progress ->
                if (model != first) clock.note = "${slotName(first)} is slow — trying ${slotName(model)}"
                else if (clock.startedOnce) clock.note = "Still slow — asking again"
                clock.startedOnce = true
                requestModel(model, prompt, images, temperature, jsonMode, thinkingLevel, key, progress, fast, readTimeoutMs, clock, files)
            }
            onModel(model)
            return text
        }

        var allQuota = true
        var lastFailure = "Gemini request failed"
        var lastWhy = "couldn't answer"
        for ((index, model) in candidates.withIndex()) {
            // Cancelled (the caller timed out or gave up)? Don't start another model.
            currentCoroutineContext().ensureActive()
            if (index > 0) {
                clock.note = "${slotName(candidates[index - 1])} $lastWhy — trying ${slotName(model)}"
                onProgress(waitingMessage(clock.seconds(), clock.note))
            }
            try {
                val text = requestModel(model, prompt, images, temperature, jsonMode, thinkingLevel, key, onProgress, fast, readTimeoutMs, clock, files)
                onModel(model)
                return text
            } catch (e: GeminiQuotaException) {
                settingsRepository.markModelQuotaExhausted(model)
                lastWhy = "is out of free quota"
            } catch (e: GeminiUnavailableException) {
                allQuota = false
                lastFailure = e.message ?: "Gemini request failed"
                lastWhy = "couldn't answer"
                // A 404 (bad id) or persistent 5xx might still work on another model — keep going.
            }
        }
        if (allQuota) throw GeminiQuotaException("All AI models are out of free quota for today")
        throw GeminiUnavailableException(lastFailure)
    }

    /**
     * Test a single model directly (bypasses the quota cascade) — used by Settings'
     * "Test connection" so it can report each configured model separately.
     */
    suspend fun pingModel(model: String): String {
        val key = settingsRepository.geminiApiKey.value?.trim()
        if (key.isNullOrBlank()) throw GeminiUnavailableException("No Gemini API key set")
        return requestModel(
            model = model,
            prompt = "Reply with exactly: OK",
            images = emptyList(),
            temperature = 0f,
            jsonMode = false,
            thinkingLevel = "low",
            key = key,
            onProgress = {}
        )
    }

    /** One model's request, with transient-5xx/network retry + thinkingConfig self-heal. */
    private suspend fun requestModel(
        model: String,
        prompt: String,
        images: List<Bitmap>,
        temperature: Float,
        jsonMode: Boolean,
        thinkingLevel: String?,
        key: String,
        onProgress: (String) -> Unit,
        fast: Boolean = false,
        readTimeoutMs: Int? = null,
        clock: WaitClock = WaitClock(),
        files: List<InlineFile> = emptyList()
    ): String = withContext(Dispatchers.IO) {
        if (images.isNotEmpty()) onProgress("Compressing and encoding the photo…")
        // Rebuildable so we can drop thinkingConfig and retry if a model rejects it (see below).
        var currentThinking = thinkingLevel
        var body = buildRequest(prompt, images, temperature, jsonMode, currentThinking, files).toString()
        val url = URL("$BASE_URL/models/$model:generateContent")
        // Retry transient failures (503 "high demand", other 5xx, network blips) with back-off
        // before giving up — those usually clear in a second or two. A 429 (quota) or a 4xx
        // (bad key/model/request) is definitive, so we don't waste retries on it. Fast mode does a
        // single attempt with short timeouts so it can't stall a log.
        val attempts = if (fast) 1 else MAX_ATTEMPTS
        var lastFailure = "Gemini request failed"
        repeat(attempts) { attempt ->
            var connection: HttpURLConnection? = null
            // True once the request is sent and we're only waiting for the model — a read timeout
            // there means the model stalled, which retrying the same model rarely fixes.
            var waitingForModel = false
            if (attempt > 0 && clock.note == null) clock.note = "Gemini was busy — trying again"
            onProgress(if (attempt == 0 && clock.note == null) "Sending the request to the online AI…"
                       else waitingMessage(clock.seconds(), clock.note))
            try {
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = if (fast) 8_000 else 30_000
                    // Generous for analysis: a multimodal "thinking" model analysing a photo can take
                    // a while. Fast mode keeps it short so a bad network falls back quickly instead.
                    readTimeout = readTimeoutMs ?: if (fast) 12_000 else 180_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-goog-api-key", key)
                }
                // Bind to a non-null local — the lambdas below capture it, and a captured nullable
                // `var` can't be smart-cast.
                val conn = connection
                disconnectOnCancel(conn) { conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }

                // Fetching the response code blocks until the model has finished thinking + answering
                // — that's the long, silent minute(s) the user stares at. Tick a live elapsed timer +
                // rotating reassurance on a *separate* thread while this thread is blocked, so the UI
                // shows something is actually happening instead of one frozen "waiting…" line.
                waitingForModel = true
                val code = awaitWithHeartbeat(onProgress, conn, clock) { conn.responseCode }
                waitingForModel = false
                when {
                    code == 429 -> {
                        val err = runCatching { connection.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
                        // A per-DAY 429 is genuinely done until midnight — report quota so the caller
                        // benches this model for today. A per-MINUTE (RPM/TPM) 429 just means "too
                        // fast": treat it as transient so the model is NOT benched — the caller
                        // cascades to the next model (a separate per-minute bucket) or falls back for
                        // this one call, and the model is usable again the next minute. On the free
                        // tier (≈5 req/min) the per-minute limit is easy to hit in a burst, so wrongly
                        // benching for the whole day was making every later call fall to a fallback.
                        if (isPerDayQuota(err)) throw GeminiQuotaException("Gemini daily free quota exhausted")
                        Log.w(TAG, "Per-minute rate limit on $model (transient): ${err?.take(200)}")
                        throw GeminiUnavailableException("Gemini rate-limited (per-minute)")
                    }
                    code in 200..299 -> {
                        val responseText = connection.inputStream.bufferedReader().use { it.readText() }
                        return@withContext extractText(responseText, jsonMode)
                    }
                    code in 500..599 -> {
                        // Transient server overload — note it and let the loop retry.
                        val err = runCatching { connection.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
                        lastFailure = if (code == 503) "Gemini is busy right now (HTTP 503)" else "Gemini server error (HTTP $code)"
                        if (attempt < attempts - 1) onProgress("Online AI is busy (HTTP $code) — waiting to retry…")
                        Log.w(TAG, "Transient HTTP $code (attempt ${attempt + 1}/$attempts): ${err?.take(300)}")
                    }
                    else -> {
                        // Definitive client error (400 bad request, 403 bad key, 404 bad model) — don't retry.
                        val err = runCatching { connection.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
                        // Self-heal: if a model rejects thinkingConfig with a 400, drop it and retry
                        // (so the speed tweak can never break online for a model that lacks it).
                        if (code == 400 && currentThinking != null && err?.contains("think", ignoreCase = true) == true) {
                            Log.w(TAG, "Model rejected thinkingConfig — retrying without it.")
                            currentThinking = null
                            body = buildRequest(prompt, images, temperature, jsonMode, null, files).toString()
                            lastFailure = "Gemini HTTP 400 (thinkingConfig)"
                        } else {
                            throw GeminiUnavailableException("Gemini HTTP $code${if (err.isNullOrBlank()) "" else ": ${err.take(300)}"}")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GeminiQuotaException) {
                throw e
            } catch (e: GeminiUnavailableException) {
                throw e
            } catch (e: Exception) {
                // Cancelled mid-request (a hedge won, a timeout fired): the closed socket surfaces
                // here as an IOException — let the cancellation through instead of retrying.
                ensureActive()
                // The request went out but the model never answered within the read timeout: it's
                // stalled. Retrying the same model would just wait the full timeout again, so give
                // up on it and let the caller move on to the next model.
                if (waitingForModel && e is SocketTimeoutException) {
                    Log.w(TAG, "$model didn't answer within the read timeout — moving on")
                    throw GeminiUnavailableException("The online AI took too long to answer")
                }
                // Network drop / connect timeout — transient, worth a retry.
                lastFailure = e.message ?: "Network error"
                if (attempt < attempts - 1) onProgress("Connection issue — waiting to retry…")
                Log.w(TAG, "Network error (attempt ${attempt + 1}/$attempts): ${e.message}")
            } finally {
                connection?.disconnect()
            }
            // Back off before the next attempt (skip after the last one).
            if (attempt < attempts - 1) delay(RETRY_BACKOFF_MS * (attempt + 1))
        }
        throw GeminiUnavailableException(lastFailure)
    }

    /**
     * Tell a per-DAY quota 429 (bench this model till midnight) from a per-MINUTE one (transient).
     * Google's 429 body names the quota it hit, e.g. `...RequestsPerDay...` vs `...PerMinute...`.
     * When the body is missing/unclear we assume per-minute — the safer guess, since benching a good
     * model for a whole day on a momentary rate limit is exactly the failure we're avoiding.
     */
    private fun isPerDayQuota(errorBody: String?): Boolean {
        if (errorBody.isNullOrBlank()) return false
        val s = errorBody.lowercase().replace(" ", "")
        return s.contains("perday") || s.contains("requestsperday")
    }

    /**
     * Run a blocking [block] (the `connection.responseCode` wait) while a heartbeat ticks progress on
     * a *separate* thread. The network read blocks its IO thread the whole time; the ticker runs on
     * [Dispatchers.Default] so it keeps updating an elapsed-time message regardless. Cancelled the
     * instant [block] returns (or throws), so it never outlives the wait.
     */
    private suspend fun <T> awaitWithHeartbeat(
        onProgress: (String) -> Unit,
        conn: HttpURLConnection,
        clock: WaitClock,
        block: () -> T
    ): T = coroutineScope {
        onProgress(waitingMessage(clock.seconds(), clock.note))
        val ticker = launch(Dispatchers.Default) {
            while (isActive) {
                delay(HEARTBEAT_MS)
                onProgress(waitingMessage(clock.seconds(), clock.note))
            }
        }
        try {
            disconnectOnCancel(conn, block)
        } finally {
            ticker.cancel()
        }
    }

    /**
     * The live "still working" line during the wait: a real elapsed-seconds count plus a phrase that
     * escalates with time, so a long wait reads as steady progress (and sets the expectation that a
     * deep look can take a minute) instead of a single frozen "waiting…".
     */
    private fun waitingMessage(seconds: Int, note: String? = null): String = when {
        note != null -> "$note… (${seconds}s)"
        seconds < 8 -> "Waiting for the AI to reply… (${seconds}s)"
        seconds < 22 -> "The AI is working through it… (${seconds}s)"
        seconds < 45 -> "Still going — a careful look takes a moment… (${seconds}s)"
        seconds < 90 -> "Deep analysis — nearly there… (${seconds}s)"
        else -> "Almost done — thanks for hanging on… (${seconds}s)"
    }

    /** "Main model" / "Fallback 2", as Settings and the badge name them; "the backup model" otherwise. */
    private fun slotName(model: String): String {
        val slots = listOf(settingsRepository.geminiModel.value, settingsRepository.geminiModel2.value, settingsRepository.geminiModel3.value)
        return AiSource.slotOf(model, slots)?.let { AiSource.slotLabel(it) } ?: "the backup model"
    }

    /**
     * One wait as the user sees it, however many requests it takes: the seconds count from the first
     * request, and [note] says what changed ("Main model didn't answer — trying Fallback 2").
     */
    internal class WaitClock {
        private val start = System.currentTimeMillis()
        @Volatile var note: String? = null
        @Volatile var startedOnce = false
        fun seconds(): Int = ((System.currentTimeMillis() - start) / 1000).toInt()
    }

    private fun buildRequest(
        prompt: String,
        images: List<Bitmap>,
        temperature: Float,
        jsonMode: Boolean,
        thinkingLevel: String?,
        files: List<InlineFile> = emptyList()
    ): JSONObject {
        val parts = JSONArray().apply {
            put(JSONObject().put("text", prompt))
            images.forEach { bmp ->
                put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", encodeJpeg(bmp))
                    )
                )
            }
            files.forEach { f ->
                put(JSONObject().put("inlineData", JSONObject().put("mimeType", f.mimeType).put("data", Base64.encodeToString(f.bytes, Base64.NO_WRAP))))
            }
        }
        // No maxOutputTokens cap on purpose: Gemini 3 is a "thinking" model, so a tight cap
        // can be eaten by reasoning and leave the JSON answer empty/truncated. Let it use its
        // own default ceiling.
        val generationConfig = JSONObject()
            .put("temperature", temperature.toDouble())
        if (jsonMode) generationConfig.put("responseMimeType", "application/json")
        // Dial down reasoning for speed (Gemini 3 only). Harmless if the model ignores it.
        if (!thinkingLevel.isNullOrBlank()) {
            generationConfig.put("thinkingConfig", JSONObject().put("thinkingLevel", thinkingLevel))
        }

        return JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", generationConfig)
    }

    /** Pull the concatenated text out of the first candidate; throw if the reply is empty/blocked. */
    private fun extractText(responseBody: String, jsonMode: Boolean): String {
        val root = runCatching { JSONObject(responseBody) }.getOrNull()
            ?: throw GeminiUnavailableException("Gemini returned non-JSON")

        val candidate = root.optJSONArray("candidates")?.optJSONObject(0)
        if (candidate == null) {
            val block = root.optJSONObject("promptFeedback")?.optString("blockReason")
            Log.w(TAG, "No candidate in response: ${responseBody.take(500)}")
            throw GeminiUnavailableException(
                if (block.isNullOrBlank()) "Gemini returned no answer" else "Gemini blocked the request ($block)"
            )
        }
        val finishReason = candidate.optString("finishReason").takeIf { it.isNotBlank() && it != "STOP" }
        val parts = candidate.optJSONObject("content")?.optJSONArray("parts")

        val text = buildString {
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    // Gemini 3 is a thinking model; skip any "thought" parts so reasoning text
                    // never leaks into the answer we parse as JSON.
                    if (part.optBoolean("thought", false)) continue
                    part.optString("text").let { if (it.isNotEmpty()) append(it) }
                }
            }
        }.trim()

        if (text.isEmpty()) {
            // Log the raw body so the real cause (finishReason MAX_TOKENS / SAFETY / RECITATION,
            // an unexpected shape, …) is visible in logcat under the "GeminiClient" tag.
            Log.w(TAG, "Empty answer (finishReason=$finishReason): ${responseBody.take(800)}")
            throw GeminiUnavailableException(
                "Gemini returned an empty answer" + (finishReason?.let { " (finishReason: $it)" } ?: "")
            )
        }
        // A JSON answer that stopped before its end (token limit, a filter) has lost whatever came after. It used to
        // be read as if it were complete; now the next model is asked instead.
        if (jsonMode && finishReason != null) {
            Log.w(TAG, "Cut-off answer (finishReason=$finishReason), ${text.length} characters")
            throw GeminiUnavailableException("The online AI's answer was cut off")
        }
        return text
    }

    private fun encodeJpeg(bitmap: Bitmap): String {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }

    /** A file sent inline with the prompt (a PDF menu). Gemini takes up to ~20 MB per request inline. */
    class InlineFile(val mimeType: String, val bytes: ByteArray)

    companion object {
        private const val TAG = "GeminiClient"
        // Gemini 3 models are only served on the v1beta endpoint. The model id itself is a
        // user setting (SettingsRepository.geminiModel) so it can be corrected without a rebuild.
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"

        // Retry transient overloads: 3 tries total, backing off 1.5s then 3s (~4.5s worst case
        // of extra waiting before we fall back to the on-device model).
        private const val MAX_ATTEMPTS = 3
        private const val RETRY_BACKOFF_MS = 1_500L

        // How often the "still working…" progress line refreshes its elapsed count during the wait.
        private const val HEARTBEAT_MS = 2_000L
    }
}
