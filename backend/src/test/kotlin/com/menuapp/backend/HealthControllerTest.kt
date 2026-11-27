package com.menuapp.backend

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get

@SpringBootTest(properties = ["menu.database.enabled=false"])
@AutoConfigureMockMvc
class HealthControllerTest(@Autowired private val mvc: MockMvc) {
    @Test
    fun reportsDegradedHealthWhenDatabaseIsAbsent() {
        mvc.get("/health").andExpect {
            status { isServiceUnavailable() }
            jsonPath("$.status") { value("UP") }
            jsonPath("$.database") { value("UNCONFIGURED") }
            jsonPath("$.version") { value("0.1.0") }
        }
    }
}
