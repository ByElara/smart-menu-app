package com.menuapp.backend.recognition

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Profile
import org.springframework.core.io.Resource
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.UUID

internal data class OcrIdentity(val name: String, val version: String, val kind: String)
internal data class OcrImage(val assetId: UUID, val sha256: String, val mime: String,
    val width: Int, val height: Int, val orientation: Int, val original: Resource)
internal data class OcrRequest(
    val taskId: UUID, val pageId: UUID, val pageNumber: Int, val attemptId: UUID, val attemptNumber: Int,
    val image: OcrImage,
)
internal data class OcrPoint(val x: Double, val y: Double)
@JsonIgnoreProperties(ignoreUnknown = true)
internal data class OcrRegion(val text: String, val polygon: List<OcrPoint>, val confidence: Double? = null,
    val readingOrder: Int? = null, val previewPolygon: List<OcrPoint>? = null)
internal data class OcrReply(val requestId: String?, val rawPayload: String, val regions: List<OcrRegion>,
    val layout: JsonNode? = null)
internal class OcrFailure(val code: String, val retryable: Boolean, val requestId: String? = null,
    val rawPayload: String? = null) : RuntimeException(code)

/** Providers supply normalized polygons in original-image coordinates and honor the deadline. */
internal interface OcrProvider {
    val identity: OcrIdentity
    fun recognize(request: OcrRequest, timeout: Duration): OcrReply
}

@Component
@Profile("local-menu & ocr-fixtures & !prod & !production")
internal class FixtureOcrProvider(
    @Value("\${MENU_OCR_FIXTURE_FILE}") file: String,
    private val json: ObjectMapper,
) : OcrProvider {
    override val identity = OcrIdentity("manual-coordinate-fixtures", "1", "fixture")
    private val fixtures = Files.newInputStream(Path.of(file)).use { json.readTree(it) }

    override fun recognize(request: OcrRequest, timeout: Duration): OcrReply {
        val fixture = fixtures.path(request.image.sha256)
        if (fixture.isMissingNode) throw OcrFailure("FIXTURE_NOT_FOUND", false)
        val raw = fixture.toString()
        val traceId = "fixture-${request.attemptId}"
        if (fixture.path("retryOnce").asBoolean() && request.attemptNumber == 1) {
            throw OcrFailure("FIXTURE_TIMEOUT", true, traceId)
        }
        val regions = fixture.path("regions").map { json.treeToValue(it, OcrRegion::class.java) }
        return OcrReply(traceId, raw, regions, fixture.get("layout"))
    }
}
