package com.kutv.music.update

import java.net.URI

/**
 * Host & integrity policy for GitHub Release update checks and APK downloads.
 */
object GithubUpdatePolicy {
    const val REPO_OWNER = "Ico945"
    const val REPO_NAME = "EchoMusic-TV"

    private val sha256FieldRegex = Regex("""sha256:([0-9a-fA-F]{64})""", RegexOption.IGNORE_CASE)
    private val sha256BodyRegex = Regex("""SHA-256:\s*`?([0-9a-fA-F]{64})`?""", RegexOption.IGNORE_CASE)

    fun isAllowedUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (scheme != "https" || uri.userInfo != null || uri.port != -1) return false
        return host == "api.github.com" ||
            host == "github.com" ||
            host.endsWith(".githubusercontent.com")
    }

    fun extractSha256(digest: String?, releaseBody: String?): String? {
        if (!digest.isNullOrBlank()) {
            sha256FieldRegex.find(digest)?.groupValues?.getOrNull(1)?.let {
                return it.uppercase()
            }
        }
        if (!releaseBody.isNullOrBlank()) {
            sha256BodyRegex.find(releaseBody)?.groupValues?.getOrNull(1)?.let {
                return it.uppercase()
            }
        }
        return null
    }

    fun safeApkFileName(tagName: String): String {
        val sanitized = tagName.trim()
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .trim('_')
            .ifBlank { "latest" }
        return "EchoMusic-TV-$sanitized.apk"
    }
}
