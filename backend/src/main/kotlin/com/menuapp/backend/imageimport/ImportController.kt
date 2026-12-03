package com.menuapp.backend.imageimport

import com.menuapp.backend.menu.DevMenuAccess
import jakarta.servlet.http.HttpServletRequest
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.core.io.Resource
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.util.UUID

@RestController
@RequestMapping("/api/v1/imports")
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.import.enabled", "menu.database.enabled"], havingValue = "true")
internal class ImportController(private val service: ImportService, private val access: DevMenuAccess) {
    @PutMapping("/{session}")
    fun register(request: HttpServletRequest, @PathVariable session: UUID, @RequestBody manifest: ImportManifest) =
        service.register(access.identity(request, write = true), session, manifest)

    @GetMapping("/{session}")
    fun status(request: HttpServletRequest, @PathVariable session: UUID) =
        service.status(access.identity(request), session)

    @PutMapping("/{session}/pages/{resource}", consumes = [MediaType.APPLICATION_OCTET_STREAM_VALUE])
    fun upload(request: HttpServletRequest, @PathVariable session: UUID, @PathVariable resource: UUID,
        @RequestHeader("X-Content-SHA256") hash: String): ImportPageState {
        val scope = access.identity(request, write = true)
        return request.inputStream.use { service.upload(scope, session, resource, hash, it) }
    }

    @GetMapping("/{session}/pages/{resource}/image")
    fun image(request: HttpServletRequest, @PathVariable session: UUID, @PathVariable resource: UUID): ResponseEntity<Resource> {
        val (mime, file) = service.image(access.identity(request), session, resource)
        return ResponseEntity.ok().header("Cache-Control", "private, no-store").contentType(MediaType.parseMediaType(mime)).body(file)
    }

    @DeleteMapping("/{session}")
    fun cancel(request: HttpServletRequest, @PathVariable session: UUID): ResponseEntity<Void> {
        service.cancel(access.identity(request, write = true), session)
        return ResponseEntity.noContent().build()
    }
}
