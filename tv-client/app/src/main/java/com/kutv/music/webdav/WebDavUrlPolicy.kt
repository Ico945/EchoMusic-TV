package com.kutv.music.webdav

import java.net.URI

/**
 * Enforces HTTPS for public WebDAV servers while permitting cleartext HTTP on
 * local/private networks (home NAS, AList/OpenList, router Samba-WebDAV).
 */
object WebDavUrlPolicy {
    private const val ERROR_PUBLIC_HTTP = "公网网盘请使用 HTTPS，仅局域网地址允许 HTTP"

    fun validateBaseUrl(
        rawUrl: String,
        protocol: DriveProtocol = DriveProtocol.WEBDAV,
    ): Result<String> {
        if (protocol == DriveProtocol.SMB) return validateSmbUrl(rawUrl)
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("请输入 WebDAV 服务器地址"))
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("WebDAV 地址格式无效"))
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return Result.failure(IllegalArgumentException("WebDAV 地址必须以 https:// 或 http:// 开头"))
        }
        if (!uri.rawUserInfo.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("请不要在地址中填写账号密码，请在下方单独填写"))
        }
        val host = uri.host?.trim()?.removePrefix("[")?.removeSuffix("]")?.lowercase()
        if (host.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("WebDAV 地址缺少服务器主机名或 IP"))
        }
        if (scheme == "http" && !isPrivateOrLocalHost(host)) {
            return Result.failure(IllegalArgumentException(ERROR_PUBLIC_HTTP))
        }
        return Result.success(trimmed)
    }

    private fun validateSmbUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("请输入 NAS IP 或 smb:// 地址"))
        val withScheme = if ("://" in trimmed) trimmed else "smb://$trimmed"
        val uri = try {
            URI(withScheme)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("SMB 地址格式无效"))
        }
        if (!uri.scheme.equals("smb", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("SMB 地址必须为 IP[:端口] 或以 smb:// 开头"))
        }
        if (!uri.rawUserInfo.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("请不要在地址中填写账号密码，请在下方单独填写"))
        }
        val host = uri.host?.trim()?.removePrefix("[")?.removeSuffix("]")?.lowercase()
        if (host.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("SMB 地址缺少 NAS IP 或主机名"))
        }
        if (!isPrivateOrLocalHost(host)) {
            return Result.failure(IllegalArgumentException("SMB 仅支持局域网 NAS / 共享地址"))
        }
        val port = if (uri.port > 0) uri.port else 445
        val formattedHost = if (':' in host) "[$host]" else host
        return Result.success("smb://$formattedHost:$port")
    }

    fun isAllowedStreamUrl(url: String): Boolean {
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return false
        }
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme == WebDavAccount.SMB_STREAM_SCHEME) {
            return !uri.host.isNullOrBlank()
        }
        val host = uri.host?.trim()?.removePrefix("[")?.removeSuffix("]")?.lowercase() ?: return false
        if (host.isBlank()) return false
        return when (scheme) {
            "https" -> true
            "http" -> isPrivateOrLocalHost(host)
            else -> false
        }
    }

    fun isPrivateOrLocalHost(rawHost: String): Boolean {
        val host = rawHost.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (host.isEmpty()) return false
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") ||
            host.endsWith(".home") || host.endsWith(".internal")
        ) {
            return true
        }
        val ipv4 = parseIpv4(host)
        if (ipv4 != null) {
            val a = ipv4[0]
            val b = ipv4[1]
            return a == 127 ||
                a == 10 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 169 && b == 254)
        }
        if (':' in host) {
            return host == "::1" ||
                host.startsWith("fc") ||
                host.startsWith("fd") ||
                host.startsWith("fe80:")
        }
        // Single-label hostnames (e.g., "nas", "openlist", "synology") resolve on LAN.
        return '.' !in host
    }

    private fun parseIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || !part.all(Char::isDigit)) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            octets[i] = value
        }
        return octets
    }
}
