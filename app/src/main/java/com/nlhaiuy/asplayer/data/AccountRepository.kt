package com.nlhaiuy.asplayer.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * asmr.one 账号的单一数据源：登录状态、令牌与站点地址。
 * 登录/退出引发的列表清理、收藏同步等副作用由 OnlineViewModel 在事件里编排。
 */
class AccountRepository(
    private val store: Store,
    private val client: OnlineClient,
) {
    private val _account = MutableStateFlow(store.onlineUser)
    val account: StateFlow<String?> = _account.asStateFlow()

    val current: String? get() = _account.value

    /** 当前用的站点地址（用户改过就用改过的，否则第一个默认地址）。 */
    val host: String get() = client.preferred ?: client.defaults.first()

    init {
        client.token = store.onlineToken
        client.preferred = store.onlineHost
    }

    /** 返回错误提示，成功时为 null。 */
    suspend fun login(name: String, password: String): String? = try {
        val result = withContext(Dispatchers.IO) { client.login(name.trim(), password) }
        client.token = result.token
        store.onlineToken = result.token
        store.onlineUser = result.name
        _account.value = result.name
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: "登录失败"
    }

    fun logout() {
        client.token = null
        store.onlineToken = null
        store.onlineUser = null
        _account.value = null
    }

    fun setHost(address: String) {
        val value = address.trim().trimEnd('/').takeIf { it.startsWith("http") }
        client.preferred = value
        store.onlineHost = value
    }

    /** 请求成功后把客户端实际用的地址存下来，下次直接用。 */
    fun rememberHost() {
        store.onlineHost = client.preferred
    }
}
