package com.kutv.music.update

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GithubUpdateClientTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `fetches latest release apk and verifies sha256 download`() = runBlocking {
        val payload = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4, 1, 2, 3, 4, 5, 6)
        val expectedSha = sha256(payload)
        val downloadUrl = server.url("/download/EchoMusic-TV-v0.5.0-native.11-release.apk").toString()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v0.5.0-native.11",
                      "name": "EchoMusic TV v0.5.0-native.11",
                      "body": "APK: `EchoMusic-TV-v0.5.0-native.11-release.apk`\nSHA-256: `$expectedSha`",
                      "published_at": "2026-12-08T12:00:00Z",
                      "assets": [
                        {
                          "name": "EchoMusic-TV-v0.5.0-native.11-release.apk",
                          "size": ${payload.size},
                          "browser_download_url": "$downloadUrl"
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload)),
        )

        val client = GithubUpdateClient(
            apiBaseUrl = server.url("/api").toString(),
            webBaseUrl = server.url("/web").toString(),
            enforceHostPolicy = false,
        )
        val release = client.fetchLatestRelease("0.5.0-native.10")
        assertEquals("v0.5.0-native.11", release.tagName)
        assertEquals(expectedSha, release.expectedSha256)

        val target = File(tempFolder.root, "updates/EchoMusic-TV-v0.5.0-native.11.apk")
        var lastDone = 0L
        val file = client.downloadApk(release, target) { done, _ -> lastDone = done }

        assertTrue(file.isFile)
        assertEquals(payload.size.toLong(), lastDone)
        assertTrue(payload.contentEquals(file.readBytes()))
        assertFalse(File(file.parentFile, "${file.name}.tmp").exists())
    }

    @Test
    fun `falls back to web release redirect when api is rate limited`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"message":"API rate limit exceeded"}"""))
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/Ico945/EchoMusic-TV/releases/tag/v0.5.0-native.12"),
        )

        val client = GithubUpdateClient(
            apiBaseUrl = server.url("/api").toString(),
            webBaseUrl = server.url("").toString().trimEnd('/'),
            enforceHostPolicy = false,
        )
        val release = client.fetchLatestRelease("0.5.0-native.10")
        assertEquals("v0.5.0-native.12", release.tagName)
        assertEquals("EchoMusic-TV-v0.5.0-native.12-release.apk", release.assetName)
        assertTrue(release.downloadUrl.endsWith("/Ico945/EchoMusic-TV/releases/download/v0.5.0-native.12/EchoMusic-TV-v0.5.0-native.12-release.apk"))
    }

    @Test
    fun `rejects download and cleans temp file when sha256 mismatches`() = runBlocking {
        val payload = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 9, 9, 9, 9)
        val wrongSha = "0".repeat(64)
        val downloadUrl = server.url("/download/bad.apk").toString()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload)),
        )

        val client = GithubUpdateClient(
            apiBaseUrl = server.url("/api").toString(),
            webBaseUrl = server.url("/web").toString(),
            enforceHostPolicy = false,
        )
        val release = GithubReleaseInfo(
            tagName = "v0.5.0-native.11",
            title = "EchoMusic TV v0.5.0-native.11",
            notes = "",
            assetName = "EchoMusic-TV-v0.5.0-native.11-release.apk",
            downloadUrl = downloadUrl,
            assetSizeBytes = payload.size.toLong(),
            expectedSha256 = wrongSha,
            publishedAt = "",
        )
        val target = File(tempFolder.root, "updates/EchoMusic-TV-v0.5.0-native.11.apk")
        val outcome = runCatching { client.downloadApk(release, target) }
        assertTrue(outcome.isFailure)
        assertFalse(target.exists())
        assertFalse(File(target.parentFile, "${target.name}.tmp").exists())
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02X".format(it) }
}
