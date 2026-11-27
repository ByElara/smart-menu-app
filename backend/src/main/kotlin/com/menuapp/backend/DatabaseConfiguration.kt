package com.menuapp.backend

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = ["menu.database.enabled"], havingValue = "true")
class DatabaseConfiguration {
    @Bean(destroyMethod = "close")
    fun dataSource(environment: Environment): HikariDataSource {
        val config = HikariConfig().apply {
            jdbcUrl = requiredSetting(environment, "MENU_DB_URL")
            username = requiredSetting(environment, "MENU_DB_USER")
            password = requiredSetting(environment, "MENU_DB_PASSWORD")
            connectionTimeout = 2_000
            maximumPoolSize = 4
        }
        return HikariDataSource(config)
    }

    private fun requiredSetting(environment: Environment, name: String): String =
        environment.getProperty(name)?.takeIf { it.isNotBlank() }
            ?: error("Required setting is missing: $name")
}
