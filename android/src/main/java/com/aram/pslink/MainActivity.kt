package com.aram.pslink

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import com.aram.pslink.translation.TranslationProfiles
import com.aram.pslink.translation.TranslationWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PSLinkApp() }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun PSLinkApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sourceFile by remember { mutableStateOf<File?>(null) }
    var modelFile by remember { mutableStateOf<File?>(null) }
    var engine by remember { mutableStateOf<InferenceEngine?>(null) }
    var engineReady by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("جاهز — اختر نموذج GGUF وملف JSONL") }
    var profile by remember { mutableStateOf("gta6_fusha") }
    var profileMenu by remember { mutableStateOf(false) }
    var sample by remember { mutableStateOf("Hello there!") }
    var sampleResult by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var workId by remember { mutableStateOf<UUID?>(null) }
    val workInfo = workId?.let { WorkManager.getInstance(context).getWorkInfoByIdFlow(it).collectAsState(initial = null).value }

    LaunchedEffect(Unit) {
        engine = withContext(Dispatchers.Default) { AiChat.getInferenceEngine(context.applicationContext) }
    }

    val sourcePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            sourceFile = copyIntoApp(context, uri, "jobs/source-${System.currentTimeMillis()}.jsonl")
            message = "تم تجهيز ملف المصدر: ${sourceFile?.name}"
            busy = false
        }
    }
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            modelFile = copyIntoApp(context, uri, "models/${displayName(uri)}")
            message = "تم نسخ النموذج إلى مساحة التطبيق: ${modelFile?.name}"
            busy = false
        }
    }

    MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme(
        primary = Color(0xFFB9A2FF),
        secondary = Color(0xFF8D72D8),
        background = Color(0xFF100D18),
        surface = Color(0xFF1C1728),
    )) {
        Scaffold(topBar = {
            TopAppBar(title = {
                Column {
                    Text("PS-Link", fontWeight = FontWeight.Bold)
                    Text("منصة الترجمة المحلية", style = MaterialTheme.typography.labelSmall)
                }
            })
        }) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                StatusCard(message, engineReady, busy)
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("النموذج المحلي", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(modelFile?.name ?: "لم يتم اختيار نموذج GGUF")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { modelPicker.launch(arrayOf("application/octet-stream", "*/*")) }) { Text("اختيار GGUF") }
                            Button(enabled = modelFile != null && engine != null && !busy, onClick = {
                                scope.launch {
                                    busy = true
                                    message = "جارٍ تحميل النموذج داخل المحرك المحلي..."
                                    try {
                                        engine?.loadModel(requireNotNull(modelFile).absolutePath)
                                        engineReady = true
                                        message = "المحرك جاهز — الاستدلال محلي على الجهاز"
                                    } catch (error: Throwable) {
                                        message = "فشل تحميل النموذج: ${error.message ?: "خطأ غير معروف"}"
                                    } finally { busy = false }
                                }
                            }) { Text("تحميل المحرك") }
                        }
                    }
                }
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("ملف الترجمة", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("JSONL تدريجي — الملف الأصلي لا يُعدّل")
                        Text(sourceFile?.name ?: "لم يتم اختيار ملف")
                        OutlinedButton(onClick = { sourcePicker.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("اختيار JSONL") }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { profileMenu = true }) {
                                Text(TranslationProfiles.names.firstOrNull { it.first == profile }?.second ?: profile)
                            }
                            DropdownMenu(expanded = profileMenu, onDismissRequest = { profileMenu = false }) {
                                TranslationProfiles.names.forEach { (key, title) ->
                                    DropdownMenuItem(text = { Text(title) }, onClick = { profile = key; profileMenu = false })
                                }
                            }
                        }
                        Button(enabled = engineReady && sourceFile != null && modelFile != null && !busy, onClick = {
                            val output = File(context.filesDir, "jobs/output-${System.currentTimeMillis()}.jsonl")
                            val request = OneTimeWorkRequestBuilder<TranslationWorker>()
                                .setInputData(workDataOf(
                                    TranslationWorker.KEY_SOURCE to requireNotNull(sourceFile).absolutePath,
                                    TranslationWorker.KEY_MODEL to requireNotNull(modelFile).absolutePath,
                                    TranslationWorker.KEY_OUTPUT to output.absolutePath,
                                    TranslationWorker.KEY_PROFILE to profile,
                                ))
                                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
                                .build()
                            workId = request.id
                            WorkManager.getInstance(context).enqueueUniqueWork("pslink-translation", ExistingWorkPolicy.REPLACE, request)
                            message = "بدأت مهمة الترجمة المحلية في الخلفية"
                        }, modifier = Modifier.fillMaxWidth()) { Text("بدء الترجمة") }
                    }
                }
                workInfo?.let { info ->
                    val done = info.progress.getInt(TranslationWorker.KEY_PROCESSED, 0)
                    val total = info.progress.getInt(TranslationWorker.KEY_TOTAL, 0)
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("حالة المهمة: ${info.state}", fontWeight = FontWeight.Bold)
                            if (total > 0) LinearProgressIndicator(progress = { (done.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            Text("السجلات: $done / $total — فاشلة: ${info.progress.getInt(TranslationWorker.KEY_FAILED, 0)}")
                        }
                    }
                }
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("اختبار استدلال سريع", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        OutlinedTextField(value = sample, onValueChange = { sample = it }, modifier = Modifier.fillMaxWidth(), label = { Text("نص إنجليزي") })
                        Button(enabled = engineReady && sample.isNotBlank() && !busy, onClick = {
                            scope.launch {
                                busy = true
                                sampleResult = ""
                                try {
                                    val prompt = TranslationProfiles.userPrompt("preview", sample, null, null)
                                    engine?.sendUserPrompt(prompt, 256)?.collect { token -> sampleResult += token }
                                } catch (error: Throwable) { sampleResult = "خطأ: ${error.message}" }
                                finally { busy = false }
                            }
                        }) { Text("ترجمة المعاينة") }
                        if (sampleResult.isNotBlank()) Text(sampleResult)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(message: String, ready: Boolean, busy: Boolean) {
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (ready) "المحرك: جاهز" else "المحرك: غير محمل", fontWeight = FontWeight.Bold)
            Text(if (busy) "عملية قيد التنفيذ..." else message)
            Text("الترجمة لا تستخدم API سحابيًا؛ التنزيل الأولي للنموذج منفصل عن الاستدلال.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private suspend fun copyIntoApp(context: Context, uri: Uri, relative: String): File = withContext(Dispatchers.IO) {
    val target = File(context.filesDir, relative)
    target.parentFile?.mkdirs()
    context.contentResolver.openInputStream(uri)?.use { input ->
        target.outputStream().use { output -> input.copyTo(output, 1024 * 1024) }
    } ?: error("Cannot open selected file")
    target
}

private fun displayName(uri: Uri): String =
    uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "model-${System.currentTimeMillis()}.gguf"
