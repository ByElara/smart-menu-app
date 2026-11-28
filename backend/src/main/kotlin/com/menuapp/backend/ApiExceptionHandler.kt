package com.menuapp.backend

import com.menuapp.backend.menu.MenuProblem

import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

@RestControllerAdvice
class ApiExceptionHandler : ResponseEntityExceptionHandler() {
    @ExceptionHandler(MenuProblem::class)
    fun menuError(exception: MenuProblem): ResponseEntity<Map<String, String>> =
        ResponseEntity.status(exception.status)
            .body(mapOf("code" to exception.code, "message" to exception.message))

    @ExceptionHandler(Exception::class)
    fun unexpectedError(exception: Exception, request: HttpServletRequest): ResponseEntity<Map<String, String>> {
        log.warn("Unhandled API error (method={}, type={})", request.method, exception.javaClass.simpleName)
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(mapOf("code" to "INTERNAL_ERROR"))
    }

    private companion object {
        val log = LoggerFactory.getLogger(ApiExceptionHandler::class.java)
    }
}
