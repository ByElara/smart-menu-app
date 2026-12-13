package com.menuapp.android.menu

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag

private sealed interface PriceScope {
    val label: String
    data object Selected : PriceScope { override val label = "选中商品" }
    data object Menu : PriceScope { override val label = "整菜单" }
    data class Category(val id: String, override val label: String) : PriceScope
}

private data class PricePreview(val items: List<AdaptationItem>, val restoring: Boolean)

@Composable
internal fun AdaptationScreen(vm: MenuViewModel, ui: MenuUiState) {
    val session = ui.adaptation
    val resolverContext = LocalContext.current
    val resolver = resolverContext.contentResolver
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data?.takeIf { result.resultCode == android.app.Activity.RESULT_OK }
        vm.finishSave(uri?.let { { resolver.openOutputStream(it, "wt") } })
    }
    fun save(kind: String, mime: String, name: String) {
        if (!vm.beginSave(kind)) return
        try {
            picker.launch(ActivityResultContracts.CreateDocument(mime).createIntent(resolverContext, name))
        } catch (_: Exception) {
            vm.finishSave { null }
        }
    }
    var editingCategory by remember(session?.sessionId) { mutableStateOf<AdaptationItem?>(null) }
    editingCategory?.let { item ->
        var target by remember(item.id) { mutableStateOf(item.targetCategory) }
        AlertDialog(onDismissRequest = { editingCategory = null }, title = { Text("本次目标分类") },
            text = { Column {
                Text("中央分类：" + item.detail.categories.joinToString("、") { it.name }.ifEmpty { "未分类" })
                OutlinedTextField(target, { target = it }, label = { Text("未知可留空，平台待核实") })
            } },
            confirmButton = { TextButton(onClick = { vm.targetCategory(item.id, target); editingCategory = null }) { Text("确定") } },
            dismissButton = { TextButton(onClick = { editingCategory = null }) { Text("取消") } })
    }
    var delta by remember(session?.platform) { mutableStateOf("") }
    var percent by remember(session?.platform) { mutableStateOf(false) }
    var scope by remember(session?.platform) { mutableStateOf<PriceScope>(PriceScope.Selected) }
    var preview by remember(session?.platform) { mutableStateOf<PricePreview?>(null) }
    var error by remember(session?.platform) { mutableStateOf<String?>(null) }
    var manual by remember(session?.platform) { mutableStateOf<Pair<AdaptationItem, Int>?>(null) }
    val workspaceScroll = rememberScrollState()
    val checkScroll = rememberScrollState()
    val problemScroll = rememberScrollState()
    val exportScroll = rememberScrollState()
    val scroll = when {
        session?.export != null -> exportScroll
        session?.problemId != null -> problemScroll
        session?.checking == true -> checkScroll
        else -> workspaceScroll
    }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (session == null) {
            Text(ui.menu?.name ?: "请先到中央菜单选择或创建菜单")
            listOf("美团外卖", "淘宝闪购", "京东秒送").forEach { platform ->
                Button(onClick = { vm.startAdaptation(platform) }, enabled = ui.menu != null && !ui.busy) { Text(platform) }
            }
            Text("生成平台适配参考资料，官方模板与导入要求待核实。")
        } else {
            Text("${session.menuName} · ${session.platform}", style = MaterialTheme.typography.titleMedium)
            val selected = session.selected
            val checked = session.checkItems
            val pending = checked.filter { it.problems().isNotEmpty() }
            val normal = checked.size - pending.size
            val problem = pending.find { it.id == session.problemId }
            val export = session.export
            if (export != null) {
                Text("参考文件已生成", style = MaterialTheme.typography.titleLarge)
                Text("选中 ${export.selected} · 符合要求 ${export.normal} · 待处理 ${export.pending.size} · 图片 ${export.imageCount}")
                Text("参考资料（非官方模板）")
                Button(enabled = !ui.busy, onClick = {
                    save("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "${session.platform}-${export.workbook.name}")
                }) { Text("保存参考 XLSX") }
                Button(enabled = !ui.busy, onClick = {
                    save("zip", "application/zip", "${session.platform}-${export.images.name}")
                }) { Text("保存商品图片 ZIP") }
                session.notice?.let { Text(it) }
                export.pending.forEach { (name, problems) -> Text("$name · ${problems.joinToString("；")}") }
                TextButton(enabled = !ui.busy, onClick = vm::closeReferenceExport) { Text("返回导出前检查") }
            } else if (problem != null) {
                Text("待处理商品详情", style = MaterialTheme.typography.titleLarge)
                Text(problem.detail.form.name)
                problem.problems().forEach { Text(it) }
                Text("本次售价可返回工作台调整。商品资料或销售规则问题请在中央菜单处理后重新适配。")
                TextButton(onClick = { vm.adaptationProblem(null) }) { Text("返回检查列表") }
            } else if (session.checking) {
                Text("导出前检查", style = MaterialTheme.typography.titleLarge)
                Text("检查 ${checked.size} · 符合要求 $normal · 待处理 ${pending.size}")
                Text("平台格式兼容性待核实。")
                checked.forEach { item ->
                    HorizontalDivider()
                    Text(item.detail.form.name)
                    val problems = item.problems()
                    Text(if (problems.isEmpty()) "通过本系统检查" else problems.joinToString("\n"))
                    if (item.detail.photos.isEmpty()) Text("缺少商品图片，请按目标平台实际要求补充。")
                    if (problems.isNotEmpty()) {
                        TextButton(onClick = { vm.adaptationProblem(item.id) }, enabled = !ui.busy) { Text("查看处理详情") }
                    }
                }
                session.progress?.let {
                    Text(it)
                    TextButton(onClick = vm::cancelGeneration) { Text("取消生成") }
                }
                Button(onClick = vm::createReferenceExport, enabled = !ui.busy && checked.isNotEmpty(),
                    modifier = Modifier.testTag("generate-reference-export")) {
                    Text(if (ui.busy) "正在生成" else "生成参考文件")
                }
                TextButton(onClick = { vm.checkAdaptation(false) }, enabled = !ui.busy) { Text("返回选品与规则") }
            } else {
                Text("选中 ${selected.size} · 待处理 ${pending.size}")
                Row { TextButton(onClick = { vm.selectAdaptation(session.items.filter { it.problems().isEmpty() }.map { it.id }.toSet()) }) { Text("选择全部合格商品") }
                    TextButton(onClick = { vm.selectAdaptation(emptySet()) }) { Text("取消全部") } }
                val categories = session.items.flatMap { it.detail.categories }.distinctBy { it.id }
                categories.forEach { category ->
                    val members = session.items.filter { item -> item.detail.categories.any { it.id == category.id } }
                    val checkedCategory = category.id in session.selectedCategories &&
                        members.all { it.id in selected }
                    Row {
                        Checkbox(checkedCategory, onCheckedChange = { vm.selectAdaptationCategory(category.id, it) },
                            modifier = Modifier.testTag("adapt-category-${category.id}"))
                        Text(category.name)
                    }
                }
                Text("批量调价，以中央参考价计算")
                val scopes = listOf(PriceScope.Selected, PriceScope.Menu) +
                    categories.map { PriceScope.Category(it.id, "当前分类 · ${it.name}") }
                scopes.forEach { target ->
                    val tag = when (target) {
                        PriceScope.Selected -> "selected"
                        PriceScope.Menu -> "menu"
                        is PriceScope.Category -> target.id
                    }
                    Row {
                        RadioButton(scope == target, onClick = { scope = target },
                            modifier = Modifier.testTag("adapt-scope-$tag"))
                        Text(target.label)
                    }
                }
                Row { Switch(percent, onCheckedChange = { percent = it }, modifier = Modifier.testTag("adapt-percent")); Text(if (percent) "百分比" else "固定金额（元）") }
                OutlinedTextField(delta, onValueChange = { delta = it }, modifier = Modifier.testTag("adapt-delta"), label = { Text("调整值，负数表示下调") })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                fun previewPrices(restoring: Boolean) {
                    try {
                        val proposed = session.items.map { item ->
                            val applies = when (val target = scope) {
                                PriceScope.Menu -> true
                                PriceScope.Selected -> item.id in selected
                                is PriceScope.Category -> item.detail.categories.any { it.id == target.id }
                            }
                            if (!applies) item else if (restoring) item.restore() else item.adjusted(delta, percent)
                        }
                        preview = PricePreview(proposed, restoring)
                        error = null
                    } catch (e: MenuRequestException) {
                        error = e.message ?: "调整失败"
                    }
                }
                Button(onClick = { previewPrices(restoring = false) }) { Text("预览调价") }
                TextButton(onClick = { previewPrices(restoring = true) }) { Text("预览恢复中央参考价") }
                session.items.forEach { item ->
                    HorizontalDivider()
                    Row {
                        Checkbox(item.id in selected, onCheckedChange = { vm.selectAdaptationProduct(item.id, it) },
                            modifier = Modifier.testTag("adapt-product-${item.id}"))
                        Text(item.detail.form.name)
                    }
                    TextButton(onClick = { editingCategory = item }) {
                        Text("本次目标分类 · " + item.targetCategory.ifBlank { "待核实" })
                    }
                    item.skus.forEachIndexed { index, sku ->
                        Text("${sku.name} · ${sku.unit} · 中央价 ${sku.price.ifBlank { "未标价" }}")
                        TextButton(onClick = { manual = item to index }) {
                            Text("本次售价（元） ${item.prices[index].ifBlank { "未标价" }}")
                        }
                    }
                    item.problems().forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                }
                Button(onClick = { vm.checkAdaptation(true) }) { Text("导出前检查") }
            }
        }
    }
    preview?.let { proposal ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text(if (proposal.restoring) "确认恢复中央参考价" else "确认本次调价") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val previous = session?.items.orEmpty().associateBy { it.id }
                val changed = proposal.items.filter { item ->
                    previous[item.id]?.prices?.map(::minorPrice) != item.prices.map(::minorPrice)
                }
                if (changed.isEmpty()) Text("本次规则未改变售价。")
                changed.forEach { item ->
                    Text(item.detail.form.name)
                    item.skus.forEachIndexed { index, sku ->
                        val from = if (proposal.restoring) previous.getValue(item.id).prices[index] else sku.price
                        Text("${sku.name} · ${from.ifBlank { "未标价" }} → ${item.prices[index].ifBlank { "未标价" }}")
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { vm.applyAdaptation(proposal.items); preview = null }) { Text("应用") } },
            dismissButton = { TextButton(onClick = { preview = null }) { Text("取消") } })
    }
    manual?.let { (item, index) ->
        var price by remember(item.id, index) { mutableStateOf(item.prices[index]) }
        var priceError by remember(item.id, index) { mutableStateOf<String?>(null) }
        AlertDialog(onDismissRequest = { manual = null }, title = { Text(item.skus[index].name) },
            text = {
                Column {
                    OutlinedTextField(price, onValueChange = { price = it; priceError = null },
                        label = { Text("本次售价（元）") }, isError = priceError != null)
                    priceError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        vm.adaptationPrice(item.id, item.binding(item.skus[index]), price)
                        manual = null
                    } catch (e: MenuRequestException) {
                        priceError = e.message
                    }
                }) { Text("应用") }
            },
            dismissButton = { TextButton(onClick = { manual = null }) { Text("取消") } })
    }
}
