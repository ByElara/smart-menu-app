package com.menuapp.backend.recognition

import com.menuapp.backend.imageimport.ImportObjectStore
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.recognition.enabled", "menu.import.enabled", "menu.database.enabled"], havingValue = "true")
internal class RecognitionWorker(private val providers: ObjectProvider<OcrProvider>,
    private val tasks: RecognitionTasks, private val objects: ImportObjectStore, private val semantic: RecognitionSemantic,
    @Value("\${MENU_OCR_TIMEOUT_SECONDS:30}") ocrTimeoutSeconds: Long) {
    private val logger = LoggerFactory.getLogger(javaClass)
    private val pool = Executors.newSingleThreadExecutor { action -> Thread(action, "menu-ocr").apply { isDaemon = true } }
    private val capacity = Semaphore(1)
    private val deadline = Duration.ofSeconds(ocrTimeoutSeconds.coerceIn(10, 180))

    @Scheduled(fixedDelay = 750)
    fun runOnce() {
        val provider = providers.ifAvailable ?: return
        if (!capacity.tryAcquire()) return
        val work = try {
            tasks.claim(provider.identity, maxOf(Duration.ofSeconds(90), deadline.plusSeconds(15)))
        } catch (_: Exception) {
            logger.warn("Recognition queue claim did not complete")
            null
        }
        if (work == null) {
            capacity.release()
            return
        }
        val interrupted = try {
            tasks.interruptedSemantic(work)
        } catch (_: Exception) {
            capacity.release()
            logger.warn("Could not check saved semantic work for page {}", work.page)
            return
        }
        if (interrupted != null) {
            capacity.release()
            val anchored = tasks.replayPriceAnchoredOutput(work, interrupted)
            finishSemantic(work, interrupted, SemanticResult("fallback", SemanticCall(error = "SEMANTIC_INTERRUPTED"),
                output = anchored))
            return
        }
        var output: OcrReply? = null
        var failure: OcrFailure? = null
        val request = pool.submit<OcrReply> {
            try {
                if (!objects.available(work.key, work.size)) throw OcrFailure("ORIGINAL_UNAVAILABLE", true)
                provider.recognize(work.request, deadline).also(::validate)
            } finally {
                capacity.release()
            }
        }
        try {
            output = request.get(deadline.toMillis(), TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            request.cancel(true)
            failure = OcrFailure("OCR_TIMEOUT", true)
        } catch (error: ExecutionException) {
            failure = error.cause as? OcrFailure ?: OcrFailure("OCR_PROVIDER_ERROR", true)
        } catch (_: InterruptedException) {
            request.cancel(true)
            Thread.currentThread().interrupt()
            return
        }
        try {
            if (output == null || failure != null) {
                tasks.complete(work, output, failure)
                return
            }
            val route = semantic.route(work, provider.identity)
            val priceAnchored = output.layout?.path("priceAnchoredRows")?.asBoolean() == true
            val denseAttempt = output.layout?.has("originalRegionCount") == true
            if ((priceAnchored || denseAttempt) && (!semantic.canEnrichAnchored(route) ||
                    MenuPairing.pairPriceAnchoredRows(output.regions, output.layout) == null)) {
                tasks.complete(work, output, null)
                return
            }
            val page = tasks.prepareSemantic(work, output, route, semantic.leaseSeconds(route)) ?: return
            val anchored = MenuPairing.denseOutput(page.regions, output.layout)
            val canSend = { tasks.canSendSemantic(work) }
            val result = try {
                if (anchored != null) semantic.enrichAnchored(anchored, canSend) else semantic.run(work, page, route, canSend)
            } catch (_: Exception) {
                SemanticResult("fallback", SemanticCall(error = "SEMANTIC_PROCESSING_ERROR"), output = anchored)
            }
            finishSemantic(work, page, result)
        } catch (_: Exception) {
            logger.warn("Recognition page result could not be finalized for {}", work.page)
            try {
                tasks.complete(work, output, OcrFailure("RESULT_PERSISTENCE_FAILED", true))
            } catch (_: Exception) {
                logger.warn("Recognition page lease will expire for {}", work.page)
            }
        }
    }

    private fun finishSemantic(work: RecognitionPageWork, page: SemanticPage, result: SemanticResult) {
        try {
            tasks.finishSemantic(work, page, result)
        } catch (_: Exception) {
            // An expired lease will reuse the persisted OCR regions and run rules without issuing another paid request.
            logger.warn("Semantic candidates could not be finalized for page {}", work.page)
        }
    }

    private fun validate(reply: OcrReply) {
        if (reply.rawPayload.length > 2_000_000 || (reply.layout?.toString()?.length ?: 0) > 500_000 ||
            reply.regions.size > 2000 || reply.regions.any { region -> region.text.length > 2000 ||
                !validPolygon(region.polygon) || region.previewPolygon?.let { !validPolygon(it) } == true ||
                region.confidence?.let { it !in 0.0..1.0 } == true }) {
            throw OcrFailure("OCR_RESPONSE_LIMIT_OR_GEOMETRY", false, reply.requestId, reply.rawPayload)
        }
        if (reply.layout?.path("priceAnchoredRows")?.asBoolean() == true &&
            !reply.layout.has("denseRows") && !reply.layout.has("originalRegionCount") &&
            MenuPairing.pairPriceAnchoredRows(reply.regions) == null) {
            throw OcrFailure("OCR_PRICE_ANCHORED_ROWS_INVALID", false, reply.requestId, reply.rawPayload)
        }
    }

    private fun validPolygon(points: List<OcrPoint>) = points.size in 3..64 &&
        points.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 }

    @PreDestroy
    fun stop() { pool.shutdownNow() }
}
