package com.example.core.network

import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.core.error.Failure
import com.example.core.utils.Either
import kotlinx.coroutines.delay
import java.io.IOException
import retrofit2.HttpException

object GeminiService {
    private const val TAG = "GeminiService"
    private const val MODEL_NAME = "gemini-3.5-flash"

    /**
     * Executes the Gemini request, applies validation, backoff and retries, and returns Either.
     */
    suspend fun analyze(
        promptKey: String,
        variables: Map<String, String>,
        imageBytes: ByteArray? = null
    ): Either<Failure, String> {
        val apiKey = BuildConfig.GEMINI_API_KEY
        if (apiKey.isEmpty() || apiKey == "MY_GEMINI_API_KEY") {
            return Either.Left(Failure.AuthFailure("Gemini API Key is not configured. Please enter the key securely in the Secrets panel in AI Studio."))
        }

        // 1. Validate image format and size
        if (imageBytes != null) {
            val sizeValidation = com.example.core.utils.Validators.validateImageFile(imageBytes.size.toLong(), "jpg")
            if (sizeValidation is Either.Left) {
                return Either.Left(Failure.ImageFailure(sizeValidation.value))
            }
        }

        // 2. Build template prompt and validate
        val promptText = try {
            PromptTemplateEngine.buildPrompt(promptKey, variables)
        } catch (e: PromptTemplateEngine.MissingPromptVariableException) {
            return Either.Left(Failure.ValidationFailure(e.localizedMessage ?: "Missing prompt variable", e.variableName))
        } catch (e: Exception) {
            return Either.Left(Failure.ValidationFailure(e.localizedMessage ?: "Invalid prompt variables", "prompt"))
        }

        // Build parts list
        val parts = mutableListOf<Part>()
        parts.add(Part(text = promptText))
        if (imageBytes != null) {
            val base64Image = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
            parts.add(Part(inlineData = InlineData(mimeType = "image/jpeg", data = base64Image)))
        }

        val request = GenerateContentRequest(
            contents = listOf(Content(parts = parts)),
            generationConfig = if (promptKey == "summarize" || promptKey == "classify") {
                GenerationConfig(responseMimeType = "application/json", temperature = 0.4f)
            } else {
                GenerationConfig(temperature = 0.5f)
            }
        )

        // 3. Retry with exponential backoff: 1s -> 2s -> 4s, limit 3 attempts
        var lastException: Exception? = null
        var delayMs = 1000L
        for (attempt in 1..3) {
            try {
                val response = RetrofitClient.apiService.generateContent(
                    model = MODEL_NAME,
                    apiKey = apiKey,
                    request = request
                )
                val responseText = response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
                    ?: return Either.Left(Failure.GeminiFailure("No response generated from Gemini."))

                // 4. Sanitize: Strip PII patterns from AI response before returning
                val sanitizedText = sanitizePII(responseText)
                return Either.Right(sanitizedText)
            } catch (e: HttpException) {
                Log.e(TAG, "HTTP Exception on attempt $attempt: ${e.code()}", e)
                lastException = e
                if (e.code() == 429) {
                    if (attempt == 3) {
                        return Either.Left(Failure.RateLimitFailure("Gemini API quota exceeded (429). Please try again later."))
                    }
                }
            } catch (e: IOException) {
                Log.e(TAG, "Network IO Exception on attempt $attempt", e)
                lastException = e
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected exception on attempt $attempt", e)
                return Either.Left(Failure.GeminiFailure(e.localizedMessage ?: "Unknown API exception"))
            }

            if (attempt < 3) {
                delay(delayMs)
                delayMs *= 2
            }
        }

        val errorMsg = lastException?.localizedMessage ?: "Connection error"
        return if (lastException is HttpException && lastException.code() == 429) {
            Either.Left(Failure.RateLimitFailure("Gemini API quota exceeded (429)."))
        } else {
            Either.Left(Failure.NetworkFailure("Failed after 3 attempts: $errorMsg"))
        }
    }

    /**
     * Sanitizes response strings by substituting matching sensitive PII patterns.
     */
    fun sanitizePII(text: String): String {
        val emailRegex = "[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}".toRegex()
        val phoneRegex = "\\+?[0-9]{1,4}?[-.\\s]?\\(?[0-9]{1,3}?\\)?[-.\\s]?[0-9]{1,4}[-.\\s]?[0-9]{1,4}[-.\\s]?[0-9]{1,9}".toRegex()
        
        var clean = text.replace(emailRegex, "[REDACTED_EMAIL]")
        // Replace phone numbers if they are of logical length (to avoid matching normal short digits)
        clean = phoneRegex.replace(clean) { match ->
            if (match.value.replace(Regex("[^0-9]"), "").length >= 7) {
                "[REDACTED_PHONE]"
            } else {
                match.value
            }
        }
        return clean
    }
}
