package com.menuapp.android.recognition

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.menuapp.android.menu.MenuRequestException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONException
import java.util.UUID

internal data class RecognitionUi(
    val session: String? = null, val job: RecognitionJob? = null, val review: RecognitionReview? = null,
    val editing: ReviewItem? = null, val form: ReviewForm? = null, val selected: Set<String> = emptySet(),
    val busy: Boolean = false, val error: String? = null, val feedback: String? = null, val duplicate: Boolean = false,
    val explicitSelection: Boolean = false, val savedMenuId: String? = null,
) {
    val bulkItems get() = review?.items.orEmpty().filter { it.bulkReady && it.id in selected }
}

internal class RecognitionViewModel(private val api: RecognitionApi?) : ViewModel() {
    val available get() = api != null
    private val state = MutableStateFlow(RecognitionUi())
    val ui = state.asStateFlow()
    private var pendingAddition: Pair<Int, String>? = null
    private var duplicateSave: Pair<List<ReviewItem>, Boolean>? = null
    private var firstSaveName: String? = null
    private val recentState = MutableStateFlow<List<RecentRecognition>>(emptyList())
    val recent = recentState.asStateFlow()

    fun refreshRecent() {
        val client = api ?: return
        viewModelScope.launch {
            try {
                recentState.value = client.recent()
            } catch (_: RecognitionIssue) {
                // Keep the last successful list. Local drafts can still be reopened via the intake history.
            }
        }
    }

    fun openRecent(task: RecentRecognition) {
        reset(task.session)
        request { client ->
            val job = client.status(task.id)
            state.update { it.copy(job = job) }
            if (job.menuDeleted || job.hasResults || job.status in setOf("failed", "partial", "succeeded")) setReview(client.review(job.id))
        }
    }

    fun close() {
        if (!state.value.busy) state.value = RecognitionUi()
    }

    fun open(session: String) {
        reset(session)
        refresh()
    }

    private fun reset(session: String) {
        pendingAddition = null
        duplicateSave = null
        firstSaveName = null
        state.value = RecognitionUi(session = session)
    }

    fun refresh() = request { client ->
        val session = state.value.session ?: return@request
        val job = state.value.job?.let { client.status(it.id) } ?: client.find(session) ?: client.start(session)
        state.update { it.copy(job = job) }
    }

    fun retry() = jobAction { client, job ->
        val current = client.status(job.id)
        val next = if (current.canRetry) client.retry(job.id) else current
        state.update { it.copy(job = next) }
    }

    fun cancel() = jobAction { client, job ->
        val canceled = client.cancel(job.id)
        state.update { it.copy(job = canceled) }
    }

    fun showReview() = jobAction { client, job -> setReview(client.review(job.id)) }

    fun addManual(page: Int) = jobAction { client, job ->
        val id = pendingAddition?.takeIf { it.first == page }?.second ?: UUID.randomUUID().toString()
        pendingAddition = page to id
        val review = client.addManual(job.id, id, page)
        val item = review.items.firstOrNull { it.id == id } ?: throw RecognitionIssue("未收到补录回执，请重试。")
        pendingAddition = null
        setReview(review)
        edit(item)
    }

    fun edit(item: ReviewItem) = state.update { it.copy(editing = item, form = item.form, error = null, feedback = null) }

    fun editForm(change: (ReviewForm) -> ReviewForm) =
        state.update { it.copy(form = it.form?.let(change), error = null) }

    fun change(action: String, item: ReviewItem? = state.value.editing) {
        val row = item ?: return
        val form = state.value.form.takeIf { state.value.editing?.id == row.id }
        jobAction { client, job ->
            val result = client.edit(job.id, row, action, form)
            setReview(result)
            state.update { it.copy(editing = null, form = null, feedback = if (action == "save") "校对草稿已保存" else "校对状态已更新") }
        }
    }

    fun attach(target: String, kind: String) = jobAction { client, job ->
        val row = state.value.editing ?: return@jobAction
        val form = state.value.form ?: return@jobAction
        val result = client.attach(job.id, row, target, kind, form.name, form.amount)
        setReview(result)
        val pending = result.items.firstOrNull { it.id == row.id }?.attachment?.pending == true
        val feedback = when {
            pending -> "已记录主菜，确认加价后可加入中央菜单的加料组"
            kind == "review" -> "已关联到主菜，请在主菜校对中核对加料"
            else -> "已加入中央主菜的加料组"
        }
        state.update { it.copy(editing = null, form = null, feedback = feedback) }
    }

    fun toggle(id: String) = state.update {
        it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id, explicitSelection = true)
    }

    fun selectAll(select: Boolean) = state.update {
        val ids = if (select) it.review?.items.orEmpty().filter { row -> row.bulkReady }.map { row -> row.id }.toSet() else emptySet()
        it.copy(selected = ids, explicitSelection = true)
    }

    fun confirm() = jobAction { client, job ->
        val selection = selected("draft").filter { it.reviewed }
        if (selection.isEmpty()) throw RecognitionIssue("请勾选已保存校对草稿的菜品。")
        setReview(client.confirm(job.id, selection))
        state.update { it.copy(feedback = "所选条目已确认") }
    }

    fun save(keepDuplicates: Boolean = false) = jobAction { client, job ->
        val (selection, bulk) = if (keepDuplicates) duplicateSave ?: (emptyList<ReviewItem>() to false)
            else selected("confirmed") to false
        if (selection.isEmpty()) throw RecognitionIssue("请勾选已确认的菜品。")
        persist(client, job, selection, keepDuplicates, bulk)
    }

    fun confirmAndSave(menuName: String? = null) = jobAction { client, job ->
        val selection = state.value.bulkItems
        if (selection.isEmpty()) throw RecognitionIssue("没有可以一键确认的菜品，请先核对待补字段。")
        firstSaveName = menuName
        persist(client, job, selection, keepDuplicates = false, bulk = true)
    }

    private suspend fun persist(client: RecognitionApi, job: RecognitionJob, selection: List<ReviewItem>,
        keepDuplicates: Boolean, bulk: Boolean) {
        duplicateSave = selection to bulk
        val receipt = client.save(job.id, selection, keepDuplicates, bulk, firstSaveName)
        duplicateSave = null
        firstSaveName = null
        state.update {
            it.copy(savedMenuId = receipt.menuId, job = job.copy(menuId = receipt.menuId),
                selected = emptySet(), explicitSelection = true, duplicate = false,
                feedback = "已保存 ${receipt.productIds.size} 道菜到中央菜单")
        }
        refreshRecent()
        setReview(client.review(job.id))
    }

    fun dismissDuplicate() {
        duplicateSave = null
        state.update { it.copy(duplicate = false) }
    }

    fun back() {
        if (state.value.busy) return
        state.update {
            when {
                it.editing != null -> it.copy(editing = null, form = null, error = null)
                it.review != null -> it.copy(review = null, selected = emptySet(), explicitSelection = false, error = null, feedback = null)
                else -> RecognitionUi()
            }
        }
    }

    private fun selected(status: String) = state.value.let { s ->
        s.review?.items.orEmpty().filter { it.id in s.selected && it.state == status }
    }

    private fun setReview(review: RecognitionReview) = state.update { old ->
        val stillAvailable = review.items.filter { it.bulkReady }.map { it.id }.toSet()
        old.copy(job = review.task, review = review, selected = old.selected.intersect(stillAvailable), error = null)
    }

    private fun jobAction(action: suspend (RecognitionApi, RecognitionJob) -> Unit) =
        request { client -> state.value.job?.let { action(client, it) } }

    private fun request(action: suspend (RecognitionApi) -> Unit) {
        if (state.value.busy || api == null) return
        state.update { it.copy(busy = true, error = null, duplicate = false) }
        viewModelScope.launch {
            try {
                action(api)
            } catch (e: RecognitionIssue) {
                state.update { it.copy(error = e.message, duplicate = e.code == "RECOGNITION_DUPLICATE") }
            } catch (e: MenuRequestException) {
                state.update { it.copy(error = e.message) }
            } catch (_: JSONException) {
                state.update { it.copy(error = "识别服务响应异常，请刷新。") }
            } finally {
                state.update { it.copy(busy = false) }
            }
        }
    }
}
