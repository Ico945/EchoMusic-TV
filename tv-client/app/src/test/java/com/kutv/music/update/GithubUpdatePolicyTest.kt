package com.kutv.music.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubUpdatePolicyTest {
    @Test
    fun `allows only https github and githubusercontent hosts without credentials or custom ports`() {
        assertTrue(GithubUpdatePolicy.isAllowedUrl("https://api.github.com/repos/Ico945/EchoMusic-TV/releases/latest"))
        assertTrue(GithubUpdatePolicy.isAllowedUrl("https://github.com/Ico945/EchoMusic-TV/releases/download/v0.5.0-native.10/app.apk"))
        assertTrue(GithubUpdatePolicy.isAllowedUrl("https://objects.githubusercontent.com/github-production-release-asset-2e65be/123"))
        assertTrue(GithubUpdatePolicy.isAllowedUrl("https://release-assets.githubusercontent.com/file.apk"))

        assertFalse(GithubUpdatePolicy.isAllowedUrl("http://github.com/Ico945/EchoMusic-TV/releases/latest"))
        assertFalse(GithubUpdatePolicy.isAllowedUrl("https://evil.example.com/EchoMusic.apk"))
        assertFalse(GithubUpdatePolicy.isAllowedUrl("https://github.com.evil.com/EchoMusic.apk"))
        assertFalse(GithubUpdatePolicy.isAllowedUrl("https://user@github.com/Ico945/EchoMusic-TV"))
        assertFalse(GithubUpdatePolicy.isAllowedUrl("https://github.com:8443/Ico945/EchoMusic-TV"))
    }

    @Test
    fun `extracts sha256 from asset digest or release body notes`() {
        val hex = "8db9e175b886e7bd7c3a74a9c78eacfa3b2248cdbd1b3104d71ef29ea62d3af1"
        assertEquals(hex.uppercase(), GithubUpdatePolicy.extractSha256("sha256:$hex", null))
        assertEquals(
            hex.uppercase(),
            GithubUpdatePolicy.extractSha256(null, "APK: `EchoMusic.apk`\nSHA-256: `$hex`"),
        )
        assertNull(GithubUpdatePolicy.extractSha256("sha256:short", "no hash here"))
    }

    @Test
    fun `sanitizes tag name into safe apk filename`() {
        assertEquals("EchoMusic-TV-v0.5.0-native.11.apk", GithubUpdatePolicy.safeApkFileName("v0.5.0-native.11"))
        assertEquals("EchoMusic-TV-v1.0_.._x.apk", GithubUpdatePolicy.safeApkFileName("v1.0/../x"))
    }
}
