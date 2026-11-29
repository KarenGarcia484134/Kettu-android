package sh.kettu.kit.account

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.str
import sh.kettu.kit.remote.MemorySecretStore
import sh.kettu.kit.remote.SecretStore
import java.net.URI
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class AccountTest {

    private class FakeAccountServer {
        private val lock = Any()
        val codes = HashMap<String, String>()
        val refreshTokens = HashMap<String, Pair<Int, Boolean>>()
        val accessTokens = HashMap<String, Int>()
        val revokedFamilies = HashMap<Int, String>()
        var families = 0
        var refreshes = 0
        val revokes = mutableListOf<String>()
        var profileName: String? = "Ada"
        val others = mutableListOf(Triple("cli-mac", "desktop", "Mac Studio"))
        var exchangeError: Pair<Int, String>? = null
        val reports = mutableListOf<Map<String, ByteArray>>()
        val reportTimeouts = mutableListOf<Long?>()
        var rejectReportsWithUnauthorized: Boolean = false

        val baseUrl = "https://www.kettu.test"

        fun service(nowMs: () -> Long = System::currentTimeMillis): AccountService =
            AccountService(
                baseUrl = baseUrl,
                fetcher = { req ->
                    delay(15)
                    handle(req)
                },
                nowMs = nowMs,
            )

        fun approve(signInUrl: String): String {
            val query = KettuAccount.parseQueryParams(signInUrl)
            val code = "code-${UUID.randomUUID()}"
            synchronized(lock) {
                codes[code] = query["code_challenge"] ?: ""
            }
            return "${AccountService.DEFAULT_REDIRECT_URI}?code=$code&state=${query["state"]}"
        }

        private fun handle(req: AccountHttpRequest): AccountHttpResponse {
            val path = URI(req.url).path
            val isMultipart = req.contentType?.startsWith("multipart/") == true
            val form = if (isMultipart) emptyMap() else parseForm(req.body?.toString(Charsets.UTF_8) ?: "")
            val (status, body) = synchronized(lock) {
                when {
                    path == "/api/oauth/token" -> handleToken(form)
                    path == "/api/oauth/revoke" -> {
                        val tok = form["token"] ?: ""
                        revokes.add(tok)
                        refreshTokens[tok]?.first?.let { revokedFamilies[it] = "signed_out" }
                        200 to ""
                    }
                    path == "/api/v1/me" -> {
                        if (bearer(req) == null) return@synchronized invalidToken
                        val nameJson = profileName?.let { "\"$it\"" } ?: "null"
                        200 to """{"account":{"id":"account-a","email":"ada@example.com","name":$nameJson,"avatarUrl":"/api/v1/avatars/a.webp"},"subscription":{"status":"none"},"plan":{"id":"free","name":"Free","maxDevices":3,"storageBytes":104857600},"usage":{"devices":2,"storageBytes":1024}}"""
                    }
                    path == "/api/v1/me/clients" && req.method == "GET" -> {
                        val fam = bearer(req) ?: return@synchronized invalidToken
                        val own = """{"id":"family-$fam","kind":"android","name":"Pixel 9","os":"Android 15","current":true}"""
                        val rest = others.map { (id, kind, name) ->
                            """{"id":"$id","kind":"$kind","name":"$name","os":"macOS 26","version":"0.3.0","lastUsedAt":"2026-11-08T09:41:00.000Z","current":false}"""
                        }
                        200 to """{"clients":[${(listOf(own) + rest).joinToString(",")}]}"""
                    }
                    path.startsWith("/api/v1/me/clients/") && req.method == "DELETE" -> {
                        if (bearer(req) == null) return@synchronized invalidToken
                        val id = path.removePrefix("/api/v1/me/clients/")
                        val removed = others.removeIf { it.first == id }
                        if (removed) 204 to "" else 404 to """{"error":"client_not_found","message":"Not found"}"""
                    }
                    path == "/api/v1/relay/token" && req.method == "POST" -> {
                        if (bearer(req) == null) return@synchronized invalidToken
                        200 to """{"token":"kr1.opaque-relay-token","expiresAt":1763203600000}"""
                    }
                    path == "/api/v1/reports" && req.method == "POST" -> {
                        reportTimeouts.add(req.timeoutMs)
                        if (rejectReportsWithUnauthorized || bearer(req) == null) return@synchronized unauthorizedReport
                        val ct = req.contentType ?: ""
                        val boundary = ct.removePrefix("multipart/form-data; boundary=")
                        val parts = parseMultipart(req.body ?: ByteArray(0), boundary)
                        val bundle = parts["bundle"] ?: ByteArray(0)
                        val hasZipLocalHeader = bundle.size >= 4 &&
                            bundle[0] == 0x50.toByte() &&
                            bundle[1] == 0x4b.toByte() &&
                            bundle[2] == 0x03.toByte() &&
                            bundle[3] == 0x04.toByte()
                        if (!hasZipLocalHeader) {
                            return@synchronized 400 to """{"error":"invalid_request","message":"`bundle` must be a zip file."}"""
                        }
                        reports.add(parts)
                        201 to """{"id":"KR-7ZQ4MX"}"""
                    }
                    else -> 404 to """{"error":"not_found","message":"Not found"}"""
                }
            }
            return AccountHttpResponse(statusCode = status, body = body.toByteArray(Charsets.UTF_8))
        }

        private fun bearer(req: AccountHttpRequest): Int? {
            val auth = req.headers["Authorization"] ?: return null
            val token = auth.removePrefix("Bearer ")
            val fam = accessTokens[token] ?: return null
            return if (fam in revokedFamilies) null else fam
        }

        private fun handleToken(form: Map<String, String>): Pair<Int, String> {
            fun issue(family: Int): Pair<Int, String> {
                val access = "access-${UUID.randomUUID()}"
                val refresh = "refresh-${UUID.randomUUID()}"
                accessTokens[access] = family
                refreshTokens[refresh] = family to false
                return 200 to """{"access_token":"$access","token_type":"Bearer","expires_in":3600,"refresh_token":"$refresh"}"""
            }
            if (form["client_id"] != AccountService.DEFAULT_CLIENT_ID) {
                return 401 to """{"error":"invalid_client","error_description":"Unknown client_id"}"""
            }
            return when (form["grant_type"]) {
                "authorization_code" -> {
                    exchangeError?.let { return it }
                    val challenge = codes.remove(form["code"] ?: "")
                        ?: return 400 to """{"error":"invalid_grant","error_description":"Not valid"}"""
                    val verifier = form["code_verifier"] ?: ""
                    if (form["redirect_uri"] != AccountService.DEFAULT_REDIRECT_URI || PKCE.fromVerifier(verifier).challenge != challenge) {
                        return 400 to """{"error":"invalid_grant","error_description":"PKCE mismatch"}"""
                    }
                    families += 1
                    issue(families)
                }
                "refresh_token" -> {
                    refreshes += 1
                    val tok = form["refresh_token"] ?: ""
                    val entry = refreshTokens[tok]
                        ?: return 400 to """{"error":"invalid_grant","error_description":"Not valid"}"""
                    revokedFamilies[entry.first]?.let { reason ->
                        return 400 to """{"error":"invalid_grant","error_description":"Signed out","reason":"$reason"}"""
                    }
                    if (entry.second) {
                        revokedFamilies[entry.first] = "refresh_token_reused"
                        return 400 to """{"error":"invalid_grant","error_description":"Used twice","reason":"refresh_token_reused"}"""
                    }
                    refreshTokens[tok] = entry.first to true
                    issue(entry.first)
                }
                else -> 400 to """{"error":"unsupported_grant_type","error_description":"Unsupported"}"""
            }
        }

        private fun parseForm(text: String): Map<String, String> =
            KettuAccount.parseQueryParams("https://x/?$text")

        private fun parseMultipart(body: ByteArray, boundary: String): Map<String, ByteArray> {
            val raw = body.toString(Charsets.ISO_8859_1)
            val delim = "--$boundary"
            val parts = LinkedHashMap<String, ByteArray>()
            for (chunk in raw.split(delim)) {
                val idx = chunk.indexOf("\r\n\r\n")
                if (idx < 0) continue
                val head = chunk.substring(0, idx)
                val match = Regex("""name="([^"]+)"""").find(head) ?: continue
                val valueStr = chunk.substring(idx + 4).removeSuffix("\r\n")
                parts[match.groupValues[1]] = valueStr.toByteArray(Charsets.ISO_8859_1)
            }
            return parts
        }

        private val invalidToken = 401 to """{"error":"invalid_token","message":"Invalid token"}"""
        private val unauthorizedReport = 401 to """{"error":"unauthorized","message":"The access token is missing, expired or revoked."}"""
    }

    @Test
    fun `PKCE 严格遵循 RFC 7636 S256 标准向量`() {
        val pkce = PKCE.fromVerifier("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", pkce.challenge)

        val generated = PKCE.generate()
        assertEquals(43, generated.verifier.length)
        assertEquals(PKCE.fromVerifier(generated.verifier).challenge, generated.challenge)
        assertNotEquals(generated.verifier, PKCE.generate().verifier)
    }

    @Test
    fun `KettuAccount 完整登录、单飞刷新、接口调用、报告提交与登出测试`() = runBlocking {
        val server = FakeAccountServer()
        val secrets = MemorySecretStore()
        val clientInfo = AccountClientInfo(name = "Pixel 9", os = "Android 15", arch = "arm64", version = "0.1.0")
        val account = KettuAccount(
            service = server.service(),
            store = AccountStore(secrets),
            client = clientInfo,
            language = { "en" },
        )

        var openedUrl: String? = null
        val status = account.signIn { url ->
            openedUrl = url
            server.approve(url)
        }
        assertNotNull(openedUrl)
        assertTrue(openedUrl!!.startsWith("https://www.kettu.test/signin/app/?"))
        val query = KettuAccount.parseQueryParams(openedUrl!!)
        assertEquals(AccountService.DEFAULT_CLIENT_ID, query["client_id"])
        assertEquals(AccountService.DEFAULT_REDIRECT_URI, query["redirect_uri"])
        assertEquals("S256", query["code_challenge_method"])
        val parsedClient = Json.parseToJsonElement(query["client_info"]!!).jsonObject
        assertEquals("android", parsedClient.str("kind"))
        assertEquals("Pixel 9", parsedClient.str("name"))

        val signedIn = status.accountOrNull!!
        assertEquals("ada@example.com", signedIn.profile.email)
        assertEquals("Ada", signedIn.profile.displayName)
        assertEquals("https://www.kettu.test/api/v1/avatars/a.webp", signedIn.profile.avatarUrl)
        assertEquals(AccountPlan("free", "Free", 3, 104_857_600L), signedIn.plan)
        assertEquals(AccountUsage(2, 1024L), signedIn.usage)
        assertEquals("https://www.kettu.test/account/devices/", account.page("/account/devices/"))

        // 客户端列表与下线设备
        val clients = account.clients()
        assertEquals(2, clients.size)
        assertTrue(clients[0].current)
        assertEquals(AccountClient.Kind.ANDROID, clients[0].kind)
        assertTrue(clients[1].isComputer)
        account.signOutClient("cli-mac")
        assertEquals(1, account.clients().size)

        // 中继令牌
        val rt = account.relayToken()
        assertEquals("kr1.opaque-relay-token", rt.token)
        assertEquals(1763203600000L, rt.expiresAtMs)

        // multipart 问题报告上传
        val zipBytes = byteArrayOf(0x50, 0x4b, 0x03, 0x04, 1, 2, 3)
        val reportId = account.submitReport(zipBytes, "重连缓慢", "0.1.0", "android")
        assertEquals("KR-7ZQ4MX", reportId)
        assertEquals(1, server.reports.size)
        assertArrayEquals(zipBytes, server.reports[0]["bundle"])
        assertEquals("重连缓慢", server.reports[0]["description"]?.toString(Charsets.UTF_8))

        // 并发单飞刷新测试（重新加载账号并模拟立即过期时钟）
        val expiredAccount = KettuAccount(
            service = server.service(nowMs = { 0L }),
            store = AccountStore(secrets),
            client = clientInfo,
            language = { "en" },
            nowMs = { Long.MAX_VALUE / 2 },
        )
        val tokens = (1..6).map { async { expiredAccount.accessToken() } }.awaitAll().toSet()
        assertEquals(1, tokens.size)
        assertNotNull(tokens.first())
        assertEquals(1, server.refreshes)

        // 登出后撤销令牌并清除本地凭据
        expiredAccount.signOut()
        assertEquals(AccountStatus.PlainSignedOut, expiredAccount.status.value)
        assertNull(secrets.read(AccountStore.ITEM_KEY))
        assertEquals(1, server.revokes.size)
    }

    @Test
    fun `登录失败分类：取消、state 不匹配与 device_limit`() = runBlocking {
        val server = FakeAccountServer()
        val account = KettuAccount(
            service = server.service(),
            store = AccountStore(MemorySecretStore()),
            client = AccountClientInfo("Pixel", "Android", "arm64", "0.1.0"),
        )
        assertEquals(AccountStatus.PlainSignedOut, account.signIn { throw SignInCancelledException() })
        assertEquals(
            AccountStatus.SignedOut(reason = null, failure = SignInFailure.SERVICE),
            account.signIn { "${AccountService.DEFAULT_REDIRECT_URI}?code=abc&state=wrong" },
        )
        assertEquals(
            AccountStatus.SignedOut(reason = null, failure = SignInFailure.DEVICE_LIMIT),
            account.signIn { url ->
                val state = KettuAccount.parseQueryParams(url)["state"]
                "${AccountService.DEFAULT_REDIRECT_URI}?error=device_limit&state=$state"
            },
        )
    }

    private fun account(server: FakeAccountServer, secrets: SecretStore) = KettuAccount(
        service = server.service(),
        store = AccountStore(secrets),
        client = AccountClientInfo("Pixel", "Android", "arm64", "0.1.0"),
    )

    /** Starts a sign-in that waits in the browser for good, as when Android ends the app there. */
    private suspend fun CoroutineScope.signInLeftInBrowser(account: KettuAccount): Pair<Job, String> {
        val opened = CompletableDeferred<String>()
        val job = launch(Dispatchers.Default) {
            account.signIn { url ->
                opened.complete(url)
                awaitCancellation()
            }
        }
        return job to opened.await()
    }

    @Test
    fun `a callback after the app was ended signs in with the kept verifier`() = runBlocking {
        val server = FakeAccountServer()
        val secrets = MemorySecretStore()
        val first = account(server, secrets)
        val (left, url) = signInLeftInBrowser(first)
        assertEquals(AccountStatus.SigningIn, first.status.value)

        // A new process: the callback comes with nothing waiting for it.
        val relaunched = account(server, secrets)
        assertEquals(AccountStatus.PlainSignedOut, relaunched.status.value)
        val status = relaunched.completeSignIn(server.approve(url))
        assertEquals("ada@example.com", status?.accountOrNull?.profile?.email)
        assertEquals(status, relaunched.status.value)
        assertNotNull(AccountStore(secrets).read()?.refreshToken)
        // The kept sign-in is used once.
        assertNull(secrets.read(AccountStore.PENDING_KEY))
        assertNull(relaunched.completeSignIn(server.approve(url)))
        left.cancel()
    }

    @Test
    fun `a callback of another sign-in is refused and ends the kept one`() = runBlocking {
        val server = FakeAccountServer()
        val secrets = MemorySecretStore()
        val (left, _) = signInLeftInBrowser(account(server, secrets))
        val relaunched = account(server, secrets)
        assertEquals(
            AccountStatus.SignedOut(reason = null, failure = SignInFailure.SERVICE),
            relaunched.completeSignIn("${AccountService.DEFAULT_REDIRECT_URI}?code=abc&state=forged"),
        )
        assertNull(secrets.read(AccountStore.PENDING_KEY))
        left.cancel()
    }

    @Test
    fun `nothing is completed without a sign-in that was started`() = runBlocking {
        val server = FakeAccountServer()
        val account = account(server, MemorySecretStore())
        assertNull(account.completeSignIn("${AccountService.DEFAULT_REDIRECT_URI}?code=abc&state=s"))
        assertEquals(AccountStatus.PlainSignedOut, account.status.value)
    }

    @Test
    fun `a sign-in the user cancelled is not completed later`() = runBlocking {
        val server = FakeAccountServer()
        val secrets = MemorySecretStore()
        val account = account(server, secrets)
        var opened = ""
        assertEquals(
            AccountStatus.PlainSignedOut,
            account.signIn { url ->
                opened = url
                throw SignInCancelledException()
            },
        )
        assertNull(account.completeSignIn(server.approve(opened)))
        assertEquals(AccountStatus.PlainSignedOut, account.status.value)
    }

    @Test
    fun `a sign-in whose page went away completes from its callback`() = runBlocking {
        val server = FakeAccountServer()
        val secrets = MemorySecretStore()
        val account = account(server, secrets)
        val (left, url) = signInLeftInBrowser(account)
        left.cancelAndJoin()
        assertEquals(AccountStatus.PlainSignedOut, account.status.value)
        val status = account.completeSignIn(server.approve(url))
        assertTrue(status is AccountStatus.SignedIn)
    }

    @Test
    fun `submitReport uses upload timeout and rejects empty EOCD zip bundles`() = runBlocking {
        val server = FakeAccountServer()
        val account = account(server, MemorySecretStore())
        val status = account.signIn { url -> server.approve(url) }
        assertTrue(status is AccountStatus.SignedIn)

        // An empty 0-entry ZIP written by ZipOutputStream starts with EOCD (PK\x05\x06) instead of
        // a local file header (PK\x03\x04), which the backend rejects with 400 invalid_request.
        val emptyZipEocd = byteArrayOf(
            0x50, 0x4b, 0x05, 0x06, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
        )
        val err = assertThrows(AccountServiceException::class.java) {
            runBlocking {
                account.submitReport(emptyZipEocd, "Empty archive", "0.0.11", "android 15")
            }
        }
        assertEquals("invalid_request", err.code)
        assertEquals(400, err.status)
        assertEquals(listOf(AccountService.REPORT_UPLOAD_TIMEOUT_MS), server.reportTimeouts)

        val validZip = byteArrayOf(0x50, 0x4b, 0x03, 0x04, 0x14, 0x00)
        val id = account.submitReport(validZip, "Valid archive", "0.0.11", "android 15")
        assertEquals("KR-7ZQ4MX", id)
        assertEquals(1, server.reports.size)
        assertEquals(
            listOf(AccountService.REPORT_UPLOAD_TIMEOUT_MS, AccountService.REPORT_UPLOAD_TIMEOUT_MS),
            server.reportTimeouts,
        )
    }

    @Test
    fun `submitReport refreshes access token and retries on 401 unauthorized`() = runBlocking {
        val server = FakeAccountServer()
        val account = account(server, MemorySecretStore())
        assertTrue(account.signIn { url -> server.approve(url) } is AccountStatus.SignedIn)

        // Expire only the cached access token server-side while keeping the refresh token valid.
        server.accessTokens.clear()
        val validZip = byteArrayOf(0x50, 0x4b, 0x03, 0x04, 0x14, 0x00)
        val id = account.submitReport(validZip, "Report after token expiry", "0.0.11", "android 15")

        assertEquals("KR-7ZQ4MX", id)
        assertEquals(1, server.refreshes)
        assertEquals(1, server.reports.size)
        assertTrue(account.status.value is AccountStatus.SignedIn)
    }

    @Test
    fun `submitReport preserves sign-in if unauthorized persists after refresh`() = runBlocking {
        val server = FakeAccountServer()
        val account = account(server, MemorySecretStore())
        assertTrue(account.signIn { url -> server.approve(url) } is AccountStatus.SignedIn)

        server.rejectReportsWithUnauthorized = true
        val validZip = byteArrayOf(0x50, 0x4b, 0x03, 0x04, 0x14, 0x00)
        val err = assertThrows(AccountServiceException::class.java) {
            runBlocking {
                account.submitReport(validZip, "Still unauthorized", "0.0.11", "android 15")
            }
        }
        assertEquals("unauthorized", err.code)
        assertEquals(401, err.status)
        assertEquals(1, server.refreshes)
        assertTrue(account.status.value is AccountStatus.SignedIn)
    }
}
