package com.kutv.music

import androidx.test.platform.app.InstrumentationRegistry
import com.kutv.music.direct.*
import com.kutv.music.video.KugouMvStreamResolver
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Real public MV diagnostics, opt-in; never logs identifiers, URLs or credentials. */
class KugouMvLiveSmokeTest {
    @Test fun publicHomeMvResolvesThroughProductionProtocol() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("kutvLiveKugouMv") == "true")
        AppGraph.initialize(InstrumentationRegistry.getInstrumentation().targetContext)
        val trace = mutableListOf<String>()
        val transport = OkHttpKugouTransport()
        val client = KugouHttpClient(AppGraph.deviceStore::getOrCreate, { null },
            transport = KugouTransport { request ->
                val response = transport.execute(request)
                val body = runCatching { JSONObject(response.body) }.getOrNull()
                trace += "${java.net.URI(request.url).path}:http=${response.statusCode};${shape(body, 0)}"
                response
            })
        val feed = KugouDirectApi(client, { null }).home()
        val id = (feed.newSongs + feed.daily).firstNotNullOfOrNull { it.mvId }
        assertNotNull("No live MV available on public home", id)
        val resolver = KugouMvStreamResolver(client, AppGraph.deviceStore::getOrCreate, { null })
        val result = resolver.resolve(id!!, "hd")
        val failure = result.exceptionOrNull()
        val category = (failure as? KugouNetworkException)?.kind?.name ?: failure?.javaClass?.simpleName
        assertTrue("MV resolution failed: category=$category; ${trace.joinToString("; ")}", result.isSuccess)
        val stream = result.getOrThrow()
        assertTrue(KugouDomainPolicy.isAllowedMediaUrl(stream.url))
        assertEquals("video/mp4", stream.mimeType)
        assertTrue("Resolved tier must be one advertised by the video", stream.quality in stream.availableQualities)
        assertTrue(stream.availableQualities.all { it in setOf("fhd", "hd", "qhd", "sd", "ld") })
    }

    private fun shape(value: Any?, depth: Int): String = when {
        depth > 5 -> "..."
        value is JSONObject -> value.keys().asSequence().take(25).joinToString(prefix = "{", postfix = "}") {
            "${if (it.matches(Regex("[a-fA-F0-9]{32}"))) "hash-key" else it}:${shape(value.opt(it), depth + 1)}"
        }
        value is JSONArray -> "[${value.length()};${shape(value.opt(0), depth + 1)}]"
        value is String -> if (value.startsWith("http"))
            "string:${runCatching { java.net.URI(value).scheme }.getOrNull()}:mediaAllowed=${KugouDomainPolicy.isAllowedMediaUrl(value)}" else "string"
        value is Number -> "number"
        value is Boolean -> "boolean"
        else -> "null"
    }
}
