package com.manhwakings.fastreplace

import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.*
import java.net.URLDecoder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { FastReplaceApp(contentResolver) } }
}

data class AssetRef(val entry: String, val display: String)
data class PickedImage(val uri: Uri, val name: String, val dateTaken: Long, val dateModified: Long)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FastReplaceApp(resolver: ContentResolver) {
    val scope = rememberCoroutineScope()
    var projectUri by remember { mutableStateOf<Uri?>(null) }
    var projectName by remember { mutableStateOf("") }
    var refs by remember { mutableStateOf<List<AssetRef>>(emptyList()) }
    var images by remember { mutableStateOf<List<PickedImage>>(emptyList()) }
    var keepFirst by remember { mutableStateOf(2) }
    var sortMode by remember { mutableStateOf("المعرض") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("اختر مشروع KineMaster ثم الصور الجديدة") }
    var outputUri by remember { mutableStateOf<Uri?>(null) }
    var projectBytes by remember { mutableStateOf<ByteArray?>(null) }

    val projectPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            projectUri = uri
            projectName = uri.lastPathSegment?.substringAfterLast('/') ?: "project.kine"
            busy = true; status = "جارٍ فحص المشروع واستخراج الصور…"
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) { ProjectEngine.scan(resolver, uri) }
                    refs = result.first; projectBytes = result.second
                    status = "تم العثور على ${result.first.size} صورة مرتبطة بالمشروع. اختر الصور الجديدة."
                } catch (e: Exception) { status = "تعذر قراءة المشروع: ${e.message}" }
                busy = false
            }
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) { uris.map { uri ->
                    var name = "image"
                    var dateTaken = 0L
                    var dateModified = 0L
                    resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.MediaStore.Images.ImageColumns.DATE_TAKEN, android.provider.MediaStore.Images.ImageColumns.DATE_MODIFIED), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val ni = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            val ti = c.getColumnIndex(android.provider.MediaStore.Images.ImageColumns.DATE_TAKEN)
                            val mi = c.getColumnIndex(android.provider.MediaStore.Images.ImageColumns.DATE_MODIFIED)
                            if (ni >= 0) name = c.getString(ni) ?: "image"
                            if (ti >= 0 && !c.isNull(ti)) dateTaken = c.getLong(ti)
                            if (mi >= 0 && !c.isNull(mi)) dateModified = c.getLong(mi) * 1000L
                        }
                    }
                    PickedImage(uri, name, dateTaken, dateModified)
                } }
                images = loaded
                status = "تم اختيار ${loaded.size} صورة. راجع ترتيبها قبل إنشاء المشروع."
            }
        }
    }
    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null && projectUri != null) {
            outputUri = uri; busy = true; status = "جارٍ إنشاء نسخة المشروع…"
            scope.launch {
                try {
                    val targetRefs = refs.drop(keepFirst.coerceIn(0, refs.size))
                    val useImages = images.take(targetRefs.size)
                    if (useImages.isEmpty()) error("اختر صوراً جديدة أولاً")
                    if (useImages.size != targetRefs.size) error("عدد الصور المختارة (${useImages.size}) لا يساوي عدد الصور المستهدفة (${targetRefs.size}). عدّل عدد الصور أو عدد الأصول المحفوظة.")
                    withContext(Dispatchers.IO) { ProjectEngine.replace(resolver, projectUri!!, uri, targetRefs, useImages) }
                    status = "اكتمل إنشاء نسخة جديدة. احتفظ بالأصل وافتح الملف الناتج في KineMaster للاختبار."
                } catch (e: Exception) { status = "لم يكتمل الإنشاء: ${e.message}" }
                busy = false
            }
        }
    }

    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF7654A6), secondary = Color(0xFFB58A53))) {
        Scaffold(topBar = { TopAppBar(title = { Text("KineMaster Fast Replace", fontWeight = FontWeight.Bold) }) }) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("استبدال الصور دفعة واحدة", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("مشروع جديد مع الحفاظ على الصوت والفيديو وبقية ملفات المشروع دون تغيير متعمد.", color = Color.DarkGray)
                Button(onClick = { projectPicker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth(), enabled = !busy) { Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text(if (projectName.isBlank()) "1. اختر ملف مشروع .kine" else "المشروع: $projectName") }
                if (refs.isNotEmpty()) {
                    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                        Text("أصول الصور المكتشفة: ${refs.size}", fontWeight = FontWeight.Bold)
                        Text("عدد الصور التي سيتم الحفاظ عليها دون استبدال في بداية القائمة")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            listOf(0,1,2,3,4).forEach { n -> FilterChip(selected = keepFirst == n, onClick = { keepFirst = n }, label = { Text("$n") }) ; Spacer(Modifier.width(4.dp)) }
                        }
                        Text("المستهدف للاستبدال: ${ (refs.size - keepFirst.coerceIn(0, refs.size)).coerceAtLeast(0) }")
                    } }
                    Button(onClick = { imagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth(), enabled = !busy) { Icon(Icons.Default.AddPhotoAlternate, null); Spacer(Modifier.width(8.dp)); Text("2. اختر الصور الجديدة دفعة واحدة") }
                    if (images.isNotEmpty()) {
                        Text("الصور المختارة: ${images.size} — يمكنك ترتيبها قبل التصدير", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            OutlinedButton(onClick = { images = images.sortedBy { it.name.lowercase() }; sortMode = "الاسم تصاعدياً" }) { Text("حسب الاسم") }
                            OutlinedButton(onClick = { images = images.sortedBy { if (it.dateTaken > 0) it.dateTaken else it.dateModified }; sortMode = "الأقدم أولاً" }) { Text("الأقدم أولاً") }
                            OutlinedButton(onClick = { images = images.sortedByDescending { if (it.dateTaken > 0) it.dateTaken else it.dateModified }; sortMode = "الأحدث أولاً" }) { Text("الأحدث أولاً") }
                            OutlinedButton(onClick = { images = images.reversed(); sortMode = "معكوس" }) { Text("عكس" ) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("الترتيب: $sortMode", Modifier.weight(1f), fontSize = 12.sp, color = Color.Gray)
                            TextButton(onClick = { images = emptyList(); sortMode = "المعرض" }) { Text("مسح الصور") }
                        }
                        val requiredCount = (refs.size - keepFirst.coerceIn(0, refs.size)).coerceAtLeast(0)
                        Text("المطلوب: $requiredCount صورة | المختار: ${images.size} | المتبقي: ${requiredCount - images.size}", fontWeight = FontWeight.SemiBold, color = if (images.size == requiredCount) Color(0xFF287A45) else Color(0xFF9A5B18))
                        Text("الأقدم/الأحدث يعتمد على بيانات المعرض إن كانت متاحة؛ بعض الصور المنقولة لا تحتوي تاريخ التقاط.", fontSize = 11.sp, color = Color.Gray)
                        LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 250.dp)) {
                            itemsIndexed(images) { index, item ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(item.uri, null, Modifier.size(52.dp), contentScale = ContentScale.Crop)
                                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) { Text("${index + 1}. ${item.name}", maxLines = 1); Text("${item.uri.lastPathSegment ?: ""}", fontSize = 10.sp, color = Color.Gray, maxLines = 1) }
                                    IconButton(onClick = { if (index > 0) images = images.toMutableList().also { val a=it[index-1]; it[index-1]=it[index]; it[index]=a } }) { Icon(Icons.Default.KeyboardArrowUp, "رفع") }
                                    IconButton(onClick = { if (index < images.lastIndex) images = images.toMutableList().also { val a=it[index+1]; it[index+1]=it[index]; it[index]=a } }) { Icon(Icons.Default.KeyboardArrowDown, "خفض") }
                                    IconButton(onClick = { images = images.toMutableList().also { it.removeAt(index) } }) { Icon(Icons.Default.Close, "حذف من الاختيار") }
                                }
                            }
                        }
                    }
                    Button(onClick = { savePicker.launch(projectName.substringBeforeLast('.') + "_REPLACED.kine") }, modifier = Modifier.fillMaxWidth(), enabled = !busy && images.size == (refs.size - keepFirst.coerceIn(0, refs.size)) && images.isNotEmpty()) { Icon(Icons.Default.Save, null); Spacer(Modifier.width(8.dp)); Text("3. إنشاء مشروع KineMaster جديد") }
                    if (images.isNotEmpty() && images.size != (refs.size - keepFirst.coerceIn(0, refs.size))) Text("لن يسمح التطبيق بالتصدير حتى يتطابق عدد الصور مع عدد العناصر المستهدفة، لتجنب إزاحة ترتيب الصور.", color = Color(0xFF9A5B18), fontSize = 12.sp)
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFF4F0F8))) { Text(status, Modifier.padding(12.dp)) }
                Text("ملاحظة: هذه نسخة أولية. يجب اختبار الملف الناتج داخل KineMaster قبل الاعتماد عليه، لأن تنسيق المشروع خاص بالتطبيق وقد يختلف حسب الإصدار.", fontSize = 12.sp, color = Color.Gray)
            }
        }
    }
}

object ProjectEngine {
    private val imageExt = setOf("jpg", "jpeg", "png", "webp")
    fun scan(resolver: ContentResolver, uri: Uri): Pair<List<AssetRef>, ByteArray> {
        val tmp = File.createTempFile("km_scan", ".kine")
        resolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        ZipFile(tmp).use { zip ->
            val metas = zip.entries().asSequence().filter { it.name.endsWith(".kmproject", true) }.toList()
            require(metas.size == 1) { "لم يتم العثور على ملف مشروع داخلي واحد" }
            val bytes = zip.getInputStream(metas[0]).use { it.readBytes() }
            val refs = Regex("kmm://path-rel/contents%2F([A-Za-z0-9%._() \\-]+)").findAll(String(bytes, Charsets.ISO_8859_1)).mapNotNull { m ->
                val name = try { "contents/" + java.net.URLDecoder.decode(m.groupValues[1], "UTF-8") } catch (_: Exception) { return@mapNotNull null }
                if (name.substringAfterLast('.', "").lowercase() in imageExt) name else null
            }.distinct().map { AssetRef(it, it.substringAfterLast('/')) }.toList()
            require(refs.isNotEmpty()) { "لم يتم العثور على صور مرتبطة بالخط الزمني" }
            refs.forEach { require(zip.getEntry(it.entry) != null) { "ملف صورة مفقود: ${it.display}" } }
            return refs to bytes
        }
    }
    fun replace(resolver: ContentResolver, source: Uri, destination: Uri, targets: List<AssetRef>, replacements: List<PickedImage>) {
        require(targets.size == replacements.size)
        val temp = File.createTempFile("km_replace", ".kine")
        resolver.openInputStream(source)!!.use { input -> temp.outputStream().use { input.copyTo(it) } }
        val map = targets.mapIndexed { i, ref -> ref.entry to replacements[i].uri }.toMap()
        ZipFile(temp).use { zip ->
            resolver.openOutputStream(destination, "w")!!.use { raw -> ZipOutputStream(BufferedOutputStream(raw)).use { out ->
                val entries = zip.entries()
                val buffer = ByteArray(128 * 1024)
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val newEntry = ZipEntry(entry.name).apply { time = entry.time; comment = entry.comment }
                    out.putNextEntry(newEntry)
                    val replacementUri = map[entry.name]
                    if (replacementUri != null) {
                        resolver.openInputStream(replacementUri)!!.use { it.copyTo(out) }
                    } else {
                        zip.getInputStream(entry).use { input -> var n: Int; while (input.read(buffer).also { n = it } > 0) out.write(buffer, 0, n) }
                    }
                    out.closeEntry()
                }
            } }
        }
        temp.delete()
    }
}
