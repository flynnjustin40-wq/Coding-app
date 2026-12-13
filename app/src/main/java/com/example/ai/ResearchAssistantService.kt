package com.example.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "ResearchAssistant"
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

data class ResearchCitation(
    val index: Int,
    val title: String,
    val uri: String,
)

data class ResearchPlan(
    val title: String,
    val subQuestions: List<String>,
    val keyTopics: List<String>,
)

data class ResearchProgressEvent(
    val phaseLabel: String,
    val plan: ResearchPlan? = null,
    val completedSteps: Int = 0,
    val totalSteps: Int = 4,
    val searchQueries: List<String> = emptyList(),
    val citations: List<ResearchCitation> = emptyList(),
    val streamedMarkdown: String = "",
)

data class ResearchFinalReport(
    val title: String,
    val question: String,
    val markdownBody: String,
    val citations: List<ResearchCitation>,
    val searchQueries: List<String>,
    val subQuestions: List<String>,
)

class ResearchAssistantService {

    private val planSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Concise report title (max 80 chars)"),
            "subQuestions" to Schema.array(
                items = Schema.string(),
                description = "Exactly 2 or 3 focused web research sub-questions that decompose the main question",
            ),
            "keyTopics" to Schema.array(
                items = Schema.string(),
                description = "3 to 5 key technical terms or concepts to verify",
            ),
        ),
    )

    private fun planConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = planSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryPlanModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = planConfig(ThinkingLevel.LOW),
            systemInstruction = content {
                text("You are an autonomous research strategist. Break complex technical and scientific questions into sharp, verifiable web research sub-questions.")
            },
        )
    }

    private val fallbackPlanModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = planConfig(ThinkingLevel.MINIMAL),
            systemInstruction = content {
                text("You are an autonomous research strategist. Break complex technical and scientific questions into sharp, verifiable web research sub-questions.")
            },
        )
    }

    private fun groundedModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            tools = listOf(Tool.googleSearch()),
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are an autonomous deep-research investigator with live Google Search grounding. " +
                        "Investigate thoroughly, verify facts from authoritative web sources, and include concrete evidence, benchmarks, or code examples when helpful."
                )
            },
        )

    private val primarySearchModel: GenerativeModel by lazy {
        groundedModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackSearchModel: GenerativeModel by lazy {
        groundedModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun synthesisModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are a senior technical research analyst compiling a structured, citation-backed report. " +
                        "Write in clean Markdown with clear sections: '## Executive Summary', '## Key Findings', " +
                        "'## Technical Analysis & Examples', and '## Actionable Takeaways'. " +
                        "Cite sources inline using bracketed numbers like [1], [2] that strictly match the provided source index."
                )
            },
        )

    private val primarySynthesisModel: GenerativeModel by lazy {
        synthesisModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackSynthesisModel: GenerativeModel by lazy {
        synthesisModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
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
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun runAutonomousResearch(
        question: String,
        codeContext: String? = null,
        onProgress: (ResearchProgressEvent) -> Unit,
    ): ResearchFinalReport {
        val trimmedQuestion = question.trim()

        // Stage 1: Autonomous Decomposition Plan (Structured JSON)
        onProgress(
            ResearchProgressEvent(
                phaseLabel = "Stage 1/3 · Planning research angles...",
                completedSteps = 0,
                totalSteps = 4,
            )
        )

        val planPrompt = buildString {
            appendLine("Create a focused web research plan for this question:")
            appendLine(trimmedQuestion)
            if (!codeContext.isNullOrBlank()) {
                appendLine()
                appendLine("Optional active code context from the user's IDE:")
                appendLine(codeContext.take(1200))
            }
        }

        val planJson = runWithFallback(primaryPlanModel, fallbackPlanModel) { model ->
            val buf = StringBuilder()
            model.generateContentStream(planPrompt).collect { chunk ->
                buf.append(chunk.text.orEmpty())
            }
            buf.toString()
        }

        val plan = parsePlanJson(planJson, trimmedQuestion)
        val subQuestions = plan.subQuestions.take(3).ifEmpty { listOf(trimmedQuestion) }
        val totalSteps = subQuestions.size + 2 // plan + N searches + synthesis

        onProgress(
            ResearchProgressEvent(
                phaseLabel = "Stage 2/3 · Investigating across the web (${subQuestions.size} angles)...",
                plan = plan,
                completedSteps = 1,
                totalSteps = totalSteps,
            )
        )

        // Stage 2: Grounded Web Investigation for each sub-question
        val citationByUri = linkedMapOf<String, ResearchCitation>()
        val queriesSeen = linkedSetOf<String>()
        val findings = mutableListOf<Pair<String, String>>()

        subQuestions.forEachIndexed { idx, subQ ->
            onProgress(
                ResearchProgressEvent(
                    phaseLabel = "Stage 2/3 · Searching web (${idx + 1}/${subQuestions.size}): ${subQ.take(48)}...",
                    plan = plan,
                    completedSteps = 1 + idx,
                    totalSteps = totalSteps,
                    searchQueries = queriesSeen.toList(),
                    citations = citationByUri.values.toList(),
                )
            )

            val searchPrompt = buildString {
                appendLine("Main research goal: $trimmedQuestion")
                appendLine("Specific angle to investigate using live web search: $subQ")
                appendLine("Provide dense, verified findings with concrete dates, facts, trade-offs, or code patterns.")
            }

            val findingText = runWithFallback(primarySearchModel, fallbackSearchModel) { model ->
                val textBuf = StringBuilder()
                model.generateContentStream(searchPrompt).collect { chunk ->
                    chunk.text?.let { textBuf.append(it) }
                    val meta = chunk.candidates.firstOrNull()?.groundingMetadata
                    meta?.webSearchQueries?.forEach { q ->
                        if (q.isNotBlank()) queriesSeen += q
                    }
                    meta?.groundingChunks?.forEach { gChunk ->
                        val web = gChunk.web
                        val uri = web?.uri
                        if (!uri.isNullOrBlank() && !citationByUri.containsKey(uri)) {
                            val title = web.title?.takeIf { it.isNotBlank() } ?: uri
                            citationByUri[uri] = ResearchCitation(
                                index = citationByUri.size + 1,
                                title = title,
                                uri = uri,
                            )
                        }
                    }
                }
                textBuf.toString()
            }

            findings += subQ to findingText
        }

        val citations = citationByUri.values.toList()
        val queries = queriesSeen.toList()

        // Stage 3: Compile Structured, Cited Report (Streaming!)
        onProgress(
            ResearchProgressEvent(
                phaseLabel = "Stage 3/3 · Compiling structured cited report...",
                plan = plan,
                completedSteps = totalSteps - 1,
                totalSteps = totalSteps,
                searchQueries = queries,
                citations = citations,
            )
        )

        val synthesisPrompt = buildString {
            appendLine("# Research Question")
            appendLine(trimmedQuestion)
            appendLine()
            if (!codeContext.isNullOrBlank()) {
                appendLine("# Active Workspace Code Context")
                appendLine(codeContext.take(1000))
                appendLine()
            }
            appendLine("# Verified Web Investigation Notes")
            findings.forEachIndexed { idx, (q, body) ->
                appendLine("## Angle ${idx + 1}: $q")
                appendLine(body.take(2500))
                appendLine()
            }
            appendLine("# Grounded Source Registry (use these exact citation numbers [1], [2], ...)")
            if (citations.isEmpty()) {
                appendLine("No direct URLs returned; note general verified documentation clearly.")
            } else {
                citations.forEach { c ->
                    appendLine("[${c.index}] ${c.title} — ${c.uri}")
                }
            }
            appendLine()
            appendLine("Compile a clear, structured, well-cited final research report now. Include a short fenced code example when relevant.")
        }

        val reportMarkdown = runWithFallback(primarySynthesisModel, fallbackSynthesisModel) { model ->
            val buf = StringBuilder()
            model.generateContentStream(synthesisPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buf.append(delta)
                    onProgress(
                        ResearchProgressEvent(
                            phaseLabel = "Stage 3/3 · Streaming report...",
                            plan = plan,
                            completedSteps = totalSteps - 1,
                            totalSteps = totalSteps,
                            searchQueries = queries,
                            citations = citations,
                            streamedMarkdown = buf.toString(),
                        )
                    )
                }
            }
            buf.toString()
        }

        return ResearchFinalReport(
            title = plan.title.ifBlank { trimmedQuestion.take(64) },
            question = trimmedQuestion,
            markdownBody = reportMarkdown.trim(),
            citations = citations,
            searchQueries = queries,
            subQuestions = subQuestions,
        )
    }

    private fun parsePlanJson(rawJson: String, fallbackQuestion: String): ResearchPlan {
        if (rawJson.isBlank()) {
            return ResearchPlan(fallbackQuestion.take(64), listOf(fallbackQuestion), emptyList())
        }
        return try {
            val obj = JSONObject(rawJson)
            val title = obj.optString("title", fallbackQuestion.take(64))
            val subArr = obj.optJSONArray("subQuestions")
            val subs = mutableListOf<String>()
            if (subArr != null) {
                for (i in 0 until subArr.length()) {
                    val item = subArr.optString(i).trim()
                    if (item.isNotEmpty()) subs += item
                }
            }
            val topicsArr = obj.optJSONArray("keyTopics")
            val topics = mutableListOf<String>()
            if (topicsArr != null) {
                for (i in 0 until topicsArr.length()) {
                    val item = topicsArr.optString(i).trim()
                    if (item.isNotEmpty()) topics += item
                }
            }
            ResearchPlan(
                title = title,
                subQuestions = subs.ifEmpty { listOf(fallbackQuestion) },
                keyTopics = topics,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Plan JSON parse fallback", e)
            ResearchPlan(fallbackQuestion.take(64), listOf(fallbackQuestion), emptyList())
        }
    }
}
