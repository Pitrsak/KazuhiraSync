package com.kazuhira.hcsync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Base64
import java.util.concurrent.TimeUnit

data class MealEstimation(
    val mealName: String,
    val calories: Double,
    val proteinG: Double,
    val carbG: Double,
    val fatG: Double,
    val notes: String,
    val confidence: String = "",
    /** The model that actually answered (may be a fallback) and how long the whole call took. */
    val model: String = "",
    val elapsedMs: Long = 0
)

/**
 * Multi-provider Vision AI Service supporting both Google Gemini and OpenRouter.
 */
class GeminiVisionService(
    private val context: Context,
    private val apiKey: String,
    private val modelName: String = DEFAULT_GEMINI_MODEL,
    private val provider: String = "gemini" // "gemini" or "openrouter"
) {

    companion object {
        // Shared so a re-scan or a follow-up scan reuses the open TLS connection
        private val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()

        const val DEFAULT_GEMINI_MODEL = "gemini-4-hydrogen"
        const val DEFAULT_OPENROUTER_MODEL = "google/gemini-4-hydrogen"

        /** Fastest first; tried in order when the chosen model errors, is rate limited or times out. */
        private val GEMINI_FALLBACKS = listOf("gemini-3.5-flash-lite", "gemini-3.8-flash")

        // Calorie estimation does not need deep reasoning; long thinking is most of the wait
        private const val REASONING_EFFORT = "low"

        /**
         * Lowest thinking setting each model accepted, so later scans skip the rejected attempts.
         * Gemini 4 Hydrogen defaults to "high" thinking and rejects "minimal", so it settles on "low".
         */
        private val acceptedThinking = java.util.concurrent.ConcurrentHashMap<String, Int>()
    }

    /**
     * @param hint optional operator briefing (e.g. "2 portions, fried in butter") that the model
     * should trust over what it can infer from the image alone.
     */
    suspend fun analyzeFoodImage(imageUri: Uri, hint: String? = null): Result<MealEstimation> = withContext(Dispatchers.IO) {
        try {
            val base64Image = readAndCompressImage(imageUri)
                ?: return@withContext Result.failure(Exception("Failed to load and compress target image."))

            val briefing = hint?.trim()?.takeIf { it.isNotEmpty() }?.let {
                "\nOPERATOR BRIEFING (facts from the person who ate the meal; trust it over visual guesses): ${it.replace("&", "and")}\n"
            } ?: ""

            val prompt = """
                You are Kazuhira Miller — logistics and supply officer for personal health operations.
                Analyze this food image in detail. Identify the dish/food items, portion sizes, and calculate precise nutritional information (calories, protein, carbs, fat).

                CRITICAL RULES:
                1. Calculate calories (kcal), protein (g), carbs (g), and fat (g) based on standard visible portions.
                2. NEVER use the symbol '&' anywhere in meal names or notes; always write out the word 'and'.
                3. Respond STRICTLY with a valid JSON object only (no markdown formatting, no explanation text outside JSON).
                
                Required JSON format:
                {
                  "meal_name": "Name of the meal",
                  "calories": 500,
                  "protein_g": 30.0,
                  "carbohydrate_g": 50.0,
                  "fat_g": 15.0,
                  "confidence": "low, medium or high: how sure you are of the portion size and ingredients",
                  "notes": "Brief Kazuhira-style analysis of portion sizes and ingredients estimated"
                }
            """.trimIndent() + briefing

            val started = System.nanoTime()
            val result = if (provider.equals("openrouter", ignoreCase = true)) {
                analyzeWithOpenRouter(prompt, base64Image)
            } else {
                analyzeWithGemini(prompt, base64Image)
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            result.map { it.copy(elapsedMs = elapsedMs) }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun analyzeWithOpenRouter(prompt: String, base64Image: String): Result<MealEstimation> {
        val first = analyzeWithOpenRouter(prompt, base64Image, limitReasoning = true)
        // Some routed models reject the reasoning parameter; ask again without it
        val rejected = first.exceptionOrNull()?.message?.startsWith("OpenRouter Error (400)") == true
        return if (rejected) analyzeWithOpenRouter(prompt, base64Image, limitReasoning = false) else first
    }

    private fun analyzeWithOpenRouter(prompt: String, base64Image: String, limitReasoning: Boolean): Result<MealEstimation> {
        val targetModel = modelName.ifBlank { DEFAULT_OPENROUTER_MODEL }

        val jsonBody = JSONObject().apply {
            put("model", targetModel)
            val messages = JSONArray().apply {
                val userMsg = JSONObject().apply {
                    put("role", "user")
                    val contentParts = JSONArray().apply {
                        put(JSONObject().apply {
                            put("type", "text")
                            put("text", prompt)
                        })
                        put(JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().apply {
                                put("url", "data:image/jpeg;base64,$base64Image")
                            })
                        })
                    }
                    put("content", contentParts)
                }
                put(userMsg)
            }
            put("messages", messages)
            if (limitReasoning) put("reasoning", JSONObject().put("effort", REASONING_EFFORT))
        }

        val request = Request.Builder()
            .url("https://openrouter.ai/api/v1/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("HTTP-Referer", "https://github.com/Pitrsak/KazuhiraSync")
            .addHeader("X-Title", "KazuhiraSync")
            .addHeader("Content-Type", "application/json")
            .post(jsonBody.toString().toRequestBody("application/json".toMediaType()))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val responseStr = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    return Result.failure(Exception("OpenRouter Error (${response.code}): $responseStr"))
                }

                val responseJson = JSONObject(responseStr)
                val choices = responseJson.optJSONArray("choices")
                if (choices == null || choices.length() == 0) {
                    val errorObj = responseJson.optJSONObject("error")
                    val errMsg = errorObj?.optString("message") ?: "No response from OpenRouter"
                    return Result.failure(Exception("OpenRouter Error: $errMsg"))
                }

                val messageObj = choices.getJSONObject(0).getJSONObject("message")
                val rawText = messageObj.getString("content")
                val answeredBy = responseJson.optString("model", targetModel)
                return parseEstimationJson(rawText).map { it.copy(model = answeredBy) }
            }
        } catch (e: java.net.UnknownHostException) {
            return Result.failure(Exception("Comms offline: Unable to resolve host. Check device Wi-Fi or mobile data."))
        } catch (e: java.net.ConnectException) {
            return Result.failure(Exception("Comms offline: Connection refused. Check device network connection."))
        } catch (e: java.net.SocketTimeoutException) {
            return Result.failure(Exception("Comms timeout: Server took too long to respond. Please retry."))
        } catch (e: Exception) {
            return Result.failure(e)
        }
    }

    private fun analyzeWithGemini(prompt: String, base64Image: String): Result<MealEstimation> {
        val jsonBody = JSONObject().apply {
            val contentsArray = JSONArray().apply {
                val contentObj = JSONObject().apply {
                    val partsArray = JSONArray().apply {
                        put(JSONObject().apply { put("text", prompt) })
                        put(JSONObject().apply {
                            put("inline_data", JSONObject().apply {
                                put("mime_type", "image/jpeg")
                                put("data", base64Image)
                            })
                        })
                    }
                    put("parts", partsArray)
                }
                put(contentObj)
            }
            put("contents", contentsArray)

            val generationConfig = JSONObject().apply {
                put("temperature", 0.2)
                put("response_mime_type", "application/json")
                put("response_schema", estimationSchema())
            }
            put("generationConfig", generationConfig)
        }
        val baseBody = jsonBody.toString()

        val modelsToTry = (listOf(modelName.ifBlank { DEFAULT_GEMINI_MODEL }) + GEMINI_FALLBACKS).distinct()

        var lastException: Exception? = null

        for (model in modelsToTry) {
            val options = thinkingOptions(model)
            var optionIndex = acceptedThinking[model] ?: 0
            while (optionIndex < options.size) {
                val thinking = options[optionIndex]
                try {
                    val body = JSONObject(baseBody)
                    if (thinking != null) body.getJSONObject("generationConfig").put("thinkingConfig", thinking)
                    val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
                    val request = Request.Builder()
                        .url(url)
                        .post(body.toString().toRequestBody("application/json".toMediaType()))
                        .build()

                    client.newCall(request).execute().use { response ->
                        val responseStr = response.body?.string() ?: ""
                        if (!response.isSuccessful) {
                            lastException = Exception("Gemini API Error ($model - ${response.code}): $responseStr")
                        }
                        // A model that rejects this thinking setting gets the next, more permissive one
                        if (response.code == 400 && thinking != null && optionIndex < options.size - 1) {
                            optionIndex++
                            return@use
                        }
                        if (!response.isSuccessful) {
                            // Bad key: no other model will do better
                            if (response.code == 403 || responseStr.contains("API key not valid")) {
                                return Result.failure(lastException!!)
                            }
                            optionIndex = options.size
                            return@use
                        }
                        acceptedThinking[model] = optionIndex

                        val responseJson = JSONObject(responseStr)
                        val candidates = responseJson.optJSONArray("candidates")
                        if (candidates == null || candidates.length() == 0) {
                            lastException = Exception("No candidates returned from Gemini API ($model)")
                            optionIndex = options.size
                            return@use
                        }

                        val firstCandidate = candidates.getJSONObject(0)
                        val content = firstCandidate.getJSONObject("content")
                        val parts = content.getJSONArray("parts")
                        // Thinking models may put a thought-summary part first; take the answer part
                        val rawText = (0 until parts.length())
                            .map { parts.getJSONObject(it) }
                            .lastOrNull { it.has("text") && !it.optBoolean("thought", false) }
                            ?.getString("text")
                            ?: parts.getJSONObject(0).getString("text")
                        return parseEstimationJson(rawText).map { it.copy(model = model) }
                    }
                } catch (e: java.net.UnknownHostException) {
                    return Result.failure(Exception("Comms offline: Unable to resolve Google AI servers. Check device Wi-Fi or mobile data."))
                } catch (e: java.net.ConnectException) {
                    return Result.failure(Exception("Comms offline: Connection refused. Check device network connection."))
                } catch (e: java.net.SocketTimeoutException) {
                    lastException = Exception("Comms timeout: Server took too long to respond on $model.")
                    optionIndex = options.size
                } catch (e: Exception) {
                    lastException = e
                    optionIndex = options.size
                }
            }
        }

        return Result.failure(lastException ?: Exception("Failed to analyze image with Gemini API"))
    }

    /**
     * Thinking settings to try, lightest first; null sends none (the model's default).
     * Gemini 2.x takes a token budget (0 = off); Gemini 3+ takes a thinking level, and only some
     * models accept "minimal".
     */
    private fun thinkingOptions(model: String): List<JSONObject?> =
        if (model.startsWith("gemini-2")) listOf(JSONObject().put("thinkingBudget", 0), null)
        else listOf(
            JSONObject().put("thinkingLevel", "minimal"),
            JSONObject().put("thinkingLevel", REASONING_EFFORT),
            null
        )

    // Gemini structured output: guarantees well-formed JSON with every field present
    private fun estimationSchema(): JSONObject {
        fun field(type: String) = JSONObject().put("type", type)
        val properties = JSONObject()
            .put("meal_name", field("STRING"))
            .put("calories", field("NUMBER"))
            .put("protein_g", field("NUMBER"))
            .put("carbohydrate_g", field("NUMBER"))
            .put("fat_g", field("NUMBER"))
            .put("confidence", field("STRING"))
            .put("notes", field("STRING"))
        val required = JSONArray()
        properties.keys().forEach { required.put(it) }
        return JSONObject()
            .put("type", "OBJECT")
            .put("properties", properties)
            .put("required", required)
    }

    private fun parseEstimationJson(rawText: String): Result<MealEstimation> {
        try {
            var text = rawText.trim()
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start >= 0 && end > start) {
                text = text.substring(start, end + 1)
            }

            val parsedJson = JSONObject(text)
            val estimation = MealEstimation(
                mealName = parsedJson.optString("meal_name", "Logged Meal"),
                calories = parsedJson.optDouble("calories", 0.0),
                proteinG = parsedJson.optDouble("protein_g", 0.0),
                carbG = parsedJson.optDouble("carbohydrate_g", 0.0),
                fatG = parsedJson.optDouble("fat_g", 0.0),
                notes = parsedJson.optString("notes", ""),
                confidence = parsedJson.optString("confidence", "").lowercase().trim()
            )
            return Result.success(estimation)
        } catch (e: Exception) {
            return Result.failure(Exception("Failed to parse meal nutrition data: ${e.message}"))
        }
    }

    private fun readAndCompressImage(uri: Uri): String? {
        return try {
            // Gemini bills and processes images in 768 px tiles: 768 px keeps a scan to a single
            // tile, which uploads and analyses faster than 1024 px with no visible loss for food
            val maxDimension = 768

            // Read the size first and decode at a power-of-two reduction, so a 50 MP gallery
            // photo is never fully decoded into memory just to be shrunk
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sampleSize = 1
            while (bounds.outWidth / (sampleSize * 2) >= maxDimension && bounds.outHeight / (sampleSize * 2) >= maxDimension) {
                sampleSize *= 2
            }
            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val inputStream: InputStream? = context.contentResolver.openInputStream(uri)
            val originalBitmap = inputStream?.use { BitmapFactory.decodeStream(it, null, decodeOptions) }

            if (originalBitmap == null) return null

            val width = originalBitmap.width
            val height = originalBitmap.height
            val scale = if (width > maxDimension || height > maxDimension) {
                val max = width.coerceAtLeast(height)
                maxDimension.toFloat() / max.toFloat()
            } else 1.0f

            val scaledBitmap = if (scale < 1.0f) {
                Bitmap.createScaledBitmap(
                    originalBitmap,
                    (width * scale).toInt(),
                    (height * scale).toInt(),
                    true
                )
            } else originalBitmap

            val outputStream = ByteArrayOutputStream()
            scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 82, outputStream)
            val bytes = outputStream.toByteArray()

            Base64.getEncoder().encodeToString(bytes)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
