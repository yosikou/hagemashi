package com.yosikou.hagemashi

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException
import java.net.URL
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

class ConnectionRetryTest {
    private val expired = """{"error":{"code":"token_expired"}}"""
    private val models = """{"models":[{"slug":"model","display_name":"Model","visibility":"list"}]}"""
    private val refreshed = """{"token_type":"Bearer","access_token":"fresh","refresh_token":"rotated","expires_in":3600}"""
    private val completion = """{"type":"response.completed","response":{"status":"completed","output":[{"content":[{"type":"output_text","text":"ok"}]}]}}"""

    private class MemoryVault : CredentialStorage {
        private var data = JSONObject().put("host", "test").put("session", JSONObject()
            .put("client", "client").put("subject", "subject").put("scope", SCOPES)
            .put("access", "old").put("refresh", "original").put("expires", Long.MAX_VALUE))

        override fun read() = JSONObject(data.toString())
        override fun write(value: JSONObject) { data = JSONObject(value.toString()) }
        override fun eraseUnrecoverable() { data = JSONObject() }
    }

    private data class Reply(
        val url: String,
        val body: String,
        val status: Int = 200,
        val bearer: String? = null,
        val beforeStatus: () -> Unit = {}
    )

    private class FakeConnection(private val reply: Reply) : HttpsURLConnection(URL(reply.url)) {
        val written = ByteArrayOutputStream()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getCipherSuite() = "synthetic"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
        override fun getResponseCode(): Int {
            assertEquals(reply.bearer?.let { "Bearer $it" }, getRequestProperty("Authorization"))
            reply.beforeStatus()
            return reply.status
        }
        override fun getContentType() =
            if (reply.url.endsWith("/responses") && reply.status == 200) "text/event-stream" else "application/json"
        override fun getOutputStream() = written
        override fun getInputStream() = reply.body.byteInputStream()
        override fun getErrorStream() = reply.body.byteInputStream()
    }

    private class Scenario(vararg replies: Reply, onOpen: (Int, Scenario) -> Unit = { _, _ -> }) {
        val vault = MemoryVault()
        val connections = mutableListOf<FakeConnection>()
        var settings = consentDecision(AppSettings(personas = emptyList()), true)
        private val http = Http { url ->
            assertTrue(AiExecution.lock.isHeldByCurrentThread)
            val index = connections.size
            val reply = replies.getOrNull(index) ?: error("Unexpected HTTP request")
            assertEquals(reply.url, url.toString())
            if (reply.url == TOKEN_ENDPOINT) assertEquals(0L, vault.read().getJSONObject("session").getLong("expires"))
            onOpen(index, this)
            FakeConnection(reply).also(connections::add)
        }
        val repository = ConnectionRepository(vault, http, DataSending(GenerationSendGate(Any()) { settings }))
        fun generate() = repository.generate("model", "instructions", "input", Operation())
        fun assertRefreshedSession() {
            val session = vault.read().getJSONObject("session")
            assertEquals("fresh", session.getString("access"))
            assertEquals("rotated", session.getString("refresh"))
            assertTrue(session.getLong("expires") > System.currentTimeMillis() / 1000)
            assertEquals(3, connections.size)
        }
    }

    @Test fun expiredModelsRequestRefreshesOnceAndRetriesWithTheNewToken() {
        val scenario = Scenario(
            Reply("$RESOURCE/models", expired, 401, "old"),
            Reply(TOKEN_ENDPOINT, refreshed),
            Reply("$RESOURCE/models", models, bearer = "fresh")
        )
        assertEquals(listOf(Model("model", "Model")), scenario.repository.models(Operation()))
        assertEquals(3, scenario.connections.size)
        assertTrue(scenario.connections[1].written.toString("UTF-8").contains("refresh_token=original"))
        assertEquals("rotated", scenario.vault.read().getJSONObject("session").getString("refresh"))
    }

    @Test fun generationRetriesOnlyOnceAfterAnExplicitAuthenticationRejection() {
        val scenario = Scenario(
            Reply("$RESOURCE/models", models, bearer = "old"),
            Reply("$RESOURCE/responses", expired, 401, "old"),
            Reply(TOKEN_ENDPOINT, refreshed),
            Reply("$RESOURCE/models", models, bearer = "fresh"),
            Reply("$RESOURCE/responses", "data: $completion\n\n", bearer = "fresh")
        )
        assertEquals("ok", scenario.generate())
        assertEquals(5, scenario.connections.size)
        assertArrayEquals(scenario.connections[1].written.toByteArray(), scenario.connections[4].written.toByteArray())
    }

    @Test fun secondAuthenticationRejectionClearsTheSession() {
        val scenario = Scenario(
            Reply("$RESOURCE/models", expired, 401, "old"),
            Reply(TOKEN_ENDPOINT, refreshed),
            Reply("$RESOURCE/models", expired, 401, "fresh")
        )
        assertEquals(Failure.EXPIRED, assertThrows(Problem::class.java) { scenario.repository.models(Operation()) }.kind)
        assertFalse(scenario.vault.read().has("session"))
        assertEquals(3, scenario.connections.size)
    }

    @Test fun invalidGrantFromTheTokenEndpointClearsTheSession() {
        val scenario = Scenario(
            Reply("$RESOURCE/models", expired, 401, "old"),
            Reply(TOKEN_ENDPOINT, """{"error":"invalid_grant"}""", 400)
        )
        assertEquals(Failure.EXPIRED, assertThrows(Problem::class.java) { scenario.repository.models(Operation()) }.kind)
        assertFalse(scenario.vault.read().has("session"))
        assertEquals(2, scenario.connections.size)
    }

    @Test fun invalidGrantFromTheResourceEndpointIsNotATokenEndpointFailure() {
        val scenario = Scenario(Reply("$RESOURCE/models", """{"error":"invalid_grant"}""", 400, "old"))
        assertEquals(Failure.PROTOCOL, assertThrows(Problem::class.java) { scenario.repository.models(Operation()) }.kind)
        assertEquals("original", scenario.vault.read().getJSONObject("session").getString("refresh"))
    }

    @Test fun expiredTokenInAnAcceptedStreamDoesNotReplayTheBodyOrEraseTheRefreshToken() {
        val scenario = Scenario(
            Reply("$RESOURCE/models", models, bearer = "old"),
            Reply("$RESOURCE/responses", """data: {"type":"error","code":"token_expired"}""" + "\n\n", bearer = "old")
        )
        val problem = assertThrows(Problem::class.java) { scenario.generate() }
        assertEquals(Failure.PERMISSION, problem.kind)
        assertEquals("token_expired", problem.code)
        val session = scenario.vault.read().getJSONObject("session")
        assertEquals(0L, session.getLong("expires"))
        assertEquals("original", session.getString("refresh"))
        assertEquals(2, scenario.connections.size)
    }

    @Test fun theConsentGateRunsAgainBeforeTheRetriedBodyIsWritten() {
        val scenario = Scenario(
            Reply("$RESOURCE/models", models, bearer = "old"),
            Reply("$RESOURCE/responses", expired, 401, "old"),
            Reply(TOKEN_ENDPOINT, refreshed),
            Reply("$RESOURCE/models", models, bearer = "fresh"),
            Reply("$RESOURCE/responses", "data: $completion\n\n", bearer = "fresh"),
            onOpen = { index, active ->
                if (index == 4) active.settings = consentDecision(active.settings, false)
            }
        )
        assertEquals(Failure.CONSENT, assertThrows(Problem::class.java) { scenario.generate() }.kind)
        assertEquals(0, scenario.connections.last().written.size())
        assertEquals("rotated", scenario.vault.read().getJSONObject("session").getString("refresh"))
    }

    @Test fun retryServerFailureKeepsTheRefreshedSession() {
        val scenario = Scenario(
            Reply("$RESOURCE/models", expired, 401, "old"),
            Reply(TOKEN_ENDPOINT, refreshed),
            Reply("$RESOURCE/models", "{}", 500, "fresh")
        )
        assertEquals(Failure.SERVER, assertThrows(Problem::class.java) { scenario.repository.models(Operation()) }.kind)
        scenario.assertRefreshedSession()
    }

    @Test fun retryTimeoutKeepsTheRefreshedSession() {
        val scenario = Scenario(
            Reply("$RESOURCE/models", expired, 401, "old"),
            Reply(TOKEN_ENDPOINT, refreshed),
            Reply("$RESOURCE/models", "{}", bearer = "fresh") { throw SocketTimeoutException() }
        )
        assertEquals(Failure.TIMEOUT, assertThrows(Problem::class.java) { scenario.repository.models(Operation()) }.kind)
        scenario.assertRefreshedSession()
    }

    @Test fun retryDeadlineAfterReceiving401KeepsTheRefreshedSession() {
        val operation = Operation()
        val scenario = Scenario(
            Reply("$RESOURCE/models", expired, 401, "old"),
            Reply(TOKEN_ENDPOINT, refreshed),
            Reply("$RESOURCE/models", "{}", 401, "fresh") { operation.limitDuration(0) }
        )
        val error = assertThrows(Problem::class.java) { scenario.repository.models(operation) }
        assertEquals(401, error.status)
        assertEquals(Failure.TIMEOUT, error.kind)
        scenario.assertRefreshedSession()
    }

    @Test fun retryRateLimitKeepsTheRefreshedSession() {
        val scenario = Scenario(
            Reply("$RESOURCE/models", expired, 401, "old"),
            Reply(TOKEN_ENDPOINT, refreshed),
            Reply("$RESOURCE/models", "{}", 429, "fresh")
        )
        assertEquals(Failure.LIMIT, assertThrows(Problem::class.java) { scenario.repository.models(Operation()) }.kind)
        scenario.assertRefreshedSession()
    }

    @Test fun retryHttp401WithoutErrorCodeClearsTheSession() {
        val scenario = Scenario(
            Reply("$RESOURCE/models", expired, 401, "old"),
            Reply(TOKEN_ENDPOINT, refreshed),
            Reply("$RESOURCE/models", "{}", 401, "fresh")
        )
        assertEquals(Failure.EXPIRED, assertThrows(Problem::class.java) { scenario.repository.models(Operation()) }.kind)
        assertFalse(scenario.vault.read().has("session"))
        assertEquals(3, scenario.connections.size)
    }

    @Test fun temporaryFailureRefreshingAtTheTokenEndpointKeepsTheRefreshToken() {
        val scenario = Scenario(
            Reply("$RESOURCE/models", expired, 401, "old"),
            Reply(TOKEN_ENDPOINT, "{}", 503)
        )
        assertEquals(Failure.SERVER, assertThrows(Problem::class.java) { scenario.repository.models(Operation()) }.kind)
        assertEquals("original", scenario.vault.read().getJSONObject("session").getString("refresh"))
    }
}
