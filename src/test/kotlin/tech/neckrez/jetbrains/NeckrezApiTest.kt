package tech.neckrez.jetbrains

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpHeaders
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.util.Optional
import java.util.concurrent.Flow
import javax.net.ssl.SSLSession

private class FakeResponse(
    private val req: HttpRequest,
    private val code: Int,
    private val text: String,
    private val hdrs: Map<String, List<String>> = emptyMap(),
) : HttpResponse<String> {
    override fun statusCode() = code
    override fun request() = req
    override fun previousResponse(): Optional<HttpResponse<String>> = Optional.empty()
    override fun headers(): HttpHeaders = HttpHeaders.of(hdrs) { _, _ -> true }
    override fun body() = text
    override fun sslSession(): Optional<SSLSession> = Optional.empty()
    override fun uri(): URI = req.uri()
    override fun version() = HttpClient.Version.HTTP_1_1
}

private fun bodyOf(req: HttpRequest): String {
    val pub = req.bodyPublisher().orElse(null) ?: return ""
    val out = StringBuilder()
    pub.subscribe(object : Flow.Subscriber<ByteBuffer> {
        override fun onSubscribe(s: Flow.Subscription) = s.request(Long.MAX_VALUE)
        override fun onNext(item: ByteBuffer) { out.append(Charsets.UTF_8.decode(item)) }
        override fun onError(t: Throwable) {}
        override fun onComplete() {}
    })
    return out.toString()
}

class NeckrezApiTest {
    private val requests = mutableListOf<HttpRequest>()

    private fun api(key: String? = "nek_test", vararg replies: Triple<Int, String, Map<String, List<String>>>): NeckrezApi {
        val queue = ArrayDeque(replies.toList())
        return NeckrezApi("https://example.test/", key, "test-agent", { req ->
            requests += req
            val (code, text, h) = queue.removeFirst()
            FakeResponse(req, code, text, h)
        }, { })
    }

    private fun ok(text: String) = Triple(200, text, emptyMap<String, List<String>>())

    @Test
    fun listsServersWithBearerKey() {
        val a = api(replies = arrayOf(ok("""{"servers":[{"id":"s1","name":"web","provider":"vultr","status":"running","ip":"1.2.3.4",
            "location":{"code":"AMS","city":"Amsterdam"},"plan":{"id":"ion","vcpu":1,"ram_gb":2,"price_hour":0.0247}}]}""")))
        val servers = a.servers()
        assertEquals(1, servers.size)
        assertEquals("web", servers[0].name)
        assertEquals("AMS", servers[0].location?.code)
        assertEquals(0.0247, servers[0].plan?.priceHour)
        assertEquals("root", servers[0].sshUser)
        assertEquals("https://example.test/api/v1/servers", requests[0].uri().toString())
        assertEquals("Bearer nek_test", requests[0].headers().firstValue("Authorization").get())
        assertEquals("test-agent", requests[0].headers().firstValue("User-Agent").get())
    }

    @Test
    fun catalogIsPublic() {
        val a = api(key = null, replies = arrayOf(ok("""{"plans":[{"id":"quark","provider":"vultr","vcpu":1,"ram_gb":1,"disk_gb":25,
            "price_month":10,"price_hour":0.0137,"locations":["AMS"],"available":true}],"locations":[],"os_images":[],
            "providers":[{"id":"vultr","name":"Vultr","available":true,"live":true}]}""")))
        val c = a.catalog()
        assertEquals("quark", c.plans[0].id)
        assertEquals(listOf("AMS"), c.plans[0].locations)
        assertTrue(c.providers[0].available)
        assertFalse(requests[0].headers().firstValue("Authorization").isPresent)
    }

    @Test
    fun noKeyFailsBeforeAnyRequest() {
        try {
            api(key = "  ").servers()
            fail("expected an error")
        } catch (e: NeckrezException) {
            assertEquals(401, e.status)
        }
        assertTrue(requests.isEmpty())
    }

    @Test
    fun errorDetailAndRequiredScope() {
        val a = api(replies = arrayOf(Triple(403, """{"detail":"Key lacks scope"}""", mapOf("X-Required-Scope" to listOf("destroy")))))
        try {
            a.delete("s1")
            fail("expected an error")
        } catch (e: NeckrezException) {
            assertEquals(403, e.status)
            assertEquals("Key lacks scope (the key needs the “destroy” permission)", e.message)
        }
        assertEquals("DELETE", requests[0].method())
    }

    @Test
    fun validationErrorList() {
        assertEquals("a; b", NeckrezApi.errorMessage("""{"detail":[{"msg":"a"},{"msg":"b"}]}""", 422))
        assertEquals("HTTP 502", NeckrezApi.errorMessage("", 502))
        assertEquals("<html>bad gateway", NeckrezApi.errorMessage("<html>bad gateway", 502))
    }

    @Test
    fun retriesRateLimit() {
        val a = api(replies = arrayOf(Triple(429, "{}", emptyMap()), ok("""{"balance":12.5}""")))
        assertEquals(12.5, a.balance(), 0.0001)
        assertEquals(2, requests.size)
    }

    @Test
    fun createDropsEmptyFields() {
        val a = api(replies = arrayOf(ok("""{"id":"s2","name":"db","status":"installing"}""")))
        val s = a.create(mapOf("name" to "db", "plan_id" to "ion", "location_code" to "AMS", "ssh_key" to null, "os_version" to ""))
        assertTrue(s.busy)
        val sent = bodyOf(requests[0])
        assertTrue(sent.contains("\"plan_id\":\"ion\""))
        assertFalse(sent.contains("ssh_key"))
        assertFalse(sent.contains("os_version"))
        assertEquals("application/json", requests[0].headers().firstValue("Content-Type").get())
    }

    @Test
    fun actionsAndRename() {
        val a = api(replies = arrayOf(ok("""{"id":"s1","name":"web","status":"rebooting"}"""), ok("""{"id":"s1","name":"web2","status":"running"}""")))
        assertEquals("rebooting", a.action("s1", "reboot").status)
        assertEquals("https://example.test/api/v1/servers/s1/reboot", requests[0].uri().toString())
        assertEquals("web2", a.rename("s1", "web2").name)
        assertEquals("PATCH", requests[1].method())
        assertTrue(bodyOf(requests[1]).contains("\"name\":\"web2\""))
    }

    @Test
    fun nameRule() {
        assertTrue(NeckrezApi.NAME_RE.matches("ion-ams-1234"))
        assertFalse(NeckrezApi.NAME_RE.matches("has space"))
        assertFalse(NeckrezApi.NAME_RE.matches("x".repeat(64)))
        assertNull(Server(login = "Administrator").login?.takeIf { false })
        assertEquals("root", Server(login = "Administrator").sshUser)
        assertEquals("ubuntu", Server(login = "ubuntu").sshUser)
    }
}
