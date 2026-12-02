package com.menuapp.backend.menu

import jakarta.servlet.http.HttpServletRequest
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.*
import java.util.UUID

@RestController
@RequestMapping("/api/v1/menu")
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.database.enabled"], havingValue = "true")
internal class MenuController(private val service: MenuService, private val access: DevMenuAccess) {
    @GetMapping
    fun overview(
        request: HttpServletRequest,
        @RequestParam(required = false) categoryId: UUID?,
        @RequestParam(defaultValue = "") q: String,
        @RequestParam(defaultValue = "false") includeArchived: Boolean,
    ) = service.overview(access.scope(request), categoryId, q, includeArchived)

    @GetMapping("/categories")
    fun categories(request: HttpServletRequest, @RequestParam(defaultValue = "false") includeArchived: Boolean) =
        service.categories(access.scope(request), includeArchived)

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    fun addCategory(request: HttpServletRequest, @RequestBody body: CategoryInput) =
        service.saveCategory(access.scope(request, write = true), null, body)

    @PutMapping("/categories/{id}")
    fun editCategory(request: HttpServletRequest, @PathVariable id: UUID, @RequestBody body: CategoryInput) =
        service.saveCategory(access.scope(request, write = true), id, body)

    @PostMapping("/categories/{id}/archive")
    fun archiveCategory(request: HttpServletRequest, @PathVariable id: UUID, @RequestBody body: ArchiveInput) =
        service.archiveCategory(access.scope(request, write = true), id, body)

    @PostMapping("/categories/{id}/products")
    fun addProductsToCategory(request: HttpServletRequest, @PathVariable id: UUID, @RequestBody body: CategoryProductsInput) =
        service.addProductsToCategory(access.scope(request, write = true), id, body)

    @GetMapping("/products/components")
    fun components(request: HttpServletRequest) = mapOf("products" to service.components(access.scope(request)))

    @GetMapping("/products/{id}")
    fun detail(request: HttpServletRequest, @PathVariable id: UUID) =
        service.detail(access.scope(request), id)

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    fun addProduct(request: HttpServletRequest, @RequestBody body: ProductInput) =
        service.saveProduct(access.scope(request, write = true), null, body)

    @PutMapping("/products/{id}")
    fun editProduct(request: HttpServletRequest, @PathVariable id: UUID, @RequestBody body: ProductInput) =
        service.saveProduct(access.scope(request, write = true), id, body)

    @PostMapping("/products/{id}/archive")
    fun archiveProduct(request: HttpServletRequest, @PathVariable id: UUID, @RequestBody body: ArchiveInput) =
        service.archiveProduct(access.scope(request, write = true), id, body)

    @GetMapping("/products/{id}/price-candidates")
    fun candidates(request: HttpServletRequest, @PathVariable id: UUID) =
        service.candidates(access.scope(request), id)
}
