package com.aram.pslink

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.job
import kotlinx.coroutines.ensureActive
import java.io.File

/** Runs long file translations under WorkManager so they can survive activity destruction. */
internal class FileTranslationWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        kotlinx.coroutines.currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) runCatching { NativeLlama.cancel() }
        }
        val sourceValue = inputData.getString(KEY_SOURCE) ?: return failure("لم يصل مسار ملف المصدر إلى عامل الترجمة.")
        val outputValue = inputData.getString(KEY_OUTPUT) ?: return failure("لم يصل مسار ملف الإخراج إلى عامل الترجمة.")
        val engine = runCatching {
            TranslationEngine.valueOf(inputData.getString(KEY_ENGINE) ?: TranslationEngine.QWEN_LOCAL.name)
        }.getOrElse { return failure("محرك الترجمة المحدد غير معروف.") }
        val profile = inputData.getString(KEY_PROFILE) ?: "gta6_fusha"
        val preserveProfanity = inputData.getBoolean(KEY_PROFANITY, true)
        // The activity persists these controls in SharedPreferences; keeping them out of WorkManager
        // Data avoids its small serialized-input limit for user-created glossaries.
        val preferences = applicationContext.getSharedPreferences("pslink", Context.MODE_PRIVATE)
        val glossary = preferences.getString("custom_glossary", "").orEmpty()
        val customInstruction = preferences.getString("custom_instruction", "").orEmpty()
        val useVulkan = preferences.getBoolean("vulkan_acceleration", false)
        val source = Uri.parse(sourceValue)
        val output = Uri.parse(outputValue)
        val hadModelLoaded = NativeLlama.isLoaded

        return try {
            setForeground(createForegroundInfo())
            when (engine) {
                TranslationEngine.QWEN_LOCAL -> {
                    val model = applicationContext.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
                        ?.let { File(it, MODEL_FILE) }
                    ensureModelLoaded(applicationContext, model, useVulkan)
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                }
                TranslationEngine.FAST_ML_KIT -> FastTranslator.prepare()
            }

            var processedRecords = 0
            translateFile(
                applicationContext,
                source,
                output,
                engine,
                profile,
                preserveProfanity,
                glossary,
                customInstruction,
            ) { count ->
                processedRecords = count
                if (count % 4 == 0) {
                    setProgress(workDataOf(KEY_PROCESSED to count, KEY_STATUS to "جارٍ حفظ السجلات المترجمة"))
                }
            }
            Result.success(workDataOf(
                KEY_PROCESSED to processedRecords,
                KEY_STATUS to "اكتملت ترجمة الملف وحُفظ الإخراج.",
            ))
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (isStopped) Result.failure(workDataOf(KEY_ERROR to "أُوقفت المهمة أو أُغلقت أثناء التنفيذ."))
            else Result.failure(workDataOf(KEY_ERROR to (error.message ?: "فشلت ترجمة الملف.")))
        } finally {
            if (engine == TranslationEngine.QWEN_LOCAL && !hadModelLoaded && NativeLlama.isLoaded) {
                runCatching { NativeLlama.unload() }
            }
        }
    }

    override fun onStopped() {
        // WorkManager calls this immediately when the user cancels or the system stops the worker.
        NativeLlama.cancel()
        super.onStopped()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = createForegroundInfo()

    private fun failure(message: String) = Result.failure(workDataOf(KEY_ERROR to message))

    private fun createForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Lumen Lingua file translation", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = Notification.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Lumen Lingua")
            .setContentText("تعمل ترجمة الملف في الخلفية")
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_SOURCE = "source_uri"
        const val KEY_OUTPUT = "output_uri"
        const val KEY_ENGINE = "engine"
        const val KEY_PROFILE = "profile"
        const val KEY_PROFANITY = "preserve_profanity"
        const val KEY_PROCESSED = "processed"
        const val KEY_STATUS = "status"
        const val KEY_ERROR = "error"
        private const val CHANNEL_ID = "pslink_file_translation"
        private const val NOTIFICATION_ID = 7052
    }
}
