package com.menuapp.backend.recognition

import com.menuapp.backend.imageimport.ImportObjectStore
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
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
    private val tasks: RecognitionTasks, private val objects: ImportObjectStore) {
    private val logger = LoggerFactory.getLogger(javaClass)
    private val pool = Executors.newSingleThreadExecutor { action -> Thread(action, "menu-ocr").apply { isDaemon = true } }
    private val capacity = Semaphore(1)
    private val deadline = Duration.ofSeconds(30)

    @Scheduled(fixedDelay = 750)
    fun runOnce() {
        val provider = providers.ifAvailable ?: return
        if (!capacity.tryAcquire()) return
        val work = try {
            tasks.claim(provider.identity)
        } catch (_: Exception) {
            logger.warn("Recognition queue claim did not complete")
            null
        }
        if (work == null) {
            capacity.release()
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
            tasks.complete(work, output, failure)
        } catch (_: Exception) {
            logger.warn("Recognition page result could not be finalized for {}", work.page)
            try {
                tasks.complete(work, output, OcrFailure("RESULT_PERSISTENCE_FAILED", true))
            } catch (_: Exception) {
                logger.warn("Recognition page lease will expire for {}", work.page)
            }
        }
    }

    private fun validate(reply: OcrReply) {
        if (reply.rawPayload.length > 2_000_000 || (reply.layout?.toString()?.length ?: 0) > 500_000 ||
            reply.regions.size > 2000 || reply.regions.any { region -> region.text.length > 2000 ||
                !validPolygon(region.polygon) || region.previewPolygon?.let { !validPolygon(it) } == true ||
                region.confidence?.let { it !in 0.0..1.0 } == true }) {
            throw OcrFailure("OCR_RESPONSE_LIMIT_OR_GEOMETRY", false, reply.requestId, reply.rawPayload)
        }
    }

    private fun validPolygon(points: List<OcrPoint>) = points.size in 3..64 &&
        points.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 }

    @PreDestroy
    fun stop() { pool.shutdownNow() }
}
