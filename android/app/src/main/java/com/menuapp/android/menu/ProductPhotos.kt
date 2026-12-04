package com.menuapp.android.menu

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ProductImage(vm: MenuViewModel, menu: String, product: String, photo: String?, modifier: Modifier,
    scale: ContentScale = ContentScale.Crop) {
    val bitmap by produceState<Bitmap?>(null, menu, product, photo) {
        value = null
        if (photo == null) return@produceState
        try {
            val data = vm.photoBytes(menu, product, photo) ?: return@produceState
            value = withContext(Dispatchers.IO) { BitmapFactory.decodeByteArray(data, 0, data.size) }
        } catch (_: MenuRequestException) {
            // The product remains usable when an image cannot be loaded.
        }
    }
    val image = bitmap
    if (image == null) Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center) {
        Text("无图", style = MaterialTheme.typography.labelSmall)
    } else Image(image.asImageBitmap(), "商品图片", modifier, contentScale = scale)
}

@Composable
internal fun PhotoQueue(ui: MenuUiState, vm: MenuViewModel) {
    val menu = ui.menu ?: return
    var query by remember(menu.id) { mutableStateOf("") }
    var category by remember(menu.id) { mutableStateOf("") }
    val count = menu.products.count { it.mainPhotoId != null }
    val products = menu.products.filter { product ->
        product.name.contains(query.trim(), ignoreCase = true) && when (category) {
            "" -> true
            UNCATEGORIZED -> product.categories.isEmpty()
            else -> product.categories.any { it.id == category }
        }
    }.sortedBy { it.mainPhotoId != null }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("图片完善进度", style = MaterialTheme.typography.titleSmall)
            Text("已补图 $count / ${menu.products.size} · 待补 ${menu.products.size - count} 道",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            LinearProgressIndicator(progress = { if (menu.products.isEmpty()) 0f else count.toFloat() / menu.products.size },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            Field("搜索菜品", query, { query = it.take(120) }, "photo-search")
            Choice("分类筛选", menu.categories.firstOrNull { it.id == category }?.name
                ?: if (category == UNCATEGORIZED) "未分类" else "全部分类",
                listOf("" to "全部分类", UNCATEGORIZED to "未分类") + menu.categories.map { it.id to it.name },
                "photo-category") { category = it }
            if (products.isEmpty()) Text(if (menu.products.isEmpty()) "菜单还没有菜品" else "没有匹配的菜品")
            else if (count == menu.products.size) Text("当前菜单已全部补图")
        }
        items(products, key = { it.id }) { product ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                ProductImage(vm, menu.id, product.id, product.mainPhotoId, Modifier.size(56.dp))
                Text(product.name, Modifier.padding(horizontal = 10.dp).weight(1f))
                TextButton(onClick = { vm.openPhotos(product.id) }, enabled = !ui.busy,
                    modifier = Modifier.testTag("photo-edit-${product.id}")) {
                    Text(if (product.mainPhotoId == null) "添加图片" else "编辑图片")
                }
            }
        }
    }
}

@Composable
internal fun PhotoManager(ui: MenuUiState, vm: MenuViewModel) {
    val menu = ui.menu ?: return
    val product = ui.photoTarget ?: return
    val context = LocalContext.current
    var preview by remember { mutableStateOf<String?>(null) }
    val library = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) vm.uploadPhotos(uris.map { uri -> { readPhoto(context, uri) } })
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) vm.uploadPhotos(listOf(suspend { withContext(Dispatchers.IO) { encodePhoto(bitmap) } }))
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) camera.launch(null)
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(product.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { library.launch("image/*") }, enabled = !ui.busy && ui.photos.size < 8,
                    modifier = Modifier.testTag("photo-gallery")) { Text("从相册选择") }
                OutlinedButton(onClick = {
                    if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) camera.launch(null)
                    else permission.launch(Manifest.permission.CAMERA)
                }, enabled = !ui.busy && ui.photos.size < 8, modifier = Modifier.testTag("photo-camera")) { Text("拍照") }
            }
            if (ui.photos.isEmpty()) Text("尚未添加商品图片，第一张会成为主图。")
        }
        itemsIndexed(ui.photos, key = { _, photo -> photo.id }) { index, photo ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ProductImage(vm, menu.id, product.id, photo.id, Modifier.size(72.dp).clickable { preview = photo.id })
                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                    Text(if (index == 0) "主图" else "附图 $index", fontWeight = FontWeight.Bold)
                    Row {
                        if (index > 0) TextButton(onClick = { vm.makeCover(photo.id) }, enabled = !ui.busy,
                            modifier = Modifier.testTag("make-cover-$index")) { Text("设为主图") }
                        if (index > 1) TextButton(onClick = { vm.movePhoto(photo.id, -1) }, enabled = !ui.busy) { Text("上移") }
                        if (index > 0 && index < ui.photos.lastIndex) TextButton(onClick = { vm.movePhoto(photo.id, 1) }, enabled = !ui.busy) { Text("下移") }
                        TextButton(onClick = { vm.removePhoto(photo.id) }, enabled = !ui.busy,
                            modifier = Modifier.testTag("delete-photo-$index")) { Text("删除") }
                    }
                }
            }
        }
    }
    preview?.let { id ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text("商品图片") },
            text = { ProductImage(vm, menu.id, product.id, id, Modifier.fillMaxWidth().height(300.dp), ContentScale.Fit) },
            confirmButton = { TextButton(onClick = { preview = null }) { Text("关闭") } })
    }
}

private suspend fun readPhoto(context: Context, uri: Uri): ByteArray = withContext(Dispatchers.IO) {
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw MenuRequestException("无法读取商品图片。")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw MenuRequestException("无法读取商品图片。")
        try { encodePhoto(bitmap) } finally { bitmap.recycle() }
    } catch (_: IOException) {
        throw MenuRequestException("无法读取商品图片，请重新选择。")
    } catch (_: SecurityException) {
        throw MenuRequestException("图片访问权限已失效，请重新选择。")
    }
}

private fun encodePhoto(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().use { output ->
    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 87, output)) throw MenuRequestException("无法生成商品图片。")
    output.toByteArray()
}
