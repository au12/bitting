package com.au12.bitting.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal fun fixture(name: String) = File(System.getProperty("bitting.fixtures"), name)
internal fun String.hex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

class RepoTest {
    @Test fun normalizes() {
        assertEquals("au12/Siphon", Repo.normalize("au12/Siphon"))
        assertEquals("au12/Siphon", Repo.normalize("  au12/Siphon \n"))
        assertEquals("au12/Siphon", Repo.normalize("https://github.com/au12/Siphon"))
        assertEquals("au12/Siphon", Repo.normalize("https://github.com/au12/Siphon.git"))
        assertEquals("au12/Siphon", Repo.normalize("https://www.github.com/au12/Siphon/actions/workflows"))
        assertEquals("au12/Siphon", Repo.normalize("git@github.com:au12/Siphon.git"))
        assertEquals("au12/my.repo_2", Repo.normalize("github.com/au12/my.repo_2"))
    }

    @Test fun rejects() {
        for (bad in listOf("", "Siphon", "au12/", "/Siphon", "au12/Sip hon", "au12/..", "au12/\$(rm -rf)", "au12/a;b")) {
            assertNull(Repo.normalize(bad), bad)
        }
    }

    @Test fun names() {
        assertEquals("Siphon", Repo.shortName("au12/Siphon"))
        assertEquals("au12", Repo.owner("au12/Siphon"))
        assertTrue(Repo.isValidNewName("New-App_2.web"))
        assertFalse(Repo.isValidNewName("bad name"))
        assertFalse(Repo.isValidNewName("x".repeat(101)))
        assertFalse(Repo.isValidNewName("thing.git"))
    }

    @Test fun passwords() {
        val a = Password.generate(); val b = Password.generate()
        assertEquals(28, a.length)
        assertTrue(a != b)
        assertTrue(a.all { it.isLetterOrDigit() })
        assertFalse(a.any { it in "0O1lI" })
    }
}

class CatalogTest {
    @Test fun namesMatchTheWorkflowsAndTheMacApp() {
        assertEquals(listOf(
            "ANDROID_KEYSTORE_BASE64", "ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_ALIAS", "ANDROID_KEY_PASSWORD",
            "APPLE_TEAM_ID", "APPLE_API_KEY_ID", "APPLE_API_ISSUER_ID", "APPLE_API_KEY_P8",
            "DEVELOPER_ID_APP_P12", "DEVELOPER_ID_INSTALLER_P12", "DEVELOPER_ID_P12_PASSWORD",
        ), SecretCatalog.all.map { it.name })
        assertEquals(4, SecretCatalog.specs(SecretGroup.ANDROID).size)
        assertEquals(4, SecretCatalog.specs(SecretGroup.APP_STORE_CONNECT).size)
        assertEquals(3, SecretCatalog.specs(SecretGroup.DEVELOPER_ID).size)
    }

    @Test fun filesGoUpAsOneLineOfBase64() {
        val bytes = ByteArray(3000) { it.toByte() }
        val s = SecretValue.File("x.jks", bytes).payload().toString(Charsets.US_ASCII)
        assertFalse(s.contains('\n'))
        assertContentEquals(bytes, Base64.getDecoder().decode(s))
        assertFailsWith<IllegalArgumentException> { SecretValue.File("empty.p8", ByteArray(0)).payload() }
        assertContentEquals("p@ss word\n".toByteArray(), SecretValue.Text("p@ss word\n").payload())
    }

    @Test fun planMarksReplacements() {
        val p = plan(
            listOf(SecretCatalog.appleTeamId to SecretValue.Text("ABCDE12345"), SecretCatalog.appleKeyId to SecretValue.Text("K")),
            listOf(RemoteSecret("APPLE_TEAM_ID", Instant.ofEpochSecond(100))),
        )
        assertTrue(p[0].replacesExisting)
        assertFalse(p[1].replacesExisting)
    }
}

class SealedBoxTest {
    private val vectors = Json.parseToJsonElement(fixture("sealedbox.json").readText()).jsonObject
    private fun s(k: String) = vectors[k]!!.jsonPrimitive.content

    /** The classic NaCl test: HSalsa20 of a known shared secret. */
    @Test fun hSalsa20MatchesNaCl() {
        val shared = "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742".hex()
        assertContentEquals("1b27556473e985d462cd51197a9a46c76009549eac6474f206c4ee0844f68389".hex(), SealedBox.hSalsa20(shared, ByteArray(16)))
    }

    /** Byte-for-byte what libsodium makes with the same ephemeral key, for empty, short, block-edge and long values. */
    @Test fun matchesLibsodium() {
        val rpk = s("recipientPublic").hex()
        val esk = s("ephemeralSecret").hex()
        for (case in vectors["cases"]!!.jsonArray) {
            val o = case as JsonObject
            val msg = o["message"]!!.jsonPrimitive.content.hex()
            assertContentEquals(o["sealed"]!!.jsonPrimitive.content.hex(), SealedBox.sealWith(msg, rpk, esk), "message of ${msg.size} bytes")
        }
        assertContentEquals(rpk, SealedBox.publicKey(s("recipientSecret").hex()))
    }

    @Test fun opensWhatLibsodiumSealed() {
        val opened = SealedBox.open(s("libsodiumSealed").hex(), s("recipientSecret").hex())
        assertContentEquals(s("libsodiumMessage").hex(), opened)
    }

    @Test fun roundTripsAndRejectsTampering() {
        val sk = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val pk = SealedBox.publicKey(sk)
        val msg = "a secret value".toByteArray()
        val sealed = SealedBox.seal(msg, pk)
        assertEquals(msg.size + SealedBox.OVERHEAD, sealed.size)
        assertContentEquals(msg, SealedBox.open(sealed, sk))
        assertTrue(SealedBox.seal(msg, pk).let { !it.contentEquals(sealed) }, "each seal uses a fresh key")
        sealed[sealed.size - 1] = (sealed.last().toInt() xor 1).toByte()
        assertNull(SealedBox.open(sealed, sk))
        assertFailsWith<IllegalArgumentException> { SealedBox.seal(msg, ByteArray(31)) }
    }
}

class GitHubTest {
    private class Fake(val responses: MutableList<HttpResponse>) : Transport {
        val calls = mutableListOf<Triple<String, String, ByteArray?>>()
        val headers = mutableListOf<Map<String, String>>()
        override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpResponse {
            calls += Triple(method, url, body)
            this.headers += headers
            return responses.removeAt(0)
        }
    }

    private fun ok(body: String, status: Int = 200, vararg headers: Pair<String, String>) =
        HttpResponse(status, body.toByteArray(), headers.associate { it.first to listOf(it.second) })

    private fun github(fake: Transport, token: String = "github_pat_x") = GitHub(token, fake, sleep = {})

    @Test fun readsTheUserAndTokenInfo() {
        val fake = Fake(mutableListOf(ok("""{"login":"au12","name":"Adam","avatar_url":"https://a/x.png","extra":1}""", 200,
            "github-authentication-token-expiration" to "2027-01-31 23:59:59 UTC")))
        val gh = github(fake)
        val user = gh.user()
        assertEquals("au12", user.login)
        assertEquals(TokenInfo.Kind.FINE_GRAINED, gh.tokenInfo?.kind)
        assertEquals(Instant.parse("2027-01-31T23:59:59Z"), gh.tokenInfo?.expiresAt)
        val h = fake.headers.single()
        assertEquals("Bearer github_pat_x", h["Authorization"])
        assertEquals("2022-11-28", h["X-GitHub-Api-Version"])
        assertEquals(Instant.parse("2027-01-31T21:00:00Z"), TokenInfo.parseExpiry("2027-01-31 16:00:00 -0500"))
        assertNull(TokenInfo.parseExpiry(null))
    }

    @Test fun pagesThroughReposNewestFirstWithoutArchived() {
        val fake = Fake(mutableListOf(
            ok("""[{"full_name":"au12/Old","pushed_at":"2025-01-01T00:00:00Z"},{"full_name":"au12/Gone","archived":true}]""", 200,
                "Link" to "<https://api.github.com/user/repos?page=2>; rel=\"next\", <https://api.github.com/user/repos?page=2>; rel=\"last\""),
            ok("""[{"full_name":"au12/Siphon","private":true,"pushed_at":"2026-12-20T03:03:19Z"}]"""),
        ))
        val repos = github(fake).repos()
        assertEquals(listOf("au12/Siphon", "au12/Old"), repos.map { it.fullName })
        assertTrue(repos[0].isPrivate)
        assertEquals("https://api.github.com/user/repos?page=2", fake.calls[1].second)
    }

    @Test fun missingRepoIsNull() {
        val fake = Fake(mutableListOf(ok("""{"message":"Not Found"}""", 404)))
        assertNull(github(fake).repo("au12/Nope"))
    }

    @Test fun setsAnEncryptedSecretTheRepoKeyCanOpen() {
        val sk = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val pk = SealedBox.publicKey(sk)
        val fake = Fake(mutableListOf(
            ok("""{"key_id":"568250167242549743","key":"${Base64.getEncoder().encodeToString(pk)}"}"""),
            ok("", 201),
        ))
        val gh = github(fake)
        val key = gh.publicKey("au12/Siphon")
        val created = gh.setSecret("au12/Siphon", "ANDROID_KEY_ALIAS", "siphon".toByteArray(), key)
        assertTrue(created)
        val (method, url, body) = fake.calls[1]
        assertEquals("PUT", method)
        assertEquals("https://api.github.com/repos/au12/Siphon/actions/secrets/ANDROID_KEY_ALIAS", url)
        val o = Json.parseToJsonElement(body!!.toString(Charsets.UTF_8)).jsonObject
        assertEquals("568250167242549743", o["key_id"]!!.jsonPrimitive.content)
        val sealed = Base64.getDecoder().decode(o["encrypted_value"]!!.jsonPrimitive.content)
        assertContentEquals("siphon".toByteArray(), SealedBox.open(sealed, sk))
        assertEquals("application/json", fake.headers[1]["Content-Type"])
    }

    @Test fun secretsListAndUpdates() {
        val fake = Fake(mutableListOf(
            ok("""{"total_count":2,"secrets":[{"name":"APPLE_TEAM_ID","created_at":"x","updated_at":"2026-12-18T05:11:31Z"},{"name":"OTHER"}]}"""),
            ok("", 204),
        ))
        val gh = github(fake)
        val list = gh.secrets("au12/Siphon")
        assertEquals(listOf("APPLE_TEAM_ID", "OTHER"), list.map { it.name })
        assertEquals(Instant.parse("2026-12-18T05:11:31Z"), list[0].updatedAt)
        assertFalse(gh.setSecret("au12/Siphon", "X", "v".toByteArray(), RepoPublicKey("1", ByteArray(32) { 9 })))
    }

    @Test fun createsUserAndOrgReposOnce() {
        val fake = Fake(mutableListOf(ok("""{"full_name":"au12/NewApp","private":false}""", 201), ok("""{"full_name":"team/Tool","private":true}""", 201)))
        val gh = github(fake)
        assertEquals("au12/NewApp", gh.createRepo("au12", "NewApp", private = false, isOrg = false).fullName)
        assertEquals("team/Tool", gh.createRepo("team", "Tool", private = true, isOrg = true).fullName)
        assertEquals("https://api.github.com/user/repos", fake.calls[0].second)
        assertEquals("https://api.github.com/orgs/team/repos", fake.calls[1].second)
        val body = Json.parseToJsonElement(fake.calls[0].third!!.toString(Charsets.UTF_8)).jsonObject
        assertEquals("NewApp", body["name"]!!.jsonPrimitive.content)
        assertEquals("false", body["auto_init"]!!.jsonPrimitive.content)

        // A failed POST is never repeated, even on a server error, so a repo can't be made twice.
        val failing = Fake(mutableListOf(ok("""{"message":"boom"}""", 502)))
        assertFailsWith<GitHubException> { github(failing).createRepo("au12", "X", false, false) }
        assertEquals(1, failing.calls.size)
    }

    @Test fun explainsFailures() {
        fun failWith(status: Int, body: String, vararg h: Pair<String, String>, call: (GitHub) -> Unit): GitHubException {
            val fake = Fake(MutableList(3) { ok(body, status, *h) })
            return assertFailsWith<GitHubException> { call(github(fake)) }
        }
        val unauthorized = failWith(401, """{"message":"Bad credentials"}""") { it.user() }
        assertEquals(GitHubException.Kind.UNAUTHORIZED, unauthorized.kind)
        val forbidden = failWith(403, """{"message":"Resource not accessible by personal access token"}""") { it.secrets("au12/Siphon") }
        assertEquals(GitHubException.Kind.FORBIDDEN, forbidden.kind)
        assertTrue(forbidden.message!!.contains("Secrets: Read and write"))
        val cantCreate = failWith(403, """{"message":"Resource not accessible by personal access token"}""") { it.createRepo("au12", "X", false, false) }
        assertTrue(cantCreate.message!!.contains("Administration"))
        val exists = failWith(422, """{"message":"Repository creation failed.","errors":[{"message":"name already exists on this account"}]}""") { it.createRepo("au12", "Siphon", false, false) }
        assertEquals("au12/Siphon already exists.", exists.message)
        val limited = failWith(403, """{"message":"API rate limit exceeded"}""", "X-RateLimit-Remaining" to "0",
            "X-RateLimit-Reset" to (Instant.now().epochSecond + 300).toString()) { it.user() }
        assertEquals(GitHubException.Kind.RATE_LIMITED, limited.kind)
    }

    @Test fun retriesNetworkDropsAndServerErrorsOnGetsOnly() {
        var n = 0
        val flaky = Transport { _, _, _, _ ->
            n++
            when (n) {
                1 -> throw java.io.IOException("reset")
                2 -> HttpResponse(503, ByteArray(0), emptyMap())
                else -> HttpResponse(200, """{"login":"au12"}""".toByteArray(), emptyMap())
            }
        }
        assertEquals("au12", GitHub("t", flaky, sleep = {}).user().login)
        assertEquals(3, n)
        val down = Transport { _, _, _, _ -> throw java.io.IOException("offline") }
        assertEquals(GitHubException.Kind.NETWORK, assertFailsWith<GitHubException> { GitHub("t", down, sleep = {}).user() }.kind)
    }

    @Test fun tokenTemplateAsksOnlyForSecretsAndAdministration() {
        val url = GitHub.tokenTemplateUrl("Pixel 9")
        assertTrue(url.startsWith("https://github.com/settings/personal-access-tokens/new?"))
        assertTrue(url.contains("name=Bitting%20%28Pixel%209%29"))
        assertTrue(url.contains("&expires_in=none"))
        assertTrue(url.contains("&secrets=write"))
        assertTrue(url.contains("&administration=write"))
        assertEquals(GitHub.redact("https://api.github.com/user/repos?per_page=100"), "/user/repos")
        assertEquals("\"a\\\"b\\\\c\"", GitHub.jsonString("a\"b\\c"))
    }

    @Test fun deviceFlow() {
        val fake = Fake(mutableListOf(
            ok("""{"device_code":"dc","user_code":"WDJB-MJHT","verification_uri":"https://github.com/login/device","expires_in":899,"interval":5}"""),
            ok("""{"error":"authorization_pending"}"""),
            ok("""{"error":"slow_down","interval":10}"""),
            ok("""{"access_token":"gho_abc","token_type":"bearer","scope":"repo"}"""),
            ok("""{"error":"access_denied"}"""),
            ok("""{"error":"expired_token"}"""),
        ))
        val flow = DeviceFlow("Ov23test", fake)
        val code = flow.start()
        assertEquals("WDJB-MJHT", code.userCode)
        assertEquals(5, code.intervalSeconds)
        assertTrue(fake.calls[0].third!!.toString(Charsets.UTF_8).contains("scope=repo"))
        assertEquals(DeviceFlow.Poll.Pending, flow.poll("dc"))
        assertEquals(DeviceFlow.Poll.SlowDown(10), flow.poll("dc"))
        assertEquals(DeviceFlow.Poll.Token("gho_abc", "repo"), flow.poll("dc"))
        assertEquals(DeviceFlow.Poll.Denied, flow.poll("dc"))
        assertEquals(DeviceFlow.Poll.Expired, flow.poll("dc"))
        val disabled = DeviceFlow("x", Fake(mutableListOf(ok("""{"error":"device_flow_disabled"}"""))))
        assertTrue(assertFailsWith<GitHubException> { disabled.start() }.message!!.contains("Enable Device Flow"))
    }

    /** The real transport against a local server: PUT bodies, headers and error bodies make the trip intact. */
    @Test fun urlTransport() {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        var seen = ""
        server.createContext("/") { ex ->
            seen = ex.requestMethod + " " + ex.requestHeaders.getFirst("X-Test") + " " + ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val (code, body) = if (ex.requestURI.path == "/missing") 404 to """{"message":"Not Found"}""" else 201 to "made"
            ex.responseHeaders.add("Link", "<x>; rel=\"next\"")
            ex.sendResponseHeaders(code, body.length.toLong()); ex.responseBody.use { it.write(body.toByteArray()) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val r = UrlTransport().send("PUT", "$base/thing", mapOf("X-Test" to "yes"), "{\"a\":1}".toByteArray())
            assertEquals(201, r.status)
            assertEquals("made", r.text)
            assertEquals("<x>; rel=\"next\"", r.header("link"))
            assertEquals("PUT yes {\"a\":1}", seen)
            val missing = UrlTransport().send("GET", "$base/missing", emptyMap(), null)
            assertEquals(404, missing.status)
            assertTrue(missing.text.contains("Not Found"))
        } finally {
            server.stop(0)
        }
    }
}

class KeystoreTest {
    private val key = Keystores.NewKey(alias = "siphon", password = "Rk7mQx2VhTn9pWc4ZsLb8YdFgJ3e", commonName = "Siphon", organization = "au12")
    private val made: ByteArray by lazy { Keystores.generate(key) }

    @Test fun makesAKeystoreItCanReadBack() {
        assertEquals(KeystoreType.PKCS12, Keystores.detect(made))
        val ok = assertIs<Keystores.Check.Ok>(Keystores.check(made, key.password))
        assertEquals(listOf("siphon"), ok.keyAliases)
        assertEquals(Keystores.Check.WrongPassword, Keystores.check(made, "wrong-password"))
        assertEquals(true, Keystores.checkKeyPassword(made, "siphon", key.password, key.password))
        assertEquals(false, Keystores.checkKeyPassword(made, "siphon", key.password, "nope-nope"))
    }

    /** What CI's Gradle signing will do: the JDK's own PKCS12 reader opens it, and the key is RSA 4096 for 27 years. */
    @Test fun theJdkOpensIt() {
        val ks = java.security.KeyStore.getInstance("PKCS12") // the JDK's, not Bouncy Castle
        ks.load(made.inputStream(), key.password.toCharArray())
        val priv = ks.getKey("siphon", key.password.toCharArray()) as java.security.interfaces.RSAPrivateKey
        assertEquals(4096, priv.modulus.bitLength())
        val cert = ks.getCertificate("siphon") as java.security.cert.X509Certificate
        assertEquals("CN=Siphon,O=au12", cert.subjectX500Principal.name)
        assertTrue(cert.notAfter.toInstant().isAfter(Instant.now().plusSeconds(26L * 365 * 86400)))
        assertEquals("SHA256withRSA", cert.sigAlgName)
    }

    /** keytool lists it and jarsigner signs and verifies a jar with it: proof a CI build can sign an APK with it. */
    @Test fun keytoolAndJarsignerUseIt() {
        val bin = jdkTool("keytool") ?: return
        val dir = kotlin.io.path.createTempDirectory("bitting").toFile()
        try {
            val ks = File(dir, "Siphon-release.jks").apply { writeBytes(made) }
            val list = run(bin, "-list", "-keystore", ks.path, "-storepass", key.password)
            assertTrue(list.contains("siphon"), list)
            assertTrue(list.contains("PrivateKeyEntry"), list)
            val jarsigner = jdkTool("jarsigner") ?: return
            val jar = File(dir, "app.jar")
            java.util.zip.ZipOutputStream(jar.outputStream()).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry("hello.txt")); z.write("hi".toByteArray()); z.closeEntry()
            }
            run(jarsigner, "-keystore", ks.path, "-storepass", key.password, jar.path, "siphon")
            val verified = run(jarsigner, "-verify", jar.path)
            assertTrue(verified.contains("jar verified"), verified)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Old JKS keystores (Java 8 keytool, older Android Studio): aliases, store password and a separate key password. */
    @Test fun readsJksMadeByKeytool() {
        val bin = jdkTool("keytool") ?: return
        val dir = kotlin.io.path.createTempDirectory("bitting").toFile()
        try {
            val ks = File(dir, "old.jks")
            run(bin, "-genkeypair", "-keystore", ks.path, "-storetype", "JKS", "-storepass", "storepass1", "-keypass", "keypass22",
                "-alias", "upload", "-keyalg", "RSA", "-keysize", "2048", "-validity", "100", "-dname", "CN=Old App", "-noprompt")
            run(bin, "-importcert", "-keystore", ks.path, "-storetype", "JKS", "-storepass", "storepass1", "-alias", "trusted", "-noprompt",
                "-file", File(dir, "c.cer").also { run(bin, "-exportcert", "-keystore", ks.path, "-storepass", "storepass1", "-alias", "upload", "-file", it.path) }.path)
            val bytes = ks.readBytes()
            assertEquals(KeystoreType.JKS, Keystores.detect(bytes))
            val ok = assertIs<Keystores.Check.Ok>(Keystores.check(bytes, "storepass1"))
            assertEquals(listOf("upload"), ok.keyAliases)
            assertEquals(Keystores.Check.WrongPassword, Keystores.check(bytes, "storepass2"))
            assertEquals(true, Keystores.checkKeyPassword(bytes, "upload", "storepass1", "keypass22"))
            assertEquals(false, Keystores.checkKeyPassword(bytes, "upload", "storepass1", "storepass1"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun rejectsOtherFiles() {
        assertIs<Keystores.Check.Failed>(Keystores.check("hello".toByteArray(), "x"))
        assertIs<Keystores.Check.Failed>(Keystores.check(byteArrayOf(0xFE.toByte(), 0xED.toByte(), 0xFE.toByte(), 0xED.toByte(), 0, 0), "x"))
    }

    @Test fun names() {
        assertEquals("siphon", Keystores.defaultAlias("au12/Siphon"))
        assertEquals("nanosaurmobile", Keystores.defaultAlias("au12/nanosaur-mobile"))
        assertEquals("Siphon-release.jks", Keystores.defaultFileName("au12/Siphon"))
        assertEquals("Siphon-release.txt", Keystores.notesFileName("Siphon-release.jks"))
        assertTrue(Keystores.looksLikeKeystoreName("upload.keystore"))
        assertFalse(Keystores.looksLikeKeystoreName("notes.txt"))
    }

    private fun jdkTool(name: String): String? {
        val home = System.getProperty("java.home") ?: return null
        return listOf("$home/bin/$name", "$home/../bin/$name").firstOrNull { File(it).canExecute() }
    }

    private fun run(vararg cmd: String): String {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        assertEquals(0, p.waitFor(), "${cmd.take(2)} failed: $out")
        return out
    }
}

class AppleTest {
    @Test fun ids() {
        assertTrue(AppleIds.isTeamId("ABCDE12345"))
        assertFalse(AppleIds.isTeamId("abcde12345"))
        assertFalse(AppleIds.isTeamId("ABCDE1234"))
        assertTrue(AppleIds.isIssuerId("69a6de7e-1234-47e3-e053-5b8c7c11a4d1"))
        assertFalse(AppleIds.isIssuerId("nope"))
        assertEquals("2X9R4HXF34", AppleIds.keyIdFromFileName("AuthKey_2X9R4HXF34.p8"))
        assertNull(AppleIds.keyIdFromFileName("AuthKey_short.p8"))
        assertNull(AppleIds.keyIdFromFileName("mykey.p8"))
        assertTrue(AppleIds.looksLikeP8(fixture("AuthKey_2X9R4HXF34.p8").readBytes()))
        assertFalse(AppleIds.looksLikeP8("hello".toByteArray()))
    }

    @Test fun developerIdNames() {
        val a = AppleIds.parseDeveloperIdName("Developer ID Application: Jane Doe (ABCDE12345)")
        assertEquals(AppleIds.DeveloperIdName.Kind.APPLICATION, a?.kind)
        assertEquals("ABCDE12345", a?.teamId)
        assertEquals(AppleIds.DeveloperIdName.Kind.INSTALLER, AppleIds.parseDeveloperIdName("Developer ID Installer: Jane (Q) Doe (ABCDE12345)")?.kind)
        assertNull(AppleIds.parseDeveloperIdName("Apple Development: Jane Doe (ABCDE12345)"))
    }

    /** Both the older 3DES/RC2 export and the newer AES one open, and a wrong password is told apart from damage. */
    @Test fun inspectsP12s() {
        for (kind in listOf("Application", "Installer")) for (style in listOf("modern", "legacy")) {
            val bytes = fixture("devid-$kind-$style.p12").readBytes()
            val ok = assertIs<P12.Result.Ok>(P12.inspect(bytes, "fixture-pass"), "$kind $style")
            assertEquals("Developer ID $kind: Example Dev (ABCDE12345)", ok.commonName)
            assertEquals(P12.Result.WrongPassword, P12.inspect(bytes, "wrong"), "$kind $style")
        }
        assertIs<P12.Result.Failed>(P12.inspect("not a p12".toByteArray(), "x"))
    }
}

class NotesTest {
    @Test fun keystoreNotesRoundTrip() {
        val text = KeystoreNotes.text("au12/Siphon", "Siphon-release.jks", "siphon", "PW123abc", LocalDate.of(2026, 12, 20))
        assertTrue(text.startsWith("Android release keystore for au12/Siphon\nCreated by Bitting on 2026-12-20\n"))
        val p = assertNotNull(KeystoreNotes.parse(text))
        assertEquals("au12/Siphon", p.repo)
        assertEquals("Siphon-release.jks", p.file)
        assertEquals("siphon", p.alias)
        assertEquals("PW123abc", p.storePassword)
        assertEquals("PW123abc", p.keyPassword)
        assertNull(KeystoreNotes.parse("just some text"))
    }

    /** Exactly what the Mac app writes (Sources/BittingCore/Android.swift). */
    @Test fun readsTheMacAppsNotes() {
        val mac = "Android release keystore for au12/Tidepool\nCreated by Bitting on 2026-12-19\n\n" +
            "File:            Tidepool-release.jks\nKey alias:       tidepool\nStore password:  Abc123Def456\nKey password:    Abc123Def456\n\n" +
            "GitHub secrets:\n  ANDROID_KEYSTORE_BASE64    base64 of Tidepool-release.jks\n"
        val p = assertNotNull(KeystoreNotes.parse(mac))
        assertEquals("tidepool", p.alias)
        assertEquals("Abc123Def456", p.storePassword)
    }

    @Test fun appleNotes() {
        val t = AppleNotes.text("ABCDE12345", "2X9R4HXF34", "69a6de7e-1234-47e3-e053-5b8c7c11a4d1", listOf("AuthKey_2X9R4HXF34.p8"))
        assertTrue(t.contains("AuthKey_2X9R4HXF34.p8"))
        assertFalse(t.contains("password:", ignoreCase = true))
        val p = AppleNotes.parse(t)
        assertEquals("ABCDE12345", p.teamId)
        assertEquals("2X9R4HXF34", p.keyId)
        assertEquals("69a6de7e-1234-47e3-e053-5b8c7c11a4d1", p.issuerId)
        assertNull(AppleNotes.parse("Team ID:     -\n").teamId)
    }
}
