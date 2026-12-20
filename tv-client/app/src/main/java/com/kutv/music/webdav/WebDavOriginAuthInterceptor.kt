package com.kutv.music.webdav

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Registered as an OkHttp network interceptor so Basic Auth is evaluated on
 * every redirect hop. When AList/OpenList answers with a 302 to a signed OSS/CDN
 * host, the redirected request no longer matches the configured WebDAV origin
 * and therefore receives no Authorization header.
 */
class WebDavOriginAuthInterceptor(
    private val accountsProvider: () -> List<WebDavAccount>,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("Authorization") != null) {
            return chain.proceed(request)
        }
        val url = request.url.toString()
        val matched = accountsProvider().firstOrNull { it.matchesOriginAndPath(url) }
        val authHeader = matched?.basicAuthHeader()
        val outbound = if (authHeader != null) {
            request.newBuilder()
                .header("Authorization", authHeader)
                .build()
        } else {
            request
        }
        return chain.proceed(outbound)
    }
}
