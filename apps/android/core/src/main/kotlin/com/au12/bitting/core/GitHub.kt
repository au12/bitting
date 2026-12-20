package com.au12.bitting.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64

class HttpResponse(val status: Int, val body: ByteArray, val headers: Map<String, List<String>>) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
    val text: String get() = body.toString(Charsets.UTF_8)
}

/** One HTTP exchange. The app uses [UrlTransport]; tests use fakes. */
fun interface Transport {
    @Throws(IOException::class)
    fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpResponse
}

class UrlTransport(private val connectTimeoutMs: Int = 15_000, private val readTimeoutMs: Int = 30_000) : Transport {
    override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpResponse {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.instanceFollowRedirects = true
            conn.useCaches = false
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { it.write(body) }
            }
            val status = conn.responseCode
            val stream = if (status >= 400) conn.errorStream else conn.inputStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            val hdrs = conn.headerFields.filterKeys { it != null }.mapKeys { it.key!! }
            return HttpResponse(status, bytes, hdrs)
        } finally {
            conn.disconnect()
        }
    }
}

class GitHubException(val kind: Kind, message: String, val status: Int = 0) : Exception(message) {
    enum class Kind { UNAUTHORIZED, FORBIDDEN, NOT_FOUND, RATE_LIMITED, INVALID, SERVER, NETWORK }
}

@Serializable
data class GhUser(val login: String, val name: String? = null, @SerialName("avatar_url") val avatarUrl: String? = null)

@Serializable
data class GhRepo(
    @SerialName("full_name") val fullName: String,
    @SerialName("private") val isPrivate: Boolean = false,
    @SerialName("pushed_at") val pushedAt: String? = null,
    val archived: Boolean = false,
    val description: String? = null,
) {
    val pushed: Instant? get() = pushedAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
}

data class RepoPublicKey(val keyId: String, val key: ByteArray)

/** What GitHub says about the token itself, read from response headers. */
data class TokenInfo(
    val kind: Kind,
    /** When a fine-grained (or classic) token stops working; null when it never expires. */
    val expiresAt: Instant?,
    /** OAuth and classic token scopes (`X-OAuth-Scopes`); empty for fine-grained tokens. */
    val scopes: List<String>,
) {
    enum class Kind(val label: String) { FINE_GRAINED("Fine-grained token"), CLASSIC("Classic token"), OAUTH("Signed in with GitHub"), OTHER("Token") }

    companion object {
        fun kindOf(token: String): Kind = when {
            token.startsWith("github_pat_") -> Kind.FINE_GRAINED
            token.startsWith("ghp_") -> Kind.CLASSIC
            token.startsWith("gho_") -> Kind.OAUTH
            else -> Kind.OTHER
        }

        private val expiryFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        /** GitHub sends `github-authentication-token-expiration: 2027-01-31 23:59:59 UTC` (sometimes `-0500`). */
        fun parseExpiry(value: String?): Instant? {
            if (value.isNullOrBlank()) return null
            val v = value.trim()
            val stamp = v.take(19)
            val zone = v.drop(19).trim()
            return runCatching {
                val local = LocalDateTime.parse(stamp, expiryFormat)
                val offset = when {
                    zone.isEmpty() || zone.equals("UTC", true) || zone.equals("GMT", true) -> ZoneOffset.UTC
                    else -> ZoneOffset.of(if (zone.length == 5) zone.substring(0, 3) + ":" + zone.substring(3) else zone)
                }
                local.toInstant(offset)
            }.getOrNull()
        }
    }
}

/**
 * The few GitHub REST calls Bitting needs. Blocking: call from a background thread. Errors come back as
 * [GitHubException] with a message written for the person using the app.
 */
class GitHub(
    private val token: String,
    private val transport: Transport = UrlTransport(),
    private val api: String = "https://api.github.com",
    private val userAgent: String = "Bitting",
    private val log: (String) -> Unit = {},
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) {
    @Volatile var tokenInfo: TokenInfo? = null
        private set

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    fun user(): GhUser = json.decodeFromString(GhUser.serializer(), request("GET", "/user").text)

    /** Repos the token can see, most recently pushed first, archived ones left out (their secrets can't change). */
    fun repos(maxPages: Int = 10): List<GhRepo> {
        val out = mutableListOf<GhRepo>()
        var url: String? = "$api/user/repos?per_page=100&sort=pushed&affiliation=owner,collaborator,organization_member"
        var pages = 0
        while (url != null && pages < maxPages) {
            val r = request("GET", url)
            out += json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(GhRepo.serializer()), r.text)
            url = nextLink(r.header("Link"))
            pages++
        }
        return out.filter { !it.archived }.distinctBy { it.fullName.lowercase() }
            .sortedByDescending { it.pushed ?: Instant.EPOCH }
    }

    fun orgs(): List<String> = runCatching {
        json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(OrgRow.serializer()), request("GET", "/user/orgs?per_page=100").text)
            .map { it.login }
    }.getOrDefault(emptyList())

    /** The repo, or null when it doesn't exist or this token can't see it. */
    fun repo(fullName: String): GhRepo? = try {
        json.decodeFromString(GhRepo.serializer(), request("GET", "/repos/$fullName").text)
    } catch (e: GitHubException) {
        if (e.kind == GitHubException.Kind.NOT_FOUND) null else throw e
    }

    fun secrets(fullName: String): List<RemoteSecret> {
        val out = mutableListOf<RemoteSecret>()
        var url: String? = "$api/repos/$fullName/actions/secrets?per_page=100"
        var pages = 0
        while (url != null && pages < 10) {
            val r = request("GET", url, context = Context.Secrets(fullName))
            val page = json.decodeFromString(SecretsPage.serializer(), r.text)
            out += page.secrets.map { RemoteSecret(it.name, it.updatedAt?.let { s -> runCatching { Instant.parse(s) }.getOrNull() }) }
            url = nextLink(r.header("Link"))
            pages++
        }
        return out
    }

    fun publicKey(fullName: String): RepoPublicKey {
        val row = json.decodeFromString(PublicKeyRow.serializer(), request("GET", "/repos/$fullName/actions/secrets/public-key", context = Context.Secrets(fullName)).text)
        val key = Base64.getDecoder().decode(row.key)
        if (key.size != 32) throw GitHubException(GitHubException.Kind.INVALID, "GitHub sent a public key Bitting doesn't understand.")
        return RepoPublicKey(row.keyId, key)
    }

    /** Encrypts [payload] to the repo's key and sets it. Returns true when the secret was new. */
    fun setSecret(fullName: String, name: String, payload: ByteArray, key: RepoPublicKey): Boolean {
        val sealed = SealedBox.seal(payload, key.key)
        val body = """{"encrypted_value":"${Base64.getEncoder().encodeToString(sealed)}","key_id":${jsonString(key.keyId)}}"""
        val r = request("PUT", "/repos/$fullName/actions/secrets/$name", body.toByteArray(), Context.Secrets(fullName))
        return r.status == 201
    }

    /**
     * Makes an empty repo (no README, licence or .gitignore). [owner] is the signed-in user or one of their
     * organizations.
     */
    fun createRepo(owner: String, name: String, private: Boolean, isOrg: Boolean): GhRepo {
        val body = """{"name":${jsonString(name)},"private":$private,"auto_init":false}""".toByteArray()
        val path = if (isOrg) "/orgs/$owner/repos" else "/user/repos"
        val r = request("POST", path, body, Context.Create("$owner/$name"))
        return json.decodeFromString(GhRepo.serializer(), r.text)
    }

    // MARK: - plumbing

    private sealed interface Context {
        data object General : Context
        data class Secrets(val repo: String) : Context
        data class Create(val repo: String) : Context
    }

    private fun request(method: String, pathOrUrl: String, body: ByteArray? = null, context: Context = Context.General): HttpResponse {
        val url = if (pathOrUrl.startsWith("http")) pathOrUrl else api + pathOrUrl
        val headers = buildMap {
            put("Authorization", "Bearer $token")
            put("Accept", "application/vnd.github+json")
            put("X-GitHub-Api-Version", "2022-11-28")
            put("User-Agent", userAgent)
            if (body != null) put("Content-Type", "application/json")
        }
        // GET and PUT are safe to repeat; a POST (create repo) is tried once so it can't run twice.
        val attempts = if (method == "POST") 1 else 3
        var lastError: Exception? = null
        for (attempt in 1..attempts) {
            val started = System.nanoTime()
            val response = try {
                transport.send(method, url, headers, body)
            } catch (e: IOException) {
                log("$method ${redact(url)} failed: ${e.javaClass.simpleName}")
                lastError = e
                if (attempt < attempts) { sleep(backoff(attempt)); continue }
                throw GitHubException(GitHubException.Kind.NETWORK, "Couldn't reach GitHub. Check your connection and try again.")
            }
            log("$method ${redact(url)} → ${response.status} in ${(System.nanoTime() - started) / 1_000_000} ms")
            noteToken(response)
            if (response.status in 500..599 && attempt < attempts) { sleep(backoff(attempt)); continue }
            if (response.status in 200..299) return response
            throw failure(response, context)
        }
        throw GitHubException(GitHubException.Kind.NETWORK, lastError?.message ?: "Couldn't reach GitHub.")
    }

    private fun backoff(attempt: Int) = if (attempt == 1) 600L else 1_800L

    private fun noteToken(r: HttpResponse) {
        val scopes = r.header("X-OAuth-Scopes")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        tokenInfo = TokenInfo(TokenInfo.kindOf(token), TokenInfo.parseExpiry(r.header("github-authentication-token-expiration")), scopes)
    }

    private fun failure(r: HttpResponse, context: Context): GitHubException {
        val apiMessage = runCatching { (json.parseToJsonElement(r.text) as JsonObject)["message"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        val remaining = r.header("X-RateLimit-Remaining")
        if ((r.status == 403 || r.status == 429) && (remaining == "0" || apiMessage.contains("rate limit", true))) {
            val reset = r.header("X-RateLimit-Reset")?.toLongOrNull()?.let { Instant.ofEpochSecond(it) }
            val wait = reset?.let { maxOf(1, (it.epochSecond - Instant.now().epochSecond + 59) / 60) }
            return GitHubException(GitHubException.Kind.RATE_LIMITED,
                "GitHub's rate limit was hit." + (wait?.let { " Try again in about $it minute${if (it == 1L) "" else "s"}." } ?: " Try again in a few minutes."), r.status)
        }
        return when (r.status) {
            401 -> GitHubException(GitHubException.Kind.UNAUTHORIZED,
                "GitHub didn't accept the sign-in. The token may have expired or been revoked; sign in again in Settings.", 401)
            403 -> GitHubException(GitHubException.Kind.FORBIDDEN, when (context) {
                is Context.Secrets -> "This sign-in can't change secrets on ${context.repo}. A fine-grained token needs Secrets: Read and write, and access to this repo."
                is Context.Create -> "This sign-in can't create repos. A fine-grained token needs Administration: Read and write on All repositories."
                Context.General -> apiMessage.ifEmpty { "GitHub refused the request." }
            }, 403)
            404 -> GitHubException(GitHubException.Kind.NOT_FOUND, when (context) {
                is Context.Secrets -> "Can't see ${context.repo}'s secrets. It doesn't exist, or this sign-in doesn't include it."
                is Context.Create -> "GitHub couldn't find where to create ${context.repo}. Check the owner."
                Context.General -> "Not found."
            }, 404)
            422 -> GitHubException(GitHubException.Kind.INVALID, when {
                context is Context.Create && apiMessage.contains("Repository creation failed", true) || r.text.contains("already exists") ->
                    "${(context as? Context.Create)?.repo ?: "That repo"} already exists."
                else -> apiMessage.ifEmpty { "GitHub didn't accept that." }
            }, 422)
            in 500..599 -> GitHubException(GitHubException.Kind.SERVER, "GitHub had a problem (${r.status}). Try again in a minute.", r.status)
            else -> GitHubException(GitHubException.Kind.SERVER, apiMessage.ifEmpty { "GitHub answered ${r.status}." }, r.status)
        }
    }

    @Serializable private data class OrgRow(val login: String)
    @Serializable private data class SecretsPage(val secrets: List<SecretRow> = emptyList())
    @Serializable private data class SecretRow(val name: String, @SerialName("updated_at") val updatedAt: String? = null)
    @Serializable private data class PublicKeyRow(@SerialName("key_id") val keyId: String, val key: String)

    companion object {
        /** The `rel="next"` address from a Link header, if any. */
        fun nextLink(header: String?): String? = header?.split(',')?.map { it.trim() }
            ?.firstOrNull { it.endsWith("rel=\"next\"") }?.substringAfter('<')?.substringBefore('>')

        fun jsonString(s: String): String = buildString {
            append('"')
            for (c in s) when (c) {
                '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
                else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
            append('"')
        }

        /** Log lines keep the path but never a query value that could hold something private. */
        fun redact(url: String): String = url.substringBefore('?').removePrefix("https://api.github.com")

        /**
         * GitHub's pre-filled page for a fine-grained token: Secrets and Administration (to create repos) write,
         * no expiry. Repository access isn't settable in the address; the person picks All repositories.
         */
        fun tokenTemplateUrl(deviceName: String): String {
            fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
            val name = "Bitting ($deviceName)".take(40)
            return "https://github.com/settings/personal-access-tokens/new?name=${enc(name)}" +
                "&description=${enc("Lets Bitting on your phone set GitHub Actions secrets and create repos.")}" +
                "&expires_in=none&secrets=write&administration=write"
        }
    }
}

/**
 * GitHub's device flow ("Sign in with GitHub"): show a code, the person approves it on github.com/login/device,
 * the app polls for the token. Needs an OAuth App with Device Flow on; no client secret.
 */
class DeviceFlow(
    private val clientId: String,
    private val transport: Transport = UrlTransport(),
    private val base: String = "https://github.com",
) {
    data class Code(val deviceCode: String, val userCode: String, val verificationUri: String, val expiresInSeconds: Int, val intervalSeconds: Int)

    sealed interface Poll {
        data object Pending : Poll
        data class SlowDown(val intervalSeconds: Int) : Poll
        data class Token(val token: String, val scope: String) : Poll
        data object Expired : Poll
        data object Denied : Poll
        data class Failed(val message: String) : Poll
    }

    private val json = Json { ignoreUnknownKeys = true }

    fun start(scope: String = "repo"): Code {
        val r = post("/login/device/code", "client_id=${enc(clientId)}&scope=${enc(scope)}")
        val o = parse(r) ?: throw GitHubException(GitHubException.Kind.SERVER, "GitHub didn't start the sign-in (${r.status}).", r.status)
        o.str("error")?.let { throw GitHubException(GitHubException.Kind.INVALID, describe(it, o.str("error_description"))) }
        return Code(
            deviceCode = o.str("device_code") ?: throw GitHubException(GitHubException.Kind.SERVER, "GitHub sent no device code."),
            userCode = o.str("user_code") ?: throw GitHubException(GitHubException.Kind.SERVER, "GitHub sent no code."),
            verificationUri = o.str("verification_uri") ?: "https://github.com/login/device",
            expiresInSeconds = o.str("expires_in")?.toIntOrNull() ?: 900,
            intervalSeconds = o.str("interval")?.toIntOrNull() ?: 5,
        )
    }

    fun poll(deviceCode: String): Poll {
        val r = try {
            post("/login/oauth/access_token",
                "client_id=${enc(clientId)}&device_code=${enc(deviceCode)}&grant_type=${enc("urn:ietf:params:oauth:grant-type:device_code")}")
        } catch (e: IOException) {
            return Poll.Pending // a dropped poll is retried on the next tick
        }
        val o = parse(r) ?: return Poll.Failed("GitHub answered ${r.status}.")
        o.str("access_token")?.let { return Poll.Token(it, o.str("scope").orEmpty()) }
        return when (val e = o.str("error")) {
            "authorization_pending" -> Poll.Pending
            "slow_down" -> Poll.SlowDown(o.str("interval")?.toIntOrNull() ?: 10)
            "expired_token" -> Poll.Expired
            "access_denied" -> Poll.Denied
            null -> Poll.Failed("GitHub answered ${r.status}.")
            else -> Poll.Failed(describe(e, o.str("error_description")))
        }
    }

    private fun describe(error: String, description: String?) = when (error) {
        "device_flow_disabled" -> "Device Flow isn't turned on for this OAuth App. Tick Enable Device Flow in its settings on GitHub."
        "incorrect_client_credentials" -> "GitHub doesn't know this app's client ID."
        "unsupported_grant_type", "incorrect_device_code" -> "The sign-in code didn't work. Start again."
        else -> description ?: error
    }

    private fun post(path: String, form: String): HttpResponse = transport.send(
        "POST", base + path,
        mapOf("Accept" to "application/json", "Content-Type" to "application/x-www-form-urlencoded", "User-Agent" to "Bitting"),
        form.toByteArray(),
    )

    private fun parse(r: HttpResponse): JsonObject? = runCatching { json.parseToJsonElement(r.text) as JsonObject }.getOrNull()
    private fun JsonObject.str(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
