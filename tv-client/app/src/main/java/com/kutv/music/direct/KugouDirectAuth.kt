package com.kutv.music.direct

import java.net.URLEncoder
import org.json.JSONObject

interface KugouAuthGateway {
    suspend fun refresh(credentials: KugouCredentials): KugouCredentials =
        throw KugouNetworkException(KugouNetworkErrorKind.SESSION_EXPIRED)
    suspend fun createQr(): KugouQrSession
    suspend fun pollQr(key: String): KugouQrState
    suspend fun getAccount(credentials: KugouCredentials): KugouAccount
}

class KugouDirectAuth(
    private val executor: KugouRequestExecutor,
    private val deviceProvider: (() -> KugouDeviceIdentity)? = null,
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
) : KugouAuthGateway {
    override suspend fun refresh(credentials: KugouCredentials): KugouCredentials {
        val device = checkNotNull(deviceProvider).invoke()
        val now = System.currentTimeMillis()
        val envelope = KugouCryptoExtensions.cryptoAesEncrypt(JSONObject())
        val dev = device.guid.take(10).uppercase()
        val protectedToken = JSONObject().put("clienttime", now / 1000).put("token", credentials.token)
        val body = JSONObject()
            .put("dfid", device.dfid ?: "-")
            .put("p3", KugouCryptoExtensions.encryptWithKey(protectedToken.toString(), "c24f74ca2820225badc01946dba4fdf7"))
            .put("plat", 1)
            .put("t1", KugouCryptoExtensions.encryptWithKey("${credentials.t1.orEmpty()}|$now", "5e4ef500e9597fe004bd09a46d8add98"))
            .put("t2", KugouCryptoExtensions.encryptWithKey("${device.guid}|0f607264fc6318a92b9e13c65db7cd3c|${device.mac}|$dev|$now", "fd14b35e3f81af3817a20ae7adae7020"))
            .put("t3", "MCwwLDAsMCwwLDAsMCwwLDA=")
            .put("pk", KugouCrypto.rsaRawEncrypt(JSONObject().put("clienttime_ms", now)
                .put("key", envelope.key).toString(), KugouCrypto.LITE_PUBLIC_RSA_KEY))
            .put("params", envelope.str).put("userid", credentials.userId).put("clienttime_ms", now).put("dev", dev)
        val raw = executor.execute(KugouRequest("POST", "https://loginserviceretry.kugou.com", "/v5/login_by_token",
            query = mapOf("userid" to credentials.userId, "token" to credentials.token), body = body)).body
        if (raw.optInt("status") != 1) throw KugouNetworkException(KugouNetworkErrorKind.SESSION_EXPIRED)
        val data = raw.optJSONObject("data") ?: throw KugouNetworkException(KugouNetworkErrorKind.DATA)
        val decoded = kugouJsonText(data.opt("secu_params"))?.let {
            KugouCryptoExtensions.cryptoAesDecrypt(it, envelope.key)
        }
        val fields = decoded as? JSONObject
        val owner = fields?.opt("userid") ?: data.opt("userid")
        if (owner != null && owner.toString() != credentials.userId) throw KugouNetworkException(KugouNetworkErrorKind.DATA)
        val token = kugouJsonText(fields?.opt("token")) ?: kugouJsonText(decoded) ?: kugouJsonText(data.opt("token"))
            ?: throw KugouNetworkException(KugouNetworkErrorKind.DATA)
        return credentials.copy(token = token, t1 = kugouJsonText(data.opt("t1")) ?: credentials.t1,
            vipToken = kugouJsonText(fields?.opt("vip_token")) ?: kugouJsonText(data.opt("vip_token")) ?: credentials.vipToken,
            vipType = data.optInt("vip_type", credentials.vipType))
    }

    override suspend fun createQr(): KugouQrSession {
        val qrText = "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=${KugouSigner.APP_ID}&"
        val response = executor.execute(
            KugouRequest.get(
                baseUrl = LOGIN_BASE,
                path = "/v2/qrcode",
                query = linkedMapOf(
                    "appid" to 1001,
                    "type" to 1,
                    "plat" to 4,
                    "qrcode_txt" to qrText,
                    "srcappid" to KugouSigner.SOURCE_APP_ID,
                ),
                signMode = KugouSignMode.WEB,
            ),
        )
        val data = response.body.optJSONObject("data")
            ?: throw KugouNetworkException(KugouNetworkErrorKind.DATA)
        val key = data.optString("qrcode").ifBlank { data.optString("key") }
        if (key.isBlank()) throw KugouNetworkException(KugouNetworkErrorKind.DATA)
        return KugouQrSession(
            key = key,
            qrUrl = "$QR_PAGE?qrcode=${urlEncode(key)}",
            expiresInSeconds = 180,
        )
    }

    override suspend fun pollQr(key: String): KugouQrState {
        require(key.isNotBlank()) { "QR key cannot be blank" }
        val response = executor.execute(
            KugouRequest.get(
                baseUrl = LOGIN_BASE,
                path = "/v2/get_userinfo_qrcode",
                query = linkedMapOf(
                    "plat" to 4,
                    "appid" to KugouSigner.APP_ID,
                    "srcappid" to KugouSigner.SOURCE_APP_ID,
                    "qrcode" to key,
                    "dev" to deviceProvider?.invoke()?.guid?.take(10)?.uppercase(),
                ),
                signMode = KugouSignMode.WEB,
            ),
        )
        return mapQrPayload(response.body)
    }

    override suspend fun getAccount(credentials: KugouCredentials): KugouAccount {
        val now = clockSeconds()
        val protected = KugouCrypto.rsaRawEncrypt(
            JSONObject()
                .put("token", credentials.token)
                .put("clienttime", now)
                .toString(),
        ).uppercase()
        val response = executor.execute(
            KugouRequest(
                method = "POST",
                baseUrl = "https://usercenter.kugou.com",
                path = "/v3/get_my_info",
                // Bind this lookup to its explicit credentials, not a mutable
                // global store belonging to an earlier/later login.
                query = mapOf("plat" to 1, "userid" to credentials.userId, "token" to credentials.token),
                body = JSONObject()
                    .put("visit_time", now)
                    .put("usertype", 1)
                    .put("p", protected)
                    .put("userid", credentials.userId.toLongOrNull() ?: 0L),
                includeCredentials = false,
            ),
        )
        val data = response.body.optJSONObject("data") ?: response.body
        val nickname = data.optString("nickname").ifBlank { data.optString("user_name") }
        val avatar = data.optString("pic").ifBlank { data.optString("avatar") }
        return KugouAccount(
            userId = credentials.userId,
            nickname = privacySafeKugouNickname(credentials.userId, nickname),
            avatarUrl = avatar.takeIf(String::isNotBlank),
            membership = when {
                credentials.vipType >= 2 -> "svip"
                credentials.vipType == 1 -> "vip"
                else -> "none"
            },
        )
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private companion object {
        const val LOGIN_BASE = "https://login-user.kugou.com"
        const val QR_PAGE = "https://h5.kugou.com/apps/loginQRCode/html/index.html"
    }
}
