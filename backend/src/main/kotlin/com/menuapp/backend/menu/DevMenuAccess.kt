package com.menuapp.backend.menu

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import jakarta.servlet.http.HttpServletRequest
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Profile
import org.springframework.core.env.Environment
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.net.InetAddress
import java.security.MessageDigest
import java.util.UUID

@Component
@Profile("local-menu & !prod & !production")
@ConditionalOnProperty(name = ["menu.database.enabled"], havingValue = "true")
internal class DevMenuAccess(environment: Environment, json: ObjectMapper, private val repo: MenuRepository) {
    private data class Session(val token: String, val actorId: UUID, val storeId: UUID, val menuId: UUID? = null)

    private val sessions: List<Session>

    init {
        require(isLoopback(environment.getRequiredProperty("server.address"))) {
            "The local-menu profile must bind to loopback."
        }
        val encoded = environment.getProperty("MENU_DEV_SESSIONS") ?: error("MENU_DEV_SESSIONS is required for local-menu.")
        sessions = try {
            json.readValue(encoded)
        } catch (_: Exception) {
            error("Invalid MENU_DEV_SESSIONS configuration.")
        }
        require(sessions.isNotEmpty() && sessions.all { it.token.length >= 32 && it.token.none(Char::isWhitespace) } &&
            sessions.map { it.token }.distinct().size == sessions.size) { "Local menu sessions require distinct opaque tokens." }
    }

    fun scope(request: HttpServletRequest, write: Boolean = false): MenuScope {
        val identity = identity(request, write)
        val raw = request.getParameter("menuId")
        val id = if (raw == null) identity.menuId ?: missing() else try {
            UUID.fromString(raw)
        } catch (_: IllegalArgumentException) {
            invalid("菜单 ID 无效。")
        }
        return identity.copy(menuId = id).also { repo.menu(it) }
    }

    fun identity(request: HttpServletRequest, write: Boolean = false): MenuScope {
        val token = request.getHeader("Authorization")?.takeIf { it.startsWith("Bearer ") }?.substring(7)
        if (!isLoopback(request.remoteAddr) || token.isNullOrBlank()) unauthorized()
        val session = sessions.firstOrNull { MessageDigest.isEqual(it.token.toByteArray(), token.toByteArray()) }
            ?: unauthorized()
        return repo.db.query("""
            SELECT t.merchant_id, t.id AS actor_id, t.role, s.id AS store_id
            FROM tenant_user t JOIN store s ON s.merchant_id=t.merchant_id
            WHERE t.id=:actor AND t.active AND s.id=:store
        """.trimIndent(), mapOf("actor" to session.actorId, "store" to session.storeId)) { rs, _ ->
            if (write && rs.getString("role") == "reader") {
                throw MenuProblem(HttpStatus.FORBIDDEN, "MENU_READ_ONLY", "当前身份没有编辑权限。")
            }
            MenuScope(rs.getObject("merchant_id", UUID::class.java), rs.getObject("store_id", UUID::class.java),
                session.menuId, rs.getObject("actor_id", UUID::class.java))
        }.singleOrNull() ?: unauthorized()
    }

    private fun unauthorized(): Nothing =
        throw MenuProblem(HttpStatus.UNAUTHORIZED, "LOCAL_MENU_SESSION_REQUIRED", "本地开发连接未就绪。")

    private fun isLoopback(address: String): Boolean = address in setOf("127.0.0.1", "localhost", "::1", "0:0:0:0:0:0:0:1",
        "::ffff:127.0.0.1") && InetAddress.getByName(address).isLoopbackAddress
}
