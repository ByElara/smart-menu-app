package com.menuapp.android.menu

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class MenuPage(val title: String) {
    Home("首页"), Central("中央菜单"), Categories("分类管理"), Detail("菜品详情"),
    Photos("集中补图"), ProductPhotos("商品图片"), Edit("编辑菜品"), Rules("销售规则"), Sales("套餐与自选"), Platforms("平台适配"), Profile("我的"),
}

internal data class MenuUiState(
    val page: MenuPage = MenuPage.Home,
    val adaptation: AdaptationState? = null,
    val menu: MenuSummary? = null,
    val menus: List<MenuListItem> = emptyList(),
    val detail: ProductDetail? = null,
    val editor: ProductForm? = null,
    val original: ProductForm? = null,
    val components: List<ComponentChoice> = emptyList(),
    val editorReturn: MenuPage = MenuPage.Central,
    val archiveCandidate: ProductDetail? = null,
    val query: String = "",
    val category: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val assigningCategory: Boolean = false,
    val selectedProducts: Set<String> = emptySet(),
    val targetCategory: Category? = null,
    val photoProduct: String? = null,
    val photos: List<ProductPhoto> = emptyList(),
    val photosReturn: MenuPage = MenuPage.Central,
    val photoEditorReturn: MenuPage = MenuPage.Photos,
) {
    val dirty get() = editor != original
    val photoTarget: ProductRow? get() = menu?.products?.firstOrNull { it.id == photoProduct }
}

internal class MenuViewModel(private val repository: MenuRepository?, private val preferences: android.content.SharedPreferences,
    private val exportDirectory: java.io.File) : ViewModel() {
    private val mutable = MutableStateFlow(MenuUiState())
    val state = mutable.asStateFlow()
    val isLocalPreview get() = repository != null

    fun startAdaptation(platform: String) = request { api ->
        val menu = api.overview()
        val items = menu.products.distinctBy { it.id }.map { row ->
            val item = AdaptationItem(api.detail(row.id))
            item.restore()
        }
        val after = api.overview()
        if (after != menu) {
            throw MenuRequestException("菜单已发生变化，请重新开始适配。")
        }
        mutable.update { it.copy(adaptation = AdaptationState(menu, platform, items,
            items.filter { item -> item.problems().isEmpty() }.map { item -> item.id }.toSet())) }
    }

    fun selectAdaptation(ids: Set<String>) = updateAdaptation { it.selectAll(ids) }

    fun selectAdaptationProduct(id: String, checked: Boolean) = updateAdaptation { it.selectProduct(id, checked) }

    fun selectAdaptationCategory(id: String, checked: Boolean) = updateAdaptation { it.selectCategory(id, checked) }

    fun adaptationPrice(id: String, key: String, price: String) {
        val normalized = yuanValue(minorPrice(price))
        updateAdaptation { session ->
            session.copy(items = session.items.map { item ->
                if (item.id != id) item else item.priced(key, normalized)
            })
        }
    }

    fun applyAdaptation(items: List<AdaptationItem>) = updateAdaptation { it.copy(items = items) }

    fun checkAdaptation(checking: Boolean) = updateAdaptation { it.copy(checking = checking, problemId = null) }

    fun targetCategory(id: String, value: String) = updateAdaptation { session ->
        session.copy(items = session.items.map { if (it.id == id) it.copy(targetCategory = value.trim()) else it })
    }

    private var generation: kotlinx.coroutines.Job? = null
    fun cancelGeneration() { generation?.cancel() }

    fun createReferenceExport() {
        if (state.value.busy) return
        generation = launchRequest { api ->
            val session = state.value.adaptation?.takeIf { it.canGenerate(state.value.menu?.id) }
                ?: return@launchRequest
            try {
                val result = generateReferenceExport(exportDirectory, session, api) { message ->
                    updateAdaptation { if (it.sessionId == session.sessionId) it.copy(progress = message) else it }
                }
                updateAdaptation { if (it.sessionId == session.sessionId) it.copy(export = result, notice = null) else it }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: MenuRequestException) {
                throw e
            } catch (_: Exception) {
                throw MenuRequestException("文件生成或校验失败，请重试。")
            } finally {
                updateAdaptation { it.copy(progress = null) }
            }
        }
    }

    fun beginSave(kind: String): Boolean {
        if (state.value.busy) return false
        val next = state.value.adaptation?.beginSave(kind) ?: return false
        mutable.update { it.copy(adaptation = next, busy = true) }
        return true
    }

    fun finishSave(open: (() -> java.io.OutputStream?)?) {
        val session = state.value.adaptation ?: return
        val result = session.export ?: return
        val kind = session.saving ?: return
        viewModelScope.launch {
            val message = saveReference(if (kind == "xlsx") result.workbook else result.images, open)
            mutable.update { ui ->
                if (ui.adaptation?.export?.generationId != result.generationId) ui
                else ui.copy(busy = false, adaptation = ui.adaptation.copy(saving = null, notice = message))
            }
        }
    }

    fun closeReferenceExport() = updateAdaptation { it.copy(export = null) }

    fun adaptationProblem(id: String?) = updateAdaptation { it.copy(problemId = id) }

    private fun updateAdaptation(action: (AdaptationState) -> AdaptationState) = mutable.update { state ->
        state.copy(adaptation = state.adaptation?.let(action))
    }
    fun leaveAdaptation(page: MenuPage) {
        mutable.update { it.copy(adaptation = null) }
        page(page)
    }

    fun page(page: MenuPage) {
        if (state.value.busy) return
        mutable.update {
            val current = if (page != MenuPage.Central) it.copy(assigningCategory = false,
                selectedProducts = emptySet(), targetCategory = null) else it
            current.copy(page = page, error = null, notice = null)
        }
        if (page == MenuPage.Central || page == MenuPage.Categories) refresh()
        if (page == MenuPage.Sales) loadComponents()
    }

    private fun loadComponents() = request { api ->
        val components = api.components()
        mutable.update { it.copy(components = components) }
    }

    fun refresh() = request { loadDirectory(state.value.menu?.id ?: preferences.getString("recent-menu", null)) }

    fun refreshMenuList() = request { api ->
        val menus = api.menus()
        mutable.update { it.copy(menus = menus) }
    }

    fun copyMenu(id: String, name: String) = request { api ->
        val target = api.copyMenu(id, name)
        loadDirectory(target, openCentral = true)
        mutable.update { it.copy(notice = "菜单已复制") }
    }

    fun deleteMenu(id: String) = request { api ->
        api.deleteMenu(id)
        val active = state.value.menu?.id?.takeUnless { it == id }
        loadDirectory(active)
        mutable.update { it.copy(notice = "菜单已删除") }
    }

    fun openMenu(id: String) = request {
        loadDirectory(id, openCentral = true)
    }

    fun openPhotoQueue(menuId: String? = null) = request {
        val previous = state.value.page
        if (menuId != null) loadDirectory(menuId, openCentral = true)
        if (state.value.menu != null) mutable.update {
            it.copy(page = MenuPage.Photos, photosReturn = if (menuId != null) MenuPage.Central else previous,
                photoProduct = null, notice = null)
        }
    }

    fun openPhotos(product: String) = request { api ->
        val photos = api.photos(product)
        mutable.update { it.copy(page = MenuPage.ProductPhotos, photoProduct = product, photos = photos,
            photoEditorReturn = it.page, notice = null) }
    }

    fun uploadPhotos(files: List<suspend () -> ByteArray>) = request { api ->
        val product = state.value.photoProduct ?: return@request
        var failed = 0
        files.forEach { load ->
            try {
                val photos = api.addPhoto(product, load())
                mutable.update { it.copy(photos = photos, detail = it.detail?.let { detail -> if (detail.form.id == product) detail.copy(photos = photos) else detail }) }
            } catch (_: MenuRequestException) {
                failed++
            }
        }
        load(api)
        if (failed > 0) throw MenuRequestException("$failed 张图片未上传，请重新选择失败的图片。")
    }

    fun closePhotos() {
        if (state.value.busy) return
        mutable.update { if (it.page == MenuPage.ProductPhotos) {
            it.copy(page = it.photoEditorReturn, photoProduct = null, photos = emptyList(), error = null)
        } else it.copy(page = it.photosReturn, error = null) }
    }

    suspend fun photoBytes(menu: String, product: String, photo: String) =
        repository?.forMenu(menu)?.photoBytes(product, photo)

    fun uploadPhotos(read: suspend () -> List<ByteArray>) = request { api ->
        val product = state.value.photoProduct ?: return@request
        try {
            read().forEach { jpeg ->
                val photos = api.addPhoto(product, jpeg)
                mutable.update { it.copy(photos = photos) }
            }
        } finally {
            load(api)
        }
    }

    fun removePhoto(photo: String) = changePhotos { api, product -> api.removePhoto(product, photo) }

    fun movePhoto(photo: String, offset: Int) = changePhotos { api, product ->
        val ids = state.value.photos.map { it.id }.toMutableList()
        val position = ids.indexOf(photo)
        if (position < 0 || position + offset !in ids.indices) return@changePhotos state.value.photos
        ids.add(position + offset, ids.removeAt(position))
        api.reorderPhotos(product, ids)
    }

    fun makeCover(photo: String) = changePhotos { api, product ->
        val ids = state.value.photos.map { it.id }
        if (photo !in ids) return@changePhotos state.value.photos
        api.reorderPhotos(product, listOf(photo) + ids.filterNot { it == photo })
    }

    private fun changePhotos(change: suspend (MenuRepository, String) -> List<ProductPhoto>) = request { api ->
        val product = state.value.photoProduct ?: return@request
        val photos = change(api, product)
        mutable.update { it.copy(photos = photos, detail = it.detail?.let { detail -> if (detail.form.id == product) detail.copy(photos = photos) else detail }) }
        load(api)
    }

    private suspend fun loadDirectory(preferred: String?, openCentral: Boolean = false) {
        val api = requireNotNull(repository)
        val menus = api.menus()
        val target = menus.firstOrNull { it.id == preferred } ?: menus.firstOrNull()
        if (openCentral && target?.id != preferred) throw MenuRequestException("该菜单已不可用。")
        val menu = target?.let { api.forMenu(it.id).overview() }
        mutable.update {
            val changed = it.menu?.id != menu?.id
            it.copy(menus = menus, menu = menu, page = if (openCentral) MenuPage.Central else it.page,
                category = it.category?.takeIf { id -> !changed && (id == UNCATEGORIZED || menu?.categories?.any { cat -> cat.id == id } == true) },
                query = if (changed) "" else it.query,
                assigningCategory = !changed && it.assigningCategory,
                targetCategory = it.targetCategory?.takeUnless { changed },
                selectedProducts = if (changed) emptySet() else it.selectedProducts,
                detail = it.detail?.takeUnless { changed },
                notice = it.notice?.takeUnless { changed })
        }
        if (menu != null) preferences.edit().putString("recent-menu", menu.id).apply()
    }

    fun search(query: String) = mutable.update { it.copy(query = query.take(120)) }
    fun filter(category: String?) = mutable.update { it.copy(category = category) }

    fun startCategoryAssignment(target: Category? = null) = mutable.update {
        it.copy(page = MenuPage.Central, assigningCategory = true, selectedProducts = emptySet(),
            targetCategory = target, category = if (target == null) it.category else null,
            query = if (target == null) it.query else "", error = null, notice = null)
    }

    fun cancelCategoryAssignment() = mutable.update {
        it.copy(assigningCategory = false, selectedProducts = emptySet(), targetCategory = null)
    }

    fun toggleProductSelection(id: String) = mutable.update {
        it.copy(selectedProducts = if (id in it.selectedProducts) it.selectedProducts - id else it.selectedProducts + id)
    }

    fun addSelectedToCategory(category: Category) = request { api ->
        val ids = state.value.selectedProducts
        if (ids.isEmpty()) return@request
        val result = api.addProductsToCategory(category.id, ids)
        load(api)
        mutable.update {
            it.copy(assigningCategory = false, selectedProducts = emptySet(), targetCategory = null, category = category.id,
                notice = if (result.added == 0) "所选商品已在「${category.name}」中"
                    else "已将 ${result.added} 项加入「${category.name}」" +
                        if (result.alreadyAssigned > 0) "，另有 ${result.alreadyAssigned} 项已在该分类" else "")
        }
    }

    fun openDetail(id: String, editNow: Boolean = false) = request { api ->
        val detail = api.detail(id)
        mutable.update { it.copy(page = MenuPage.Detail, detail = detail) }
        if (editNow) edit(detail.form, MenuPage.Central)
    }

    fun createProduct(asCombo: Boolean = false) {
        val category = state.value.category?.takeUnless { it == UNCATEGORIZED }
        val form = ProductForm(categoryId = category, categoryIds = listOfNotNull(category))
        edit(if (asCombo) form.copy(unit = "套", sales = SalesForm(combo = ComboForm())) else form, MenuPage.Central)
    }
    fun editProduct() = state.value.detail?.form?.let { edit(it, MenuPage.Detail) }

    private fun edit(form: ProductForm, from: MenuPage) {
        mutable.update { it.copy(page = MenuPage.Edit, editor = form, original = form, editorReturn = from,
            components = emptyList(), error = null, notice = null) }
        if (form.sales.combo != null) loadComponents()
    }

    fun discardEditor() {
        mutable.update { it.copy(page = it.editorReturn,
            editor = null, original = null, error = null) }
    }

    fun updateEditor(change: (ProductForm) -> ProductForm) {
        if (!state.value.busy) mutable.update { it.copy(editor = it.editor?.let(change), error = null) }
    }

    fun changeMode(mode: String) = updateEditor { form ->
        form.copy(mode = mode, measured = form.measured.copy(confirmed = false), skus = if (mode == "variant" && form.skus.isEmpty()) {
            listOf(SkuForm(name = "小份"), SkuForm(name = "大份"))
        } else form.skus)
    }

    fun changeSku(index: Int, change: (SkuForm) -> SkuForm) = updateEditor { form ->
        form.copy(skus = form.skus.mapIndexed { position, sku -> if (position == index) change(sku) else sku })
    }

    fun removeSku(index: Int) = updateEditor { form ->
        form.copy(skus = form.skus.filterIndexed { position, _ -> position != index })
    }

    fun saveProduct(draft: Boolean) {
        val form = state.value.editor ?: return
        request { api ->
            val combo = form.sales.combo
            val prepared = if (combo != null && combo.name.isBlank())
                form.copy(sales = form.sales.copy(combo = combo.copy(name = form.name)))
            else form
            val detail = api.saveProduct(prepared, draft)
            mutable.update { it.copy(page = MenuPage.Central, detail = detail, editor = null, original = null,
                notice = when {
                    detail.state != "active" -> "已保存为待补充"
                    combo != null -> "已保存套餐"
                    else -> "已保存菜品"
                }) }
            load(api)
        }
    }

    fun prepareArchive(id: String) = request { api ->
        val detail = api.detail(id)
        mutable.update { it.copy(archiveCandidate = detail) }
    }

    fun cancelArchive() = mutable.update { it.copy(archiveCandidate = null) }

    fun archiveProduct() {
        val detail = state.value.archiveCandidate ?: return
        cancelArchive()
        request { api ->
            api.archiveProduct(detail)
            mutable.update { it.copy(page = MenuPage.Central, detail = null, notice = "已归档菜品") }
            load(api)
        }
    }

    fun saveCategory(category: Category?, name: String, rank: Int?) = request { api ->
        val saved = api.saveCategory(category, name, rank)
        mutable.update { current ->
            val form = current.editor?.let { if (current.page == MenuPage.Edit) it.copy(categoryIds = (it.categoryIds + saved.id).distinct()) else it }
            current.copy(editor = form, notice = if (category == null) "已添加分类" else "已保存分类")
        }
        load(api)
    }

    fun archiveCategory(category: Category) = request { api ->
        api.archiveCategory(category)
        mutable.update { it.copy(notice = "已归档分类") }
        load(api)
    }

    private suspend fun load(api: MenuRepository) {
        val results = api.overview()
        val available = results.products.map { it.id }.toSet()
        mutable.update { it.copy(menu = results, category = it.category?.takeIf { id -> id == UNCATEGORIZED || results.categories.any { cat -> cat.id == id } },
            selectedProducts = it.selectedProducts.intersect(available)) }
    }

    private fun request(action: suspend (MenuRepository) -> Unit) {
        launchRequest(action)
    }

    private fun launchRequest(action: suspend (MenuRepository) -> Unit): kotlinx.coroutines.Job? {
        if (state.value.busy) return null
        if (repository == null) {
            mutable.update { it.copy(error = "中央菜单服务尚未配置。") }
            return null
        }
        mutable.update { it.copy(busy = true, error = null) }
        return viewModelScope.launch {
            try {
                action(repository.forMenu(state.value.menu?.id))
            } catch (exception: MenuRequestException) {
                mutable.update { it.copy(error = exception.message ?: "操作失败，请重试。") }
            } finally {
                mutable.update { it.copy(busy = false) }
            }
        }
    }
}
