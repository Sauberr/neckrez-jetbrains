package tech.neckrez.jetbrains

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

data class ServerLocation(val code: String = "", val city: String? = null)
data class ServerOs(val name: String? = null, val version: String? = null)
data class ServerPlan(
    val id: String = "",
    val vcpu: Double? = null,
    @SerializedName("ram_gb") val ramGb: Double? = null,
    @SerializedName("disk_gb") val diskGb: Double? = null,
    @SerializedName("price_month") val priceMonth: Double? = null,
    @SerializedName("price_hour") val priceHour: Double? = null,
)

data class Server(
    val id: String = "",
    val name: String = "",
    val provider: String = "",
    val status: String = "",
    val ip: String = "",
    val ipv6: String? = null,
    val login: String? = null,
    val location: ServerLocation? = null,
    val os: ServerOs? = null,
    val plan: ServerPlan? = null,
) {
    val sshUser: String get() = if (login.isNullOrBlank() || login == "Administrator") "root" else login
    val busy: Boolean get() = status in BUSY_STATUSES

    companion object {
        val BUSY_STATUSES = setOf("installing", "rebooting", "archiving")
    }
}

data class Plan(
    val id: String = "",
    val name: String? = null,
    val provider: String = "",
    val product: String? = null,
    val vcpu: Double = 0.0,
    @SerializedName("ram_gb") val ramGb: Double = 0.0,
    @SerializedName("disk_gb") val diskGb: Double = 0.0,
    @SerializedName("price_month") val priceMonth: Double = 0.0,
    @SerializedName("price_hour") val priceHour: Double = 0.0,
    val locations: List<String> = emptyList(),
    val available: Boolean = false,
)

data class Location(val code: String = "", val city: String = "", val country: String? = null, val provider: String = "")
data class OsImage(val id: String = "", val name: String = "", val versions: List<String> = emptyList(), val provider: String = "")
data class Provider(val id: String = "", val name: String = "", val available: Boolean = false, val live: Boolean = true)

data class Catalog(
    val plans: List<Plan> = emptyList(),
    val locations: List<Location> = emptyList(),
    @SerializedName("os_images") val osImages: List<OsImage> = emptyList(),
    val providers: List<Provider> = emptyList(),
)

/** An error from the Neckrez API; [status] is 0 when the server was not reached. */
class NeckrezException(message: String, val status: Int) : IOException(message)

/** Minimal client for the Neckrez public REST API (https://neckrez.tech/docs/api). No extra dependencies. */
class NeckrezApi(
    baseUrl: String,
    private val key: String?,
    private val userAgent: String = "neckrez-jetbrains",
    private val transport: (HttpRequest) -> HttpResponse<String> = DEFAULT_TRANSPORT,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) {
    private val base = baseUrl.trim().trimEnd('/').ifEmpty { DEFAULT_URL }

    val hasKey: Boolean get() = !key.isNullOrBlank()

    fun catalog(): Catalog = GSON.fromJson(call("GET", "/api/meta", auth = false), Catalog::class.java)

    fun servers(): List<Server> {
        val arr = call("GET", "/api/v1/servers").asJsonObject.getAsJsonArray("servers") ?: return emptyList()
        return arr.map { GSON.fromJson(it, Server::class.java) }
    }

    fun server(id: String): Server = GSON.fromJson(call("GET", "/api/v1/servers/${enc(id)}"), Server::class.java)

    fun create(body: Map<String, Any?>): Server =
        GSON.fromJson(call("POST", "/api/v1/servers", body.filterValues { it != null && it != "" }), Server::class.java)

    fun action(id: String, action: String): Server {
        require(action in setOf("start", "stop", "reboot")) { "unknown action $action" }
        return GSON.fromJson(call("POST", "/api/v1/servers/${enc(id)}/$action"), Server::class.java)
    }

    fun rename(id: String, name: String): Server =
        GSON.fromJson(call("PATCH", "/api/v1/servers/${enc(id)}", mapOf("name" to name)), Server::class.java)

    fun delete(id: String) {
        call("DELETE", "/api/v1/servers/${enc(id)}")
    }

    fun balance(): Double {
        val o = call("GET", "/api/v1/billing")
        return if (o.isJsonObject && o.asJsonObject.has("balance")) o.asJsonObject.get("balance").asDouble else 0.0
    }

    fun call(method: String, path: String, body: Any? = null, auth: Boolean = true): JsonElement {
        val builder = HttpRequest.newBuilder(URI.create(base + path))
            .timeout(Duration.ofSeconds(60))
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
        if (auth) {
            if (key.isNullOrBlank()) throw NeckrezException("No API key: open Settings | Tools | Neckrez", 401)
            builder.header("Authorization", "Bearer $key")
        }
        val publisher = if (body == null) {
            HttpRequest.BodyPublishers.noBody()
        } else {
            builder.header("Content-Type", "application/json")
            HttpRequest.BodyPublishers.ofString(GSON.toJson(body))
        }
        val request = builder.method(method, publisher).build()

        var attempt = 0
        while (true) {
            val res = try {
                transport(request)
            } catch (e: IOException) {
                throw NeckrezException("Cannot reach $base: ${e.message}", 0)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw NeckrezException("Interrupted", 0)
            }
            val code = res.statusCode()
            if (code in 200..299) {
                val text = res.body().orEmpty()
                return if (text.isBlank()) JsonObject() else JsonParser.parseString(text)
            }
            if (code == 429 && attempt < 3) {
                sleep(1000L shl (attempt + 1))
                attempt++
                continue
            }
            var msg = errorMessage(res.body().orEmpty(), code)
            res.headers().firstValue("X-Required-Scope").ifPresent { msg += " (the key needs the “$it” permission)" }
            throw NeckrezException(msg, code)
        }
    }

    companion object {
        const val DEFAULT_URL = "https://neckrez.tech"
        val GSON = Gson()
        private val CLIENT: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build()
        val DEFAULT_TRANSPORT: (HttpRequest) -> HttpResponse<String> = { CLIENT.send(it, HttpResponse.BodyHandlers.ofString()) }

        private fun enc(s: String): String = URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20")

        /** FastAPI errors: {"detail": "..."} or {"detail": [{"msg": "..."}]}. */
        fun errorMessage(text: String, code: Int): String {
            val detail = try {
                val el = JsonParser.parseString(text)
                if (el.isJsonObject) el.asJsonObject.get("detail") else null
            } catch (_: Exception) {
                null
            }
            return when {
                detail == null -> text.take(300).ifBlank { "HTTP $code" }
                detail.isJsonPrimitive -> detail.asString
                detail.isJsonArray -> detail.asJsonArray.joinToString("; ") {
                    if (it.isJsonObject && it.asJsonObject.has("msg")) it.asJsonObject.get("msg").asString else it.toString()
                }
                else -> detail.toString()
            }
        }

        val NAME_RE = Regex("^[A-Za-z0-9._-]{1,63}$")
    }
}
