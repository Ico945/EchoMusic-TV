package com.kutv.music.webdav

import android.annotation.SuppressLint
import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

interface WebDavAccountStore {
    val accounts: StateFlow<List<WebDavAccount>>
    fun list(): List<WebDavAccount>
    fun get(id: String): WebDavAccount?
    fun findMatchingOrigin(url: String): WebDavAccount?
    fun upsert(account: WebDavAccount)
    fun delete(id: String)
}

class MemoryWebDavAccountStore(
    initial: List<WebDavAccount> = emptyList(),
) : WebDavAccountStore {
    private val state = MutableStateFlow(initial)
    override val accounts: StateFlow<List<WebDavAccount>> = state.asStateFlow()

    override fun list(): List<WebDavAccount> = state.value

    override fun get(id: String): WebDavAccount? = state.value.firstOrNull { it.id == id }

    override fun findMatchingOrigin(url: String): WebDavAccount? =
        state.value.firstOrNull { it.matchesOriginAndPath(url) }

    override fun upsert(account: WebDavAccount) {
        synchronized(this) {
            val current = state.value
            val index = current.indexOfFirst { it.id == account.id }
            state.value = if (index >= 0) {
                current.toMutableList().apply { set(index, account) }
            } else {
                current + account
            }
        }
    }

    override fun delete(id: String) {
        synchronized(this) {
            state.value = state.value.filterNot { it.id == id }
        }
    }
}

class EncryptedWebDavAccountStore(
    context: Context,
    masterKey: MasterKey = MasterKey.Builder(context.applicationContext)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build(),
) : WebDavAccountStore {
    private val preferences = EncryptedSharedPreferences.create(
        context.applicationContext,
        FILE,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    private val state = MutableStateFlow(loadPersisted())
    override val accounts: StateFlow<List<WebDavAccount>> = state.asStateFlow()

    override fun list(): List<WebDavAccount> = state.value

    override fun get(id: String): WebDavAccount? = state.value.firstOrNull { it.id == id }

    override fun findMatchingOrigin(url: String): WebDavAccount? =
        state.value.firstOrNull { it.matchesOriginAndPath(url) }

    override fun upsert(account: WebDavAccount) {
        synchronized(this) {
            val current = state.value
            val index = current.indexOfFirst { it.id == account.id }
            val next = if (index >= 0) {
                current.toMutableList().apply { set(index, account) }
            } else {
                current + account
            }
            persist(next)
            state.value = next
        }
    }

    override fun delete(id: String) {
        synchronized(this) {
            val next = state.value.filterNot { it.id == id }
            persist(next)
            state.value = next
        }
    }

    @SuppressLint("UseKtx") // apply() is intentional for disposable corrupt data.
    private fun loadPersisted(): List<WebDavAccount> {
        val raw = preferences.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return runCatching { decode(raw) }.getOrElse {
            preferences.edit().remove(KEY_ACCOUNTS).apply()
            emptyList()
        }
    }

    @SuppressLint("UseKtx") // commit() failure must be observable when saving credentials.
    private fun persist(items: List<WebDavAccount>) {
        check(preferences.edit().putString(KEY_ACCOUNTS, encode(items)).commit()) {
            "Unable to persist WebDAV accounts"
        }
    }

    private fun encode(items: List<WebDavAccount>): String = JSONObject().apply {
        put("version", 1)
        put("accounts", JSONArray().apply {
            items.forEach { account ->
                put(JSONObject().apply {
                    put("id", account.id)
                    put("name", account.name)
                    put("baseUrl", account.normalizedBaseUrl)
                    put("username", account.username)
                    put("password", account.password)
                    put("rootPath", account.normalizedRootPath)
                    put("protocol", account.protocol.name)
                })
            }
        })
    }.toString()

    private fun decode(raw: String): List<WebDavAccount> {
        val json = JSONObject(raw)
        require(json.getInt("version") == 1)
        val array = json.optJSONArray("accounts") ?: return emptyList()
        return buildList {
            repeat(array.length()) { index ->
                val item = array.optJSONObject(index) ?: return@repeat
                val id = item.optString("id").trim()
                val baseUrl = item.optString("baseUrl").trim()
                if (id.isNotEmpty() && baseUrl.isNotEmpty()) {
                    add(
                        WebDavAccount(
                            id = id,
                            name = item.optString("name").trim().ifBlank { "我的网盘" },
                            baseUrl = baseUrl,
                            username = item.optString("username"),
                            password = item.optString("password"),
                            rootPath = item.optString("rootPath", "/"),
                            protocol = runCatching {
                                DriveProtocol.valueOf(item.optString("protocol", DriveProtocol.WEBDAV.name))
                            }.getOrDefault(DriveProtocol.WEBDAV),
                        ),
                    )
                }
            }
        }
    }

    private companion object {
        const val FILE = "kutv_webdav_accounts"
        const val KEY_ACCOUNTS = "webdav.accounts.v1"
    }
}
