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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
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
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.nio.charset.StandardCharsets
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

private const val MODEL_REPO = "tencent/Hy-MT3-1.8B-GGUF"
private const val MODEL_FILE = "Hy-MT3-1.8B-Q4_K_M.gguf"
private const val MODEL_SIZE = "نحو 1.35 GB"
private const val MODEL_SIZE_BYTES = 1_348_432_160L
private const val MODEL_SHA256 = "bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942"
private const val MODEL_URL = "https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/resolve/main/Hy-MT3-1.8B-Q4_K_M.gguf"

private enum class TranslationEngine(val label: String) {
    FAST_ML_KIT("ML Kit — سريع وفوري"),
    GEMINI("Gemini Flash-Lite — أدبي ولهجات"),
    HY_MT3("Hy-MT3 — محلي وجودة سياقية")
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
    var selectedEngine by remember { mutableStateOf(runCatching { TranslationEngine.valueOf(prefs.getString("translation_engine", TranslationEngine.FAST_ML_KIT.name)!!) }.getOrDefault(TranslationEngine.FAST_ML_KIT)) }
    var geminiApiKey by remember { mutableStateOf(prefs.getString("gemini_api_key", "") ?: "") }
    var modelLoaded by remember { mutableStateOf(NativeLlama.isLoaded) }
    var fastTranslatorReady by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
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
        TranslationEngine.FAST_ML_KIT -> fastTranslatorReady
        TranslationEngine.GEMINI -> geminiApiKey.isNotBlank()
        TranslationEngine.HY_MT3 -> modelLoaded
    }

    LaunchedEffect(Unit) {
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
            runTranslation {
                translatedRecords = 0
                status = "جارٍ تشغيل المترجم الفوري وفتح الملف…"
                translateFile(context, inputUri, outputUri, selectedEngine, geminiApiKey, profile, preserveProfanity) { count ->
                    translatedRecords = count
                    status = "تمت ترجمة $count سجلًا…"
                }
                status = "اكتملت ترجمة الملف وحُفظت نسخة جديدة."
            }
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
                                textOutput = translateChunks(textInput, selectedEngine, geminiApiKey, profile, preserveProfanity) { done, total ->
                                    textProgress = done
                                    status = "جارٍ ترجمة المقطع $done من $total…"
                                }
                                status = "اكتملت الترجمة."
                            }
                        },
                        onClear = { textInput = ""; textOutput = ""; textProgress = 0 },
                        onCopy = { clipboard.setText(AnnotatedString(textOutput)); status = "نُسخت الترجمة إلى الحافظة." },
                        onCancel = { job?.cancel() }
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
                        onCancel = { job?.cancel() }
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
                                mediaTranslation = translateChunks(text, selectedEngine, geminiApiKey, profile, preserveProfanity) { done, total -> mediaStatus = "ترجمة النص المستخرج: $done/$total" }
                                mediaStatus = "اكتمل استخراج النص وترجمته محليًا."
                            }
                        },
                        onCancel = { job?.cancel() }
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
                                mediaTranslation = translateChunks(transcript, selectedEngine, geminiApiKey, profile, preserveProfanity) { done, total -> mediaStatus = "ترجمة التفريغ: $done/$total" }
                                mediaStatus = "اكتمل تفريغ الصوت وترجمته محليًا."
                            }
                        },
                        onCancel = { job?.cancel() }
                    )
                    Destination.SETTINGS -> SettingsDestination(
                        profile = profile,
                        preserveProfanity = preserveProfanity,
                        selectedEngine = selectedEngine,
                        geminiApiKey = geminiApiKey,
                        modelExists = modelExists,
                        modelLoaded = modelLoaded,
                        downloadMessage = downloadMessage,
                        downloadProgress = downloadProgress,
                        busy = busy,
                        onProfile = { profile = it; prefs.edit().putString("profile", it).apply() },
                        onProfanity = { preserveProfanity = it; prefs.edit().putBoolean("preserve_profanity", it).apply() },
                        onEngine = { selectedEngine = it; prefs.edit().putString("translation_engine", it.name).apply() },
                        onGeminiApiKey = { geminiApiKey = it; prefs.edit().putString("gemini_api_key", it).apply() },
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
private fun SettingsDestination(profile: String, preserveProfanity: Boolean, selectedEngine: TranslationEngine, geminiApiKey: String, modelExists: Boolean, modelLoaded: Boolean, downloadMessage: String, downloadProgress: String, busy: Boolean, onProfile: (String) -> Unit, onProfanity: (Boolean) -> Unit, onEngine: (TranslationEngine) -> Unit, onGeminiApiKey: (String) -> Unit, onDownload: () -> Unit, onLoad: () -> Unit, onStatus: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var engineExpanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HeaderBlock("الإعدادات والنموذج", "نزّل النموذج مرة واحدة ثم استخدم الترجمة دون API أو خدمة ترجمة خارجية.", Icons.Default.Settings)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Hy-MT3 1.8B · Q4_K_M", fontWeight = FontWeight.Bold)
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
                if (selectedEngine == TranslationEngine.GEMINI) {
                    OutlinedTextField(value = geminiApiKey, onValueChange = onGeminiApiKey, label = { Text("مفتاح Gemini الشخصي") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                    Text("مجاني ضمن حصة Google، لكنه يحتاج إنترنت ومفتاحك الشخصي. لا تضع مفتاحًا مشتركًا داخل التطبيق.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

private suspend fun translateChunks(text: String, engine: TranslationEngine, geminiApiKey: String, profile: String, preserveProfanity: Boolean, onProgress: (Int, Int) -> Unit): String {
    val parts = splitForTranslation(text, 560)
    if (parts.isEmpty()) error("أدخل نصًا صالحًا للترجمة.")
    val result = StringBuilder()
    parts.forEachIndexed { index, part ->
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val translated = when (engine) {
            TranslationEngine.FAST_ML_KIT -> FastTranslator.translate(part).trim()
            TranslationEngine.GEMINI -> GeminiTranslator.translate(part, geminiApiKey, profile, preserveProfanity)
            TranslationEngine.HY_MT3 -> withContext(Dispatchers.IO) { NativeLlama.translate(translationPrompt(part, profile, preserveProfanity), 192).cleanTranslation() }
        }
        if (translated.isBlank()) error("أعاد المحرك نتيجة فارغة في المقطع ${index + 1}.")
        if (result.isNotEmpty()) result.append("\n\n")
        result.append(translated)
        onProgress(index + 1, parts.size)
    }
    return result.toString()
}

private suspend fun translateFile(context: Context, inputUri: Uri, outputUri: Uri, engine: TranslationEngine, geminiApiKey: String, profile: String, preserveProfanity: Boolean, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
    val sourceName = DocumentFile.fromSingleUri(context, inputUri)?.name.orEmpty().lowercase(Locale.ROOT)
    val input = context.contentResolver.openInputStream(inputUri) ?: error("تعذّر فتح ملف المصدر.")
    val output = context.contentResolver.openOutputStream(outputUri, "wt") ?: error("تعذّر إنشاء ملف النتائج.")
    input.bufferedReader(StandardCharsets.UTF_8).use { reader ->
        output.bufferedWriter(StandardCharsets.UTF_8).use { writer ->
            var lineNumber = 0
            while (true) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val line = reader.readLine() ?: break
                lineNumber++
                if (line.isBlank()) { writer.newLine(); continue }
                if (sourceName.endsWith(".txt")) {
                    writer.write(translateChunks(line, engine, geminiApiKey, profile, preserveProfanity) { _, _ -> })
                } else {
                    val record = runCatching { JSONObject(line) }.getOrElse { error("السطر $lineNumber ليس JSON صالحًا: ${it.message}") }
                    val field = listOf("text", "source_text", "source_en", "text_en", "en", "content", "dialogue", "line", "source").firstOrNull { record.opt(it) is String } ?: error("لم أجد حقل النص في السطر $lineNumber.")
                    val source = record.optString(field)
                    if (source.isNotBlank()) record.put("target_ar", translateChunks(source, engine, geminiApiKey, profile, preserveProfanity) { _, _ -> })
                    writer.write(record.toString())
                }
                writer.newLine()
                if (lineNumber % 4 == 0) writer.flush()
                onProgress(lineNumber)
            }
            writer.flush()
        }
    }
}

private suspend fun ensureModelLoaded(context: Context, path: java.io.File?) = withContext(Dispatchers.IO) {
    if (NativeLlama.isLoaded) return@withContext
    val model = path ?: error("تعذّر تحديد مساحة حفظ النموذج على الجهاز.")
    if (!model.isFile || model.length() != MODEL_SIZE_BYTES) error("ملف النموذج غير مكتمل أو حجمه غير صحيح. أعد تنزيله من الإعدادات.")
    val marker = File(model.parentFile, "$MODEL_FILE.verified")
    if (marker.readTextOrNull() != "$MODEL_SIZE_BYTES:$MODEL_SHA256") {
        verifyModelFile(model)
        marker.writeText("$MODEL_SIZE_BYTES:$MODEL_SHA256")
    }
    val memory = ActivityManager.MemoryInfo()
    (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
    if (memory.availMem < 1_200L * 1024 * 1024) error("الذاكرة الحرة غير كافية لتشغيل النموذج. أغلق التطبيقات الأخرى وأعد المحاولة.")
    val threads = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(2, 8)
    NativeLlama.load(model.absolutePath, 4096, threads)?.let { error(it) }
}

private fun File.readTextOrNull(): String? = runCatching { readText() }.getOrNull()

private fun verifyModelFile(model: File) {
    if (!model.isFile || model.length() != MODEL_SIZE_BYTES) error("ملف النموذج غير مكتمل: الحجم المتوقع $MODEL_SIZE_BYTES بايت.")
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
    if (!actualHash.equals(MODEL_SHA256, ignoreCase = true)) error("بصمة النموذج غير مطابقة. احذف الملف وأعد تنزيله.")
}

private suspend fun installModel(context: Context, onProgress: (Long, Long) -> Unit): File = withContext(Dispatchers.IO) {
    val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: error("تعذّر الوصول إلى مساحة تخزين التطبيق.")
    directory.mkdirs()
    val finalFile = File(directory, MODEL_FILE)
    val partialFile = File(directory, "$MODEL_FILE.part")
    val marker = File(directory, "$MODEL_FILE.verified")
    if (finalFile.isFile && finalFile.length() == MODEL_SIZE_BYTES && marker.readTextOrNull() == "$MODEL_SIZE_BYTES:$MODEL_SHA256") return@withContext finalFile
    if (finalFile.exists() && finalFile.length() != MODEL_SIZE_BYTES) finalFile.delete()
    if (partialFile.length() > MODEL_SIZE_BYTES) partialFile.delete()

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
    verifyModelFile(partialFile)
    if (finalFile.exists()) finalFile.delete()
    if (!partialFile.renameTo(finalFile)) error("تعذّر تثبيت ملف النموذج في مساره النهائي.")
    marker.writeText("$MODEL_SIZE_BYTES:$MODEL_SHA256")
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

private fun translationPrompt(text: String, profile: String, preserveProfanity: Boolean): String {
    val style = when (profile) {
        "gta6_gritty" -> "Use direct, gritty, natural dialogue in clear Modern Standard Arabic; retain the character's rough voice."
        "cinematic" -> "Use expressive, concise cinematic dialogue in natural Modern Standard Arabic."
        "literal_review" -> "Prioritize precise semantic fidelity in clear Modern Standard Arabic; preserve ambiguity."
        else -> "Use concise, natural conversational Modern Standard Arabic, not a regional Arabic dialect."
    }
    val profanity = if (preserveProfanity) "Preserve profanity, insults, threats, and vulgarity at equivalent force. Do not censor or soften them." else "Use milder Arabic wording for profanity while preserving meaning."
    return "Translate the following text into Arabic. Only output the translated result without any additional explanation. $style $profanity Preserve names, placeholders, variables, tags, and control tokens exactly. [Source Text]\n$text"
}

private fun String.cleanTranslation(): String = trim().removePrefix("```text").removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
private fun profileLabel(key: String): String = when (key) {
    "gta6_fusha" -> "فصحى حوارية معاصرة"
    "gta6_gritty" -> "حوار خشن ومباشر"
    "cinematic" -> "أسلوب سينمائي"
    else -> "دقيق للمراجعة"
}
private fun formatBytes(bytes: Long): String = if (bytes >= 1_000_000_000L) "%.2f GB".format(bytes / 1_000_000_000.0) else "%.0f MB".format(bytes / 1_000_000.0)
