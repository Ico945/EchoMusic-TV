package com.kutv.music.direct.content

import com.kutv.music.direct.*
import java.net.URI
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PrivateLibrarySessionTest {
    private val old = KugouCredentials("42", "fixture-old")
    private val fresh = old.copy(token = "fixture-new")
    private val device = KugouDeviceIdentity("a".repeat(32), "b".repeat(32), "fixture", "fixture-dfid")
    private val store = MemoryKugouCredentialStore().apply { save(old, KugouAccount("42", "fixture")) }
    private var refreshes = 0
    private val sessions = KugouSessionManager(object : KugouAuthGateway {
        override suspend fun refresh(credentials: KugouCredentials): KugouCredentials {
            assertEquals(old, credentials)
            refreshes++
            return fresh
        }
        override suspend fun getAccount(credentials: KugouCredentials) = error("unused")
        override suspend fun createQr() = error("unused")
        override suspend fun pollQr(key: String) = error("unused")
    }, store)
    private fun fixture(name: String) = checkNotNull(javaClass.getResource("/kugou-library/$name.json")).readText()
    private fun api(respond: (KugouRawRequest) -> String): KugouLibraryApi {
        val http = KugouHttpClient({ device }, store::loadCredentials, KugouTransport { KugouRawResponse(200, respond(it)) })
        return KugouLibraryApi(http, http, store::loadCredentials, { device }, sessionManager = sessions)
    }

    @Test fun rejectedWriteRefreshesAndResignsExactlyOnce() = runBlocking {
        val tokens = mutableListOf<String>()
        val api = api { request ->
            val token = JSONObject(request.body!!).getString("token")
            tokens += token
            assertTrue(URI(request.url).query.contains("token=$token"))
            assertEquals("fixture-dfid", request.headers["dfid"])
            if (token == old.token) fixture("session-expired") else """{"status":1,"error_code":0}"""
        }
        api.playlistTracksAdd("1", "fixture", "abc", null, "99")
        assertEquals(listOf(old.token, fresh.token), tokens)
        assertEquals(1, refreshes)
        assertEquals(fresh, store.loadCredentials())
    }

    @Test fun secondRejectionExpiresOnlyCurrentAccount() = runBlocking {
        val api = api { fixture("session-expired") }
        val failure = runCatching { api.userPlaylists(null, 1, 30) }.exceptionOrNull() as KugouNetworkException
        assertEquals(KugouNetworkErrorKind.SESSION_EXPIRED, failure.kind)
        assertEquals(1, refreshes)
        assertNull(store.loadCredentials())
        assertEquals(KugouSessionState.Expired, sessions.state.value)
    }

    @Test fun upstreamBusinessFailureDoesNotExpireSessionOrParseAnEmptyLibrary() = runBlocking {
        val api = api { """{"status":0,"error_code":20028}""" }
        val failure = runCatching { api.userPlaylists(null, 1, 30) }.exceptionOrNull()
        assertEquals(LibraryReadException.Stage.UPSTREAM_STATUS, (failure as LibraryReadException).stage)
        assertEquals(0, refreshes)
        assertEquals(old, store.loadCredentials())
    }

    @Test fun malformedSuccessfulPageKeepsLoginAndReportsShape() = runBlocking {
        val api = api { """{"status":1,"data":{}}""" }
        val failure = runCatching { LibraryMapper.playlistRows(api.userPlaylists(null, 1, 30)) }.exceptionOrNull()
        assertEquals(LibraryReadException.Stage.RESPONSE_SHAPE, (failure as LibraryReadException).stage)
        assertEquals(0, refreshes)
        assertEquals(old, store.loadCredentials())
    }
}
