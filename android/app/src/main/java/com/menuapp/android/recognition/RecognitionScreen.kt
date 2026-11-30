package com.menuapp.android.recognition

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.menuapp.android.imageimport.ImportImage
import com.menuapp.android.imageimport.previewBitmap
import com.menuapp.android.menu.Field
import com.menuapp.android.menu.Footer
import com.menuapp.android.menu.Panel
import com.menuapp.android.menu.yuanValue
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun RecognitionScreen(vm: RecognitionViewModel, ui: RecognitionUi,
    images: List<ImportImage>, file: (String) -> File) {
    val job = ui.job
    val review = ui.review
    val item = ui.editing
    val form = ui.form
    var pendingOnly by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var cancel by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf<ReviewItem?>(null) }
    var reject by remember { mutableStateOf<ReviewItem?>(null) }
    var chooseManualPage by remember { mutableStateOf(false) }
    val dirty = item != null && item.form != form
    fun back() { if (dirty) discard = true else vm.back() }

    BackHandler(onBack = ::back)
    LaunchedEffect(job?.id, job?.running, review == null) {
        while (job?.running == true && review == null) {
            delay(1600)
            vm.refresh()
        }
    }
    Scaffold(Modifier.fillMaxSize().safeDrawingPadding().imePadding().semantics { testTagsAsResourceId = true },
        topBar = {
            Surface {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = ::back, enabled = !ui.busy, modifier = Modifier.testTag("recognition-back")) { Text("‹ 返回") }
                    Text(if (item != null) "编辑菜品" else if (review != null) "识别结果校对" else "菜单识别",
                        Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
            }
        },
        bottomBar = {
            Surface(shadowElevation = 2.dp) {
                when {
                    item != null -> Footer {
                        OutlinedButton(onClick = { vm.change("save") }, enabled = !ui.busy,
                            modifier = Modifier.weight(1f).testTag("save-review-draft")) { Text("保存校对草稿") }
                        Button(onClick = { vm.change("confirm") }, enabled = !ui.busy,
                            modifier = Modifier.weight(1f).testTag("confirm-item")) { Text("确认菜品") }
                    }
                    review != null && job?.status != "canceled" -> Footer {
                        OutlinedButton(onClick = vm::confirm, enabled = !ui.busy &&
                            review.items.any { it.id in ui.selected && it.state == "draft" && it.reviewed },
                            modifier = Modifier.weight(1f).testTag("batch-confirm-review")) { Text("确认已校对项") }
                        Button(onClick = { vm.save() }, enabled = !ui.busy &&
                            review.items.any { it.id in ui.selected && it.state == "confirmed" },
                            modifier = Modifier.weight(1f).testTag("save-to-central")) { Text("保存到中央菜单") }
                    }
                    else -> Unit
                }
            }
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (job?.providerKind == "fixture") Text("本地测试夹具 · 人工标注输入", Modifier.fillMaxWidth().padding(12.dp)
                .testTag("fixture-mode"), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            if (job?.providerName == "paddleocr-local") Text("本地 PaddleOCR · CPU", Modifier.fillMaxWidth().padding(12.dp)
                .testTag("local-paddle-ocr"), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            job?.pages.orEmpty().mapNotNull(::semanticSource).distinct().forEach { (tag, label) ->
                Text(label, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).testTag(tag),
                    style = MaterialTheme.typography.bodySmall)
            }
            ui.error?.let { Text(it, Modifier.padding(12.dp).testTag("recognition-error"), color = MaterialTheme.colorScheme.error) }
            ui.feedback?.let { Text(it, Modifier.padding(12.dp).testTag("recognition-feedback")) }
            when {
                item != null && form != null -> Editor(vm, item, form, review?.categories.orEmpty(),
                    review?.componentProducts.orEmpty(), ui.busy)
                review != null -> {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val rows = review.items.filter { it.state != "deleted" }
                        val shown = if (pendingOnly) rows.filter { it.state in setOf("draft","deferred","unreadable") } else rows
                        item {
                            Panel {
                                Text("本次候选 ${rows.size} 道 · ${rows.count { it.state == "draft" }} 道待确认")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(!pendingOnly, { pendingOnly = false }, { Text("全部") })
                                    FilterChip(pendingOnly, { pendingOnly = true }, { Text("待处理") })
                                }
                                if (job?.status != "canceled" && job?.hasResults == true) {
                                    TextButton(onClick = { chooseManualPage = true }, enabled = !ui.busy,
                                        modifier = Modifier.testTag("add-manual-review")) { Text("补充漏识别菜品") }
                                }
                            }
                        }
                        if (shown.isEmpty()) item { Text("当前没有可校对的菜品候选。") }
                        items(shown, key = { it.id }) { row ->
                            Panel {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (job?.status != "canceled" && (row.state == "confirmed" || row.state == "draft" && row.reviewed)) {
                                        Checkbox(row.id in ui.selected, { vm.toggle(row.id) }, enabled = !ui.busy,
                                            modifier = Modifier.testTag("select-review-${row.number}-${row.form.name}"))
                                    }
                                    Text(row.form.name.ifBlank { "未命名菜品" }, fontWeight = FontWeight.Bold)
                                }
                                Text("第 ${row.number} 页 · ${row.categoryHint ?: "暂无分类建议"} · ${hintLabel(row.hint)}")
                                Text(statusLabel(row.state))
                                Text(if (row.prices.isEmpty()) "暂无候选价格" else row.prices.joinToString("　") {
                                    "${it.spec?.let { spec -> "$spec " }.orEmpty()}${it.raw}（${roleLabel(it.role)}）"
                                })
                                if ("POSSIBLE_WRAP" in row.reasons || "AMBIGUOUS_SPLIT" in row.reasons) {
                                    Text("请核对折行或同排菜品归属。")
                                }
                                if (row.reasons.any { it.startsWith("SEMANTIC_") && it != "SEMANTIC_EVIDENCE" }) {
                                    Text("语义结果有待复核字段，请对照原图。")
                                }
                                Row {
                                    TextButton(onClick = { source = row }) { Text("查看原图") }
                                    if (row.state != "saved" && job?.status != "canceled") {
                                        TextButton(onClick = { vm.edit(row) }, enabled = !ui.busy,
                                            modifier = Modifier.testTag("edit-review-${row.form.name}")) { Text("编辑") }
                                        TextButton(onClick = { reject = row }, enabled = !ui.busy) { Text("删除候选") }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> JobScreen(vm, job, ui.busy) { cancel = true }
            }
        }
    }
    if (discard) DialogMessage("放弃本次未保存的修改？", "已保存的校对草稿会保留。", "放弃", { discard = false }) {
        discard = false
        vm.back()
    }
    if (chooseManualPage) AlertDialog(onDismissRequest = { chooseManualPage = false },
        title = { Text("选择补录所在页") },
        text = {
            LazyColumn(Modifier.heightIn(max = 280.dp)) {
                items(job?.pages.orEmpty().filter { it.state == "succeeded" }) { page ->
                    TextButton(onClick = {
                        chooseManualPage = false
                        vm.addManual(page.number)
                    }, modifier = Modifier.testTag("manual-page-${page.number}")) { Text("第 ${page.number} 页") }
                }
            }
        }, confirmButton = { TextButton(onClick = { chooseManualPage = false }) { Text("返回") } })
    if (cancel) DialogMessage("取消识别任务？", "已上传原图和已生成的校对证据会保留。", "确认取消", { cancel = false }) {
        cancel = false
        vm.cancel()
    }
    if (ui.duplicate) DialogMessage("发现同名菜品", "可返回修改名称，或将选中条目明确保留为新菜品。", "保留为新菜品", vm::dismissDuplicate) {
        vm.save(keepDuplicates = true)
    }
    reject?.let { row ->
        DialogMessage("删除错误候选？", "原始识别证据会保留。", "删除", { reject = null }) {
            reject = null
            vm.change("delete", row)
        }
    }
    source?.let { row ->
        val original = images.firstOrNull { it.id == row.resourceId }
        AlertDialog(onDismissRequest = { source = null }, title = { Text("第 ${row.number} 页原图") },
            text = {
                Column {
                    if (original != null) {
                        val bitmap by produceState<Bitmap?>(null, original.id) {
                            value = withContext(Dispatchers.IO) { previewBitmap(file(original.id), original, 1050) }
                        }
                        bitmap?.let { Image(it.asImageBitmap(), "菜单原图", Modifier.fillMaxWidth().heightIn(max = 370.dp)) }
                            ?: Text("本机图片预览不可用，服务端原始图片与证据仍保留。")
                    } else Text("本机图片预览不可用，服务端原始图片与证据仍保留。")
                    Text(row.sourceText.joinToString(" ").take(280))
                }
            },
            confirmButton = { TextButton(onClick = { source = null }) { Text("关闭") } })
    }
}

private fun semanticSource(page: RecognitionPage): Pair<String, String>? = when (page.semanticStatus) {
    "succeeded" -> if (page.semanticProvider == "fixture") "semantic-fixture" to "语义测试夹具 · 未调用 Qwen"
        else "semantic-qwen" to "PaddleOCR + Qwen3.7-Flash"
    "disabled" -> "semantic-disabled" to "Qwen 未启用 · 使用本地规则"
    "withheld" -> "semantic-withheld" to "该页文本未授权外发 · 使用本地规则"
    "fallback" -> "semantic-fallback" to if (page.semanticProvider == "fixture") "语义测试夹具失败，已使用本地规则"
        else "Qwen 调用失败，已使用本地规则"
    else -> null
}

@Composable
private fun JobScreen(vm: RecognitionViewModel, job: RecognitionJob?, busy: Boolean, cancel: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Panel {
                Text(when (job?.status) {
                    "waiting_provider" -> "等待 OCR 配置"
                    "queued" -> "待识别"
                    "processing" -> "识别中"
                    "partial" -> "部分页面失败"
                    "failed" -> "识别失败"
                    "succeeded" -> if (job.providerKind == "fixture") "夹具校对就绪" else "识别完成"
                    "canceled" -> "识别已取消"
                    else -> "查询识别任务"
                }, Modifier.testTag("recognition-status"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                if (job?.waiting == true) Text("原图已保存，等待配置识别服务。")
                if (job?.hasResults == true) Button(onClick = vm::showReview, enabled = !busy,
                    modifier = Modifier.testTag("open-review")) { Text("查看校对结果") }
                if (job?.canRetry == true && !job.running && job.status != "canceled") {
                    OutlinedButton(onClick = vm::retry, enabled = !busy, modifier = Modifier.testTag("retry-recognition")) {
                        Text(if (job.waiting) "检查服务配置" else "重试失败页面")
                    }
                }
                TextButton(onClick = vm::refresh, enabled = !busy) { Text("查询任务状态") }
                if (job?.let { it.waiting || it.running || it.status in setOf("failed","partial") } == true) {
                    TextButton(onClick = cancel, enabled = !busy) { Text("取消识别") }
                }
            }
        }
        items(job?.pages.orEmpty()) { page ->
            Panel {
                val state = when (page.state) { "queued" -> "等待"; "processing" -> "处理中"; "succeeded" -> "可校对"; else -> "失败" }
                Text("第 ${page.number} 页 · $state", fontWeight = FontWeight.Bold)
                page.error?.let { Text(it) }
            }
        }
    }
}

@Composable
private fun Editor(vm: RecognitionViewModel, item: ReviewItem, form: ReviewForm, categories: Map<String, String>,
    componentProducts: Map<String, String>, busy: Boolean) {
    var categoryMenu by remember { mutableStateOf(false) }
    val measured = item.hint == "measured"
    fun change(action: (ReviewForm) -> ReviewForm) = vm.editForm(action)
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Panel {
                Text("第 ${item.number} 页 · ${hintLabel(item.hint)}")
                Text("来源文字  ${item.rawName}")
                Field("菜品名称", form.name, { name -> change { it.copy(name = name) } }, "review-name")
                Box {
                    OutlinedButton(onClick = { categoryMenu = true }) { Text(categories[form.categoryId] ?: "选择中央分类") }
                    DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                        DropdownMenuItem(text = { Text("未分类") }, onClick = { change { it.copy(categoryId = null) }; categoryMenu = false })
                        categories.forEach { (id, name) -> DropdownMenuItem(text = { Text(name) }, onClick = {
                            change { it.copy(categoryId = id) }; categoryMenu = false
                        }) }
                    }
                }
                item.categoryHint?.let { Text("分类建议  $it") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(form.mode == "fixed", { change { it.copy(mode = "fixed", skus = emptyList()) } }, { Text("固定价") })
                    FilterChip(form.mode == "variant", { change { it.copy(mode = "variant", unit = "", amount = "", candidateId = null) } },
                        { Text("多规格") })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(form.draftOnly, { checked ->
                        change { if (checked) it.copy(draftOnly = true, amount = "", candidateId = null,
                            skus = it.skus.map { sku -> sku.copy(amount = "", candidateId = null, confirmed = false) })
                        else it.copy(draftOnly = false) }
                    }, modifier = Modifier.testTag("review-incomplete"))
                    Text("保存为待补充草稿")
                }
            }
        }
        if (item.prices.isNotEmpty()) {
            item { Text("价格候选", fontWeight = FontWeight.Bold) }
            items(item.prices, key = { it.id }) { price ->
                Panel {
                    Text(itemPrice(price), fontWeight = FontWeight.Bold)
                    Text(reasonLabel(price.reason))
                    price.confidence?.let { Text("文字置信度 ${(it * 100).toInt()}%") }
                    if (!measured && price.role !in setOf("weight","add_on") && price.amount != null && !form.draftOnly) {
                        TextButton(onClick = {
                            change { old ->
                                if (old.mode == "fixed") old.copy(amount = yuanValue(price.amount), unit = price.unit ?: old.unit,
                                    candidateId = price.id)
                                else if (old.skus.none { it.candidateId == price.id }) old.copy(skus = old.skus + ReviewSkuForm(
                                    price.spec.orEmpty(), price.unit ?: if ("SEMANTIC_EVIDENCE" in item.reasons) "" else "份",
                                    yuanValue(price.amount), price.id))
                                else old
                            }
                        }, enabled = !busy && form.skus.none { it.candidateId == price.id },
                            modifier = Modifier.testTag("choose-price-${price.amount}")) {
                            Text(if (form.mode == "variant") "加入待确认规格" else "选用候选价格")
                        }
                    }
                }
            }
        }
        if (measured) item {
            Panel {
                Text("称重参考价保留在原始候选。请手动填写线上每份内容、份量和价格。")
                Field("每份内容", form.portionContent, { value -> change { it.copy(portionContent = value) } }, "portion-content")
                Field("每份份量", form.portionQuantity, { value -> change { it.copy(portionQuantity = value) } }, "portion-quantity", KeyboardType.Decimal)
                Field("份量单位", form.portionUnit, { value -> change { it.copy(portionUnit = value) } }, "portion-unit")
            }
        }
        if (form.mode == "fixed" && !form.draftOnly) item {
            Panel {
                Field("线上确认价格（元）", form.amount, { value -> change { it.copy(amount = value) } }, "review-price", KeyboardType.Decimal)
                Field("计价单位", form.unit, { value -> change { it.copy(unit = value) } }, "review-unit")
            }
        }
        if (form.mode == "variant") {
            items(form.skus.withIndex().toList()) { (i, sku) ->
                fun edit(changeSku: (ReviewSkuForm) -> ReviewSkuForm) = change { old -> old.copy(skus =
                    old.skus.mapIndexed { index, it -> if (i == index) changeSku(it) else it }) }
                Panel {
                    Field("规格名称", sku.name, { text -> edit { it.copy(name = text, confirmed = false) } }, "review-sku-name-$i")
                    Field("规格单位", sku.unit, { text -> edit { it.copy(unit = text, confirmed = false) } }, "review-sku-unit-$i")
                    if (!form.draftOnly) {
                        Field("规格价格（元）", sku.amount, { text -> edit { it.copy(amount = text, confirmed = false) } },
                            "review-sku-price-$i", KeyboardType.Decimal)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(sku.confirmed, { value -> edit { it.copy(confirmed = value) } },
                                modifier = Modifier.testTag("confirm-review-sku-$i"))
                            Text("确认此规格")
                        }
                    }
                    TextButton(onClick = { change { old -> old.copy(skus = old.skus.filterIndexed { index, _ -> i != index }) } }) { Text("删除规格") }
                }
            }
            item {
                TextButton(onClick = { change { it.copy(skus = it.skus + ReviewSkuForm()) } }, enabled = form.skus.size < 60) {
                    Text("＋增加规格")
                }
            }
        }
        item {
            Field("销售单位（选填）", form.salesUnit, { text -> change { it.copy(salesUnit = text) } }, "review-sales-unit")
        }
        relationEditors(item, form, componentProducts, ::change)
        item {
            Row {
                TextButton(onClick = { vm.change("defer") }, enabled = !busy) { Text("暂不处理") }
                TextButton(onClick = { vm.change("unreadable") }, enabled = !busy) { Text("标记无法识别") }
            }
        }
    }
}

private fun LazyListScope.relationEditors(
    row: ReviewItem, form: ReviewForm, products: Map<String, String>, change: ((ReviewForm) -> ReviewForm) -> Unit,
) {
    if (row.relationText.isNotEmpty() || row.hint in setOf("combo", "add_on")) item {
        Panel {
            Text("套餐与加料线索", fontWeight = FontWeight.Bold)
            row.relationText.forEach { Text(it) }
            if (row.hint == "add_on") Text("请在对应主菜的自选组中确认加料与加价。")
            if (row.hint == "combo") Text("请从中央菜单选择并确认组成菜品。")
        }
    }
    items(form.combo.withIndex().toList()) { (i, part) ->
        fun edit(update: (ReviewComponentForm) -> ReviewComponentForm) = change { old ->
            old.copy(combo = old.combo.mapIndexed { index, value -> if (i == index) update(value) else value })
        }
        Panel {
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { expanded = true }, modifier = Modifier.testTag("combo-product-$i")) {
                    Text(products[part.productId] ?: "选择组成菜品")
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    products.forEach { (id, name) ->
                        DropdownMenuItem(text = { Text(name) }, onClick = {
                            expanded = false
                            edit { it.copy(productId = id) }
                        })
                    }
                }
            }
            Field("组成份数", part.quantity, { text -> edit { it.copy(quantity = text) } }, "combo-quantity-$i", KeyboardType.Decimal)
            Field("组成加价（元，无加价填 0）", part.extra, { text -> edit { it.copy(extra = text) } }, "combo-extra-$i", KeyboardType.Decimal)
            TextButton(onClick = { change { it.copy(combo = it.combo.filterIndexed { index, _ -> index != i }) } }) { Text("删除套餐组成") }
        }
    }
    item {
        TextButton(onClick = { change { it.copy(combo = it.combo + ReviewComponentForm()) } },
            enabled = form.combo.size < 30 && products.isNotEmpty(), modifier = Modifier.testTag("add-combo-component")) {
            Text("增加套餐组成")
        }
        if (products.isEmpty() && row.hint == "combo") Text("请先将组成菜品确认入库，再回来编辑套餐。")
    }
    items(form.optionGroups.withIndex().toList()) { (i, group) ->
        fun edit(update: (ReviewOptionGroupForm) -> ReviewOptionGroupForm) = change { old ->
            old.copy(optionGroups = old.optionGroups.mapIndexed { index, value -> if (i == index) update(value) else value })
        }
        Panel {
            Field("自选组名称", group.name, { text -> edit { it.copy(name = text) } }, "option-group-name-$i")
            Field("最少选择数（0 为可选）", group.min, { text -> edit { it.copy(min = text) } }, "option-min-$i", KeyboardType.Number)
            Field("最多选择数", group.max, { text -> edit { it.copy(max = text) } }, "option-max-$i", KeyboardType.Number)
            group.options.forEachIndexed { j, option ->
                fun updateOption(update: (ReviewOptionForm) -> ReviewOptionForm) =
                    edit { old -> old.copy(options = old.options.mapIndexed { index, value -> if (j == index) update(value) else value }) }
                Field("选项或加料名称", option.name, { text -> updateOption { it.copy(name = text) } }, "option-name-$i-$j")
                Field("加价（元，无加价填 0）", option.extra, { text -> updateOption { it.copy(extra = text) } },
                    "option-extra-$i-$j", KeyboardType.Decimal)
                TextButton(onClick = { edit { it.copy(options = it.options.filterIndexed { index, _ -> index != j }) } }) { Text("删除选项") }
            }
            TextButton(onClick = { edit { it.copy(options = it.options + ReviewOptionForm()) } }, enabled = group.options.size < 30,
                modifier = Modifier.testTag("add-option-$i")) { Text("增加选项／加料") }
            TextButton(onClick = { change { it.copy(optionGroups = it.optionGroups.filterIndexed { index, _ -> index != i }) } }) { Text("删除自选组") }
        }
    }
    item {
        TextButton(onClick = { change { it.copy(optionGroups = it.optionGroups + ReviewOptionGroupForm()) } },
            enabled = form.optionGroups.size < 10, modifier = Modifier.testTag("add-option-group")) { Text("增加自选／加料组") }
    }
}

@Composable
private fun DialogMessage(title: String, message: String, action: String, close: () -> Unit, submit: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Text(message) },
        confirmButton = { Button(onClick = submit) { Text(action) } },
        dismissButton = { TextButton(onClick = close) { Text("返回") } })
}

private fun itemPrice(p: CandidatePrice) = listOfNotNull(p.spec, p.raw, p.unit, roleLabel(p.role)).joinToString(" · ")
private fun statusLabel(status: String) = when (status) {
    "confirmed" -> "已确认"; "deferred" -> "暂不处理"; "unreadable" -> "无法识别"; "saved" -> "已进入中央菜单"; else -> "待确认"
}
private fun hintLabel(hint: String) = when (hint) {
    "variant" -> "多规格"; "measured" -> "线下称重"; "combo" -> "套餐"; "add_on" -> "加料"; else -> "固定价候选"
}
private fun roleLabel(role: String) = when (role) {
    "weight" -> "称重参考"; "promotion" -> "优惠价"; "original" -> "原价"; "add_on" -> "附加价"; else -> "售价候选"
}
private fun reasonLabel(reason: String) = when (reason) {
    "SEMANTIC_EVIDENCE" -> "语义配对候选，金额按原文解析"
    "SPEC_ROW" -> "同栏规格行"; "BELOW_SAME_COLUMN" -> "同栏下方价格，待核对"
    "AMBIGUOUS_SAME_ROW" -> "同排多个菜价，归属待核对"; else -> "同排价格候选"
}
