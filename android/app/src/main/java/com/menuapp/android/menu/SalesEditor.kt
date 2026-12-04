package com.menuapp.android.menu

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun MeasuredEditor(form: ProductForm, vm: MenuViewModel) {
    val value = form.measured
    fun update(change: (MeasuredForm) -> MeasuredForm) =
        vm.updateEditor { it.copy(measured = change(it.measured).copy(confirmed = false)) }

    Panel {
        Text("原始计价", fontWeight = FontWeight.Bold)
        Field("原始参考价格（元）", form.price, { price ->
            vm.updateEditor { it.copy(price = price, measured = it.measured.copy(confirmed = false)) }
        }, "measured-source-price", KeyboardType.Decimal)
        Field("原始计价单位（如斤）", form.unit, { unit ->
            vm.updateEditor { it.copy(unit = unit, measured = it.measured.copy(confirmed = false)) }
        }, "measured-source-unit")
        Choice("常用原始单位", form.unit, listOf("斤", "公斤", "克", "两", "份").map { it to it }, "measured-units") { unit ->
            vm.updateEditor { it.copy(unit = unit, measured = it.measured.copy(confirmed = false)) }
        }
        HorizontalDivider()
        Text("线上每售卖单位", fontWeight = FontWeight.Bold)
        Field("线上售卖单位（如份）", value.salesUnit, { unit -> update { it.copy(salesUnit = unit) } }, "measured-sales-unit")
        Field("每单位数量", value.quantity, { quantity -> update { it.copy(quantity = quantity) } },
            "measured-quantity", KeyboardType.Decimal)
        Field("数量单位（如克）", value.quantityUnit, { unit -> update { it.copy(quantityUnit = unit) } }, "measured-quantity-unit")
        Field("线上每单位售价（元）", value.price, { price -> update { it.copy(price = price) } },
            "measured-price", KeyboardType.Decimal)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(value.confirmed, { confirm -> vm.updateEditor { it.copy(measured = it.measured.copy(confirmed = confirm)) } },
                modifier = Modifier.testTag("measured-confirm"),
                enabled = listOf(form.price, form.unit, value.quantity, value.quantityUnit, value.salesUnit, value.price).all { it.isNotBlank() })
            Text("我已核对线上份量和售价")
        }
        Text("线上售价由商家填写。资料未齐时可保存草稿。", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun IncludedDishes(form: ProductForm, combo: ComboForm, components: List<ComponentChoice>, vm: MenuViewModel) {
    val fixedGroups = combo.groups.filter { it.kind == "fixed" }
    val included = combo.items.filter { part ->
        part.replacesKey == null && (part.groupKey == null || fixedGroups.any { it.key == part.groupKey })
    }
    val choices = components.filter { it.id != form.id }
    fun update(change: (ComboForm) -> ComboForm) = vm.updateEditor { current ->
        current.copy(sales = current.sales.copy(combo = current.sales.combo?.let(change)))
    }

    Panel {
        Text("套餐包含", fontWeight = FontWeight.Bold)
        included.forEach { part ->
            val dish = choices.firstOrNull { it.id == part.productId }
            fun changePart(change: (ComboPartForm) -> ComboPartForm) = update { value ->
                value.copy(items = value.items.map { if (it.key == part.key) change(it) else it })
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dish?.name ?: part.productName.ifBlank { "未选择菜品" }, Modifier.weight(1f))
                if (combo.items.none { it.replacesKey == part.key }) {
                    TextButton(onClick = { update { value -> value.copy(items = value.items.filterNot { it.key == part.key }) } }) {
                        Text("移除")
                    }
                }
            }
            if (dish != null && dish.skus.isNotEmpty()) {
                Choice("规格", dish.skus.firstOrNull { it.first == part.skuId }?.second ?: "不限规格",
                    listOf("" to "不限规格") + dish.skus, "included-sku-${part.key}") { id ->
                    changePart { it.copy(skuId = id.ifBlank { null }, skuName = dish.skus.firstOrNull { sku -> sku.first == id }?.second.orEmpty(),
                        available = true) }
                }
            }
            if (!part.available) Text("这道菜或规格当前不可用。", color = MaterialTheme.colorScheme.error)
            Field("数量", part.quantity, { quantity -> changePart { it.copy(quantity = quantity) } },
                "included-quantity-${part.key}", KeyboardType.Decimal)
        }
        if (choices.isNotEmpty() && combo.items.size < 30) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { expanded = true }, modifier = Modifier.testTag("select-included-dish")) {
                    Text("＋添加菜品")
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    choices.forEach { dish ->
                        DropdownMenuItem(text = { Text(dish.name) }, onClick = {
                            expanded = false
                            update { value ->
                                val fixed = value.groups.firstOrNull { it.kind == "fixed" }
                                    ?: ComboGroupForm(name = "套餐包含").takeIf { value.groups.isNotEmpty() }
                                val groups = if (fixed != null && fixed !in value.groups) value.groups + fixed else value.groups
                                val part = ComboPartForm(productId = dish.id, productName = dish.name, groupKey = fixed?.key)
                                value.copy(items = value.items + part, groups = groups)
                            }
                        })
                    }
                }
            }
        } else if (choices.isEmpty()) {
            Text("可加入本菜单中已启用的菜品。", style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = { vm.page(MenuPage.Sales) }, modifier = Modifier.testTag("open-sales")) {
            Text("让顾客选或加料")
        }
    }
}

@Composable
internal fun SalesEditor(form: ProductForm, components: List<ComponentChoice>, vm: MenuViewModel) {
    val sales = form.sales
    fun change(transform: (SalesForm) -> SalesForm) = vm.updateEditor { it.copy(sales = transform(it.sales)) }
    fun combo(transform: (ComboForm) -> ComboForm) = change { state -> state.copy(combo = state.combo?.let(transform)) }
    fun group(index: Int, transform: (OptionGroupForm) -> OptionGroupForm) = change { state ->
        state.copy(options = state.options.mapIndexed { i, item -> if (i == index) transform(item) else item })
    }

    LazyColumn(Modifier.testTag("sales-scroll"), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val bundle = sales.combo
        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("套餐内容", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    if (bundle != null) TextButton(onClick = { change { it.copy(combo = null) } },
                        modifier = Modifier.testTag("remove-combo")) { Text("移除套餐") }
                }
                if (bundle == null) {
                    Button(onClick = { change { it.copy(combo = ComboForm(name = form.name, groups = listOf(ComboGroupForm(name = "套餐包含")))) } },
                        modifier = Modifier.testTag("add-combo")) { Text("设置套餐") }
                } else {
                    Field("套餐名称", bundle.name, { name -> combo { it.copy(name = name) } }, "combo-name")
                    if (bundle.items.isEmpty()) Text("至少添加一道菜品或一个供顾客选择的项目。")
                    bundle.groups.forEachIndexed { index, entry ->
                        fun update(transform: (ComboGroupForm) -> ComboGroupForm) = combo { current ->
                            current.copy(groups = current.groups.map { if (it.key == entry.key) transform(it) else it })
                        }
                        Field(if (entry.kind == "fixed") "包含项名称" else "顾客看到的选项标题", entry.name, { name -> update { it.copy(name = name) } }, "combo-group-name-$index")
                        Choice("点餐方式", if (entry.kind == "fixed") "每份套餐都包含" else "由顾客选择",
                            listOf("fixed" to "每份套餐都包含", "optional" to "由顾客选择"), "combo-group-type-$index") { kind ->
                            update { it.copy(kind = kind) }
                        }
                        if (entry.kind == "optional") {
                            Field("最少选择", entry.min, { min -> update { it.copy(min = min) } }, "combo-min-$index", KeyboardType.Number)
                            Field("最多选择", entry.max, { max -> update { it.copy(max = max) } }, "combo-max-$index", KeyboardType.Number)
                        }
                        if (bundle.groups.size > 1 && bundle.items.none { it.groupKey == entry.key }) {
                            TextButton(onClick = { combo { it.copy(groups = it.groups - entry) } }) { Text("删除空项目") }
                        }
                    }
                    OutlinedButton(enabled = bundle.groups.size < 10, onClick = {
                        combo {
                            if (it.groups.isNotEmpty()) it.copy(groups = it.groups + ComboGroupForm(name = "", kind = "optional"))
                            else {
                                val legacy = ComboGroupForm(name = "套餐包含")
                                it.copy(groups = listOf(legacy, ComboGroupForm(kind = "optional")),
                                    items = it.items.map { part -> part.copy(groupKey = legacy.key) })
                            }
                        }
                    }, modifier = Modifier.testTag("add-combo-group")) { Text("＋让顾客选") }
                }
            }
        }
        if (bundle != null) {
            itemsIndexed(bundle.items, key = { _, part -> part.key }) { index, part ->
                fun partChange(transform: (ComboPartForm) -> ComboPartForm) = combo { state ->
                    state.copy(items = state.items.map { if (it.key == part.key) transform(it) else it })
                }
                val choices = components.filter { it.id != form.id }
                val selected = choices.firstOrNull { it.id == part.productId }
                val baseParts = bundle.items.filter { it.key != part.key && it.replacesKey == null && it.groupKey == part.groupKey }
                val hasReplacements = bundle.items.any { it.replacesKey == part.key }
                fun name(item: ComboPartForm) = choices.firstOrNull { it.id == item.productId }?.name
                    ?: item.productName.ifBlank { "未选择菜品" }
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (part.replacesKey != null) "可替换菜品" else if (bundle.groups.any { it.key == part.groupKey && it.kind == "optional" }) "顾客可选菜品" else "套餐包含的菜品", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        if (!hasReplacements) TextButton(onClick = {
                            combo { state -> state.copy(items = state.items.filterNot { it.key == part.key }) }
                        }, modifier = Modifier.testTag("remove-part-$index")) { Text("删除") }
                    }
                    if (hasReplacements) Text("如需删除基础项，请先移除或调整关联替换项。", style = MaterialTheme.typography.bodySmall)
                    Choice("中央菜品", name(part), choices.map { it.id to it.name }, "part-product-$index") { id ->
                        partChange { it.copy(productId = id, productName = choices.first { choice -> choice.id == id }.name,
                            skuId = null, skuName = "", available = true) }
                    }
                    if (choices.isEmpty()) Text("可选范围为本店已启用的非套餐菜品。", style = MaterialTheme.typography.bodySmall)
                    if (!part.available) Text("原菜品或规格已不可选，请替换后再确认。", color = MaterialTheme.colorScheme.error)
                    if (!selected?.skus.isNullOrEmpty() || part.skuId != null) {
                        val skus = selected?.skus.orEmpty()
                        Choice("组成规格", skus.firstOrNull { it.first == part.skuId }?.second
                            ?: part.skuName.ifBlank { "不指定规格" }, listOf("" to "不指定规格") + skus, "part-sku-$index") { id ->
                            partChange { it.copy(skuId = id.ifBlank { null }, skuName = skus.firstOrNull { sku -> sku.first == id }?.second.orEmpty(),
                                available = selected != null) }
                        }
                    }
                    if (bundle.groups.isNotEmpty()) {
                        Choice("放到哪个项目", bundle.groups.firstOrNull { it.key == part.groupKey }?.name.orEmpty(),
                            bundle.groups.map { it.key to it.name }, "part-group-$index") { key ->
                            if (!hasReplacements) partChange { it.copy(groupKey = key, replacesKey = null) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(part.defaultSelected, { selected -> partChange { it.copy(defaultSelected = selected) } })
                            Text("默认选中")
                        }
                    }
                    Field("组成数量", part.quantity, { value -> partChange { it.copy(quantity = value) } },
                        "part-quantity-$index", KeyboardType.Decimal)
                    Field("组成加价（元）", part.extra, { value -> partChange { it.copy(extra = value) } },
                        "part-extra-$index", KeyboardType.Decimal)
                    if (!hasReplacements && baseParts.isNotEmpty()) {
                        Choice("替换关系", baseParts.firstOrNull { it.key == part.replacesKey }?.let { "替换 · " + name(it) } ?: "基础组成",
                            listOf("" to "基础组成") + baseParts.map { it.key to "替换 · " + name(it) }, "part-replaces-$index") { key ->
                            partChange { it.copy(replacesKey = key.ifBlank { null }) }
                        }
                    }
                }
            }
            item {
                OutlinedButton(onClick = { combo { it.copy(items = it.items + ComboPartForm(groupKey = it.groups.firstOrNull()?.key)) } },
                    enabled = bundle.items.size < 30, modifier = Modifier.testTag("add-part")) { Text("＋添加菜品或选项") }
            }
        }
        item {
            Panel {
                Text("自选与加料", fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { change { it.copy(options = it.options + OptionGroupForm()) } },
                    enabled = sales.options.size < 10, modifier = Modifier.testTag("add-option-group")) { Text("＋添加选项组") }
            }
        }
        itemsIndexed(sales.options) { index, optionGroup ->
            OptionGroupEditor(optionGroup, index, { transform -> group(index, transform) }, {
                change { it.copy(options = it.options.filterIndexed { i, _ -> i != index }) }
            })
        }
    }
}

@Composable
private fun OptionGroupEditor(
    group: OptionGroupForm, index: Int, change: ((OptionGroupForm) -> OptionGroupForm) -> Unit, remove: () -> Unit,
) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("选项组", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            TextButton(onClick = remove, modifier = Modifier.testTag("remove-group-$index")) { Text("删除组") }
        }
        Field("选项组名称", group.name, { name -> change { it.copy(name = name) } }, "group-name-$index")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("必选", Modifier.weight(1f))
            Switch(group.required, { required -> change {
                it.copy(required = required, min = if (required && (it.min.toIntOrNull() ?: 0) < 1) "1" else it.min)
            } }, modifier = Modifier.testTag("group-required-$index"))
        }
        Field("最少选择数量", group.min, { min -> change { it.copy(min = min) } }, "group-min-$index", KeyboardType.Number)
        Field("最多选择数量", group.max, { max -> change { it.copy(max = max) } }, "group-max-$index", KeyboardType.Number)
        Text("启用选项 " + group.items.count { it.active } + " 项，最多选择数量不能超过启用项数。", style = MaterialTheme.typography.bodySmall)
        group.items.forEachIndexed { position, item ->
            fun itemChange(transform: (OptionForm) -> OptionForm) = change { state ->
                state.copy(items = state.items.mapIndexed { i, row -> if (i == position) transform(row) else row })
            }
            val key = "$index-$position"
            HorizontalDivider()
            Field("选项名称", item.name, { name -> itemChange { it.copy(name = name) } }, "option-name-$key")
            Field("选项加价（元）", item.extra, { extra -> itemChange { it.copy(extra = extra) } },
                "option-extra-$key", KeyboardType.Decimal)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(item.defaultSelected, { value -> itemChange { it.copy(defaultSelected = value, active = true) } })
                Text("默认选中", Modifier.weight(1f))
                TextButton(onClick = { change {
                    it.copy(items = it.items.filterIndexed { i, _ -> i != position })
                } }, modifier = Modifier.testTag("remove-option-$key")) { Text("删除") }
            }
        }
        OutlinedButton(onClick = { change { it.copy(items = it.items + OptionForm()) } },
            enabled = group.items.size < 30, modifier = Modifier.testTag("add-option-$index")) { Text("＋添加选项") }
    }
}
