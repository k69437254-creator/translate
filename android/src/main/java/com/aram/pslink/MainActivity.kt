package com.aram.pslink

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream

private const val MODEL_REPO = "Qwen/Qwen2.5-0.5B-Instruct-GGUF"
internal const val MODEL_FILE = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
private const val MODEL_SIZE = "نحو 491 MB"
internal const val MODEL_SIZE_BYTES = 491_400_032L
private const val MODEL_URL = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"

internal enum class TranslationEngine(val label: String) {
    QWEN_LOCAL("Qwen 0.5B — حوار سريع ومحلي"),
    FAST_ML_KIT("ML Kit — سريع وفوري")
}

private enum class Destination(val title: String, val icon: ImageVector) {
    TEXT("النص", Icons.Default.Translate),
    FILES("الملفات", Icons.Default.FolderOpen),
    IMAGE("الصورة", Icons.Default.Image),
    AUDIO("الصوت", Icons.Default.Mic),
    SETTINGS("الإعدادات", Icons.Default.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PSLinkApp() }
    }

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PSLinkApp() {
    val context = LocalContext.current
    val activity = context as Activity
    val prefs = remember { context.getSharedPreferences("pslink", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var destination by remember { mutableStateOf(Destination.TEXT) }
    var profile by remember { mutableStateOf(prefs.getString("profile", "gta6_fusha") ?: "gta6_fusha") }
    var preserveProfanity by remember { mutableStateOf(prefs.getBoolean("preserve_profanity", true)) }
    var customGlossary by remember { mutableStateOf(prefs.getString("custom_glossary", "") ?: "") }
    var customInstruction by remember { mutableStateOf(prefs.getString("custom_instruction", "") ?: "") }
    var backgroundWorkId by remember { mutableStateOf(prefs.getString("background_work_id", null)?.let { runCatching { UUID.fromString(it) }.getOrNull() }) }
    var selectedEngine by remember { mutableStateOf(runCatching { TranslationEngine.valueOf(prefs.getString("translation_engine", TranslationEngine.QWEN_LOCAL.name)!!) }.getOrDefault(TranslationEngine.QWEN_LOCAL)) }
    var modelLoaded by remember { mutableStateOf(NativeLlama.isLoaded) }
    var fastTranslatorReady by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(backgroundWorkId != null) }
    var status by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var downloadMessage by remember { mutableStateOf("النموذج غير مثبت") }
    var downloadProgress by remember { mutableStateOf("") }
    var textInput by remember { mutableStateOf("") }
    var textOutput by remember { mutableStateOf("") }
    var textProgress by remember { mutableIntStateOf(0) }
    var fileUri by remember { mutableStateOf<Uri?>(null) }
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var audioUri by remember { mutableStateOf<Uri?>(null) }
    var mediaStatus by remember { mutableStateOf("") }
    var extractedText by remember { mutableStateOf("") }
    var mediaTranslation by remember { mutableStateOf("") }
    var translatedRecords by remember { mutableIntStateOf(0) }

    val modelPath = remember(context) {
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { java.io.File(it, MODEL_FILE) }
    }
    val modelExists = modelPath?.let { it.isFile && it.length() == MODEL_SIZE_BYTES } == true
    val engineReady = when (selectedEngine) {
        TranslationEngine.QWEN_LOCAL -> modelLoaded
        TranslationEngine.FAST_ML_KIT -> fastTranslatorReady
    }

    LaunchedEffect(selectedEngine) {
        if (selectedEngine != TranslationEngine.FAST_ML_KIT) return@LaunchedEffect
        try {
            status = "جارٍ تجهيز نموذج الترجمة السريع…"
            FastTranslator.prepare()
            fastTranslatorReady = true
            status = "المترجم السريع جاهز للعمل دون اتصال."
        } catch (e: Exception) {
            fastTranslatorReady = false
            status = "تعذّر تجهيز نموذج الترجمة السريع: ${e.localizedMessage ?: "أعد المحاولة"}"
        }
    }

    fun runTranslation(action: suspend () -> Unit) {
        if (busy) return
        job = scope.launch {
            busy = true
            startTranslationService(context)
            try {
                action()
            } catch (e: kotlinx.coroutines.CancellationException) {
                status = "أُوقفت العملية بأمان. لم يتغير ملف المصدر."
            } catch (e: Exception) {
                status = e.localizedMessage ?: "حدث خطأ أثناء الترجمة."
            } finally {
                context.stopService(Intent(context, TranslationService::class.java))
                busy = false
                job = null
            }
        }
    }

    fun startModelDownload() {
        runTranslation {
            downloadMessage = "جارٍ تنزيل النموذج مباشرة مع دعم الاستئناف…"
            downloadProgress = ""
            val installed = installModel(context) { downloaded, total ->
                downloadProgress = if (total > 0) "${(downloaded * 100 / total).toInt()}% · ${formatBytes(downloaded)} من ${formatBytes(total)}" else "تم تنزيل ${formatBytes(downloaded)}…"
            }
            downloadMessage = "اكتمل تنزيل النموذج والتحقق من بصمته. اضغط تحميل النموذج للتشغيل."
            downloadProgress = "${formatBytes(installed.length())} · ملف صالح"
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            fileUri = uri
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> imageUri = uri }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> audioUri = uri }
    val outputPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { outputUri ->
        val inputUri = fileUri
        if (outputUri != null && inputUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    outputUri,
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val request = OneTimeWorkRequestBuilder<FileTranslationWorker>()
                .setInputData(workDataOf(
                    FileTranslationWorker.KEY_SOURCE to inputUri.toString(),
                    FileTranslationWorker.KEY_OUTPUT to outputUri.toString(),
                    FileTranslationWorker.KEY_ENGINE to selectedEngine.name,
                    FileTranslationWorker.KEY_PROFILE to profile,
                    FileTranslationWorker.KEY_PROFANITY to preserveProfanity,
                ))
                .addTag("pslink-file-translation")
                .build()
            backgroundWorkId = request.id
            prefs.edit().putString("background_work_id", request.id.toString()).apply()
            translatedRecords = 0
            busy = true
            status = "أُرسلت المهمة إلى مدير المهام الخلفية؛ يمكنك مغادرة الشاشة بأمان."
            WorkManager.getInstance(context).enqueueUniqueWork(
                "pslink-file-translation",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }

    LaunchedEffect(backgroundWorkId) {
        val activeId = backgroundWorkId ?: return@LaunchedEffect
        while (backgroundWorkId == activeId) {
            val info = withContext(Dispatchers.IO) {
                WorkManager.getInstance(context).getWorkInfoById(activeId).get()
            } ?: break
            translatedRecords = info.progress.getInt(FileTranslationWorker.KEY_PROCESSED, translatedRecords)
            if (info.state.isFinished) {
                busy = false
                status = if (info.state == androidx.work.WorkInfo.State.SUCCEEDED) {
                    "اكتملت ترجمة الملف وحُفظت نسخة جديدة."
                } else {
                    info.outputData.getString(FileTranslationWorker.KEY_ERROR)
                        ?: if (info.state == androidx.work.WorkInfo.State.CANCELLED) "أُلغيت مهمة الملف." else "فشلت مهمة ترجمة الملف."
                }
                backgroundWorkId = null
                prefs.edit().remove("background_work_id").apply()
                break
            }
            busy = true
            status = info.progress.getString(FileTranslationWorker.KEY_STATUS)
                ?: "المهمة تعمل في الخلفية — السجلات المكتملة: $translatedRecords"
            delay(500)
        }
    }

    DisposableEffect(busy) {
        if (busy) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFC4AEFF), secondary = Color(0xFF9B84E8), background = Color(0xFF0B0A10),
        surface = Color(0xFF17151F), surfaceVariant = Color(0xFF292633), onBackground = Color(0xFFF5F1FA)
    )) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("PS-Link", fontWeight = FontWeight.Bold)
                            Text("ترجمة ذكية حقيقية · English → العربية", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
                )
            },
            bottomBar = {
                NavigationBar(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars), containerColor = MaterialTheme.colorScheme.surface) {
                    Destination.values().forEach { item ->
                        NavigationBarItem(
                            selected = destination == item,
                            onClick = { destination = item },
                            icon = { Icon(item.icon, contentDescription = item.title) },
                            label = { Text(item.title) }
                        )
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (destination) {
                    Destination.TEXT -> TextDestination(
                        input = textInput,
                        output = textOutput,
                        progress = textProgress,
                        busy = busy,
                        status = status,
                        modelReady = engineReady,
                        onInput = { textInput = it },
                        onTranslate = {
                            runTranslation {
                                textOutput = ""
                                textProgress = 0
                                status = "جارٍ تشغيل المترجم الفوري المحلي…"
                                textOutput = translateChunks(context, textInput, selectedEngine, profile, preserveProfanity, customGlossary, customInstruction, onPartial = { textOutput = it }) { done, total ->
                                    textProgress = done
                                    status = "جارٍ ترجمة المقطع $done من $total…"
                                }
                                status = "اكتملت الترجمة."
                            }
                        },
                        onClear = { textInput = ""; textOutput = ""; textProgress = 0 },
                        onCopy = { clipboard.setText(AnnotatedString(textOutput)); status = "نُسخت الترجمة إلى الحافظة." },
                        onCancel = { NativeLlama.cancel(); job?.cancel() }
                    )
                    Destination.FILES -> FilesDestination(
                        fileUri = fileUri,
                        busy = busy,
                        status = status,
                        modelReady = engineReady,
                        records = translatedRecords,
                        context = context,
                        onPick = { filePicker.launch(arrayOf("application/json", "application/x-ndjson", "text/plain", "*/*")) },
                        onTranslate = {
                            val selected = fileUri ?: return@FilesDestination
                            val name = DocumentFile.fromSingleUri(context, selected)?.name.orEmpty()
                            outputPicker.launch(if (name.endsWith(".txt", true)) "pslink_translated.txt" else "pslink_translated.jsonl")
                        },
                        onCancel = { backgroundWorkId?.let { WorkManager.getInstance(context).cancelWorkById(it) } }
                    )
                    Destination.IMAGE -> ImageDestination(
                        uri = imageUri,
                        extracted = extractedText,
                        translation = mediaTranslation,
                        busy = busy,
                        status = mediaStatus,
                        modelReady = engineReady,
                        onPick = { imagePicker.launch("image/*") },
                        onTranslate = {
                            val selected = imageUri ?: return@ImageDestination
                            runTranslation {
                                mediaStatus = "جارٍ قراءة النص من الصورة عبر ML Kit…"
                                val text = withContext(Dispatchers.IO) {
                                    val image = InputImage.fromFilePath(context, selected)
                                    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                                    try { Tasks.await(recognizer.process(image)).text } finally { recognizer.close() }
                                }
                                if (text.isBlank()) error("لم يُعثر على نص مقروء. جرّب صورة أوضح وبالكتابة اللاتينية.")
                                extractedText = text
                                mediaTranslation = translateChunks(context, text, selectedEngine, profile, preserveProfanity, customGlossary, customInstruction) { done, total -> mediaStatus = "ترجمة النص المستخرج: $done/$total" }
                                mediaStatus = "اكتمل استخراج النص وترجمته محليًا."
                            }
                        },
                        onCancel = { NativeLlama.cancel(); job?.cancel() }
                    )
                    Destination.AUDIO -> AudioDestination(
                        uri = audioUri,
                        transcript = extractedText,
                        translation = mediaTranslation,
                        busy = busy,
                        status = mediaStatus,
                        modelReady = engineReady,
                        onPick = { audioPicker.launch(arrayOf("audio/mpeg", "audio/wav", "audio/flac", "audio/mp4", "audio/ogg", "audio/*")) },
                        onTranslate = {
                            val selected = audioUri ?: return@AudioDestination
                            runTranslation {
                                mediaStatus = "جارٍ فحص خدمة التعرف الصوتي المحلية…"
                                val transcript = transcribeEnglishAudio(context, selected) { message -> mediaStatus = message }
                                if (transcript.isBlank()) error("لم تُنتج خدمة التعرف نصًا. تحقق من الملف وصيغته.")
                                extractedText = transcript
                                mediaTranslation = translateChunks(context, transcript, selectedEngine, profile, preserveProfanity, customGlossary, customInstruction) { done, total -> mediaStatus = "ترجمة التفريغ: $done/$total" }
                                mediaStatus = "اكتمل تفريغ الصوت وترجمته محليًا."
                            }
                        },
                        onCancel = { NativeLlama.cancel(); job?.cancel() }
                    )
                    Destination.SETTINGS -> SettingsDestination(
                        profile = profile,
                        preserveProfanity = preserveProfanity,
                        selectedEngine = selectedEngine,
                        customGlossary = customGlossary,
                        customInstruction = customInstruction,
                        modelExists = modelExists,
                        modelLoaded = modelLoaded,
                        downloadMessage = downloadMessage,
                        downloadProgress = downloadProgress,
                        busy = busy,
                        onProfile = { profile = it; prefs.edit().putString("profile", it).apply() },
                        onProfanity = { preserveProfanity = it; prefs.edit().putBoolean("preserve_profanity", it).apply() },
                        onGlossary = { customGlossary = it; prefs.edit().putString("custom_glossary", it).apply() },
                        onCustomInstruction = { customInstruction = it; prefs.edit().putString("custom_instruction", it).apply() },
                        onEngine = { selectedEngine = it; prefs.edit().putString("translation_engine", it.name).apply() },
                        onDownload = { startModelDownload() },
                        onLoad = {
                            runTranslation {
                                status = "جارٍ تحميل النموذج في الذاكرة… قد يستغرق ذلك عدة دقائق على CPU."
                                ensureModelLoaded(context, modelPath)
                                modelLoaded = true
                                status = "المحرك جاهز. أرسل نصًا من وجهة النص."
                            }
                        },
                        onStatus = { status = it }
                    )
                }
            }
        }
    }
}

@Composable
private fun TextDestination(input: String, output: String, progress: Int, busy: Boolean, status: String, modelReady: Boolean, onInput: (String) -> Unit, onTranslate: () -> Unit, onClear: () -> Unit, onCopy: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HeaderBlock("محادثة الترجمة", "اكتب أو الصق نصًا بأي طول. ستظهر كل نتيجة أسفل رسالتك مع تقدم حقيقي.", Icons.Default.Translate)
        if (!modelReady) InfoCard("جارٍ تجهيز الترجمة السريعة", "يتم تنزيل نموذج اللغة المحلي مرة واحدة؛ أعد المحاولة بعد اكتمال التجهيز.")
        if (input.isNotBlank()) ChatBubble(input, false)
        OutlinedTextField(value = input, onValueChange = onInput, label = { Text("اكتب الرسالة بالإنجليزية") }, placeholder = { Text("مثال: Hey, get out of my way!") }, minLines = 5, enabled = !busy, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onTranslate, enabled = !busy && input.isNotBlank() && modelReady, modifier = Modifier.weight(1f)) {
                if (busy) CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.heightIn(max = 20.dp)) else Text("إرسال وترجمة")
            }
            OutlinedButton(onClick = onClear, enabled = !busy) { Text("مسح") }
        }
        if (busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(if (progress > 0) "تم إنجاز $progress مقطعًا…" else "جارٍ تجهيز النموذج…", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("إيقاف العملية") }
        }
        if (output.isNotBlank()) {
            ChatBubble(output, true)
            OutlinedButton(onClick = onCopy, modifier = Modifier.fillMaxWidth()) { Text("نسخ الترجمة") }
        }
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FilesDestination(fileUri: Uri?, busy: Boolean, status: String, modelReady: Boolean, records: Int, context: Context, onPick: () -> Unit, onTranslate: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HeaderBlock("ترجمة الملفات", "TXT وJSONL مع الحفاظ على ملف المصدر وإنشاء نسخة مترجمة جديدة.", Icons.Default.FolderOpen)
        InfoCard("معالجة حقيقية للملفات", "يقرأ التطبيق الملف تدريجيًا، يترجم كل مقطع بالمحرك المحلي، ويحفظ النتائج حتى لا يُفقد المصدر.")
        OutlinedButton(onClick = onPick, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("اختيار ملف TXT أو JSONL") }
        Text(fileUri?.let { DocumentFile.fromSingleUri(context, it)?.name ?: "ملف محدد" } ?: "لم يتم اختيار ملف", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onTranslate, enabled = !busy && fileUri != null && modelReady, modifier = Modifier.fillMaxWidth()) { Text("ترجمة الملف وحفظ نسخة") }
        if (busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("تمت معالجة $records سجلًا…")
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("إيقاف العملية") }
        }
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ImageDestination(uri: Uri?, extracted: String, translation: String, busy: Boolean, status: String, modelReady: Boolean, onPick: () -> Unit, onTranslate: () -> Unit, onCancel: () -> Unit) {
    MediaDestination("ترجمة الصور", "استخرج النص الإنجليزي من صورة عبر ML Kit OCR ثم ترجمه فعليًا بالنموذج المحلي.", Icons.Default.Image, uri, extracted, translation, busy, status, modelReady, "اختيار صورة", onPick, onTranslate, onCancel)
}

@Composable
private fun AudioDestination(uri: Uri?, transcript: String, translation: String, busy: Boolean, status: String, modelReady: Boolean, onPick: () -> Unit, onTranslate: () -> Unit, onCancel: () -> Unit) {
    MediaDestination("ترجمة الصوت", "فرّغ الملف الصوتي عبر ML Kit ثم ترجم التفريغ بالنموذج المحلي. يتطلب Android 12+ وتوفر نموذج الصوت.", Icons.Default.Mic, uri, transcript, translation, busy, status, modelReady, "اختيار ملف صوتي", onPick, onTranslate, onCancel)
}

@Composable
private fun MediaDestination(title: String, subtitle: String, icon: ImageVector, uri: Uri?, extracted: String, translation: String, busy: Boolean, status: String, modelReady: Boolean, pickLabel: String, onPick: () -> Unit, onTranslate: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HeaderBlock(title, subtitle, icon)
        OutlinedButton(onClick = onPick, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (uri == null) pickLabel else "تغيير الملف") }
        Text(if (uri == null) "لم يتم اختيار ملف" else "تم اختيار ملف جاهز للمعالجة", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onTranslate, enabled = !busy && uri != null && modelReady, modifier = Modifier.fillMaxWidth()) { Text("تشغيل الاستخراج والترجمة") }
        if (busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("إيقاف العملية") }
        }
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
        if (extracted.isNotBlank()) {
            ResultBlock("النص المستخرج", extracted)
            if (translation.isNotBlank()) ResultBlock("الترجمة العربية", translation)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsDestination(profile: String, preserveProfanity: Boolean, selectedEngine: TranslationEngine, customGlossary: String, customInstruction: String, modelExists: Boolean, modelLoaded: Boolean, downloadMessage: String, downloadProgress: String, busy: Boolean, onProfile: (String) -> Unit, onProfanity: (Boolean) -> Unit, onGlossary: (String) -> Unit, onCustomInstruction: (String) -> Unit, onEngine: (TranslationEngine) -> Unit, onDownload: () -> Unit, onLoad: () -> Unit, onStatus: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var engineExpanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HeaderBlock("الإعدادات والنموذج", "نزّل النموذج مرة واحدة ثم استخدم الترجمة دون API أو خدمة ترجمة خارجية.", Icons.Default.Settings)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Qwen2.5-0.5B-Instruct · Q4_K_M", fontWeight = FontWeight.Bold)
                Text(if (modelLoaded) "المحرك جاهز الآن" else if (modelExists) "الأوزان موجودة، لكنها غير محملة" else "الأوزان غير موجودة", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = if (modelExists) onLoad else onDownload, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (modelExists) "تحميل النموذج للتشغيل" else "تنزيل النموذج ($MODEL_SIZE)") }
                if (busy && downloadProgress.isNotBlank()) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(downloadProgress)
                }
                Text(downloadMessage, style = MaterialTheme.typography.bodySmall)
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("محرك الترجمة", fontWeight = FontWeight.Bold)
                ExposedDropdownMenuBox(expanded = engineExpanded, onExpandedChange = { engineExpanded = !engineExpanded }) {
                    OutlinedTextField(value = selectedEngine.label, onValueChange = {}, readOnly = true, label = { Text("اختيار المحرك") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(engineExpanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                    ExposedDropdownMenu(expanded = engineExpanded, onDismissRequest = { engineExpanded = false }) {
                        TranslationEngine.values().forEach { engine ->
                            DropdownMenuItem(text = { Text(engine.label) }, onClick = { onEngine(engine); engineExpanded = false })
                        }
                    }
                }
                Text("أسلوب الترجمة", fontWeight = FontWeight.Bold)
                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                    OutlinedTextField(value = profileLabel(profile), onValueChange = {}, readOnly = true, label = { Text("الأسلوب") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        listOf("gta6_fusha", "gta6_gritty", "cinematic", "literal_review").forEach { key ->
                            DropdownMenuItem(text = { Text(profileLabel(key)) }, onClick = { onProfile(key); expanded = false })
                        }
                    }
                }
                OutlinedTextField(
                    value = customGlossary,
                    onValueChange = onGlossary,
                    label = { Text("قاموسك الخاص — English => العربية") },
                    supportingText = { Text("سطر واحد لكل مصطلح. تُطبّق هذه القواعد على Qwen وML Kit قبل الترجمة.") },
                    minLines = 3,
                    maxLines = 6,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = customInstruction,
                    onValueChange = onCustomInstruction,
                    label = { Text("تعليمات أسلوب إضافية لـ Qwen") },
                    supportingText = { Text("تؤثر التعليمات الحرة في Qwen. ML Kit لا يوفّر واجهة prompt؛ تخصيصه الفعلي عبر القاموس وقواعد الألفاظ.") },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text("الحفاظ على الشتائم", fontWeight = FontWeight.Medium)
                        Text("يحافظ على القوة والمعنى بدل التنقية الآلية.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = preserveProfanity, onCheckedChange = onProfanity)
                }
                OutlinedButton(onClick = { onStatus("المعالجة محلية بالكامل بعد تنزيل النموذج؛ لا يتم رفع النصوص إلى خادم ترجمة.") }, modifier = Modifier.fillMaxWidth()) { Text("حول الخصوصية والتشغيل") }
            }
        }
    }
}

@Composable
private fun HeaderBlock(title: String, subtitle: String, icon: ImageVector) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(color = Color(0xFF2B2440), shape = MaterialTheme.shapes.large) { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(13.dp)) }
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF211B31))) { Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { Text(title, fontWeight = FontWeight.Bold); Text(body, style = MaterialTheme.typography.bodySmall) } }
}

@Composable
private fun ChatBubble(text: String, translated: Boolean) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (translated) Color(0xFF2B2440) else MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (translated) "الترجمة العربية" else "رسالتك", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun ResultBlock(title: String, text: String) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(title, fontWeight = FontWeight.Bold); Text(text) } }
}

internal suspend fun translateChunks(
    context: Context,
    text: String,
    engine: TranslationEngine,
    profile: String,
    preserveProfanity: Boolean,
    customGlossary: String,
    customInstruction: String,
    onPartial: ((String) -> Unit)? = null,
    onProgress: (Int, Int) -> Unit,
): String {
    // Keep Qwen prompts small enough for the 2K mobile context; ML Kit handles larger pieces.
    val maxChars = if (engine == TranslationEngine.QWEN_LOCAL) 560 else 1000
    val parts = splitForTranslation(text, maxChars)
    if (parts.isEmpty()) error("أدخل نصًا صالحًا للترجمة.")

    val engineId = when (engine) {
        TranslationEngine.QWEN_LOCAL -> "qwen-local"
        TranslationEngine.FAST_ML_KIT -> "mlkit-en-ar"
    }
    val modelRevision = when (engine) {
        TranslationEngine.QWEN_LOCAL -> installedModelRevision(context)
        TranslationEngine.FAST_ML_KIT -> "com.google.mlkit:translate:17.0.3"
    }
    val configHash = TranslationCustomization.cacheFingerprint(
        engineId, modelRevision, profile, preserveProfanity, customGlossary, customInstruction,
    )
    val cache = TranslationCache.get(context)
    val result = StringBuilder()

    parts.forEachIndexed { index, part ->
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val cached = withContext(Dispatchers.IO) {
            cache.get(part, profile, preserveProfanity, engineId, configHash)
        }
        val translated = cached ?: when (engine) {
            TranslationEngine.FAST_ML_KIT -> FastTranslator.translateCustomized(
                part, profile, preserveProfanity, customGlossary,
            )
            TranslationEngine.QWEN_LOCAL -> withContext(Dispatchers.IO) {
                translateQwenPart(part, profile, preserveProfanity, customGlossary, customInstruction)
            }
        }.also { value ->
            if (value.isBlank()) error("أعاد المحرك نتيجة فارغة في المقطع ${index + 1}.")
            withContext(Dispatchers.IO) {
                cache.save(part, profile, preserveProfanity, engineId, configHash, value)
            }
        }

        if (translated.isBlank()) error("أعاد المحرك نتيجة فارغة في المقطع ${index + 1}.")
        if (result.isNotEmpty()) result.append("\n\n")
        result.append(translated)
        onPartial?.invoke(result.toString())
        onProgress(index + 1, parts.size)
    }
    return result.toString()
}

private suspend fun translateQwenPart(
    text: String,
    profile: String,
    preserveProfanity: Boolean,
    glossary: String,
    customInstruction: String,
): String {
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    val maxTokens = ((text.length * 0.90f).toInt() + 128).coerceIn(160, 512)
    return try {
        val protected = TranslationCustomization.prepareForQwenGlossary(text, glossary)
        val generated = NativeLlama.translate(
            translationPrompt(protected.protectedText, profile, preserveProfanity, glossary, customInstruction),
            maxTokens,
        ).cleanTranslation()
        TranslationCustomization.restoreProtectedTokens(generated, protected).trim()
    } catch (error: IllegalStateException) {
        val message = error.message.orEmpty()
        val reachedLengthLimit = message.contains("الحد الأقصى") || message.contains("أطول من سياق النموذج")
        if (!reachedLengthLimit || text.length <= 180) throw error

        // Retry an overlong source as smaller sentence/word-safe chunks. Nothing from the
        // failed attempt is cached; only the complete combined result reaches the cache.
        val smallerParts = splitForTranslation(text, (text.length / 2).coerceAtLeast(120))
        if (smallerParts.size < 2 || smallerParts.any { it.length >= text.length }) throw error
        buildString {
            smallerParts.forEachIndexed { index, part ->
                if (index > 0) append("\n\n")
                append(translateQwenPart(part, profile, preserveProfanity, glossary, customInstruction))
            }
        }
    }
}

internal suspend fun translateFile(
    context: Context,
    inputUri: Uri,
    outputUri: Uri,
    engine: TranslationEngine,
    profile: String,
    preserveProfanity: Boolean,
    customGlossary: String,
    customInstruction: String,
    onProgress: suspend (Int) -> Unit,
) = withContext(Dispatchers.IO) {
    val sourceName = DocumentFile.fromSingleUri(context, inputUri)?.name.orEmpty().lowercase(Locale.ROOT)
    val logicalName = sourceName.removeSuffix(".partial").removeSuffix(".gz")
    val isTextFile = logicalName.endsWith(".txt")
    val isJsonlFile = logicalName.endsWith(".jsonl") || logicalName.endsWith(".ndjson")
    if (!isTextFile && !isJsonlFile) {
        error("صيغة Android المدعومة حاليًا: TXT وJSONL/NDJSON، بما في ذلك JSONL المضغوط GZIP. لم يتغير ملف المصدر.")
    }
    val sourceHash = sourceFingerprint(context, inputUri)
    val engineId = if (engine == TranslationEngine.QWEN_LOCAL) "qwen-local" else "mlkit-en-ar"
    val modelRevision = if (engine == TranslationEngine.QWEN_LOCAL) installedModelRevision(context) else "com.google.mlkit:translate:17.0.3"
    val configHash = TranslationCustomization.cacheFingerprint(
        engineId, modelRevision, profile, preserveProfanity, customGlossary, customInstruction,
    )
    val resumeKey = sha256Text("$sourceHash|$configHash")
    val jobsDir = File(context.filesDir, "pslink-jobs").apply { mkdirs() }
    val partialOutput = File(jobsDir, "$resumeKey.output.part")

    // Discard an incomplete final line after a crash; only newline-terminated records count as committed.
    trimPartialToCompleteLines(partialOutput)
    val alreadyProcessed = if (partialOutput.isFile) partialOutput.useLines { it.count() } else 0

    openSourceReader(context, inputUri).use { reader ->
        FileOutputStream(partialOutput, alreadyProcessed > 0).bufferedWriter(StandardCharsets.UTF_8).use { writer ->
            var lineNumber = 0
            while (true) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val line = reader.readLine() ?: break
                lineNumber++
                if (lineNumber <= alreadyProcessed) {
                    onProgress(lineNumber)
                    continue
                }
                if (line.isBlank()) {
                    writer.newLine()
                } else if (isTextFile) {
                    // One source line maps to exactly one output line, keeping the line-count checkpoint stable.
                    val translatedLine = translateChunks(
                        context, line, engine, profile, preserveProfanity, customGlossary, customInstruction,
                    ) { _, _ -> }
                    writer.write(translatedLine.replace('\r', ' ').replace('\n', ' '))
                    writer.newLine()
                } else {
                    val record = runCatching { JSONObject(line) }
                        .getOrElse { error("السطر $lineNumber ليس JSON صالحًا: ${it.message}") }
                    val field = listOf("text", "source_text", "source_en", "text_en", "en", "content", "dialogue", "line", "source")
                        .firstOrNull { record.opt(it) is String }
                        ?: error("لم أجد حقل النص في السطر $lineNumber.")
                    val sourceText = record.optString(field)
                    // Never overwrite a translation already present in the source file.
                    if (sourceText.isNotBlank() && record.optString("target_ar").isBlank()) {
                        record.put(
                            "target_ar",
                            translateChunks(context, sourceText, engine, profile, preserveProfanity, customGlossary, customInstruction) { _, _ -> },
                        )
                    }
                    writer.write(record.toString())
                    writer.newLine()
                }
                if (lineNumber % 8 == 0) writer.flush()
                onProgress(lineNumber)
            }
            writer.flush()
        }
    }

    val output = context.contentResolver.openOutputStream(outputUri, "wt")
        ?: error("تعذّر إنشاء ملف النتائج.")
    partialOutput.inputStream().buffered().use { inputStream ->
        output.use { outputStream -> inputStream.copyTo(outputStream, 1024 * 1024) }
    }
    partialOutput.delete()
}

private fun sourceFingerprint(context: Context, uri: Uri): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    val input = context.contentResolver.openInputStream(uri) ?: error("تعذّر فتح ملف المصدر لحساب بصمته.")
    input.buffered().use { stream ->
        val buffer = ByteArray(256 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

private fun openSourceReader(context: Context, uri: Uri): BufferedReader {
    val raw = BufferedInputStream(context.contentResolver.openInputStream(uri) ?: error("تعذّر فتح ملف المصدر."))
    raw.mark(2)
    val first = raw.read()
    val second = raw.read()
    raw.reset()
    val stream = if (first == 0x1f && second == 0x8b) {
        GZIPInputStream(raw, 256 * 1024)
    } else {
        raw
    }
    return stream.bufferedReader(StandardCharsets.UTF_8)
}

private fun trimPartialToCompleteLines(file: File) {
    if (!file.isFile || file.length() == 0L) return
    RandomAccessFile(file, "rw").use { random ->
        var position = random.length() - 1
        random.seek(position)
        if (random.read() == '\n'.code) return
        while (position >= 0) {
            random.seek(position)
            if (random.read() == '\n'.code) {
                random.setLength(position + 1)
                return
            }
            position--
        }
        random.setLength(0)
    }
}

private fun sha256Text(value: String): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(StandardCharsets.UTF_8))
    .joinToString("") { "%02x".format(it.toInt() and 0xff) }

private fun installedModelRevision(context: Context): String {
    val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
    val marker = directory?.let { File(it, "$MODEL_FILE.verified") }
    val verifiedHash = marker?.readTextOrNull()?.substringAfter(':', "").orEmpty()
    return "$MODEL_FILE:$MODEL_SIZE_BYTES:$verifiedHash"
}

internal suspend fun ensureModelLoaded(context: Context, path: java.io.File?) = withContext(Dispatchers.IO) {
    if (NativeLlama.isLoaded) return@withContext
    val model = path ?: error("تعذّر تحديد مساحة حفظ النموذج على الجهاز.")
    if (!model.isFile || model.length() != MODEL_SIZE_BYTES) error("ملف النموذج غير مكتمل أو حجمه غير صحيح. أعد تنزيله من الإعدادات.")
    val marker = File(model.parentFile, "$MODEL_FILE.verified")
    val actualHash = verifyModelFile(model)
    val recordedHash = marker.readTextOrNull().orEmpty().substringAfter(':', "")
    if (recordedHash.isBlank()) {
        marker.writeText("$MODEL_SIZE_BYTES:$actualHash")
    } else if (!marker.readTextOrNull().orEmpty().startsWith("$MODEL_SIZE_BYTES:") || recordedHash != actualHash) {
        error("فشلت مطابقة بصمة النموذج مع علامة التحقق المحلية. احذف النموذج وأعد تنزيله.")
    }
    val memory = ActivityManager.MemoryInfo()
    (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
    if (memory.availMem < 1_200L * 1024 * 1024) error("الذاكرة الحرة غير كافية لتشغيل النموذج. أغلق التطبيقات الأخرى وأعد المحاولة.")
    val threads = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(2, 8)
    NativeLlama.load(model.absolutePath, 2048, threads)?.let { error(it) }
}

private fun File.readTextOrNull(): String? = runCatching { readText() }.getOrNull()

private fun verifyModelFile(model: File): String {
    if (!model.isFile || model.length() != MODEL_SIZE_BYTES) error("ملف النموذج غير مكتمل: الحجم المتوقع $MODEL_SIZE_BYTES بايت.")
    val magic = ByteArray(4)
    model.inputStream().use { input ->
        if (input.read(magic) != 4 || !magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) {
            error("بداية الملف ليست ترويسة GGUF صالحة. احذف التنزيل وأعد المحاولة.")
        }
    }
    val digest = MessageDigest.getInstance("SHA-256")
    model.inputStream().buffered().use { stream ->
        val buffer = ByteArray(1024 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    val actualHash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    if (actualHash.isBlank()) error("تعذّر حساب بصمة النموذج. احذف الملف وأعد تنزيله.")
    return actualHash
}

private suspend fun installModel(context: Context, onProgress: (Long, Long) -> Unit): File = withContext(Dispatchers.IO) {
    val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: error("تعذّر الوصول إلى مساحة تخزين التطبيق.")
    directory.mkdirs()
    val finalFile = File(directory, MODEL_FILE)
    val partialFile = File(directory, "$MODEL_FILE.part")
    val marker = File(directory, "$MODEL_FILE.verified")
    if (finalFile.isFile && finalFile.length() == MODEL_SIZE_BYTES && marker.readTextOrNull().orEmpty().startsWith("$MODEL_SIZE_BYTES:")) {
        val recorded = marker.readTextOrNull().orEmpty().substringAfter(':', "")
        val current = verifyModelFile(finalFile)
        if (recorded == current) return@withContext finalFile
        finalFile.delete()
        marker.delete()
    }
    if (finalFile.exists() && finalFile.length() != MODEL_SIZE_BYTES) finalFile.delete()
    if (partialFile.length() > MODEL_SIZE_BYTES) partialFile.delete()
    if (partialFile.isFile && partialFile.length() == MODEL_SIZE_BYTES) {
        val completeHash = verifyModelFile(partialFile)
        if (finalFile.exists()) finalFile.delete()
        if (!partialFile.renameTo(finalFile)) error("تعذّر تثبيت ملف النموذج المكتمل بعد الاستئناف.")
        marker.writeText("$MODEL_SIZE_BYTES:$completeHash")
        return@withContext finalFile
    }

    var offset = partialFile.length().coerceAtLeast(0L)
    var connection: HttpURLConnection? = null
    try {
        connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PS-Link/1.0")
            if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
        }
        val code = connection.responseCode
        if (code != HttpURLConnection.HTTP_PARTIAL && code != HttpURLConnection.HTTP_OK) error("خادم النموذج أعاد HTTP $code.")
        if (code == HttpURLConnection.HTTP_PARTIAL) {
            val range = connection.getHeaderField("Content-Range")
                ?: error("استجابة الاستئناف لا تتضمن Content-Range صالحًا؛ أعد المحاولة بتنزيل جديد.")
            val match = Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(range.trim())
                ?: error("رأس Content-Range غير صالح: $range")
            if (match.groupValues[1].toLong() != offset || match.groupValues[3].toLong() != MODEL_SIZE_BYTES) {
                error("موضع استئناف التنزيل لا يطابق الملف المتوقع؛ لم تتم إضافة بيانات غير موثوقة.")
            }
        }
        if (code == HttpURLConnection.HTTP_OK && offset > 0) {
            partialFile.delete()
            offset = 0L
        }
        val total = if (code == HttpURLConnection.HTTP_PARTIAL) offset + connection.contentLengthLong else connection.contentLengthLong
        if (total > 0 && total != MODEL_SIZE_BYTES) error("حجم الملف من الخادم غير متوقع: $total بايت.")
        connection.inputStream.use { input ->
            FileOutputStream(partialFile, code == HttpURLConnection.HTTP_PARTIAL && offset > 0).use { output ->
                val buffer = ByteArray(1024 * 1024)
                var downloaded = offset
                while (true) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    downloaded += count
                    onProgress(downloaded, total)
                }
                output.flush()
            }
        }
    } finally {
        connection?.disconnect()
    }
    if (!partialFile.isFile || partialFile.length() != MODEL_SIZE_BYTES) error("اكتمل الاتصال قبل اكتمال ملف النموذج. أعد المحاولة لاستئناف التنزيل.")
    val hash = verifyModelFile(partialFile)
    if (finalFile.exists()) finalFile.delete()
    if (!partialFile.renameTo(finalFile)) error("تعذّر تثبيت ملف النموذج في مساره النهائي.")
    marker.writeText("$MODEL_SIZE_BYTES:$hash")
    finalFile
}

private fun startTranslationService(context: Context) {
    val intent = Intent(context, TranslationService::class.java)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ContextCompat.startForegroundService(context, intent) else context.startService(intent)
}

private suspend fun transcribeEnglishAudio(context: Context, uri: Uri, onStatus: (String) -> Unit): String {
    if (Build.VERSION.SDK_INT < 31) error("التعرف الصوتي المحلي يتطلب Android 12 (API 31) أو أحدث.")
    val recognizer = SpeechRecognition.getClient(speechRecognizerOptions { locale = Locale.US; preferredMode = SpeechRecognizerOptions.Mode.MODE_BASIC })
    try {
        when (recognizer.checkStatus()) {
            FeatureStatus.AVAILABLE -> onStatus("نموذج الصوت متاح؛ جارٍ التفريغ…")
            FeatureStatus.DOWNLOADABLE -> {
                onStatus("جارٍ تنزيل نموذج الصوت من ML Kit…")
                var completed = false
                recognizer.download().collect { state ->
                    when (state) {
                        is DownloadStatus.DownloadCompleted -> { completed = true; onStatus("اكتمل نموذج الصوت؛ جارٍ التفريغ…") }
                        is DownloadStatus.DownloadFailed -> error("فشل تنزيل نموذج الصوت على الجهاز.")
                        else -> onStatus("جارٍ تنزيل نموذج الصوت…")
                    }
                }
                if (!completed) error("لم يكتمل تنزيل نموذج الصوت.")
            }
            FeatureStatus.DOWNLOADING -> error("نموذج الصوت قيد التنزيل حاليًا. أعد المحاولة بعد اكتماله.")
            else -> error("خدمة التعرف الصوتي غير متاحة على هذا الجهاز.")
        }
        val audio = AudioSource.fromUri(context, uri)
        val transcript = StringBuilder()
        try {
            val request = speechRecognizerRequest { audioSource = audio }
            recognizer.startRecognition(request).collect { response ->
                when (response) {
                    is SpeechRecognizerResponse.FinalTextResponse -> if (response.text.isNotBlank()) transcript.append(response.text).append(' ')
                    is SpeechRecognizerResponse.ErrorResponse -> error("خطأ في التعرف الصوتي: ${response.e.message ?: "صيغة غير مدعومة"}")
                    else -> Unit
                }
            }
        } finally { audio.close() }
        return transcript.toString().trim()
    } finally { recognizer.close() }
}

private fun translationPrompt(text: String, profile: String, preserveProfanity: Boolean, glossary: String, customInstruction: String): String =
    TranslationCustomization.qwenPrompt(text, profile, preserveProfanity, glossary, customInstruction)

private fun String.cleanTranslation(): String = trim().removePrefix("```text").removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
private fun profileLabel(key: String): String = when (key) {
    "gta6_fusha" -> "فصحى حوارية معاصرة"
    "gta6_gritty" -> "حوار خشن ومباشر"
    "cinematic" -> "أسلوب سينمائي"
    else -> "دقيق للمراجعة"
}
private fun formatBytes(bytes: Long): String = if (bytes >= 1_000_000_000L) "%.2f GB".format(bytes / 1_000_000_000.0) else "%.0f MB".format(bytes / 1_000_000.0)
