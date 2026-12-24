package com.fitpal.app.game

import com.fitpal.app.data.repository.SettingsRepository
import com.fitpal.app.ml.GeminiClient
import com.fitpal.app.ml.NetworkMonitor
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The words of a FitLand quest, written by the fast trio (the one the food limits use, so it never eats the analysis
 * models' quota). The page decides who asks, for what, how often and for which reward; the AI only brings a title and
 * one sentence, and the page checks those again (`tellStory` in rules.js). No network, no key: the page keeps the
 * quest from its own drawer. Nothing about the person goes along, only the game's names.
 */
@Singleton
class LandStory @Inject constructor(
    private val gemini: GeminiClient,
    private val settings: SettingsRepository,
    private val network: NetworkMonitor
) {
    fun available(): Boolean = settings.onlineAiEnabled.value && gemini.hasKey() && network.isOnline() &&
        settings.activeFastModels().any { !settings.isModelQuotaExhaustedToday(it) }

    /** [ask] is what the page sends (see `askStory` in game.js). Returns `{id, title, story, model}` or null. */
    suspend fun write(ask: JSONObject): JSONObject? {
        if (!available()) return null
        var model = ""
        val answer = try {
            gemini.generate(prompt = prompt(ask), temperature = 1f, jsonMode = true, thinkingLevel = null, models = settings.activeFastModels(), fast = true, onModel = { model = it })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val o = runCatching { JSONObject(answer.substring(answer.indexOf('{'), answer.lastIndexOf('}') + 1)) }.getOrNull() ?: return null
        return JSONObject().put("id", ask.optInt("id")).put("title", o.optString("title")).put("story", o.optString("story")).put("model", model)
    }

    companion object {
        fun prompt(a: JSONObject): String {
            val who = when (a.optString("who")) {
                "otto" -> "Otto, an old owl with a telescope who draws maps and forgets the time"
                "bruno" -> "Bruno, a badger who drives the night bus and has a daughter smarter than him"
                else -> "Mila, a fox who runs everywhere and bets on everything"
            }
            val trouble = a.optJSONArray("trouble")?.let { t -> (0 until t.length()).joinToString(", ") { t.optString(it) } }.orEmpty()
            return """
                You write one quest for FitLand, a small cosy strategy game about building a land.
                Who asks: $who.
                Where: ${a.optString("city")}, a ${a.optString("rank")}, in ${a.optString("season")}.${if (a.optBoolean("hungry")) " The people there are short of food." else ""}${if (trouble.isNotBlank()) " Trouble nearby: $trouble." else ""}
                The player will have to do this ${a.optInt("count")} times: "${a.optString("goal")}". The reward is ${a.optString("reward")}.
                Reply with ONLY a JSON object: {"title": at most 4 words, "story": one sentence, at most 16 words}

                Rules:
                - The story says why this friend needs it. Concrete, warm, a little funny, plain English.
                - Do not repeat the task, the number or the reward: the game shows them.
                - Different from "${a.optString("not")}".
                - Never mention calories, weight, diets, eating less, skipping food or burning anything off, and never judge a food.
                - No emoji, no exclamation marks, no dashes.
            """.trimIndent()
        }
    }
}
