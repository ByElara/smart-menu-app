package com.menuapp.android.imageimport

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.menuapp.android.menu.Footer
import com.menuapp.android.menu.Panel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ImportScreen(vm: ImportViewModel, ui: ImportUi, openRecognition: ((String) -> Unit)? = null) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30), vm::addGallery)
    val page = ui.page ?: return
    val active = ui.session
    val selected = ui.images
    val progress by vm.progress.collectAsState()
    var preview by remember { mutableStateOf<ImportImage?>(null) }
    var confirmCancel by remember { mutableStateOf(false) }
    fun gallery() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun back() {
        if (ui.working) return
        vm.open(when (page) {
            ImportPage.Camera -> if (selected.isEmpty()) ImportPage.Import else ImportPage.Photos
            ImportPage.Quality -> ImportPage.Photos
            ImportPage.Photos -> ImportPage.Import
            else -> null
        })
    }
    LaunchedEffect(ui.openGallery) {
        if (ui.openGallery) { vm.consumeGallery(); gallery() }
    }
    BackHandler(onBack = ::back)
    Scaffold(modifier = Modifier.fillMaxSize().safeDrawingPadding().semantics { testTagsAsResourceId = true },
        topBar = { Surface {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = ::back, enabled = !ui.working, modifier = Modifier.testTag("import-back")) { Text("‹ 返回") }
                Text(page.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (active?.state?.editable == true && page in listOf(ImportPage.Import, ImportPage.Photos, ImportPage.Quality)) {
                    TextButton(onClick = vm::saveDraft, enabled = !ui.working, modifier = Modifier.testTag("save-import-draft")) {
                        Text("保存草稿")
                    }
                }
            }
        } },
        bottomBar = { Surface(shadowElevation = 2.dp) {
            when (page) {
                ImportPage.Photos -> Footer {
                    OutlinedButton(onClick = ::gallery, enabled = !ui.working, modifier = Modifier.weight(1f).testTag("more-album")) {
                        Text("添加图片")
                    }
                    Button(onClick = { vm.open(ImportPage.Quality) }, enabled = !ui.working && selected.isNotEmpty(),
                        modifier = Modifier.weight(1f).testTag("check-images")) { Text("检查图片（${selected.size}）") }
                }
                ImportPage.Quality -> Footer {
                    OutlinedButton(onClick = { vm.open(ImportPage.Photos) }, modifier = Modifier.weight(1f)) { Text("返回补拍") }
                    Button(onClick = vm::upload, enabled = vm.canUpload && !ui.working && selected.isNotEmpty(),
                        modifier = Modifier.weight(1f).testTag("upload-images")) { Text("上传图片") }
                }
                ImportPage.Progress -> Footer {
                    OutlinedButton(onClick = { vm.open(null) }, modifier = Modifier.weight(1f).testTag("import-home")) { Text("返回首页，保留任务") }
                    if (active?.state in listOf(ImportStatus.PARTIAL_FAILED, ImportStatus.UPLOAD_FAILED)) {
                        Button(onClick = vm::upload, enabled = !ui.working && vm.canUpload,
                            modifier = Modifier.weight(1f).testTag("retry-images")) { Text("重试失败图片") }
                    }
                }
                else -> Unit
            }
        } },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (ui.working) LinearProgressIndicator(Modifier.fillMaxWidth())
            ui.message?.let { Text(it, Modifier.padding(14.dp).testTag("import-message"), color = MaterialTheme.colorScheme.error) }
            if (page == ImportPage.Camera) {
                active?.let { ImportCamera(vm, it.id, ui.replacement, ui.working) }
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (page) {
                        ImportPage.Import -> {
                            item {
                                Panel {
                                    Text("支持多张菜单图片，请拍全每一页。")
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Button(onClick = { vm.openCamera() }, enabled = !ui.working,
                                            modifier = Modifier.weight(1f).testTag("open-camera")) { Text("拍照") }
                                        OutlinedButton(onClick = ::gallery, enabled = !ui.working,
                                            modifier = Modifier.weight(1f).testTag("open-album")) { Text("从相册选择") }
                                    }
                                }
                            }
                            if (selected.isNotEmpty()) item {
                                TextButton(onClick = { vm.open(ImportPage.Photos) }) { Text("继续已选择的图片（${selected.size}）") }
                            }
                            item {
                                TextButton(onClick = { confirmCancel = true }, enabled = !ui.working) { Text("取消导入任务") }
                            }
                        }
                        ImportPage.Photos -> {
                            item {
                                Panel {
                                    Text("检查每页是否完整，使用上下按钮调整顺序。")
                                    Text(if (selected.isEmpty()) "还未添加图片" else "已选择 ${selected.size} 张",
                                        Modifier.testTag("selected-count"), fontWeight = FontWeight.Bold)
                                    TextButton(onClick = { vm.openCamera() }, enabled = !ui.working,
                                        modifier = Modifier.testTag("another-camera")) { Text("继续拍摄") }
                                }
                            }
                            itemsIndexed(selected, key = { _, image -> image.id }) { index, image ->
                                Panel {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("第 ${index + 1} 页", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                                        TextButton(onClick = { vm.delete(image.id) }, enabled = !ui.working,
                                            modifier = Modifier.testTag("delete-image-$index")) { Text("删除") }
                                    }
                                    ImportPicture(vm, image, Modifier.fillMaxWidth().height(148.dp).clickable { preview = image }
                                        .testTag("preview-image-$index"), 440)
                                    Text("${if (image.source == "camera") "相机" else "相册"} · ${image.width} × ${image.height}")
                                    if (image.id in ui.unavailableImages) Text("本机原图缺失或不完整，请重新添加。",
                                        color = MaterialTheme.colorScheme.error)
                                    image.warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                    Row {
                                        TextButton(onClick = { vm.openCamera(image.id) }, enabled = !ui.working,
                                            modifier = Modifier.testTag("retake-$index")) { Text("重拍") }
                                        TextButton(onClick = { vm.move(image.id, -1) }, enabled = index > 0 && !ui.working,
                                            modifier = Modifier.testTag("move-up-$index")) { Text("上移") }
                                        TextButton(onClick = { vm.move(image.id, 1) }, enabled = index < selected.lastIndex && !ui.working,
                                            modifier = Modifier.testTag("move-down-$index")) { Text("下移") }
                                    }
                                }
                            }
                        }
                        ImportPage.Quality -> {
                            item { Panel { Text("保留原始图片。上传后进入待识别状态。") } }
                            if (!vm.canUpload) item { Text("当前构建未连接导入服务。") }
                            itemsIndexed(selected) { index, image ->
                                Panel {
                                    Text("第 ${index + 1} 页 · ${image.width} × ${image.height}", fontWeight = FontWeight.Bold)
                                    Text(if (image.id in ui.unavailableImages) "原图不可读取，请重新添加。"
                                        else image.warning ?: "文件和尺寸检查通过")
                                }
                            }
                        }
                        ImportPage.Progress -> {
                            item {
                                Panel {
                                    Text(active?.state?.label ?: "正在加载任务", Modifier.testTag("import-status"),
                                        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                                    val count = selected.count { it.state == "UPLOADED" }
                                    Text("已上传 $count / ${selected.size} 张")
                                    if (active?.state == ImportStatus.READY_TO_UPLOAD) Text("有可用网络后开始上传。")
                                    if (active?.state == ImportStatus.UPLOADED) {
                                        Text("所有原图已保存，可查询识别任务。")
                                        openRecognition?.let { action ->
                                            Button(onClick = { action(active.id) }, enabled = !ui.working,
                                                modifier = Modifier.testTag("open-recognition")) { Text("识别与校对") }
                                        }
                                    }
                                    active?.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                    if (active?.state in listOf(ImportStatus.PARTIAL_FAILED, ImportStatus.UPLOAD_FAILED, ImportStatus.READY_TO_UPLOAD)) {
                                        TextButton(onClick = { confirmCancel = true }, enabled = !ui.working) { Text("取消导入任务") }
                                    }
                                }
                            }
                            itemsIndexed(selected, key = { _, image -> image.id }) { index, image ->
                                Panel {
                                    Text("第 ${index + 1} 页", fontWeight = FontWeight.Bold)
                                    val sending = progress[image.sessionId]?.takeIf { it.imageId == image.id }
                                    if (sending != null && image.state == "UPLOADING") {
                                        LinearProgressIndicator(progress = { (sending.sent.toFloat() / sending.size).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth())
                                        Text("已发送 ${(100 * sending.sent / sending.size).coerceAtMost(100)}%")
                                    }
                                    Text(when (image.state) {
                                        "UPLOADED" -> "已上传"
                                        "UPLOADING" -> "上传中"
                                        "FAILED" -> "上传失败"
                                        else -> "等待上传"
                                    }, Modifier.testTag("image-status-$index"))
                                    image.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                    if (image.id !in ui.unavailableImages) {
                                        TextButton(onClick = { preview = image }) { Text("查看原图") }
                                    } else Text(if (image.state == "UPLOADED") "本机无预览，服务端原图已保留。" else "本机原图不可用。")
                                }
                            }
                        }
                        ImportPage.History -> {
                            if (ui.sessions.isEmpty()) item { Panel { Text("还没有菜单导入任务") } }
                            items(ui.sessions, key = { it.id }) { task ->
                                Panel {
                                    Text(task.state.label, fontWeight = FontWeight.Bold)
                                    Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(task.updated)))
                                    TextButton(onClick = { vm.reopen(task.id) }, enabled = !ui.working,
                                        modifier = Modifier.testTag("open-import-${task.id}")) {
                                        Text(if (task.state.editable) "继续导入" else "查看任务")
                                    }
                                }
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
    preview?.let { image ->
        Dialog(onDismissRequest = { preview = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize().safeDrawingPadding().semantics { testTagsAsResourceId = true }) {
                Column(Modifier.padding(12.dp)) {
                    TextButton(onClick = { preview = null }, modifier = Modifier.testTag("close-preview")) { Text("关闭大图") }
                    ImportPicture(vm, image, Modifier.fillMaxWidth().weight(1f), 1600)
                }
            }
        }
    }
    if (confirmCancel) AlertDialog(onDismissRequest = { confirmCancel = false }, title = { Text("取消导入任务？") },
        text = { Text("会清理本机任务图片。已上传到服务端的原图会保留。") },
        confirmButton = { Button(onClick = { confirmCancel = false; vm.cancel() }) { Text("确认取消") } },
        dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("继续导入") } })
}

@Composable
private fun ImportPicture(vm: ImportViewModel, image: ImportImage, modifier: Modifier, size: Int) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, image.id, size) {
        value = withContext(Dispatchers.IO) { previewBitmap(vm.file(image.id), image, size) }
    }
    val frame = bitmap
    if (frame != null) Image(frame.asImageBitmap(), "菜单原图", modifier, contentScale = ContentScale.Fit)
    else Box(modifier, contentAlignment = Alignment.Center) { Text("原图预览未就绪") }
}
