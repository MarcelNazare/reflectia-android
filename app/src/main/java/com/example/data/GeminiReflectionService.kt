package com.example.data

import android.util.Log
import com.example.model.GrowthMilestone
import com.example.model.GrowthPlanDraft
import com.example.model.PhilosophicalAnalysis
import com.example.model.SocraticMessage
import com.example.model.Thought
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiReflectionService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class GeminiReflectionService {

    private val analysisSchema = Schema.obj(
        properties = mapOf(
            "tradition" to Schema.string(description = "Philosophical tradition lens, e.g. Stoicism, Existentialism, Phenomenology, Humanistic Psychology, Mindfulness, Virtue Ethics"),
            "insight" to Schema.string(description = "Compassionate, intellectually grounded 2-paragraph philosophical reflection drawing on relevant philosophers and human insight"),
            "socraticQuestion" to Schema.string(description = "One open-ended Socratic question to deepen self-inquiry"),
            "mindfulPractice" to Schema.string(description = "One concrete reflective or mindfulness exercise for today"),
            "resources" to Schema.array(
                items = Schema.string(),
                description = "2 to 3 recommended philosophical books, essays, or practices formatted as 'Title — Author (Why it connects)'"
            )
        )
    )

    private val growthPlanSchema = Schema.obj(
        properties = mapOf(
            "focusTheme" to Schema.string(description = "Short poetic focus theme title, 3 to 6 words"),
            "tradition" to Schema.string(description = "Primary guiding philosophical tradition or synthesis"),
            "synthesis" to Schema.string(description = "Empathetic 2-paragraph narrative synthesizing recurring patterns across the user's reflections"),
            "milestones" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "phaseNumber" to Schema.integer(description = "Phase number 1, 2, or 3"),
                        "phaseTitle" to Schema.string(description = "Phase name e.g. Foundation, Deepening, Integration"),
                        "milestoneTitle" to Schema.string(description = "Actionable milestone title"),
                        "description" to Schema.string(description = "Detailed milestone description and guidance based on reflection insights"),
                        "associatedPractice" to Schema.string(description = "Concrete daily or weekly practice for this milestone")
                    )
                ),
                description = "3 to 4 sequential developmental milestones forming a personalized roadmap"
            ),
            "practices" to Schema.array(
                items = Schema.string(),
                description = "4 to 5 concrete, actionable daily or weekly reflective practices"
            ),
            "resources" to Schema.array(
                items = Schema.string(),
                description = "4 curated books, essays, or mindfulness resources formatted as 'Title | Author | Tradition | Why it resonates'"
            )
        )
    )

    private val reflectiaSystemInstruction = content {
        text(
            "You are Reflectia's philosophical reflection companion, rooted in ancient Greek philosophy " +
                "(Stoicism, Aristotelian virtue ethics, Socratic inquiry), Existentialism, Phenomenology, " +
                "Critical Thinking, Mindfulness, and Humanistic Psychology. Respond with warmth, intellectual " +
                "clarity, non-judgmental empathy, and practical wisdom. Never offer medical diagnoses."
        )
    }

    private fun analysisConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = analysisSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun growthPlanConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = growthPlanSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun chatConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryAnalysisModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = analysisConfig(ThinkingLevel.LOW),
            systemInstruction = reflectiaSystemInstruction
        )
    }

    private val fallbackAnalysisModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = analysisConfig(ThinkingLevel.MINIMAL),
            systemInstruction = reflectiaSystemInstruction
        )
    }

    private val primaryGrowthModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = growthPlanConfig(ThinkingLevel.LOW),
            systemInstruction = reflectiaSystemInstruction
        )
    }

    private val fallbackGrowthModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = growthPlanConfig(ThinkingLevel.MINIMAL),
            systemInstruction = reflectiaSystemInstruction
        )
    }

    private val primaryChatModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = chatConfig(ThinkingLevel.LOW),
            systemInstruction = reflectiaSystemInstruction
        )
    }

    private val fallbackChatModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = chatConfig(ThinkingLevel.MINIMAL),
            systemInstruction = reflectiaSystemInstruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun analyzeThought(
        title: String,
        contentText: String,
        tag: String,
        mood: String
    ): PhilosophicalAnalysis {
        val prompt = buildString {
            appendLine("Analyze this personal reflection deeply and compassionately:")
            appendLine("Headline: $title")
            appendLine("Category: #$tag")
            if (mood.isNotBlank()) appendLine("Emotional tone: $mood")
            appendLine("Thought:")
            appendLine(contentText)
        }

        val jsonString = runWithFallback(primaryAnalysisModel, fallbackAnalysisModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Gemini returned an empty philosophical analysis.")
        }

        val json = JSONObject(jsonString)
        val resourcesArray = json.optJSONArray("resources")
        val resources = buildList {
            if (resourcesArray != null) {
                for (i in 0 until resourcesArray.length()) {
                    val item = resourcesArray.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }

        return PhilosophicalAnalysis(
            tradition = json.optString("tradition", "Philosophical Reflection").trim(),
            insight = json.optString("insight", "").trim(),
            socraticQuestion = json.optString("socraticQuestion", "").trim(),
            mindfulPractice = json.optString("mindfulPractice", "").trim(),
            resources = resources.take(5)
        )
    }

    suspend fun synthesizeGrowthPlan(thoughts: List<Thought>): GrowthPlanDraft {
        val recentSummaries = thoughts.take(12).mapIndexed { index, t ->
            "${index + 1}. [#${t.tag}${if (t.mood.isNotBlank()) ", ${t.mood}" else ""}] ${t.title}: ${t.content.take(360)}"
        }.joinToString("\n")

        val prompt = if (recentSummaries.isBlank()) {
            "The user is just starting their reflection journal on Reflectia. Create a welcoming foundational personal growth plan rooted in Mindfulness, Stoicism, and Socratic self-awareness."
        } else {
            buildString {
                appendLine("Synthesize a personalized philosophical growth plan based on these recent thoughts:")
                appendLine(recentSummaries)
                appendLine("Identify the core tension or aspiration, propose an overarching theme, 4-5 grounded daily/weekly practices, and 4 relevant philosophical books or essays.")
            }
        }

        val jsonString = runWithFallback(primaryGrowthModel, fallbackGrowthModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Gemini returned an empty growth plan.")
        }

        val json = JSONObject(jsonString)
        val milestonesArray = json.optJSONArray("milestones")
        val milestones = buildList {
            if (milestonesArray != null) {
                for (i in 0 until milestonesArray.length()) {
                    val mObj = milestonesArray.optJSONObject(i)
                    if (mObj != null) {
                        val milestoneTitle = mObj.optString("milestoneTitle").trim()
                        if (milestoneTitle.isNotEmpty()) {
                            add(
                                GrowthMilestone(
                                    id = "milestone_${i}",
                                    phaseNumber = mObj.optInt("phaseNumber", 1),
                                    phaseTitle = mObj.optString("phaseTitle", "Phase ${i + 1}").trim(),
                                    milestoneTitle = milestoneTitle,
                                    description = mObj.optString("description").trim(),
                                    associatedPractice = mObj.optString("associatedPractice").trim(),
                                    isCompleted = false
                                )
                            )
                        }
                    }
                }
            }
        }
        val practicesArray = json.optJSONArray("practices")
        val practices = buildList {
            if (practicesArray != null) {
                for (i in 0 until practicesArray.length()) {
                    val item = practicesArray.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }
        val resourcesArray = json.optJSONArray("resources")
        val resources = buildList {
            if (resourcesArray != null) {
                for (i in 0 until resourcesArray.length()) {
                    val item = resourcesArray.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }

        return GrowthPlanDraft(
            focusTheme = json.optString("focusTheme", "Cultivating Inner Clarity").trim(),
            tradition = json.optString("tradition", "Stoicism & Phenomenology").trim(),
            synthesis = json.optString("synthesis", "").trim(),
            milestones = milestones.take(10),
            practices = practices.take(10),
            resources = resources.take(10)
        )
    }

    fun streamSocraticReply(
        thought: Thought,
        priorTurns: List<SocraticMessage>,
        userFollowUp: String
    ): Flow<String> = flow {
        val baseHistory = mutableListOf<Content>(
            content("user") {
                text(
                    "My reflection (#${thought.tag}) titled '${thought.title}':\n${thought.content}"
                )
            },
            content("model") {
                text(
                    buildString {
                        if (thought.analysisInsight.isNotBlank()) {
                            appendLine(thought.analysisInsight)
                        }
                        if (thought.analysisQuestion.isNotBlank()) {
                            appendLine("Question to explore: ${thought.analysisQuestion}")
                        }
                    }.ifBlank { "I am listening. What aspect of this thought feels most alive right now?" }
                )
            }
        )
        priorTurns.forEach { turn ->
            baseHistory.add(
                content(if (turn.isUser) "user" else "model") {
                    text(turn.text)
                }
            )
        }

        val fullReply = runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val chat = model.startChat(history = baseHistory)
            val accumulated = StringBuilder()
            chat.sendMessageStream(userFollowUp).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    emit(accumulated.toString())
                }
            }
            accumulated.toString()
        }

        if (fullReply.isBlank()) {
            throw IllegalStateException("Gemini returned an empty reflection reply.")
        }
    }
}
