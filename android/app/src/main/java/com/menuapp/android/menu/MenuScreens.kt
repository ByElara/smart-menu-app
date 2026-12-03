package com.menuapp.android.menu

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.menuapp.android.imageimport.ImportPage
import com.menuapp.android.imageimport.ImportStatus
import com.menuapp.android.imageimport.ImportUi
import com.menuapp.android.imageimport.ImportViewModel
import com.menuapp.android.recognition.RecentRecognition

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun MenuApp(vm: MenuViewModel, imports: ImportViewModel, intake: ImportUi,
    recent: List<RecentRecognition>, onResumeTask: (RecentRecognition) -> Unit, localDiagnostics: @Composable () -> Unit) {
    val ui by vm.state.collectAsState()
    var categoryDialog by remember { mutableStateOf(false) }
    var categoryToEdit by remember { mutableStateOf<Category?>(null) }
    var categoryToArchive by remember { mutableStateOf<Category?>(null) }
    var chooseAssignmentCategory by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var addChoice by remember { mutableStateOf(false) }
    val main = ui.page in listOf(MenuPage.Home, MenuPage.Central, MenuPage.Platforms, MenuPage.Profile)

    fun back() {
        if (ui.busy) return
        if (ui.assigningCategory) {
            vm.cancelCategoryAssignment()
            return
        }
        when (ui.page) {
            MenuPage.Rules, MenuPage.Sales -> vm.page(MenuPage.Edit)
            MenuPage.Edit -> if (ui.dirty) discard = true else vm.discardEditor()
            MenuPage.Categories, MenuPage.Detail -> vm.page(MenuPage.Central)
            else -> vm.page(MenuPage.Home)
        }
    }

    BackHandler(ui.page != MenuPage.Home) { back() }
    Scaffold(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding().semantics { testTagsAsResourceId = true },
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (!main) TextButton(onClick = ::back, modifier = Modifier.testTag("page-back")) { Text("‹ 返回") }
                    Text(ui.page.title, Modifier.weight(1f).testTag("page-title"), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
                    if (ui.page == MenuPage.Central && !ui.assigningCategory) TextButton(
                        onClick = { vm.page(MenuPage.Categories) }, enabled = !ui.busy,
                        modifier = Modifier.testTag("open-categories"),
                    ) { Text("分类管理") }
                }
            }
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp) {
                Column {
                    when (ui.page) {
                        MenuPage.Central -> if (ui.assigningCategory) Footer {
                            OutlinedButton(onClick = vm::cancelCategoryAssignment, enabled = !ui.busy,
                                modifier = Modifier.weight(1f)) { Text("取消") }
                            Button(onClick = {
                                val target = ui.targetCategory
                                if (target == null) chooseAssignmentCategory = true else vm.addSelectedToCategory(target)
                            }, enabled = !ui.busy && ui.selectedProducts.isNotEmpty() && ui.menu?.categories?.isNotEmpty() == true,
                                modifier = Modifier.weight(1f).testTag("assign-category")) {
                                Text("加入分类（${ui.selectedProducts.size}）")
                            }
                        } else Footer {
                            OutlinedButton(onClick = { addChoice = true }, enabled = ui.menu != null && !ui.busy &&
                                ui.error == null, modifier = Modifier.weight(1f).testTag("add-product")) { Text("＋新增菜品") }
                            Button(onClick = { vm.page(MenuPage.Platforms) }, enabled = !ui.busy, modifier = Modifier.weight(1f)) {
                                Text("去平台适配")
                            }
                        }
                        MenuPage.Categories -> Footer {
                            Button(onClick = { categoryToEdit = null; categoryDialog = true }, enabled = ui.menu != null && !ui.busy &&
                                ui.error == null, modifier = Modifier.weight(1f).testTag("add-category")) { Text("＋新增分类") }
                        }
                        MenuPage.Edit -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { vm.saveProduct(true) }, enabled = !ui.busy,
                                    modifier = Modifier.testTag("save-draft")) { Text("保存草稿") }
                            }
                            Footer {
                                OutlinedButton(onClick = ::back, enabled = !ui.busy, modifier = Modifier.weight(1f)) { Text("取消") }
                                Button(onClick = { vm.saveProduct(false) }, enabled = !ui.busy,
                                    modifier = Modifier.weight(1f).testTag("save-product")) { Text("保存菜品") }
                            }
                        }
                        MenuPage.Rules, MenuPage.Sales -> Footer {
                            Button(onClick = { vm.page(MenuPage.Edit) }, modifier = Modifier.weight(1f).testTag("rules-back")) {
                                Text("返回菜品编辑")
                            }
                        }
                        else -> Unit
                    }
                    if (main) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        listOf(MenuPage.Home, MenuPage.Central, MenuPage.Platforms, MenuPage.Profile).forEach { page ->
                            TextButton(onClick = { vm.page(page) }, enabled = !ui.busy,
                                modifier = Modifier.weight(1f).testTag("nav-${page.name.lowercase()}")) {
                                Text(page.title, color = if (ui.page == page) MaterialTheme.colorScheme.primary else
                                    MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (ui.page == page) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("loading"))
            ui.error?.let { message ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(message, Modifier.weight(1f).testTag("menu-error"), color = MaterialTheme.colorScheme.error)
                    if (ui.page == MenuPage.Central || ui.page == MenuPage.Categories) {
                        TextButton(onClick = vm::refresh, modifier = Modifier.testTag("retry-menu")) { Text("重试") }
                    }
                }
            }
            ui.notice?.let { Text(it, Modifier.padding(start = 16.dp, top = 9.dp).testTag("menu-notice"),
                color = MaterialTheme.colorScheme.primary) }
            when (ui.page) {
                MenuPage.Home -> Home(ui, imports, intake, recent, vm::openMenu, onResumeTask, vm::refresh)
                MenuPage.Central -> Central(ui, vm)
                MenuPage.Categories -> CategoryList(ui, edit = { categoryToEdit = it; categoryDialog = true },
                    archive = { categoryToArchive = it }, assign = vm::startCategoryAssignment)
                MenuPage.Detail -> ui.detail?.let { detail ->
                    Detail(detail, vm::editProduct) { detail.form.id?.let(vm::prepareArchive) }
                }
                MenuPage.Edit -> ui.editor?.let { form ->
                    Editor(form, ui.menu?.categories.orEmpty(), vm) { categoryToEdit = null; categoryDialog = true }
                }
                MenuPage.Rules -> ui.editor?.let { Rules(it, vm) }
                MenuPage.Sales -> ui.editor?.let { SalesEditor(it, ui.components, vm) }
                MenuPage.Platforms -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Panel { Text("美团外卖", fontWeight = FontWeight.Bold); Text("待授权") }
                    Panel { Text("京东秒送", fontWeight = FontWeight.Bold); Text("暂未接入") }
                    Panel { Text("淘宝闪购", fontWeight = FontWeight.Bold); Text("暂未接入") }
                }
                MenuPage.Profile -> Column(Modifier.padding(16.dp)) {
                    if (vm.isLocalPreview) localDiagnostics() else Text("账号与门店服务尚未开放。")
                }
            }
        }
    }
    if (addChoice) AlertDialog(
        onDismissRequest = { addChoice = false },
        title = { Text("添加菜品") },
        text = {
            val id = ui.menu?.id
            Column {
                TextButton(enabled = id != null, onClick = { addChoice = false; id?.let { imports.begin(menuId = it) } }) { Text("拍照识别") }
                TextButton(enabled = id != null, onClick = { addChoice = false; id?.let { imports.begin(gallery = true, menuId = it) } }) { Text("从相册导入") }
                TextButton(onClick = { addChoice = false; vm.createProduct() }) { Text("手动新增") }
            }
        },
        confirmButton = { TextButton(onClick = { addChoice = false }) { Text("取消") } },
    )
    if (categoryDialog) CategoryDialog(categoryToEdit, { categoryDialog = false }) { label, rank ->
        categoryDialog = false
        vm.saveCategory(categoryToEdit, label, rank)
    }
    if (chooseAssignmentCategory && ui.assigningCategory) AlertDialog(
        onDismissRequest = { chooseAssignmentCategory = false },
        title = { Text("加入已有分类") },
        text = {
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(ui.menu?.categories.orEmpty(), key = { it.id }) { category ->
                    TextButton(onClick = {
                        chooseAssignmentCategory = false
                        vm.addSelectedToCategory(category)
                    }, modifier = Modifier.fillMaxWidth().testTag("assign-to-${category.id}")) { Text(category.name) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { chooseAssignmentCategory = false }) { Text("取消") } },
    )
    categoryToArchive?.let { category ->
        Confirm("归档该分类？", "分类下的菜品及其关联将继续保留。", "确认归档", { categoryToArchive = null }) {
            categoryToArchive = null
            vm.archiveCategory(category)
        }
    }
    ui.archiveCandidate?.let { detail ->
        val message = when {
            detail.onSale -> "关联的美团商品仍在售。归档只影响中央菜单，线上商品继续售卖。"
            detail.linked -> "仅归档中央菜品。已关联的线上商品、规格和发布历史将保留。"
            else -> "将从当前中央菜单列表移除。"
        }
        Confirm("归档这道菜？", message, "确认归档", vm::cancelArchive, confirm = vm::archiveProduct)
    }
    if (discard) Confirm("放弃本次修改？", "尚未保存的菜品修改将丢失。", "放弃修改", { discard = false }, "继续编辑") {
        discard = false
        vm.discardEditor()
    }
}

@Composable
private fun Home(ui: MenuUiState, imports: ImportViewModel, intake: ImportUi, recent: List<RecentRecognition>,
    onMenu: (String) -> Unit, onResumeTask: (RecentRecognition) -> Unit, refreshMenus: () -> Unit) {
    var create by remember { mutableStateOf(false) }
    var menuName by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("拍照识别菜单", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("一次录入，自动整理菜名、价格和规格。", color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { imports.begin() }, enabled = !intake.working, modifier = Modifier.testTag("begin-import"),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = MaterialTheme.colorScheme.primary)) {
                        Text("拍照识别")
                    }
                    OutlinedButton(onClick = { imports.begin(gallery = true) }, enabled = !intake.working,
                        modifier = Modifier.testTag("begin-gallery"), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                        Text("从相册导入")
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("我的菜单", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            TextButton(onClick = { menuName = ""; create = true }, enabled = !intake.working,
                modifier = Modifier.testTag("name-new-menu")) { Text("＋新建") }
        }
        if (ui.error != null) TextButton(onClick = refreshMenus, enabled = !ui.busy) { Text("重试读取菜单") }
        if (ui.menus.isEmpty() && !ui.busy && ui.error == null) Text("还没有菜单")
        ui.menus.forEach { menu ->
            Panel {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(menu.name, fontWeight = FontWeight.Bold)
                        Text("${menu.productCount} 道菜 · ${menu.categoryCount} 个分类")
                    }
                    Button(onClick = { onMenu(menu.id) }, enabled = !ui.busy,
                        modifier = Modifier.testTag("view-menu-${menu.id}")) { Text("查看菜单") }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("最近识别任务", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (intake.sessions.isNotEmpty()) TextButton(onClick = { imports.open(ImportPage.History) },
                modifier = Modifier.testTag("import-history")) { Text("查看全部") }
        }
        recent.forEach { task ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(task.menuName ?: "新菜单识别", fontWeight = FontWeight.Bold)
                        val label = when (task.status) {
                            "succeeded" -> "可查看校对"
                            "partial" -> "部分识别完成"
                            "failed" -> "识别失败"
                            "canceled" -> "已取消"
                            else -> "识别处理中"
                        }
                        Text("$label · ${task.candidates} 道候选")
                    }
                    TextButton(onClick = { onResumeTask(task) }, modifier = Modifier.testTag("resume-task-${task.id}")) {
                        Text("查看任务")
                    }
                }
            }
        }
        val latest = intake.sessions.firstOrNull { local ->
            local.state != ImportStatus.CANCELED && recent.none { it.session == local.id }
        }
        Panel {
            if (latest == null && recent.isEmpty()) Text("还没有菜单导入任务")
            if (latest != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("菜单导入任务", fontWeight = FontWeight.Bold)
                    Text(latest.state.label)
                }
                TextButton(onClick = { imports.reopen(latest.id) }, enabled = !intake.working,
                    modifier = Modifier.testTag("resume-import")) {
                    Text(if (latest.state.editable) "继续导入" else "查看任务")
                }
            }
        }
    }
    if (create) AlertDialog(
        onDismissRequest = { create = false },
        title = { Text("新建菜单") },
        text = { OutlinedTextField(menuName, { menuName = it.take(120) }, label = { Text("菜单名称") }, singleLine = true) },
        confirmButton = { TextButton(enabled = menuName.isNotBlank(), onClick = {
            create = false
            imports.begin(menuName = menuName.trim())
        }) { Text("拍照") } },
        dismissButton = { TextButton(enabled = menuName.isNotBlank(), onClick = {
            create = false
            imports.begin(gallery = true, menuName = menuName.trim())
        }) { Text("从相册导入") } },
    )
}

@Composable
private fun Central(ui: MenuUiState, vm: MenuViewModel) {
    val menu = ui.menu
    if (menu == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!ui.busy) TextButton(onClick = { vm.page(MenuPage.Home) }) { Text("到首页新建菜单") }
        }
        return
    }
    var switchMenu by remember { mutableStateOf(false) }
    val products = menu.products.filter { (ui.category == null || it.categories.any { cat -> cat.id == ui.category }) &&
        it.name.contains(ui.query.trim(), ignoreCase = true) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Panel {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Box {
                            TextButton(enabled = !ui.busy && !ui.assigningCategory, onClick = { switchMenu = true },
                                modifier = Modifier.testTag("menu-switch")) { Text(menu.name + " ▾") }
                            DropdownMenu(expanded = switchMenu, onDismissRequest = { switchMenu = false }) {
                                ui.menus.forEach { choice ->
                                    DropdownMenuItem(text = { Text(choice.name) }, onClick = {
                                        switchMenu = false
                                        if (choice.id != menu.id) vm.openMenu(choice.id)
                                    }, modifier = Modifier.testTag("choose-menu-${choice.id}"))
                                }
                            }
                        }
                        Text("${menu.products.size} 道菜", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    }
                    Badge("独立于外卖平台", false)
                }
                if (ui.assigningCategory) {
                    Text(ui.targetCategory?.let { "加入「${it.name}」" } ?: "选择要加入分类的菜品或套餐")
                } else if (menu.products.isNotEmpty() && menu.categories.isNotEmpty()) {
                    TextButton(onClick = { vm.startCategoryAssignment() }, enabled = !ui.busy,
                        modifier = Modifier.testTag("batch-categorize")) { Text("批量分类") }
                }
            }
        }
        item {
            Field("搜索菜品", ui.query, vm::search, "search-product")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(ui.category == null, { vm.filter(null) }, { Text("全部") })
                menu.categories.forEach { category ->
                    FilterChip(ui.category == category.id, { vm.filter(category.id) }, { Text(category.name) })
                }
            }
        }
        if (products.isEmpty()) item {
            Panel {
                Text(if (menu.products.isEmpty()) "中央菜单还是空的" else "没有匹配的菜品", fontWeight = FontWeight.Bold)
                if (menu.products.isNotEmpty()) Text("请调整搜索或分类筛选。")
            }
        }
        items(products, key = { it.id }) { product ->
            Panel(modifier = Modifier.testTag("product-${product.id}")) {
                Row(Modifier.fillMaxWidth().clickable(enabled = !ui.busy) {
                    if (ui.assigningCategory) vm.toggleProductSelection(product.id) else vm.openDetail(product.id)
                },
                    verticalAlignment = Alignment.CenterVertically) {
                    if (ui.assigningCategory) Checkbox(product.id in ui.selectedProducts,
                        onCheckedChange = { vm.toggleProductSelection(product.id) }, enabled = !ui.busy,
                        modifier = Modifier.testTag("category-select-${product.id}"))
                    Column(Modifier.weight(1f)) {
                        Text(product.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        val specs = if (product.mode == "variant") " · ${product.skuCount} 个规格" else ""
                        val categoryNames = product.categories.joinToString("、") { it.name }.ifBlank { "未分类" }
                        val mode = if (product.isCombo) "套餐 · ${saleMode(product.mode)}" else saleMode(product.mode)
                        Text("$categoryNames · $mode$specs",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Text(displayPrice(product.amount, product.maximum), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
                if (!ui.assigningCategory) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Badge(if (product.state == "active") "已确认" else "待补充", product.state != "active")
                    Row {
                        TextButton(onClick = { vm.prepareArchive(product.id) }, enabled = !ui.busy) { Text("归档") }
                        TextButton(onClick = { vm.openDetail(product.id, editNow = true) }, enabled = !ui.busy) { Text("编辑") }
                        TextButton(onClick = { vm.openDetail(product.id) }, enabled = !ui.busy) { Text("查看详情") }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryList(ui: MenuUiState, edit: (Category) -> Unit, archive: (Category) -> Unit, assign: (Category) -> Unit) {
    val menu = ui.menu ?: return
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Panel { Text("中央分类与美团分类独立。") } }
        if (menu.categories.isEmpty()) item { Panel { Text("暂无分类") } }
        items(menu.categories, key = { it.id }) { category ->
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(category.name, fontWeight = FontWeight.Bold)
                    Text("${category.count} 道")
                }
                Row {
                    TextButton(onClick = { assign(category) }, enabled = !ui.busy && menu.products.isNotEmpty(),
                        modifier = Modifier.testTag("category-add-products-${category.id}")) { Text("添加菜品") }
                    TextButton(onClick = { edit(category) }, enabled = !ui.busy) { Text("编辑与排序") }
                    TextButton(onClick = { archive(category) }, enabled = !ui.busy) {
                        Text("归档", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun Detail(detail: ProductDetail, edit: () -> Unit, archive: () -> Unit) {
    val form = detail.form
    LazyColumn(Modifier.testTag("product-detail-scroll"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Panel {
                Text(form.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (detail.categories.isNotEmpty()) Text(detail.categories.joinToString("、", prefix = "分类 · ") { it.name })
                Badge(when (detail.state) { "active" -> "已确认"; "archived" -> "已归档"; else -> "待补充" }, detail.state != "active")
                Text(saleMode(form.mode))
                if (form.mode != "variant") {
                    val label = when (detail.priceStatus) { "confirmed" -> "¥${form.price} / ${form.unit}"
                        "pending" -> if (form.price.isBlank()) "价格待确认" else "¥${form.price}（待确认）"
                        else -> "价格待补充" }
                    Text(if (form.mode == "measured") "原始计价 · $label" else label)
                }
                if (form.mode == "measured") {
                    val info = form.measured
                    Text("线上售卖 · ${info.quantity.ifBlank { "待填写" }} ${info.quantityUnit} / ${info.salesUnit.ifBlank { "待填写" }}")
                    Text("线上售价 · " + if (info.price.isBlank()) "待填写" else "¥${info.price} / ${info.salesUnit}")
                    Badge(if (info.confirmed) "线上份量与售价已确认" else "线上份量与售价待确认", !info.confirmed)
                }
                if (form.ingredients.isNotBlank()) Text("原料 · ${form.ingredients}")
                if (form.productPortion.isNotBlank()) Text("分量 · ${form.productPortion}")
                if (form.description.isNotBlank()) Text(form.description)
                if (detail.hasSalesDraft) Text("套餐或自选草稿待补充。")
            }
        }
        if (form.mode == "variant") items(form.skus) { sku ->
            Panel {
                Text(sku.name.ifBlank { "规格待补充" }, fontWeight = FontWeight.Bold)
                Text(if (sku.price.isBlank()) "价格待补充" else "¥${sku.price} / ${sku.unit}")
                Badge(if (!sku.active) "已停用" else if (sku.id == null) "待确认" else "已启用", !sku.active || sku.id == null)
            }
        }
        form.sales.combo?.let { combo ->
            item {
                Panel {
                    Text(combo.name.ifBlank { "套餐名称待补充" }, fontWeight = FontWeight.Bold)
                    combo.items.forEach { part ->
                        val base = combo.items.firstOrNull { it.key == part.replacesKey }?.productName
                        Text(listOfNotNull(part.productName.ifBlank { "组成菜品待确认" },
                            part.skuName.takeIf(String::isNotBlank), "${part.quantity.ifBlank { "待填写" }} 份",
                            part.extra.takeIf(String::isNotBlank)?.let { "加 ¥$it" },
                            base?.let { "替换 $it" }, "不可选".takeUnless { part.available }).joinToString(" · "))
                    }
                }
            }
        }
        items(form.sales.options) { group ->
            Panel {
                Text(group.name.ifBlank { "自选组待补充" }, fontWeight = FontWeight.Bold)
                Text("${if (group.required) "必选" else "可选"} · 最少 ${group.min} · 最多 ${group.max}")
                group.items.forEach { Text("${it.name} · ${if (it.extra.isBlank()) "加价待填写" else "加 ¥${it.extra}"}${if (it.active) "" else " · 已停用"}") }
            }
        }
        if (detail.state != "archived") item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = edit, modifier = Modifier.testTag("edit-product")) { Text("编辑") }
                OutlinedButton(onClick = archive, modifier = Modifier.testTag("archive-product")) { Text("归档") }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CategoryDialog(category: Category?, close: () -> Unit, save: (String, Int?) -> Unit) {
    var name by remember(category) { mutableStateOf(category?.name.orEmpty()) }
    var rank by remember(category) { mutableStateOf(category?.sortOrder?.toString().orEmpty()) }
    val value = rank.toIntOrNull()
    AlertDialog(onDismissRequest = close, modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = { Text(if (category == null) "新增分类" else "编辑分类") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("分类名称", name, { name = it }, "category-name")
                if (category != null) Field("排序值（从小到大）", rank, { rank = it }, "category-sort", keyboard = androidx.compose.ui.text.input.KeyboardType.Number)
            }
        }, confirmButton = {
            Button(onClick = { save(name, value) }, enabled = name.isNotBlank() && (rank.isBlank() || value != null && value in 0..1_000_000),
                modifier = Modifier.testTag("save-category")) { Text("保存分类") }
        }, dismissButton = { TextButton(onClick = close) { Text("取消") } })
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(modifier.fillMaxWidth(), colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
internal fun Footer(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
private fun Badge(label: String, pending: Boolean) {
    Surface(shape = MaterialTheme.shapes.small, color = if (pending) Color(0xfffff0d8) else MaterialTheme.colorScheme.primaryContainer) {
        Text(label, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium,
            color = if (pending) Color(0xff854b0a) else MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun Confirm(title: String, message: String, action: String, close: () -> Unit, cancel: String = "取消", confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Text(message) },
        confirmButton = { Button(onClick = confirm) { Text(action) } },
        dismissButton = { TextButton(onClick = close) { Text(cancel) } })
}

private fun displayPrice(min: Long?, max: Long?) = when {
    min == null -> "待补充"
    max == null || min == max -> "¥${yuanValue(min)}"
    else -> "¥${yuanValue(min)}–${yuanValue(max)}"
}
