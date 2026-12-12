package com.menuapp.android.menu

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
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
    var leaveTarget by remember { mutableStateOf<MenuPage?>(null) }
    fun navigate(page: MenuPage) {
        if (ui.busy && ui.adaptation != null) return
        if (page == ui.page && ui.adaptation == null) return
        if (ui.adaptation?.dirty == true) leaveTarget = page else vm.leaveAdaptation(page)
    }
    var categoryDialog by remember { mutableStateOf(false) }
    var categoryToEdit by remember { mutableStateOf<Category?>(null) }
    var categoryToArchive by remember { mutableStateOf<Category?>(null) }
    var chooseAssignmentCategory by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var confirmEdit by remember { mutableStateOf<Boolean?>(null) }
    var addChoice by remember { mutableStateOf(false) }
    val main = ui.page in listOf(MenuPage.Home, MenuPage.Central, MenuPage.Platforms, MenuPage.Profile)

    fun back() {
        if (ui.busy) return
        if (ui.page == MenuPage.Platforms) {
            when {
                ui.adaptation?.export != null -> vm.closeReferenceExport()
                ui.adaptation?.problemId != null -> vm.adaptationProblem(null)
                ui.adaptation?.checking == true -> vm.checkAdaptation(false)
                ui.adaptation != null -> navigate(MenuPage.Platforms)
                else -> navigate(MenuPage.Home)
            }
            return
        }
        if (ui.assigningCategory) {
            vm.cancelCategoryAssignment()
            return
        }
        when (ui.page) {
            MenuPage.Photos, MenuPage.ProductPhotos -> vm.closePhotos()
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
                    if (!main || ui.adaptation != null) TextButton(onClick = ::back, modifier = Modifier.testTag("page-back")) { Text("‹ 返回") }
                    val title = when {
                        ui.page == MenuPage.Home -> "智能菜单"
                        ui.page == MenuPage.Edit && ui.editor?.sales?.combo != null ->
                            if (ui.editor?.id == null) "新建套餐" else "编辑套餐"
                        ui.page == MenuPage.Edit && ui.editor?.id == null -> "新增菜品"
                        else -> ui.page.title
                    }
                    Text(title, Modifier.weight(1f).testTag("page-title"), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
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
                            Button(onClick = { addChoice = true }, enabled = ui.menu != null && !ui.busy &&
                                ui.error == null, modifier = Modifier.weight(1f).testTag("add-product")) { Text("＋添加菜品") }
                        }
                        MenuPage.Categories -> Footer {
                            Button(onClick = { categoryToEdit = null; categoryDialog = true }, enabled = ui.menu != null && !ui.busy &&
                                ui.error == null, modifier = Modifier.weight(1f).testTag("add-category")) { Text("＋新增分类") }
                        }
                        MenuPage.Edit -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { if (ui.editor?.id == null) vm.saveProduct(true) else confirmEdit = true }, enabled = !ui.busy,
                                    modifier = Modifier.testTag("save-draft")) { Text("保存草稿") }
                            }
                            Footer {
                                OutlinedButton(onClick = ::back, enabled = !ui.busy, modifier = Modifier.weight(1f)) { Text("取消") }
                                Button(onClick = { if (ui.editor?.id == null) vm.saveProduct(false) else confirmEdit = false }, enabled = !ui.busy,
                                    modifier = Modifier.weight(1f).testTag("save-product")) {
                                    Text(if (ui.editor?.sales?.combo != null) "保存套餐" else "保存菜品")
                                }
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
                            TextButton(onClick = { navigate(page) }, enabled = !ui.busy,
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
                MenuPage.Home -> Home(ui, imports, intake, recent, vm::openMenu, onResumeTask, vm::refresh, vm::deleteMenu, vm::copyMenu) { vm.openPhotoQueue() }
                MenuPage.Central -> Central(ui, vm) { categoryToEdit = null; categoryDialog = true }
                MenuPage.Photos -> PhotoQueue(ui, vm)
                MenuPage.ProductPhotos -> PhotoManager(ui, vm)
                MenuPage.Categories -> CategoryList(ui, edit = { categoryToEdit = it; categoryDialog = true },
                    archive = { categoryToArchive = it }, assign = vm::startCategoryAssignment)
                MenuPage.Detail -> ui.detail?.let { detail ->
                    Detail(detail, vm::editProduct, { detail.form.id?.let(vm::prepareArchive) }) {
                        detail.form.id?.let(vm::openPhotos)
                    }
                }
                MenuPage.Edit -> ui.editor?.let { form ->
                    Editor(form, ui.menu, vm, ui.detail?.takeIf { it.form.id == form.id }?.photos.orEmpty(), ui.components) {
                        categoryToEdit = null; categoryDialog = true
                    }
                }
                MenuPage.Rules -> ui.editor?.let { Rules(it, vm) }
                MenuPage.Sales -> ui.editor?.let { SalesEditor(it, ui.components, vm) }
                MenuPage.Platforms -> AdaptationScreen(vm, ui)
                MenuPage.Profile -> Column(Modifier.padding(16.dp)) {
                    if (vm.isLocalPreview) localDiagnostics() else Text("账号与门店服务尚未开放。")
                }
            }
        }
    }
    leaveTarget?.let { target ->
        AlertDialog(onDismissRequest = { leaveTarget = null }, title = { Text("退出本次适配？") },
            text = { Text("退出后，本次适配的修改将不会保存，确定退出吗？") },
            confirmButton = { TextButton(onClick = { leaveTarget = null; vm.leaveAdaptation(target) }) { Text("放弃并退出") } },
            dismissButton = { TextButton(onClick = { leaveTarget = null }) { Text("继续适配") } })
    }
    confirmEdit?.let { draft ->
        AlertDialog(onDismissRequest = { confirmEdit = null }, title = { Text("确认修改商品") },
            text = { Text("保存后会更新当前商品在各所属分类中的资料。") },
            confirmButton = { TextButton(onClick = { confirmEdit = null; vm.saveProduct(draft) }) { Text("确认保存") } },
            dismissButton = { TextButton(onClick = { confirmEdit = null }) { Text("继续编辑") } })
    }
    if (addChoice) AlertDialog(
        onDismissRequest = { addChoice = false },
        title = { Text("添加菜品") },
        text = {
            val id = ui.menu?.id
            Column {
                TextButton(onClick = { addChoice = false; vm.createProduct() },
                    modifier = Modifier.testTag("create-dish")) { Text("手动新增菜品") }
                TextButton(onClick = { addChoice = false; vm.createProduct(asCombo = true) },
                    modifier = Modifier.testTag("create-combo")) { Text("新建套餐") }
                HorizontalDivider()
                TextButton(enabled = id != null, onClick = { addChoice = false; id?.let { imports.begin(menuId = it) } }) { Text("拍照识别") }
                TextButton(enabled = id != null, onClick = { addChoice = false; id?.let { imports.begin(gallery = true, menuId = it) } }) { Text("从相册导入") }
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
    onMenu: (String) -> Unit, onResumeTask: (RecentRecognition) -> Unit, refreshMenus: () -> Unit, deleteMenu: (String) -> Unit, copyMenu: (String, String) -> Unit, openPhotoQueue: () -> Unit) {
    var create by remember { mutableStateOf(false) }
    var menuName by remember { mutableStateOf("") }
    var moreMenu by remember { mutableStateOf<String?>(null) }
    var copyCandidate by remember { mutableStateOf<MenuListItem?>(null) }
    var copyName by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<MenuListItem?>(null) }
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
        ui.menu?.let { current ->
            val missing = current.products.count { it.mainPhotoId == null }
            if (missing > 0) TextButton(onClick = openPhotoQueue, enabled = !ui.busy,
                modifier = Modifier.testTag("home-photo-queue")) { Text("集中补图 · 待补 $missing 道") }
        }
        ui.menus.forEach { menu ->
            Panel {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(menu.name, fontWeight = FontWeight.Bold)
                        Text("${menu.productCount} 道菜 · ${menu.categoryCount} 个分类")
                    }
                    Button(onClick = { onMenu(menu.id) }, enabled = !ui.busy,
                        modifier = Modifier.testTag("view-menu-${menu.id}")) { Text("查看菜单") }
                    Box {
                        TextButton(onClick = { moreMenu = menu.id }, enabled = !ui.busy,
                            modifier = Modifier.testTag("menu-more-${menu.id}")) { Text("更多") }
                        DropdownMenu(expanded = moreMenu == menu.id, onDismissRequest = { moreMenu = null }) {
                            DropdownMenuItem(text = { Text("复制菜单") }, onClick = {
                                moreMenu = null
                                copyName = menu.name.take(116) + "（副本）"
                                copyCandidate = menu
                            })
                            DropdownMenuItem(text = { Text("删除菜单") }, onClick = {
                                moreMenu = null
                                deleteCandidate = menu
                            })
                        }
                    }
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
                        Text((task.menuName ?: "新菜单识别") + if (task.menuDeleted) "（已删除）" else "", fontWeight = FontWeight.Bold)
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
        if (latest != null || recent.isEmpty()) Panel {
            if (latest == null) Text("还没有菜单导入任务")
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
    copyCandidate?.let { menu ->
        AlertDialog(
            onDismissRequest = { copyCandidate = null },
            title = { Text("复制菜单") },
            text = { OutlinedTextField(copyName, { copyName = it.take(120) }, label = { Text("新菜单名称") }, singleLine = true,
                modifier = Modifier.testTag("copy-menu-name")) },
            confirmButton = { TextButton(enabled = copyName.isNotBlank(), onClick = {
                copyCandidate = null
                copyMenu(menu.id, copyName.trim())
            }, modifier = Modifier.testTag("confirm-menu-copy")) { Text("确认复制") } },
            dismissButton = { TextButton(onClick = { copyCandidate = null }) { Text("取消") } },
        )
    }
    deleteCandidate?.let { menu ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("删除「${menu.name}」？") },
            text = { Text("菜单会从列表移除，已保留的识别记录仍可查看。") },
            confirmButton = { TextButton(onClick = { deleteCandidate = null; deleteMenu(menu.id) },
                modifier = Modifier.testTag("confirm-menu-delete")) { Text("确认删除") } },
            dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("取消") } },
        )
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
private fun Central(ui: MenuUiState, vm: MenuViewModel, addCategory: () -> Unit) {
    val menu = ui.menu
    if (menu == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!ui.busy) TextButton(onClick = { vm.page(MenuPage.Home) }) { Text("到首页新建菜单") }
        }
        return
    }
    var switchMenu by remember { mutableStateOf(false) }
    val products = menu.products.filter { product ->
        product.name.contains(ui.query.trim(), ignoreCase = true) && when (val category = ui.category) {
            null -> true
            UNCATEGORIZED -> product.categories.isEmpty()
            else -> product.categories.any { it.id == category }
        }
    }
    val missing = menu.products.count { it.mainPhotoId == null }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Box {
            TextButton(enabled = !ui.busy && !ui.assigningCategory, onClick = { switchMenu = true },
                modifier = Modifier.testTag("menu-switch")) { Text(menu.name + " ▾", fontWeight = FontWeight.Bold) }
            DropdownMenu(expanded = switchMenu, onDismissRequest = { switchMenu = false }) {
                ui.menus.forEach { choice ->
                    DropdownMenuItem(text = { Text(choice.name) }, onClick = {
                        switchMenu = false
                        if (choice.id != menu.id) vm.openMenu(choice.id)
                    }, modifier = Modifier.testTag("choose-menu-${choice.id}"))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MenuMetric("全部菜品", menu.products.size, Modifier.weight(1f), enabled = !ui.busy) { vm.filter(null) }
            MenuMetric("菜品分类", menu.categories.size, Modifier.weight(1f), enabled = !ui.busy) { vm.page(MenuPage.Categories) }
            MenuMetric("待补图片", missing, Modifier.weight(1f).testTag("open-photo-queue"), enabled = !ui.busy) { vm.openPhotoQueue() }
        }
        Field("搜索当前菜单中的菜品", ui.query, vm::search, "search-product")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (ui.assigningCategory) "已选 ${ui.selectedProducts.size} 项" else "菜品管理",
                Modifier.weight(1f), fontWeight = FontWeight.Bold)
            if (!ui.assigningCategory) {
                TextButton(onClick = { vm.page(MenuPage.Categories) }, enabled = !ui.busy,
                    modifier = Modifier.testTag("open-categories")) { Text("分类管理") }
                TextButton(onClick = { vm.startCategoryAssignment() }, enabled = !ui.busy && menu.products.isNotEmpty() &&
                    menu.categories.isNotEmpty(), modifier = Modifier.testTag("batch-categorize")) { Text("批量管理") }
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LazyColumn(Modifier.width(104.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceVariant)
                .testTag("central-category-column")) {
                item { CategoryRailItem("全部", menu.products.size, ui.category == null, "category-all") { vm.filter(null) } }
                item { CategoryRailItem("未分类", menu.products.count { it.categories.isEmpty() },
                    ui.category == UNCATEGORIZED, "category-uncategorized") { vm.filter(UNCATEGORIZED) } }
                items(menu.categories, key = { it.id }) { category ->
                    CategoryRailItem(category.name, category.count, ui.category == category.id,
                        "category-rail-${category.id}") { vm.filter(category.id) }
                }
                item { TextButton(onClick = addCategory, enabled = !ui.busy && !ui.assigningCategory) { Text("＋新增") } }
            }
            LazyColumn(Modifier.weight(1f).fillMaxHeight().testTag("central-product-column")) {
                item {
                    val selected = if (ui.category == UNCATEGORIZED) "未分类"
                        else menu.categories.firstOrNull { it.id == ui.category }?.name ?: "全部菜品"
                    Text("$selected · ${products.size} 道", fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 8.dp))
                    if (products.isEmpty()) Text(if (menu.products.isEmpty()) "中央菜单还是空的" else "没有匹配的菜品")
                }
                items(products, key = { it.id }) { product ->
                    Row(Modifier.fillMaxWidth().testTag("product-${product.id}").clickable(enabled = !ui.busy) {
                        if (ui.assigningCategory) vm.toggleProductSelection(product.id) else vm.openDetail(product.id)
                    }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (ui.assigningCategory) Checkbox(product.id in ui.selectedProducts,
                            onCheckedChange = { vm.toggleProductSelection(product.id) }, enabled = !ui.busy,
                            modifier = Modifier.testTag("category-select-${product.id}"))
                        ProductImage(vm, menu.id, product.id, product.mainPhotoId, Modifier.size(44.dp))
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(product.name, fontWeight = FontWeight.Bold)
                            Text(displayPrice(product.amount, product.maximum) + " · " +
                                if (product.isCombo) "套餐" else saleMode(product.mode), style = MaterialTheme.typography.bodySmall)
                        }
                        if (!ui.assigningCategory) Text("›")
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
internal fun MenuMetric(label: String, count: Int, modifier: Modifier, enabled: Boolean, selected: Boolean = false, action: () -> Unit) {
    OutlinedCard(onClick = action, enabled = enabled, modifier = modifier,
        colors = CardDefaults.outlinedCardColors(containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(count.toString(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleLarge)
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun CategoryRailItem(label: String, count: Int, selected: Boolean, tag: String, action: () -> Unit) {
    val background = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    Column(Modifier.fillMaxWidth().background(background).testTag(tag).clickable(onClick = action)
        .padding(horizontal = 8.dp, vertical = 9.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
        Text("$count 道", style = MaterialTheme.typography.labelSmall)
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
private fun Detail(detail: ProductDetail, edit: () -> Unit, archive: () -> Unit, photos: () -> Unit) {
    val form = detail.form
    LazyColumn(Modifier.testTag("product-detail-scroll"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Panel {
                TextButton(onClick = photos, modifier = Modifier.testTag("detail-photos")) {
                    Text(if (detail.photos.isEmpty()) "添加商品图片" else "管理图片 · ${detail.photos.size} 张")
                }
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
                    val partsByGroup = combo.items.groupBy { it.groupKey }
                    combo.groups.forEach { group ->
                        Text(if (group.kind == "fixed") group.name
                        else "${group.name} · 顾客选 ${group.min}–${group.max} 项", fontWeight = FontWeight.Bold)
                        partsByGroup[group.key].orEmpty().forEach { ComboDetailPart(it, combo.items) }
                    }
                    partsByGroup[null].orEmpty().forEach { ComboDetailPart(it, combo.items) }
                }
            }
        }
        items(form.sales.options) { group ->
            Panel {
                Text(group.name.ifBlank { "自选组待补充" }, fontWeight = FontWeight.Bold)
                Text("${if (group.required) "必选" else "可选"} · 最少 ${group.min} · 最多 ${group.max}")
                group.items.filter { it.active }.forEach { option ->
                    val price = if (option.extra.isBlank()) "加价待填写" else "加 ¥${option.extra}"
                    Text("${option.name} · $price" + if (option.defaultSelected) " · 默认选中" else "")
                }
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

@Composable
private fun ComboDetailPart(part: ComboPartForm, allParts: List<ComboPartForm>) {
    val base = allParts.firstOrNull { it.key == part.replacesKey }?.productName
    Text(listOfNotNull(part.productName.ifBlank { "组成菜品待确认" },
        part.skuName.takeIf(String::isNotBlank), "${part.quantity.ifBlank { "待填写" }} 份",
        part.extra.takeIf(String::isNotBlank)?.let { "加 ¥$it" }, base?.let { "替换 $it" },
        "默认选中".takeIf { part.defaultSelected }, "不可选".takeUnless { part.available }).joinToString(" · "))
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
