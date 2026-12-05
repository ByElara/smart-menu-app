package com.menuapp.android.menu

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun Editor(form: ProductForm, menu: MenuSummary?, vm: MenuViewModel, photos: List<ProductPhoto>,
    components: List<ComponentChoice>, addCategory: () -> Unit) {
    val categories = menu?.categories.orEmpty()
    val combo = form.sales.combo
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Panel {
                val product = form.id
                if (menu != null && product != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ProductImage(vm, menu.id, product, photos.firstOrNull()?.id, Modifier.size(56.dp))
                    TextButton(onClick = { vm.openPhotos(product) }, modifier = Modifier.testTag("editor-photos")) {
                        Text(if (photos.isEmpty()) "添加商品图片" else "管理主图和附图")
                    }
                } else Text("保存商品后可添加图片", style = MaterialTheme.typography.bodySmall)
                Field(if (combo == null) "菜品名称" else "套餐名称", form.name, { name -> vm.updateEditor {
                    val current = it.sales.combo
                    it.copy(name = name, sales = if (current != null && (current.name.isBlank() || current.name == it.name))
                        it.sales.copy(combo = current.copy(name = name)) else it.sales)
                } }, "product-name")
                if (combo != null && form.mode == "fixed") {
                    Field("套餐参考价（元，可留空）", form.price,
                        { price -> vm.updateEditor { it.copy(price = price) } }, "fixed-price", KeyboardType.Decimal)
                }
            }
        }
        if (combo != null) item { IncludedDishes(form, combo, components, vm) }
        item {
            Panel {
                Text(if (combo == null) "菜品分类" else "套餐分类", fontWeight = FontWeight.Bold)
                if (form.categoryIds.isEmpty()) Text("未分类", style = MaterialTheme.typography.bodySmall)
                categories.forEach { category ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(category.id in form.categoryIds, onCheckedChange = { selected ->
                            vm.updateEditor {
                                it.copy(categoryIds = if (selected) it.categoryIds + category.id else it.categoryIds - category.id)
                            }
                        }, modifier = Modifier.testTag("product-category-${category.id}"))
                        Text(category.name)
                    }
                }
                TextButton(onClick = addCategory) { Text("＋新增分类") }
                Mode(form.mode, vm::changeMode)
                if (form.mode == "fixed") {
                    Field("销售单位", form.unit, { unit -> vm.updateEditor { it.copy(unit = unit) } }, "fixed-unit")
                    if (combo == null) Field("参考价格（元，可留空）", form.price,
                        { price -> vm.updateEditor { it.copy(price = price) } }, "fixed-price", KeyboardType.Decimal)
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().clickable { vm.page(MenuPage.Rules) }.padding(vertical = 12.dp).testTag("open-rules"),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("规格与参考价格", fontWeight = FontWeight.Bold)
                        Text(saleMode(form.mode), style = MaterialTheme.typography.bodySmall)
                    }
                    Text("›", style = MaterialTheme.typography.titleLarge)
                }
                if (combo == null) HorizontalDivider()
                if (combo == null) Row(Modifier.fillMaxWidth().clickable { vm.page(MenuPage.Sales) }.padding(vertical = 12.dp).testTag("open-sales"),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("自选与加料", fontWeight = FontWeight.Bold)
                    }
                    Text("›", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        item {
            Panel {
                Field("原料", form.ingredients, { value -> vm.updateEditor { it.copy(ingredients = value) } },
                    "product-ingredients", singleLine = false)
                Field("商品分量（如 500 mL、9 英寸）", form.productPortion,
                    { value -> vm.updateEditor { it.copy(productPortion = value) } }, "product-portion")
                Field("商品描述与备注（选填）", form.description, { description -> vm.updateEditor { it.copy(description = description) } },
                    "product-description", singleLine = false)
            }
        }
        item { Panel { Text("保存菜品只修改中央菜单，不会自动上架。") } }
    }
}

@Composable
internal fun Rules(form: ProductForm, vm: MenuViewModel) {
    val units = listOf("份", "个", "碗", "串", "盒", "例", "套", "斤", "克", "公斤")
    LazyColumn(Modifier.testTag("rules-scroll"), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Panel {
                Mode(form.mode, vm::changeMode)
                if (form.mode == "fixed") {
                    Field("参考售价（元）", form.price, { price -> vm.updateEditor { it.copy(price = price) } },
                        "rule-fixed-price", KeyboardType.Decimal)
                    Choice("售卖单位", form.unit, units.map { it to it }, "rule-fixed-unit") { unit ->
                        vm.updateEditor { it.copy(unit = unit) }
                    }
                }
            }
        }
        if (form.mode == "measured") item { MeasuredEditor(form, vm) }
        if (form.mode == "variant") {
            itemsIndexed(form.skus) { index, sku ->
                Panel {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("规格 ${index + 1}", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        TextButton(onClick = { vm.removeSku(index) }) { Text("删除") }
                    }
                    Field("规格名称", sku.name, { value -> vm.changeSku(index) { it.copy(name = value) } }, "sku-name-$index")
                    Field("参考价格（元）", sku.price, { value -> vm.changeSku(index) { it.copy(price = value) } },
                        "sku-price-$index", KeyboardType.Decimal)
                    Choice("售卖单位", sku.unit, units.map { it to it }, "sku-unit-$index") { value ->
                        vm.changeSku(index) { it.copy(unit = value) }
                    }

                }
            }
            item {
                OutlinedButton(onClick = { vm.updateEditor { it.copy(skus = it.skus + SkuForm()) } },
                    enabled = form.skus.size < 60, modifier = Modifier.fillMaxWidth().testTag("add-sku")) {
                    Text("＋添加规格")
                }
            }
        }
    }
}

@Composable
private fun Mode(mode: String, change: (String) -> Unit) =
    Choice("基础计价方式", saleMode(mode), listOf("fixed" to "固定价", "variant" to "多规格"), "sale-mode", change)

@Composable
internal fun Choice(label: String, selected: String, options: List<Pair<String, String>>, tag: String, change: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().testTag(tag)) {
                Text(selected.ifBlank { "请选择" }, Modifier.weight(1f))
                Text("⌄")
            }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (key, value) ->
                    DropdownMenuItem(onClick = { expanded = false; change(key) }, text = { Text(value) })
                }
            }
        }
    }
}

@Composable
internal fun Field(
    label: String,
    value: String,
    change: (String) -> Unit,
    tag: String,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
) {
    OutlinedTextField(value, change, modifier = Modifier.fillMaxWidth().testTag(tag), label = { Text(label) },
        singleLine = singleLine, minLines = if (singleLine) 1 else 2,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard))
}
