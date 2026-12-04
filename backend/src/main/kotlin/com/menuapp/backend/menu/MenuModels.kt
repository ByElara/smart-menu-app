package com.menuapp.backend.menu

import org.springframework.http.HttpStatus
import java.math.BigDecimal
import java.util.UUID

internal data class MenuScope(val merchantId: UUID, val storeId: UUID, val menuId: UUID?, val actorId: UUID) {
    val parameters get() = mapOf("merchant" to merchantId, "store" to storeId, "menu" to menuId, "actor" to actorId)
}

data class CategoryInput(val name: String, val sortOrder: Int? = null, val expectedVersion: Long? = null)
data class CategoryProductsInput(val productIds: List<UUID>)
data class ArchiveInput(val expectedVersion: Long, val acknowledgeOnSale: Boolean = false)
data class SkuInput(
    val id: UUID? = null,
    val name: String? = null,
    val billingUnit: String? = null,
    val amountMinor: Long? = null,
    val active: Boolean = true,
)
data class ProductInput(
    val name: String,
    val categoryId: UUID? = null,
    val description: String? = null,
    val mode: String = "fixed",
    val billingUnit: String? = null,
    val amountMinor: Long? = null,
    val skus: List<SkuInput> = emptyList(),
    val saveAsDraft: Boolean = false,
    val expectedVersion: Long? = null,
    val measured: MeasuredInput? = null,
    val structure: SalesStructureInput? = null,
    val details: ProductDetailsInput? = null,
    val categoryIds: List<UUID>? = null,
    val currentOnly: Boolean = false,
)

data class ProductDetailsInput(val ingredients: String? = null, val portion: String? = null)

internal fun productDetails(input: ProductDetailsInput): ProductDetailsInput {
    val ingredients = input.ingredients?.trim()?.takeIf(String::isNotEmpty)
    val portion = input.portion?.trim()?.takeIf(String::isNotEmpty)
    if (ingredients.orEmpty().length > 1000 || portion.orEmpty().length > 160) {
        invalid("原料最多 1000 个字符，商品分量最多 160 个字符。")
    }
    return ProductDetailsInput(ingredients, portion)
}

data class MeasuredInput(
    val quantity: BigDecimal? = null, val quantityUnit: String? = null,
    val salesUnit: String? = null, val priceMinor: Long? = null, val confirmed: Boolean = false,
)

data class SalesStructureInput(val combo: ComboInput? = null, val optionGroups: List<OptionGroupInput> = emptyList())
data class ComboInput(val name: String? = null, val items: List<ComboItemInput> = emptyList(),
    val groups: List<ComboGroupInput>? = null)
data class ComboGroupInput(val id: UUID? = null, val key: String, val name: String,
    val kind: String, val minSelect: Int, val maxSelect: Int)
data class ComboItemInput(
    val id: UUID? = null, val key: String? = null, val productId: UUID? = null, val skuId: UUID? = null,
    val quantity: BigDecimal? = null, val extraMinor: Long? = null, val replacesKey: String? = null,
    val groupKey: String? = null, val defaultSelected: Boolean = false,
)
data class OptionGroupInput(
    val id: UUID? = null, val name: String? = null, val required: Boolean = false,
    val minSelect: Int? = null, val maxSelect: Int? = null, val items: List<OptionInput> = emptyList(),
)
data class OptionInput(val id: UUID? = null, val name: String? = null, val extraMinor: Long? = null, val active: Boolean = true, val defaultSelected: Boolean = false)

internal fun validateQuantity(value: BigDecimal?, label: String) {
    value?.stripTrailingZeros()?.let {
        if (it.signum() <= 0 || it.scale() > 6 || it.precision() - it.scale() > 12) invalid("$label 须大于零，最多六位小数。")
    }
}

internal data class RecognitionCandidateInput(
    val priceRegionId: UUID,
    val nameRegionId: UUID?,
    val rawText: String,
    val amountMinor: Long?,
    val billingUnit: String?,
    val confidence: BigDecimal?,
)

internal data class RecognizedOrigin(val taskId: UUID, val regionId: UUID?, val portion: ConfirmedPortion? = null)
internal data class ConfirmedPortion(val quantity: BigDecimal, val unit: String)

class MenuProblem(val status: HttpStatus, val code: String, override val message: String) : RuntimeException(message)

internal fun invalid(message: String): Nothing = throw MenuProblem(HttpStatus.BAD_REQUEST, "INVALID_MENU_INPUT", message)
internal fun missing(): Nothing = throw MenuProblem(HttpStatus.NOT_FOUND, "MENU_RECORD_NOT_FOUND", "未找到该记录。")
internal fun conflict(code: String, message: String): Nothing = throw MenuProblem(HttpStatus.CONFLICT, code, message)

internal fun requireVersion(actual: Long, expected: Long?) {
    if (expected == null || expected < 1) invalid("请提供修改前的版本。")
    if (actual != expected) conflict("MENU_VERSION_CONFLICT", "记录已更新，请刷新后再操作。")
}

internal object CentralPriceRules {
    private const val MAX_AMOUNT = 9_007_199_254_740_991L

    fun validate(amount: Long?) {
        if (amount != null && amount !in 0..MAX_AMOUNT) invalid("金额必须为有效的非负整数分。")
    }

    fun known(amount: Long?, unit: String?) = amount != null && !unit.isNullOrBlank()

    fun publicationIssues(state: String, hasConfirmedPrice: Boolean): List<String> = buildList {
        if (state != "active") add("PRODUCT_NOT_ACTIVE")
        if (!hasConfirmedPrice) add("CONFIRMED_PRICE_REQUIRED")
    }
}
