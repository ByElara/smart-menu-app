package com.menuapp.backend.recognition

import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Profile
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.stereotype.Component
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration

@Component
@Profile("local-menu & ocr-paddle & !prod & !production")
internal class PaddleOcrProvider(
    @Value("\${MENU_PADDLE_OCR_PORT:18081}") port: Int,
    @Value("\${MENU_PADDLE_OCR_MODEL:medium}") model: String,
    environment: Environment,
    private val json: ObjectMapper,
) : OcrProvider {
    init {
        require(!environment.acceptsProfiles(Profiles.of("ocr-fixtures"))) {
            "Select either ocr-paddle or ocr-fixtures for this backend instance."
        }
        require(port in 1..65535 && model in setOf("medium", "small")) { "Invalid local PaddleOCR configuration." }
    }

    private val modelName = "PP-OCRv6_$model"
    override val identity = OcrIdentity("paddleocr-local", "$modelName/PaddleOCR-3.7.0/PaddlePaddle-3.2.0", "actual")
    private val endpoint = URI.create("http://127.0.0.1:$port/ocr")
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
        .version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NEVER).build()

    override fun recognize(request: OcrRequest, timeout: Duration): OcrReply {
        val image = request.image
        val trace = request.attemptId.toString()
        val response = try {
            val body = HttpRequest.BodyPublishers.fromPublisher(
                HttpRequest.BodyPublishers.ofInputStream { image.original.inputStream }, image.original.contentLength(),
            )
            val call = HttpRequest.newBuilder(endpoint).timeout(timeout)
                .header("Content-Type", image.mime)
                .header("X-Task-Id", request.taskId.toString()).header("X-Page-Id", request.pageId.toString())
                .header("X-Attempt-Id", trace).header("X-Asset-Id", image.assetId.toString())
                .header("X-Page-Number", request.pageNumber.toString()).header("X-Image-SHA256", image.sha256)
                .header("X-Image-Width", image.width.toString()).header("X-Image-Height", image.height.toString())
                .header("X-Image-Orientation", image.orientation.toString()).POST(body).build()
            client.send(call, HttpResponse.BodyHandlers.ofString())
        } catch (_: HttpTimeoutException) {
            throw OcrFailure("LOCAL_OCR_TIMEOUT", true, trace)
        } catch (_: IOException) {
            throw OcrFailure("LOCAL_OCR_UNAVAILABLE", true, trace)
        }
        val raw = response.body()
        if (response.statusCode() != 200) {
            val failure = when (response.statusCode()) {
                422 -> OcrFailure("LOCAL_OCR_INVALID_ORIGINAL", false, trace, raw)
                else -> OcrFailure("LOCAL_OCR_SERVICE_FAILED", true, trace, raw)
            }
            throw failure
        }
        if (raw.length > 2_000_000) throw OcrFailure("LOCAL_OCR_RESPONSE_TOO_LARGE", false, trace)
        try {
            val result = json.readTree(raw)
            val source = result.path("source")
            val layout = result.path("layout")
            if (result.path("requestId").asText() != trace || source.path("assetId").asText() != image.assetId.toString() ||
                source.path("taskId").asText() != request.taskId.toString() ||
                source.path("pageId").asText() != request.pageId.toString() ||
                source.path("pageNumber").asInt() != request.pageNumber || source.path("sha256").asText() != image.sha256 ||
                source.path("width").asInt() != image.width || source.path("height").asInt() != image.height ||
                source.path("orientation").asInt() != image.orientation || !result.path("regions").isArray) {
                throw OcrFailure("LOCAL_OCR_RESPONSE_MISMATCH", false, trace, raw)
            }
            if (layout.path("model").asText() != modelName || layout.path("device").asText() != "cpu" ||
                layout.path("paddleocr").asText() != "3.7.0" || layout.path("paddlepaddle").asText() != "3.2.0") {
                throw OcrFailure("LOCAL_OCR_MODEL_MISMATCH", false, trace, raw)
            }
            val regions = result.path("regions").map { json.treeToValue(it, OcrRegion::class.java) }
            return OcrReply(trace, raw, regions, layout)
        } catch (_: JsonProcessingException) {
            throw OcrFailure("LOCAL_OCR_RESPONSE_INVALID", false, trace, raw)
        }
    }
}
