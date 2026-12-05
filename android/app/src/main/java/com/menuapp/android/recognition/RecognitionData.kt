package com.menuapp.android.recognition

import com.menuapp.android.menu.ComponentChoice

internal data class RecognitionPage(
    val number: Int, val state: String, val retryable: Boolean, val error: String?,
    val semanticProvider: String? = null, val semanticStatus: String? = null,
)
internal data class RecognitionJob(
    val id: String, val status: String, val providerKind: String?, val pages: List<RecognitionPage>,
    val providerName: String? = null, val menuId: String? = null, val menuName: String? = null,
    val createsMenu: Boolean = false, val menuDeleted: Boolean = false,
) {
    val waiting get() = status == "waiting_provider"
    val running get() = !menuDeleted && status in setOf("queued","processing")
    val hasResults get() = pages.any { it.state == "succeeded" }
    val canRetry get() = waiting || pages.any { it.state == "failed" && it.retryable }
}

internal data class CandidatePrice(
    val id: String, val raw: String, val amount: Long?, val unit: String?, val role: String, val spec: String?,
    val reason: String, val confidence: Double?,
)
internal data class ReviewSkuForm(
    val name: String = "", val unit: String = "份", val amount: String = "", val candidateId: String? = null,
    val confirmed: Boolean = false,
)
internal data class ReviewComponentForm(
    val productId: String? = null, val quantity: String = "", val extra: String = "", val skuId: String? = null,
)
internal data class ReviewRelation(val kind: String, val raw: String, val regions: List<String>,
    val target: String? = null, val targetKind: String? = null, val targetName: String? = null, val pending: Boolean = false)
internal data class UnassignedSpan(val page: Int, val raw: String, val region: String)
internal data class ReviewOptionForm(val name: String = "", val extra: String = "", val sourceItemId: String? = null)
internal data class ReviewOptionGroupForm(
    val name: String = "", val min: String = "0", val max: String = "1",
    val options: List<ReviewOptionForm> = emptyList(), val generatedForAddOns: Boolean = false,
)
internal data class ReviewForm(
    val name: String = "", val categoryId: String? = null, val mode: String = "fixed", val unit: String = "",
    val amount: String = "", val candidateId: String? = null, val skus: List<ReviewSkuForm> = emptyList(),
    val draftOnly: Boolean = false, val portionContent: String = "", val portionQuantity: String = "",
    val portionUnit: String = "",
    val salesUnit: String = "", val combo: List<ReviewComponentForm> = emptyList(),
    val optionGroups: List<ReviewOptionGroupForm> = emptyList(),
    val ingredients: String = "", val productPortion: String = "", val description: String = "",
)
internal data class ReviewItem(
    val id: String, val version: Long, val state: String, val rawName: String, val categoryHint: String?,
    val hint: String, val reasons: List<String>, val number: Int, val resourceId: String, val prices: List<CandidatePrice>,
    val form: ReviewForm, val reviewed: Boolean, val sourceText: List<String>, val relations: List<ReviewRelation> = emptyList(),
    val bulkReady: Boolean = false,
) {
    val attachment get() = relations.firstOrNull { it.kind == "add_on_target" }
}
internal data class RecognitionReview(val task: RecognitionJob, val items: List<ReviewItem>, val categories: Map<String,String>,
    val componentProducts: List<ComponentChoice> = emptyList(), val attachmentProducts: Map<String, String> = emptyMap(),
    val unassigned: List<UnassignedSpan> = emptyList())

internal data class RecentRecognition(val id: String, val session: String, val menuName: String?, val status: String,
    val candidates: Int, val createdAt: String, val menuDeleted: Boolean = false)
internal data class RecognitionSave(val menuId: String, val productIds: List<String>)

internal interface RecognitionApi {
    suspend fun recent(): List<RecentRecognition>
    suspend fun find(session: String): RecognitionJob?
    suspend fun start(session: String): RecognitionJob
    suspend fun status(id: String): RecognitionJob
    suspend fun retry(id: String): RecognitionJob
    suspend fun cancel(id: String): RecognitionJob
    suspend fun review(id: String): RecognitionReview
    suspend fun addManual(task: String, id: String, page: Int): RecognitionReview
    suspend fun edit(task: String, item: ReviewItem, action: String, form: ReviewForm?): RecognitionReview
    suspend fun attach(task: String, item: ReviewItem, target: String, kind: String, name: String, extra: String): RecognitionReview
    suspend fun confirm(task: String, items: List<ReviewItem>): RecognitionReview
    suspend fun save(task: String, items: List<ReviewItem>, keepDuplicates: Boolean, confirmAndSave: Boolean = false, menuName: String? = null): RecognitionSave
}

internal class RecognitionIssue(message: String, val code: String? = null) : Exception(message)
