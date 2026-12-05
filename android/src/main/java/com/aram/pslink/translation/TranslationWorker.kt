package com.aram.pslink.translation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.arm.aichat.AiChat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import org.json.JSONObject
import java.io.File

class TranslationWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val sourcePath = inputData.getString(KEY_SOURCE) ?: return Result.failure(error("Missing source"))
        val modelPath = inputData.getString(KEY_MODEL) ?: return Result.failure(error("Missing model"))
        val outputPath = inputData.getString(KEY_OUTPUT) ?: return Result.failure(error("Missing output"))
        val profile = inputData.getString(KEY_PROFILE) ?: "gta6_fusha"
        val source = File(sourcePath)
        val model = File(modelPath)
        if (!source.isFile || !model.isFile) return Result.failure(error("Source or model is missing"))

        val total = source.bufferedReader(Charsets.UTF_8).use { reader ->
            var count = 0
            while (reader.readLine() != null) count++
            count
        }
        val database = TranslationDatabase(applicationContext)
        val engine = AiChat.getInferenceEngine(applicationContext)
        val temp = File(outputPath + ".tmp")
        temp.parentFile?.mkdirs()
        var processed = 0
        var failed = 0
        var attempts = 0

        return try {
            engine.loadModel(model.absolutePath)
            engine.setSystemPrompt(TranslationProfiles.systemPrompt(profile))
            source.bufferedReader(Charsets.UTF_8).use { reader ->
                temp.bufferedWriter(Charsets.UTF_8).use { writer ->
                    var previous: String? = null
                    while (true) {
                        val raw = reader.readLine() ?: break
                        if (raw.isBlank()) continue
                        val input = JSONObject(raw)
                        val id = firstString(input, "id", "record_id", "uid")
                            ?: throw IllegalArgumentException("Record has no id")
                        val text = firstString(input, "text", "source_text", "source_en", "en", "dialogue", "line", "source")
                            ?: throw IllegalArgumentException("Record $id has no source text")
                        val existing = database.getTarget(id, text)
                        val target = if (existing != null) {
                            existing
                        } else {
                            var translated: String? = null
                            var lastError: Throwable? = null
                            for (attempt in 1..2) {
                                attempts++
                                try {
                                    val prompt = TranslationProfiles.userPrompt(id, text, previous, null)
                                    val output = engine.sendUserPrompt(prompt, 1024).toList().joinToString("")
                                    translated = TranslationProfiles.parseTarget(output, id)
                                    database.save(id, text, translated, "complete", attempt)
                                    break
                                } catch (error: Throwable) {
                                    lastError = error
                                }
                            }
                            if (translated == null) {
                                failed++
                                database.save(id, text, null, "failed", 2)
                                setProgress(workDataOf(KEY_ERROR to (lastError?.message ?: "record failed")))
                            }
                            translated
                        }
                        val output = JSONObject(input.toString())
                        if (target != null) output.put("target_ar", target)
                        writer.append(output.toString()).append('\n')
                        writer.flush()
                        previous = text
                        processed++
                        setProgress(workDataOf(KEY_PROCESSED to processed, KEY_TOTAL to total, KEY_FAILED to failed))
                    }
                }
            }
            check(temp.renameTo(File(outputPath))) { "Could not finalize output file" }
            database.close()
            engine.cleanUp()
            Result.success(workDataOf(KEY_PROCESSED to processed, KEY_TOTAL to total, KEY_FAILED to failed, KEY_ATTEMPTS to attempts))
        } catch (cancelled: CancellationException) {
            database.close()
            engine.cleanUp()
            throw cancelled
        } catch (error: Throwable) {
            database.close()
            engine.cleanUp()
            if (runAttemptCount < 2) Result.retry() else Result.failure(error(error.message ?: "Translation failed"))
        }
    }

    private fun error(message: String) = workDataOf(KEY_ERROR to message)

    private fun firstString(value: JSONObject, vararg keys: String): String? =
        keys.asSequence().map { value.optString(it, "") }.firstOrNull { it.isNotBlank() }

    companion object {
        const val KEY_SOURCE = "source"
        const val KEY_MODEL = "model"
        const val KEY_OUTPUT = "output"
        const val KEY_PROFILE = "profile"
        const val KEY_PROCESSED = "processed"
        const val KEY_TOTAL = "total"
        const val KEY_FAILED = "failed"
        const val KEY_ATTEMPTS = "attempts"
        const val KEY_ERROR = "error"
    }
}
