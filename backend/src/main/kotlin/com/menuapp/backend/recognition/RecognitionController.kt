package com.menuapp.backend.recognition

import com.menuapp.backend.menu.DevMenuAccess
import jakarta.servlet.http.HttpServletRequest
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.*
import java.util.UUID

@RestController
@RequestMapping("/api/v1/recognition")
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.recognition.enabled", "menu.import.enabled", "menu.database.enabled"], havingValue = "true")
internal class RecognitionController(private val tasks: RecognitionTasks, private val review: RecognitionReview,
    private val access: DevMenuAccess) {
    @PutMapping("/imports/{session}")
    fun create(request: HttpServletRequest, @PathVariable session: UUID) =
        tasks.create(access.identity(request, write = true), session)

    @GetMapping("/imports/{session}")
    fun byImport(request: HttpServletRequest, @PathVariable session: UUID) =
        tasks.byImport(access.identity(request), session)

    @GetMapping("/tasks")
    fun recent(request: HttpServletRequest) = mapOf("tasks" to tasks.recent(access.identity(request)))

    @GetMapping("/{task}")
    fun status(request: HttpServletRequest, @PathVariable task: UUID) =
        tasks.task(access.identity(request), task)

    @PostMapping("/{task}/retry")
    fun retry(request: HttpServletRequest, @PathVariable task: UUID) =
        tasks.retry(access.identity(request, write = true), task)

    @PostMapping("/{task}/cancel")
    fun cancel(request: HttpServletRequest, @PathVariable task: UUID) =
        tasks.cancel(access.identity(request, write = true), task)

    @GetMapping("/{task}/review")
    fun review(request: HttpServletRequest, @PathVariable task: UUID) =
        review.list(access.identity(request), task)

    @PostMapping("/{task}/review/manual")
    fun addManual(request: HttpServletRequest, @PathVariable task: UUID, @RequestBody body: ManualReviewDraft) =
        review.addManual(access.identity(request, write = true), task, body)

    @PutMapping("/{task}/review/{item}")
    fun edit(request: HttpServletRequest, @PathVariable task: UUID, @PathVariable item: UUID,
        @RequestBody body: ReviewAction) = review.change(access.identity(request, write = true), task, item, body)

    @PostMapping("/{task}/review/{item}/add-on")
    fun attachAddOn(request: HttpServletRequest, @PathVariable task: UUID, @PathVariable item: UUID,
        @RequestBody body: ReviewAddOn) = review.attachAddOn(access.identity(request, write = true), task, item, body)

    @PostMapping("/{task}/save")
    fun save(request: HttpServletRequest, @PathVariable task: UUID, @RequestBody body: ReviewBatch) =
        review.save(access.identity(request, write = true), task, body)

    @PostMapping("/{task}/confirm")
    fun confirm(request: HttpServletRequest, @PathVariable task: UUID, @RequestBody body: ReviewBatch) =
        review.confirm(access.identity(request, write = true), task, body)
}
