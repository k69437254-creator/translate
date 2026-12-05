package com.aram.pslink

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.delay

private data class ModelOption(val title: String, val repo: String, val file: String, val size: String, val note: String) {
    val downloadUrl: String get() = "https://huggingface.co/$repo/resolve/main/$file"
}
private data class DownloadState(val status: Int, val downloaded: Long, val total: Long)
private val modelOptions = listOf(
    ModelOption("Hy-MT3 1.8B · Q4_K_M", "tencent/Hy-MT3-1.8B-GGUF", "Hy-MT3-1.8B-Q4_K_M.gguf", "نحو 1.35 GB", "الأنسب للهاتف كبداية؛ التشغيل يحتاج ذاكرة إضافية."),
    ModelOption("Hy-MT3 7B · Q4_K_M", "tencent/Hy-MT3-7B-GGUF", "Hy-MT3-7B-Q4_K_M.gguf", "نحو 5.15 GB", "جودة وموارد أعلى؛ قد لا يناسب معظم الهواتف."),
    ModelOption("Hy-MT3 30B-A3B · Q4_K_M", "tencent/Hy-MT3-30B-A3B-GGUF", "Hy-MT3-30B-A3B-Q4_K_M.gguf", "نحو 19.5 GB", "لأجهزة قوية جدًا؛ ليس عمليًا لمعظم الهواتف.")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { PSLinkScreen() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PSLinkScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("pslink", Context.MODE_PRIVATE) }
    var sourceUri by remember { mutableStateOf(prefs.getString("source_uri", null)?.let(Uri::parse)) }
    var modelIndex by remember { mutableIntStateOf(prefs.getInt("model_index", 0).coerceIn(0, modelOptions.lastIndex)) }
    var profile by remember { mutableStateOf(prefs.getString("profile", "gta6_fusha") ?: "gta6_fusha") }
    var expandedModel by remember { mutableStateOf(false) }
    var expandedProfile by remember { mutableStateOf(false) }
    var preserveProfanity by remember { mutableStateOf(prefs.getBoolean("preserve_profanity", true)) }
    var downloadId by remember { mutableLongStateOf(prefs.getLong("download_id", -1L)) }
    var downloadModelIndex by remember { mutableIntStateOf(prefs.getInt("download_model_index", 0).coerceIn(0, modelOptions.lastIndex)) }
    var downloadState by remember { mutableStateOf<DownloadState?>(null) }
    var downloadMessage by remember { mutableStateOf("لم يبدأ تنزيل نموذج بعد") }
    val selectedModel = modelOptions[modelIndex]

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) { }
            sourceUri = uri
            prefs.edit().putString("source_uri", uri.toString()).apply()
        }
    }

    LaunchedEffect(downloadId) {
        if (downloadId < 0L) return@LaunchedEffect
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        while (true) {
            val cursor = manager.query(DownloadManager.Query().setFilterById(downloadId))
            val state = cursor.use { c ->
                if (!c.moveToFirst()) null else DownloadState(
                    c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                    c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                    c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                )
            }
            downloadState = state
            when (state?.status) {
                DownloadManager.STATUS_SUCCESSFUL -> { downloadMessage = "اكتمل التنزيل وحُفظ الملف داخل مساحة التطبيق."; break }
                DownloadManager.STATUS_FAILED -> { downloadMessage = "فشل التنزيل؛ تحقق من الاتصال والمساحة ثم أعد المحاولة."; break }
                DownloadManager.STATUS_PAUSED -> downloadMessage = "التنزيل متوقف مؤقتًا؛ تحقق من الاتصال أو إعدادات البيانات."
                DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING -> downloadMessage = "جارٍ تنزيل النموذج…"
                else -> { downloadMessage = "لم يبدأ تنزيل نموذج بعد"; break }
            }
            delay(900)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFB8A1FF), secondary = Color(0xFF8F79D5), background = Color(0xFF0B0B10),
        surface = Color(0xFF17171F), surfaceVariant = Color(0xFF24242F), onBackground = Color(0xFFF3F0FA)
    )) {
        Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
            TopAppBar(title = { Column {
                Text("PS-Link", fontWeight = FontWeight.Bold)
                Text("ترجمة ألعاب محلية · English → العربية", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface))
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                Surface(color = Color(0xFF211B31), shape = MaterialTheme.shapes.large) {
                    Row(Modifier.fillMaxWidth().padding(17.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Translate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column { Text("حوار ألعاب بطابع طبيعي", fontWeight = FontWeight.SemiBold); Text("مهيأ للحوار الأمريكي والعامية والسياق.", style = MaterialTheme.typography.bodySmall) }
                    }
                }
                SectionCard("١ · ملف المصدر", "اختر JSONL أو JSON؛ لا يتغير الملف الأصلي.", Icons.Default.FolderOpen) {
                    OutlinedButton(onClick = { filePicker.launch(arrayOf("application/json", "application/octet-stream", "text/*", "*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("اختيار ملف من الجهاز") }
                    Text(sourceUri?.let { DocumentFile.fromSingleUri(context, it)?.name ?: "تم اختيار ملف" } ?: "لم يتم اختيار ملف", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SectionCard("٢ · نموذج الترجمة", "نزّل الأوزان مرة واحدة من مستودع Tencent الرسمي على Hugging Face.", Icons.Default.CloudDownload) {
                    ExposedDropdownMenuBox(expanded = expandedModel, onExpandedChange = { expandedModel = !expandedModel }) {
                        OutlinedTextField(value = selectedModel.title, onValueChange = {}, readOnly = true, label = { Text("النموذج") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedModel) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = expandedModel, onDismissRequest = { expandedModel = false }) {
                            modelOptions.forEachIndexed { index, model -> DropdownMenuItem(text = { Text(model.title) }, onClick = {
                                modelIndex = index; prefs.edit().putInt("model_index", index).apply(); expandedModel = false
                            }) }
                        }
                    }
                    Text("الحجم التقريبي: ${selectedModel.size}", fontWeight = FontWeight.SemiBold)
                    Text(selectedModel.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = {
                        try {
                            val request = DownloadManager.Request(Uri.parse(selectedModel.downloadUrl))
                                .setTitle("PS-Link · ${selectedModel.title}").setDescription("تنزيل النموذج الرسمي (${selectedModel.size})")
                                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                .setAllowedOverMetered(true).setAllowedOverRoaming(false)
                                .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, selectedModel.file)
                            downloadId = (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                            downloadModelIndex = modelIndex
                            prefs.edit().putLong("download_id", downloadId).putInt("download_model_index", modelIndex).apply()
                            downloadMessage = "أُضيف التنزيل إلى مدير التنزيلات."
                        } catch (e: Exception) { downloadMessage = "تعذر بدء التنزيل: ${e.localizedMessage ?: "خطأ غير معروف"}" }
                    }, enabled = downloadModelIndex != modelIndex || (downloadState?.status != DownloadManager.STATUS_RUNNING && downloadState?.status != DownloadManager.STATUS_PENDING), modifier = Modifier.fillMaxWidth()) {
                        Text(if (downloadModelIndex == modelIndex && downloadState?.status == DownloadManager.STATUS_SUCCESSFUL) "إعادة تنزيل النموذج" else "تنزيل النموذج")
                    }
                    if (downloadModelIndex == modelIndex && (downloadState?.status == DownloadManager.STATUS_RUNNING || downloadState?.status == DownloadManager.STATUS_PENDING)) {
                        val current = downloadState!!
                        val fraction = if (current.total > 0L) current.downloaded.toFloat() / current.total else 0f
                        LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        Text(if (current.total > 0L) "${(fraction * 100).toInt()}% · ${formatBytes(current.downloaded)} من ${formatBytes(current.total)}" else "جارٍ الاتصال بخادم النموذج…", style = MaterialTheme.typography.labelSmall)
                    }
                    Text(if (downloadModelIndex == modelIndex) downloadMessage else "لم يبدأ تنزيل هذا النموذج بعد", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SectionCard("٣ · إعدادات الترجمة", "تُحفظ على هذا الجهاز.", Icons.Default.CheckCircle) {
                    ExposedDropdownMenuBox(expanded = expandedProfile, onExpandedChange = { expandedProfile = !expandedProfile }) {
                        OutlinedTextField(value = profileLabel(profile), onValueChange = {}, readOnly = true, label = { Text("ملف الأسلوب") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expandedProfile) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = expandedProfile, onDismissRequest = { expandedProfile = false }) {
                            listOf("gta6_fusha", "gta6_gritty", "cinematic", "literal_review").forEach { key -> DropdownMenuItem(text = { Text(profileLabel(key)) }, onClick = {
                                profile = key; prefs.edit().putString("profile", key).apply(); expandedProfile = false
                            }) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("الحفاظ على الشتائم كما وردت", fontWeight = FontWeight.Medium)
                            Text("تفضيل محفوظ؛ سيُطبّق عند دمج محرك Android. محرك Python الحالي يحافظ على قوة النص أصلًا.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = preserveProfanity, onCheckedChange = { preserveProfanity = it; prefs.edit().putBoolean("preserve_profanity", it).apply() })
                    }
                    Text("أساليب الفصحى الحواري والخشن تحفظ النبرة والمعنى. تقدير الأكسنت تقريبي ولا يمكن ضمانه في كل سطر قصير.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF302317))) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("حالة التشغيل على Android", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("تنزيل GGUF لا يساوي تشغيله. المستودع يحتوي واجهة التنزيل، لكنه لا يتضمن بعد llama.cpp/JNI على Android؛ لذلك لم أفعّل زر ترجمة مضللًا.")
                        Text("محرك Python/llama.cpp المحلي في المستودع مخصص لبيئة Linux متوافقة. الاستدلال داخل الهاتف يحتاج دمجًا واختبارًا منفصلين على أجهزة فعلية.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            content()
        }
    }
}

private fun profileLabel(key: String): String = when (key) {
    "gta6_fusha" -> "GTA · فصحى حوارية"
    "gta6_gritty" -> "GTA · أسلوب خشن"
    "cinematic" -> "سينمائي"
    else -> "دقيق للمراجعة"
}

private fun formatBytes(bytes: Long): String = if (bytes >= 1_000_000_000L) "%.2f GB".format(bytes / 1_000_000_000.0) else "%.0f MB".format(bytes / 1_000_000.0)
