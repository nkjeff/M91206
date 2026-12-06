package com.nkjeff.localmedia

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

private const val PREFS = "local_media_store"
private const val KEY_ASSIGNMENTS = "media_tags"
private const val KEY_CUSTOM_TAGS = "custom_tags"
private const val DELETED = "__local_media_deleted__"

private val imageFormats = listOf("JPG", "JPEG", "PNG", "WEBP", "GIF", "HEIC", "HEIF", "BMP", "TIFF", "AVIF", "SVG", "ICO", "TGA", "JP2", "JXL", "DNG", "RAW", "CR2", "CR3", "NEF", "ARW", "ORF", "RW2")
private val videoFormats = listOf("MP4", "MOV", "MKV", "AVI", "WEBM", "3GP", "M4V", "MPEG", "MPG", "WMV", "FLV", "TS", "MTS", "M2TS", "VOB", "OGV")

private data class MediaEntry(
    val uri: Uri,
    val name: String,
    val mime: String,
    val size: Long,
    val dateAdded: Long,
    val path: String,
    val isVideo: Boolean
) {
    val format: String
        get() {
            val ext = name.substringAfterLast('.', "").uppercase(Locale.ROOT)
            if (ext.isNotBlank()) return ext
            return when (mime.lowercase(Locale.ROOT)) {
                "image/jpeg" -> "JPEG"
                "image/png" -> "PNG"
                "image/webp" -> "WEBP"
                "image/heic" -> "HEIC"
                "video/mp4" -> "MP4"
                "video/quicktime" -> "MOV"
                else -> "UNKNOWN"
            }
        }
}

private enum class TagDialogMode { FILTER, ADD, REMOVE }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        setContent { LocalMediaTheme { LocalMediaScreen() } }
    }
}

@Composable
private fun LocalMediaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color.White,
            onPrimary = Color.Black,
            background = Color.Black,
            surface = Color(0xFF111111),
            onSurface = Color.White,
            secondary = Color(0xFFAAAAAA)
        ),
        content = content
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocalMediaScreen() {
    val context = LocalContext.current
    var hasAccess by remember { mutableStateOf(hasMediaAccess(context)) }
    var media by remember { mutableStateOf(emptyList<MediaEntry>()) }
    var assignments by remember { mutableStateOf(loadAssignments(context)) }
    var customTags by remember { mutableStateOf(loadCustomTags(context)) }
    var activeCategory by remember { mutableStateOf("全部") }
    var sortMode by remember { mutableStateOf("DATE") }
    var logicMode by remember { mutableStateOf("OR") }
    var filterTags by remember { mutableStateOf(setOf<String>()) }
    var selectedUris by remember { mutableStateOf(setOf<String>()) }
    var showTagDialog by remember { mutableStateOf(false) }
    var dialogMode by remember { mutableStateOf(TagDialogMode.FILTER) }
    var gridColumns by remember { mutableStateOf(5) }

    fun refreshMedia() {
        media = queryMedia(context)
        hasAccess = hasMediaAccess(context)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshMedia() }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val next = assignments.toMutableMap()
            selectedUris.forEach { next.remove(it) }
            assignments = next
            saveAssignments(context, next)
            selectedUris = emptySet()
            refreshMedia()
            Toast.makeText(context, "已彻底删除所选媒体", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(hasAccess) {
        if (hasAccess) refreshMedia()
    }

    fun updateSelectedTags(tags: Set<String>, add: Boolean) {
        val next = assignments.mapValues { it.value.toMutableSet() }.toMutableMap()
        selectedUris.forEach { key ->
            val current = next[key] ?: mutableSetOf()
            if (add) current.addAll(tags) else current.removeAll(tags)
            if (current.isEmpty()) next.remove(key) else next[key] = current
        }
        assignments = next
        saveAssignments(context, next)
    }

    fun setDeleted(deleted: Boolean) {
        updateSelectedTags(setOf(DELETED), deleted)
        selectedUris = emptySet()
    }

    fun openTagDialog(mode: TagDialogMode) {
        dialogMode = mode
        showTagDialog = true
    }

    val availableFormats = remember(media) {
        media.map { it.format }.filter { it != "UNKNOWN" }.distinct().sorted()
    }
    val availableSources = remember(media) {
        media.mapNotNull { sourceFor(it) }.distinct().sorted()
    }
    val visibleMedia = remember(media, assignments, activeCategory, filterTags, logicMode, sortMode) {
        val categoryFiltered = media.filter { entry ->
            val tags = assignments[entry.uri.toString()].orEmpty()
            val deleted = DELETED in tags
            val source = sourceFor(entry)
            when (activeCategory) {
                "删除" -> deleted
                "视频" -> !deleted && entry.isVideo
                "图片" -> !deleted && !entry.isVideo
                "录屏" -> !deleted && source == "录屏"
                "截屏" -> !deleted && source == "截屏"
                "下载" -> !deleted && source == "下载"
                else -> !deleted
            }
        }
        val tagFiltered = if (filterTags.isEmpty()) categoryFiltered else categoryFiltered.filter { entry ->
            val itemTags = buildSet {
                add(entry.format)
                sourceFor(entry)?.let { add(it) }
                addAll(assignments[entry.uri.toString()].orEmpty().filter { it != DELETED })
            }
            val matched = itemTags.intersect(filterTags)
            when (logicMode) {
                "AND" -> matched.containsAll(filterTags)
                                else -> matched.isNotEmpty()
            }
        }
        if (sortMode == "SIZE") tagFiltered.sortedByDescending { it.size }
        else tagFiltered.sortedByDescending { it.dateAdded }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding().padding(horizontal = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "local media",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.combinedClickable(
                    onClick = { openTagDialog(TagDialogMode.FILTER) },
                    onLongClick = { openTagDialog(TagDialogMode.FILTER) }
                )
            )
            Spacer(Modifier.weight(1f))
            if (selectedUris.isNotEmpty()) {
                Text(selectedUris.size.toString() + " 已选", color = Color.LightGray, fontSize = 12.sp)
                Spacer(Modifier.width(12.dp))
                Text("全选", color = Color.White, fontSize = 12.sp, modifier = Modifier.clickableNoRipple {
                    selectedUris = visibleMedia.map { it.uri.toString() }.toSet()
                })
                Spacer(Modifier.width(10.dp))
                Text("取消", color = Color.White, fontSize = 12.sp, modifier = Modifier.clickableNoRipple {
                    selectedUris = emptySet()
                })
                Spacer(Modifier.width(8.dp))
            }
            Text(
                logicMode,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickableNoRipple {
                    logicMode = if (logicMode == "OR") "AND" else "OR"
                }.padding(horizontal = 8.dp, vertical = 8.dp)
            )
            Text(
                sortMode,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickableNoRipple {
                    sortMode = if (sortMode == "SIZE") "DATE" else "SIZE"
                }.padding(start = 8.dp, end = 2.dp, top = 8.dp, bottom = 8.dp)
            )
        }

        val categories = listOf("全部", "视频", "图片", "录屏", "截屏", "下载", "删除")
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            categories.forEach { category ->
                Column(
                    modifier = Modifier.weight(1f).combinedClickable(
                        onClick = { activeCategory = category; selectedUris = emptySet() },
                        onLongClick = { activeCategory = category }
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        category.toList().joinToString("\n"),
                        color = if (activeCategory == category) Color.White else Color(0xFF888888),
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        textAlign = TextAlign.Center,
                        fontWeight = if (activeCategory == category) FontWeight.Bold else FontWeight.Normal
                    )
                    Spacer(Modifier.height(5.dp))
                    Box(
                        Modifier.width(22.dp).height(2.dp)
                            .background(if (activeCategory == category) Color.White else Color.Transparent)
                    )
                }
            }
        }

        if (!hasAccess) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("需要访问媒体权限", color = Color.White, fontSize = 16.sp)
                    Spacer(Modifier.height(10.dp))
                    Text("允许访问图片和视频后即可浏览本地媒体", color = Color.Gray, fontSize = 12.sp)
                    Spacer(Modifier.height(18.dp))
                    Text("授权并扫描", color = Color.White, fontSize = 14.sp,
                        modifier = Modifier.border(1.dp, Color.White, RoundedCornerShape(8.dp))
                            .clickableNoRipple { permissionLauncher.launch(requiredMediaPermissions()) }
                            .padding(horizontal = 20.dp, vertical = 10.dp))
                }
            }
        } else if (visibleMedia.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    if (media.isEmpty()) "暂未发现本地图片或视频" else "此分类暂无媒体",
                    color = Color(0xFF777777),
                    fontSize = 14.sp
                )
            }
        } else {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var previousDistance: Float? = null
                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size >= 2) {
                                    val first = pressed[0].position
                                    val second = pressed[1].position
                                    val dx = first.x - second.x
                                    val dy = first.y - second.y
                                    val distance = sqrt(dx * dx + dy * dy)
                                    val previous = previousDistance
                                    if (previous != null) {
                                        val delta = distance - previous
                                        if (delta > 28f && gridColumns != 10) {
                                            gridColumns = 10
                                            event.changes.forEach { it.consume() }
                                        } else if (delta < -28f && gridColumns != 5) {
                                            gridColumns = 5
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                    previousDistance = distance
                                } else {
                                    previousDistance = null
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(visibleMedia, key = { it.uri.toString() }) { entry ->
                        MediaTile(
                            entry = entry,
                            selected = entry.uri.toString() in selectedUris,
                            columns = gridColumns,
                            onClick = {
                                val key = entry.uri.toString()
                                if (selectedUris.isNotEmpty()) {
                                    selectedUris = if (key in selectedUris) selectedUris - key else selectedUris + key
                                } else openMedia(context, entry)
                            },
                            onLongClick = { selectedUris = selectedUris + entry.uri.toString() }
                        )
                    }
                }
            }
        }

        if (selectedUris.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            if (activeCategory == "删除") {
                BottomActionBar(
                    actions = listOf("恢复" to "↶", "彻底删除" to "⌫", "分享" to "↗"),
                    onAction = { action ->
                        when (action) {
                            "恢复" -> setDeleted(false)
                            "彻底删除" -> permanentlyDelete(context, selectedUris, deleteLauncher)
                            "分享" -> shareMedia(context, media.filter { it.uri.toString() in selectedUris })
                        }
                    }
                )
            } else {
                BottomActionBar(
                    actions = listOf("添加标签" to "＋", "移除标签" to "−", "分享" to "↗", "删除" to "⌫"),
                    onAction = { action ->
                        when (action) {
                            "添加标签" -> openTagDialog(TagDialogMode.ADD)
                            "移除标签" -> openTagDialog(TagDialogMode.REMOVE)
                            "分享" -> shareMedia(context, media.filter { it.uri.toString() in selectedUris })
                            "删除" -> setDeleted(true)
                        }
                    }
                )
            }
        }
    }

    if (showTagDialog) {
        TagManagementDialog(
            mode = dialogMode,
            formats = availableFormats,
            sources = availableSources,
            customTags = customTags,
            activeFilters = filterTags,
            onClose = { showTagDialog = false },
            onFilterToggle = { tag ->
                filterTags = if (tag in filterTags) filterTags - tag else filterTags + tag
            },
            onApply = { chosen ->
                if (dialogMode == TagDialogMode.ADD) updateSelectedTags(chosen, true)
                if (dialogMode == TagDialogMode.REMOVE) updateSelectedTags(chosen, false)
                showTagDialog = false
                selectedUris = emptySet()
            },
            onCreateCustom = { name ->
                val clean = name.trim()
                if (clean.isNotEmpty() && clean !in customTags) {
                    customTags = customTags + clean
                    saveCustomTags(context, customTags)
                }
            },
            onRenameCustom = { old, new ->
                val clean = new.trim()
                if (clean.isNotEmpty() && old in customTags && clean !in customTags) {
                    customTags = customTags.map { if (it == old) clean else it }
                    val next = assignments.mapValues { (_, values) ->
                        values.map { if (it == old) clean else it }.toSet()
                    }
                    assignments = next
                    saveAssignments(context, next)
                    saveCustomTags(context, customTags)
                    filterTags = filterTags.map { if (it == old) clean else it }.toSet()
                }
            },
            onDeleteCustom = { tag ->
                customTags = customTags - tag
                val next = assignments.mapValues { (_, values) -> values - tag }.filterValues { it.isNotEmpty() }
                assignments = next
                saveAssignments(context, next)
                saveCustomTags(context, customTags)
                filterTags = filterTags - tag
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaTile(entry: MediaEntry, selected: Boolean, columns: Int, onClick: () -> Unit, onLongClick: () -> Unit) {
    val context = LocalContext.current
    val videoThumbnail by produceState<android.graphics.Bitmap?>(null, entry.uri, entry.isVideo) {
        value = if (entry.isVideo) withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(entry.uri, Size(320, 568), null) }.getOrNull()
        } else null
    }
    Box(Modifier.fillMaxWidth().aspectRatio(9f / 16f).clip(RoundedCornerShape(3.dp)).background(Color(0xFF181818)).combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        if (entry.isVideo) {
            if (videoThumbnail != null) Image(bitmap = videoThumbnail!!.asImageBitmap(), contentDescription = entry.name, modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("▶", color = Color(0xFFAAAAAA), fontSize = if (columns == 10) 12.sp else 22.sp) }
            Text("▶", color = Color.White, fontSize = if (columns == 10) 9.sp else 14.sp, modifier = Modifier.align(Alignment.TopEnd).padding(3.dp))
        } else {
            AsyncImage(model = entry.uri, contentDescription = entry.name, modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
        if (selected) Box(Modifier.align(Alignment.TopEnd).padding(3.dp).size(if (columns == 10) 14.dp else 20.dp).clip(RoundedCornerShape(50)).background(Color.White), contentAlignment = Alignment.Center) {
            Text("✓", color = Color.Black, fontSize = if (columns == 10) 9.sp else 12.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 3.dp, vertical = 2.dp)) {
            Text(formatSize(entry.size), color = Color.White, fontSize = if (columns == 10) 7.sp else 10.sp, maxLines = 1, overflow = TextOverflow.Clip)
        }
    }
}
@Composable
private fun BottomActionBar(actions: List<Pair<String, String>>, onAction: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().background(Color(0xFF111111), RoundedCornerShape(10.dp))
            .border(1.dp, Color(0xFF292929), RoundedCornerShape(10.dp)).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        actions.forEach { (label, glyph) ->
            Column(
                modifier = Modifier.weight(1f).clickableNoRipple { onAction(label) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(glyph, color = Color.White, fontSize = 22.sp)
                Spacer(Modifier.height(3.dp))
                Text(label, color = Color.White, fontSize = 10.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TagManagementDialog(
    mode: TagDialogMode,
    formats: List<String>,
    sources: List<String>,
    customTags: List<String>,
    activeFilters: Set<String>,
    onClose: () -> Unit,
    onFilterToggle: (String) -> Unit,
    onApply: (Set<String>) -> Unit,
    onCreateCustom: (String) -> Unit,
    onRenameCustom: (String, String) -> Unit,
    onDeleteCustom: (String) -> Unit
) {
    var selected by remember(mode, activeFilters) {
        mutableStateOf(if (mode == TagDialogMode.FILTER) activeFilters else emptySet())
    }
    var newTag by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var renameValue by remember { mutableStateOf("") }
    val title = when (mode) {
        TagDialogMode.FILTER -> "标签管理 / 筛选"
        TagDialogMode.ADD -> "批量添加标签"
        TagDialogMode.REMOVE -> "批量移除标签"
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier.fillMaxWidth(0.92f).background(Color(0xFF151515), RoundedCornerShape(18.dp))
                .border(1.dp, Color(0xFF303030), RoundedCornerShape(18.dp))
                .padding(18.dp).verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text("×", color = Color.LightGray, fontSize = 25.sp, modifier = Modifier.clickableNoRipple(onClose))
            }
            Spacer(Modifier.height(18.dp))
            TagSection("图片格式", formats.filter { it in imageFormats }, selected, mode, onFilterToggle) {
                selected = if (it in selected) selected - it else selected + it
            }
            Spacer(Modifier.height(14.dp))
            TagSection("视频格式", formats.filter { it in videoFormats }, selected, mode, onFilterToggle) {
                selected = if (it in selected) selected - it else selected + it
            }
            Spacer(Modifier.height(14.dp))
            TagSection("来源标签", sources, selected, mode, onFilterToggle) {
                selected = if (it in selected) selected - it else selected + it
            }
            Spacer(Modifier.height(14.dp))
            Text("自定义标签", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            if (customTags.isEmpty()) Text("尚未创建自定义标签", color = Color.Gray, fontSize = 12.sp)
            customTags.forEach { tag ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TagPill(tag, tag in selected, Modifier.weight(1f)) {
                        if (mode == TagDialogMode.FILTER) onFilterToggle(tag)
                        selected = if (tag in selected) selected - tag else selected + tag
                    }
                    Text("改名", color = Color(0xFFBBBBBB), fontSize = 11.sp,
                        modifier = Modifier.clickableNoRipple {
                            renameTarget = tag
                            renameValue = tag
                        }.padding(horizontal = 7.dp, vertical = 8.dp))
                    Text("删除", color = Color(0xFFBBBBBB), fontSize = 11.sp,
                        modifier = Modifier.clickableNoRipple { onDeleteCustom(tag) }.padding(horizontal = 5.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.text.BasicTextField(
                    value = newTag,
                    onValueChange = { newTag = it },
                    modifier = Modifier.weight(1f).background(Color(0xFF242424), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 11.dp),
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 13.sp),
                    decorationBox = { inner ->
                        if (newTag.isEmpty()) Text("输入自定义标签名称", color = Color.Gray, fontSize = 12.sp)
                        inner()
                    }
                )
                Spacer(Modifier.width(8.dp))
                Text("创建", color = Color.White, fontSize = 13.sp,
                    modifier = Modifier.clickableNoRipple {
                        onCreateCustom(newTag)
                        newTag = ""
                    }.padding(8.dp))
            }
            if (renameTarget != null) {
                Spacer(Modifier.height(8.dp))
                Text("重命名：" + renameTarget, color = Color.LightGray, fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.text.BasicTextField(
                        value = renameValue,
                        onValueChange = { renameValue = it },
                        modifier = Modifier.weight(1f).background(Color(0xFF242424), RoundedCornerShape(8.dp))
                            .padding(10.dp),
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 13.sp)
                    )
                    Text("保存", color = Color.White, modifier = Modifier.clickableNoRipple {
                        renameTarget?.let { onRenameCustom(it, renameValue) }
                        renameTarget = null
                    }.padding(8.dp))
                    Text("取消", color = Color.Gray, modifier = Modifier.clickableNoRipple {
                        renameTarget = null
                    }.padding(8.dp))
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                Text("取消", color = Color.LightGray, fontSize = 13.sp,
                    modifier = Modifier.clickableNoRipple(onClose).padding(10.dp))
                Text(
                    if (mode == TagDialogMode.FILTER) "完成" else "应用 (" + selected.size + ")",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickableNoRipple {
                        if (mode == TagDialogMode.FILTER) onClose() else onApply(selected)
                    }.padding(10.dp)
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TagSection(
    title: String,
    tags: List<String>,
    selected: Set<String>,
    mode: TagDialogMode,
    onFilterToggle: (String) -> Unit,
    onLocalToggle: (String) -> Unit
) {
    Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(8.dp))
    if (tags.isEmpty()) {
        Text("暂无可用标签", color = Color.Gray, fontSize = 12.sp)
    } else {
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            tags.forEach { tag ->
                TagPill(tag, tag in selected) {
                    if (mode == TagDialogMode.FILTER) onFilterToggle(tag)
                    onLocalToggle(tag)
                }
            }
        }
    }
}

@Composable
private fun TagPill(tag: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier.clip(RoundedCornerShape(7.dp))
            .background(if (selected) Color.White else Color(0xFF292929))
            .clickableNoRipple(onClick).padding(horizontal = 11.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(tag, color = if (selected) Color.Black else Color(0xFFEAEAEA), fontSize = 11.sp, maxLines = 1)
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(),
        indication = null,
        onClick = onClick
    )

private fun requiredMediaPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO
    )
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun hasMediaAccess(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= 34) {
        return listOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        ).any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    }
    if (Build.VERSION.SDK_INT >= 33) {
        return listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    }
    return ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED
}

private fun queryMedia(context: Context): List<MediaEntry> {
    val result = mutableListOf<MediaEntry>()
    val collection = MediaStore.Files.getContentUri("external")
    val projection = arrayOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.MIME_TYPE,
        MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.RELATIVE_PATH,
        MediaStore.Files.FileColumns.MEDIA_TYPE
    )
    val selection = MediaStore.Files.FileColumns.MEDIA_TYPE + " IN (?, ?)"
    val selectionArgs = arrayOf(
        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
    )
    context.contentResolver.query(
        collection, projection, selection, selectionArgs, MediaStore.MediaColumns.DATE_ADDED + " DESC"
    )?.use { cursor ->
        val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
        val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val mimeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
        val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
        val dateIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
        val pathIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
        val typeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
        while (cursor.moveToNext()) {
            val id = cursor.getLong(idIndex)
            val name = cursor.getString(nameIndex) ?: "未命名媒体"
            val mime = cursor.getString(mimeIndex) ?: ""
            val size = cursor.getLong(sizeIndex)
            val date = cursor.getLong(dateIndex)
            val path = cursor.getString(pathIndex) ?: ""
            val type = cursor.getInt(typeIndex)
            val base = if (type == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO)
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            result += MediaEntry(
                uri = ContentUris.withAppendedId(base, id),
                name = name,
                mime = mime,
                size = size,
                dateAdded = date,
                path = path,
                isVideo = type == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
            )
        }
    }
    return result
}

private fun sourceFor(entry: MediaEntry): String? {
    val path = entry.path.lowercase(Locale.ROOT).replace('\\', '/')
    val name = entry.name.lowercase(Locale.ROOT)
    return when {
        !entry.isVideo && listOf("screenshots", "screenshot", "截屏", "屏幕截图").any { it in path || it in name } -> "截屏"
        entry.isVideo && listOf("screenrecord", "screen_record", "screen-record", "screen recordings", "screen_recordings", "screen recording", "screenrecordings", "录屏", "屏幕录制").any { it in path || it in name } -> "录屏"
        listOf("dcim/camera", "camera/").any { it in path } -> "相机"
        listOf("tencent/micromsg", "wechat", "weixin", "pictures/wechat", "pictures/weixin").any { it in path } -> "微信"
        listOf("tencent/qqfile_recv", "tencent/qq_images", "/qq/", "pictures/qq").any { it in path } -> "QQ"
        listOf("android/data/com.android.chrome", "mozilla", "/browser/", "/chrome/").any { it in path } -> "浏览器"
        listOf("shareit", "xender", "nearby share", "quickshare", "file transfer", "filetransfer", "received files").any { it in path } -> "文件传输"
        "bluetooth" in path -> "蓝牙"
        "download" in path || "downloads" in path -> "下载"
        else -> null
    }
}

private fun loadAssignments(context: Context): Map<String, Set<String>> {
    val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ASSIGNMENTS, null)
        ?: return emptyMap()
    return runCatching {
        val root = JSONObject(raw)
        buildMap {
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val array = root.optJSONArray(key) ?: JSONArray()
                val values = buildSet {
                    for (index in 0 until array.length()) add(array.optString(index))
                }
                put(key, values)
            }
        }
    }.getOrDefault(emptyMap())
}

private fun saveAssignments(context: Context, values: Map<String, Set<String>>) {
    val root = JSONObject()
    values.forEach { (key, tags) -> root.put(key, JSONArray(tags.toList())) }
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        .putString(KEY_ASSIGNMENTS, root.toString()).apply()
}

private fun loadCustomTags(context: Context): List<String> {
    val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CUSTOM_TAGS, null)
        ?: return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())
}

private fun saveCustomTags(context: Context, tags: List<String>) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        .putString(KEY_CUSTOM_TAGS, JSONArray(tags).toString()).apply()
}

private fun formatSize(bytes: Long): String = when {
    bytes < 1024L -> bytes.toString() + " B"
    bytes < 1024L * 1024L -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}

private fun openMedia(context: Context, entry: MediaEntry) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(entry.uri, entry.mime.ifBlank { if (entry.isVideo) "video/*" else "image/*" })
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "没有可打开此媒体的应用", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, "系统未授予此媒体的访问权限", Toast.LENGTH_SHORT).show()
    }
}

private fun shareMedia(context: Context, entries: List<MediaEntry>) {
    if (entries.isEmpty()) return
    val uris = ArrayList<Uri>().apply { addAll(entries.map { it.uri }) }
    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "*/*"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "分享媒体"))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "没有可用的分享应用", Toast.LENGTH_SHORT).show()
    }
}

private fun permanentlyDelete(
    context: Context,
    selected: Set<String>,
    launcher: androidx.activity.result.ActivityResultLauncher<IntentSenderRequest>
) {
    if (selected.isEmpty()) return
    if (Build.VERSION.SDK_INT >= 30) {
        val uris = selected.map(Uri::parse)
        try {
            val request = MediaStore.createDeleteRequest(context.contentResolver, uris)
            launcher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        } catch (_: SecurityException) {
            Toast.makeText(context, "无法发起系统删除授权", Toast.LENGTH_LONG).show()
        }
    } else {
        Toast.makeText(context, "当前 Android 版本不支持此删除流程", Toast.LENGTH_LONG).show()
    }
}
