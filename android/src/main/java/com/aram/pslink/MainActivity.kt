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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile

private data class ModelOption(
    val title: String,
    val repo: String,
    val file: String,
    val size: String
) {
    val downloadUrl: String
        get() = "https://huggingface.co/$repo/resolve/main/$file"
}

private val modelOptions = listOf(
    ModelOption(
        "Hy-MT3 1.8B — Q4_K_M",
        "tencent/Hy-MT3-1.8B-GGUF",
        "Hy-MT3-1.8B-Q4_K_M.gguf",
        "نحو 1.35 GB"
    ),
    ModelOption(
        "Hy-MT3 7B — Q4_K_M",
        "tencent/Hy-MT3-7B-GGUF",
        "Hy-MT3-7B-Q4_K_M.gguf",
        "نحو 5.15 GB"
    ),
    ModelOption(
        "Hy-MT3 30B-A3B — Q4_K_M",
        "tencent/Hy-MT3-30B-A3B-GGUF",
        "Hy-MT3-30B-A3B-Q4_K_M.gguf",
        "نحو 19.5 GB"
    )
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PSLinkScreen() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PSLinkScreen() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("pslink", Context.MODE_PRIVATE)
    }
    var sourceUri by remember { mutableStateOf(prefs.getString("source_uri", null)?.let(Uri::parse)) }
    var modelIndex by remember { mutableIntStateOf(prefs.getInt("model_index", 0).coerceIn(0, 2)) }
    var expanded by remember { mutableStateOf(false) }
    var downloadMessage by remember { mutableStateOf("لم يبدأ تنزيل أي نموذج") }
    var downloadId by remember { mutableStateOf<Long?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) { }
            sourceUri = uri
            prefs.edit().putString("source_uri", uri.toString()).apply()
        }
    }

    val selectedModel = modelOptions[modelIndex]

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFFB9A2FF),
            secondary = androidx.compose.ui.graphics.Color(0xFF8D72D8),
            background = androidx.compose.ui.graphics.Color(0xFF100D18),
            surface = androidx.compose.ui.graphics.Color(0xFF1C1728)
        )
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("PS-Link", fontWeight = FontWeight.Bold)
                            Text("مترجم الملفات المحلي", style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("ملف الترجمة", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("اختر ملف JSONL أو JSON من مساحة تخزين الهاتف. يبقى الملف الأصلي دون تعديل.")
                        Button(
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("اختيار ملف") }
                        Text(
                            sourceUri?.let {
                                DocumentFile.fromSingleUri(context, it)?.name ?: "تم اختيار ملف"
                            } ?: "لم يتم اختيار ملف بعد",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("نموذج الترجمة", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        ExposedDropdownMenuBox(
                            expanded = expanded,
                            onExpandedChange = { expanded = !expanded }
                        ) {
                            OutlinedTextField(
                                value = selectedModel.title,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("النموذج") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false }
                            ) {
                                modelOptions.forEachIndexed { index, option ->
                                    DropdownMenuItem(
                                        text = { Text(option.title) },
                                        onClick = {
                                            modelIndex = index
                                            prefs.edit().putInt("model_index", index).apply()
                                            expanded = false
                                        }
                                    )
                                }
                            }
                        }
                        Text("الحجم المتوقع: ${selectedModel.size}")
                        Button(
                            onClick = {
                                try {
                                    val request = DownloadManager.Request(Uri.parse(selectedModel.downloadUrl))
                                        .setTitle("PS-Link — ${selectedModel.title}")
                                        .setDescription("تنزيل أوزان النموذج من Hugging Face")
                                        .setNotificationVisibility(
                                            DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                                        )
                                        .setAllowedOverMetered(true)
                                        .setAllowedOverRoaming(false)
                                        .setDestinationInExternalFilesDir(
                                            context, Environment.DIRECTORY_DOWNLOADS, selectedModel.file
                                        )
                                    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                                    downloadId = manager.enqueue(request)
                                    downloadMessage = "بدأ التنزيل. تابع الإشعار لمعرفة التقدم."
                                } catch (e: Exception) {
                                    downloadMessage = "تعذر بدء التنزيل: ${e.message ?: "خطأ غير معروف"}"
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("تنزيل النموذج") }
                        Text(downloadMessage, style = MaterialTheme.typography.bodySmall)
                    }
                }

                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("محرك الترجمة", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "بناء APK لا يعني أن محرك الاستدلال أصبح جاهزًا. نسخة Android الأصلية من llama.cpp وواجهة JNI لم تُدمجا أو تُختبرا بعد."
                        )
                        LinearProgressIndicator(progress = { 0f }, modifier = Modifier.fillMaxWidth())
                        Button(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("الترجمة — غير متاحة في هذه المرحلة") }
                    }
                }

                Text(
                    "تنبيه: النماذج الكبيرة قد تتجاوز ذاكرة الهاتف ومساحة التخزين المتاحة. ابدأ بنموذج 1.8B، ولا تفترض أن تنزيله يعني إمكانية تشغيله.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
