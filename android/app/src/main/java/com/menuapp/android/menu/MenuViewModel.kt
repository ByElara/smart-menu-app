package com.menuapp.android.menu

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal enum class MenuPage(val title: String) {
    Home("识别菜单"), Central("中央菜单"), Categories("分类管理"), Detail("菜品详情"),
    Edit("编辑菜品"), Rules("销售规则"), Sales("套餐与自选"), Platforms("平台适配"), Profile("我的"),
}

internal data class MenuUiState(
    val page: MenuPage = MenuPage.Home,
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
) {
    val dirty get() = editor != original
}

internal class MenuViewModel(private val repository: MenuRepository?, private val preferences: android.content.SharedPreferences) : ViewModel() {
    private val mutable = MutableStateFlow(MenuUiState())
    val state = mutable.asStateFlow()
    val isLocalPreview get() = repository != null

    fun page(page: MenuPage) {
        if (state.value.busy) return
        mutable.update {
            val current = if (page != MenuPage.Central) it.copy(assigningCategory = false,
                selectedProducts = emptySet(), targetCategory = null) else it
            current.copy(page = page, error = null, notice = null)
        }
        if (page == MenuPage.Central || page == MenuPage.Categories) refresh()
        if (page == MenuPage.Sales) request { api ->
            val components = api.components()
            mutable.update { it.copy(components = components) }
        }
    }

    fun refresh() = request { loadDirectory(state.value.menu?.id ?: preferences.getString("recent-menu", null)) }

    fun refreshMenuList() = request { api ->
        val menus = api.menus()
        mutable.update { it.copy(menus = menus) }
    }

    fun openMenu(id: String) = request {
        loadDirectory(id, openCentral = true)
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
                category = it.category?.takeIf { id -> !changed && menu?.categories?.any { cat -> cat.id == id } == true },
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

    fun createProduct() = edit(ProductForm(categoryId = state.value.category), MenuPage.Central)
    fun editProduct() = state.value.detail?.form?.let { edit(it, MenuPage.Detail) }

    private fun edit(form: ProductForm, from: MenuPage) {
        mutable.update { it.copy(page = MenuPage.Edit, editor = form, original = form, editorReturn = from, error = null, notice = null) }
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
            val detail = api.saveProduct(form, draft)
            mutable.update { it.copy(page = MenuPage.Central, detail = detail, editor = null, original = null,
                notice = if (detail.state == "active") "已保存菜品" else "已保存为待补充") }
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
            val form = current.editor?.let { if (current.page == MenuPage.Edit) it.copy(categoryId = saved.id) else it }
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
        mutable.update { it.copy(menu = results, category = it.category?.takeIf { id -> results.categories.any { cat -> cat.id == id } },
            selectedProducts = it.selectedProducts.intersect(available)) }
    }

    private fun request(action: suspend (MenuRepository) -> Unit) {
        if (state.value.busy) return
        if (repository == null) {
            mutable.update { it.copy(error = "中央菜单服务尚未配置。") }
            return
        }
        mutable.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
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
