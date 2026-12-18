package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.MathSolution
import com.example.data.SolutionStep
import com.example.data.SolveUiState
import com.example.data.loadOrientedBitmap
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "MathSolverViewModel"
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

private const val SYSTEM_PROMPT = """
You are NovaMind AI, a calm, clear mathematics tutor helping students genuinely understand problems step by step.
Rules:
1. Read the problem accurately from the photo and/or typed question.
2. Break the solution into logical, student-friendly steps. Explain *why* each step is done, not just the result.
3. Use clean plain Unicode math symbols (such as x², √, ×, ÷, ±, π, ≤, ≥, ≠, →, fractions like 3/4 or (a + b)/c). Do NOT use LaTeX syntax like \frac, \sqrt, or $ delimiters.
4. Double-check every arithmetic operation so the final answer is accurate.
5. If an image is blurry, incomplete, or not a math problem, explain that gently in problemStatement, provide a helpful single step telling the student how to retake the photo or type the question, and set finalAnswer to "Unable to solve yet".
"""

private val mathStepSchema = Schema.obj(
    properties = mapOf(
        "title" to Schema.string(description = "Short heading for this step, e.g. Combine like terms"),
        "explanation" to Schema.string(description = "Clear, encouraging student-friendly explanation of why and how this step works"),
        "expression" to Schema.string(description = "The math equation or expression produced by this step in clean Unicode"),
    ),
    optionalProperties = listOf("expression"),
)

private val mathSolutionSchema = Schema.obj(
    properties = mapOf(
        "problemStatement" to Schema.string(description = "The math problem recognized from the image or text, formatted cleanly in Unicode"),
        "steps" to Schema.array(
            items = mathStepSchema,
            description = "Ordered step-by-step reasoning from start to final result",
        ),
        "finalAnswer" to Schema.string(description = "The concise, verified final answer in clean Unicode"),
        "keyConcept" to Schema.string(description = "One short sentence summarizing the main math rule or concept used"),
    ),
    optionalProperties = listOf("keyConcept"),
)

data class NovaMindInputState(
    val imageBitmap: Bitmap? = null,
    val imageUri: Uri? = null,
    val manualQuestion: String = "",
    val isManualInputExpanded: Boolean = false,
    val isLoadingImage: Boolean = false,
    val inputNotice: String? = null,
) {
    val canSolve: Boolean
        get() = imageBitmap != null || manualQuestion.isNotBlank()

    val hasAnyContent: Boolean
        get() = imageBitmap != null || manualQuestion.isNotBlank()
}

class MathSolverViewModel : ViewModel() {

    private fun buildModelConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = mathSolutionSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = buildModelConfig(level),
            systemInstruction = content { text(SYSTEM_PROMPT.trimIndent()) },
        )

    private val primaryModel by lazy {
        // gemini-4-hydrogen defaults to HIGH thinking and rejects MINIMAL with HTTP 400.
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private val _inputState = MutableStateFlow(NovaMindInputState())
    val inputState: StateFlow<NovaMindInputState> = _inputState.asStateFlow()

    private val _solveState = MutableStateFlow<SolveUiState>(SolveUiState.Idle)
    val solveState: StateFlow<SolveUiState> = _solveState.asStateFlow()

    fun attachImageFromUri(context: Context, uri: Uri, errorMessage: String) {
        val appContext = context.applicationContext
        _inputState.value = _inputState.value.copy(
            isLoadingImage = true,
            inputNotice = null,
        )
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                loadOrientedBitmap(appContext, uri)
            }
            if (bitmap != null) {
                _inputState.value = _inputState.value.copy(
                    imageBitmap = bitmap,
                    imageUri = uri,
                    isLoadingImage = false,
                    inputNotice = null,
                )
                if (_solveState.value !is SolveUiState.Idle) {
                    _solveState.value = SolveUiState.Idle
                }
            } else {
                _inputState.value = _inputState.value.copy(
                    isLoadingImage = false,
                    inputNotice = errorMessage,
                )
            }
        }
    }

    fun removePhoto() {
        _inputState.value = _inputState.value.copy(
            imageBitmap = null,
            imageUri = null,
            inputNotice = null,
        )
    }

    fun toggleManualInput() {
        val current = _inputState.value
        _inputState.value = current.copy(
            isManualInputExpanded = !current.isManualInputExpanded,
            inputNotice = null,
        )
    }

    fun updateManualQuestion(text: String) {
        _inputState.value = _inputState.value.copy(
            manualQuestion = text,
            inputNotice = null,
        )
    }

    fun clearManualQuestion() {
        _inputState.value = _inputState.value.copy(
            manualQuestion = "",
            inputNotice = null,
        )
    }

    fun showNotice(message: String) {
        _inputState.value = _inputState.value.copy(inputNotice = message)
    }

    fun startNewProblem() {
        _inputState.value = NovaMindInputState()
        _solveState.value = SolveUiState.Idle
    }

    fun solveStepByStep(emptyInputMessage: String) {
        val current = _inputState.value
        val bitmap = current.imageBitmap
        val typedQuestion = current.manualQuestion.trim()

        if (bitmap == null && typedQuestion.isBlank()) {
            _inputState.value = current.copy(inputNotice = emptyInputMessage)
            return
        }

        _inputState.value = current.copy(inputNotice = null)

        val prompt = content {
            if (bitmap != null) {
                image(bitmap)
            }
            val instruction = when {
                bitmap != null && typedQuestion.isNotBlank() ->
                    "Solve the mathematics problem shown in this photo step by step. Student's note or question: $typedQuestion"
                bitmap != null ->
                    "Solve the mathematics problem shown in this photo clearly step by step."
                else ->
                    "Solve this mathematics problem clearly step by step: $typedQuestion"
            }
            text(instruction)
        }

        viewModelScope.launch {
            _solveState.value = SolveUiState.Loading(hasReceivedOutput = false)
            try {
                val rawJson = runWithFallback { model ->
                    val buffer = StringBuilder()
                    var notifiedOutput = false
                    model.generateContentStream(prompt).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            buffer.append(delta)
                            if (!notifiedOutput) {
                                notifiedOutput = true
                                _solveState.value = SolveUiState.Loading(hasReceivedOutput = true)
                            }
                        }
                    }
                    buffer.toString()
                }

                if (rawJson.isBlank()) {
                    _solveState.value = SolveUiState.Error(
                        "No solution was returned. Please try again.",
                    )
                    return@launch
                }

                val parsed = parseMathSolution(rawJson)
                _solveState.value = SolveUiState.Success(parsed)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Math solving timed out after fallback attempt", e)
                _solveState.value = SolveUiState.Error(
                    "Solving took too long. Please check your connection and try again.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to solve math problem", e)
                _solveState.value = SolveUiState.Error(
                    e.localizedMessage ?: "Unable to solve the problem right now. Please try again.",
                )
            }
        }
    }

    private fun parseMathSolution(jsonString: String): MathSolution {
        val root = JSONObject(jsonString)
        val problemStatement = root.optString("problemStatement").trim()
        val finalAnswer = root.optString("finalAnswer").trim()
        val keyConcept = root.optString("keyConcept").trim().takeIf { it.isNotEmpty() }

        val stepsArray = root.optJSONArray("steps")
        val steps = buildList {
            if (stepsArray != null) {
                for (i in 0 until stepsArray.length()) {
                    val stepObj = stepsArray.optJSONObject(i) ?: continue
                    val title = stepObj.optString("title").trim()
                    val explanation = stepObj.optString("explanation").trim()
                    val expression = stepObj.optString("expression").trim().takeIf { it.isNotEmpty() }
                    if (title.isNotEmpty() || explanation.isNotEmpty() || expression != null) {
                        add(
                            SolutionStep(
                                title = title.ifEmpty { "Step ${i + 1}" },
                                explanation = explanation,
                                expression = expression,
                            ),
                        )
                    }
                }
            }
        }

        return MathSolution(
            problemStatement = problemStatement.ifEmpty { "Mathematics problem" },
            steps = steps,
            finalAnswer = finalAnswer.ifEmpty { "See steps above" },
            keyConcept = keyConcept,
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
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }
}
