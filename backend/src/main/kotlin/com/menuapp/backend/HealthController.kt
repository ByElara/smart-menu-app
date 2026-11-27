package com.menuapp.backend

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.dao.DataAccessException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
class HealthController(
    private val jdbc: ObjectProvider<JdbcTemplate>,
    @Value("\${menu.version}") private val version: String,
) {
    @GetMapping("/health")
    fun health(): ResponseEntity<HealthResponse> {
        val database = jdbc.getIfAvailable()?.let { connection ->
            try {
                if (connection.queryForObject("SELECT 1", Int::class.javaObjectType) == 1) {
                    DatabaseStatus.UP
                } else {
                    DatabaseStatus.DOWN
                }
            } catch (exception: DataAccessException) {
                logger.warn("Database health probe failed ({})", exception.javaClass.simpleName)
                DatabaseStatus.DOWN
            }
        } ?: DatabaseStatus.UNCONFIGURED
        val status = when (database) {
            DatabaseStatus.UP -> HttpStatus.OK
            DatabaseStatus.DOWN, DatabaseStatus.UNCONFIGURED -> HttpStatus.SERVICE_UNAVAILABLE
        }
        return ResponseEntity.status(status).body(HealthResponse("UP", database, version))
    }

    private companion object {
        val logger = LoggerFactory.getLogger(HealthController::class.java)
    }
}

enum class DatabaseStatus { UP, DOWN, UNCONFIGURED }

data class HealthResponse(val status: String, val database: DatabaseStatus, val version: String)
