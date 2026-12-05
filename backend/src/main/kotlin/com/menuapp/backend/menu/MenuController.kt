package com.menuapp.backend.menu

import jakarta.servlet.http.HttpServletRequest
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.*
import java.util.UUID

@RestController
@RequestMapping("/api/v1")
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.database.enabled"], havingValue = "true")
internal class MenuController(private val service: MenuService, private val access: DevMenuAccess) {
    @GetMapping("/menus")
    fun menus(request: HttpServletRequest) = mapOf("menus" to service.menus(access.identity(request)))

    data class CopyInput(val name: String? = null)

    @PostMapping("/menus/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    fun copyMenu(request: HttpServletRequest, @PathVariable id: UUID, @RequestBody(required = false) body: CopyInput?) =
        mapOf("id" to service.copyMenu(access.identity(request, write = true), id, body?.name))

    @DeleteMapping("/menus/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteMenu(request: HttpServletRequest, @PathVariable id: UUID) =
        service.deleteMenu(access.identity(request, write = true), id)

    @GetMapping("/menu")
    fun overview(
        request: HttpServletRequest,
        @RequestParam(required = false) categoryId: UUID?,
        @RequestParam(defaultValue = "") q: String,
        @RequestParam(defaultValue = "false") includeArchived: Boolean,
    ) = service.overview(access.scope(request), categoryId, q, includeArchived)

    @GetMapping("/menu/categories")
    fun categories(request: HttpServletRequest, @RequestParam(defaultValue = "false") includeArchived: Boolean) =
        service.categories(access.scope(request), includeArchived)

    @PostMapping("/menu/categories")
    @ResponseStatus(HttpStatus.CREATED)
    fun addCategory(request: HttpServletRequest, @RequestBody body: CategoryInput) =
        service.saveCategory(access.scope(request, write = true), null, body)

    @PutMapping("/menu/categories/{id}")
    fun editCategory(request: HttpServletRequest, @PathVariable id: UUID, @RequestBody body: CategoryInput) =
        service.saveCategory(access.scope(request, write = true), id, body)

    @PostMapping("/menu/categories/{id}/archive")
    fun archiveCategory(request: HttpServletRequest, @PathVariable id: UUID, @RequestBody body: ArchiveInput) =
        service.archiveCategory(access.scope(request, write = true), id, body)

    @PostMapping("/menu/categories/{id}/products")
    fun addProductsToCategory(request: HttpServletRequest, @PathVariable id: UUID, @RequestBody body: CategoryProductsInput) =
        service.addProductsToCategory(access.scope(request, write = true), id, body)

    @GetMapping("/menu/products/components")
    fun components(request: HttpServletRequest) = mapOf("products" to service.components(access.scope(request)))

    @GetMapping("/menu/products/{id}")
    fun detail(request: HttpServletRequest, @PathVariable id: UUID) =
        service.detail(access.scope(request), id)

    @PostMapping("/menu/products")
    @ResponseStatus(HttpStatus.CREATED)
    fun addProduct(request: HttpServletRequest, @RequestBody body: ProductInput) =
        service.saveProduct(access.scope(request, write = true), null, body)

    @PutMapping("/menu/products/{id}")
    fun editProduct(request: HttpServletRequest, @PathVariable id: UUID, @RequestBody body: ProductInput) =
        service.saveProduct(access.scope(request, write = true), id, body)

    @PostMapping("/menu/products/{id}/archive")
    fun archiveProduct(request: HttpServletRequest, @PathVariable id: UUID, @RequestBody body: ArchiveInput) =
        service.archiveProduct(access.scope(request, write = true), id, body)

    @GetMapping("/menu/products/{id}/price-candidates")
    fun candidates(request: HttpServletRequest, @PathVariable id: UUID) =
        service.candidates(access.scope(request), id)
}
