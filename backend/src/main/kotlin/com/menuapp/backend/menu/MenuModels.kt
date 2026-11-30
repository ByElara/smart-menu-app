package com.menuapp.backend.menu

import org.springframework.http.HttpStatus
import java.math.BigDecimal
import java.util.UUID

internal data class MenuScope(val merchantId: UUID, val storeId: UUID, val menuId: UUID, val actorId: UUID) {
    val parameters get() = mapOf("merchant" to merchantId, "store" to storeId, "menu" to menuId, "actor" to actorId)
}

data class CategoryInput(val name: String, val sortOrder: Int? = null, val expectedVersion: Long? = null)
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
)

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
