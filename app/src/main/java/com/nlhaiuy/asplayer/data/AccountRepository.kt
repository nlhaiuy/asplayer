package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.HostAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import com.nlhaiuy.asplayer.R

/**
 * ASMRONE 账号的单一数据源：登录状态、令牌与站点地址。
 * 登录/退出引发的列表清理、收藏同步等副作用由 OnlineViewModel 在事件里编排。
 */
class AccountRepository(
    private val context: android.content.Context,
    private val store: Store,
    private val client: OnlineClient,
) {
    private val _account = MutableStateFlow(store.onlineUser)
    val account: StateFlow<String?> = _account.asStateFlow()

    val current: String? get() = _account.value

    /** 当前用的站点地址（用户改过就用改过的，否则第一个默认地址）。 */
    val host: String get() = client.preferred ?: client.defaults.first()

    /** 登录/退出/换地址先于 secrets 灌入发生时，后台刷新不得覆盖新状态。 */
    @Volatile private var touched = false

    init {
        client.token = store.onlineToken
        // 冷启动治本：secrets 后台灌入不挡首帧；灌入完成（且旧令牌迁移跑完
        // 的读法 secret() 主库兜底）后刷新登录态，构造时空镜像不缓存成真值
        if (!store.secretsLoaded.value) {
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
                store.awaitSecrets()
                if (!touched) {
                    client.token = store.onlineToken
                    _account.value = store.onlineUser
                }
            }
        }
        // 旧存档地址过一遍新校验（审计 23）：http/畸形地址直接弃用回默认，
        // 不让旧令牌继续发往未经校验的主机；用户可在账号面板重新填 https 地址
        client.preferred = when (val parsed = HostAddress.parse(store.onlineHost ?: "")) {
            is HostAddress.Result.Valid -> parsed.address
            else -> null
        }
        // 主 prefs 未灌入时 onlineHost 是空镜像，不回写覆盖真值
        if (store.ready.value && client.preferred != store.onlineHost) store.onlineHost = client.preferred
    }

    /** 返回错误提示，成功时为 null。令牌等落盘才算登录成功（审计 7）。 */
    suspend fun login(name: String, password: String): String? = try {
        val result = withContext(Dispatchers.IO) { client.login(name.trim(), password) }
        // 成功才置 touched：失败不挡 secrets 灌入后的存量登录态刷新
        touched = true
        store.saveOnlineAccountNow(result.token, result.name)
        client.token = result.token
        _account.value = result.name
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: context.getString(R.string.account_repository_result_1)
    }

    /** 退出：内存令牌立即清，落盘等完成才返回，被杀不复活登录态。 */
    suspend fun logout() {
        touched = true
        client.token = null
        _account.value = null
        store.saveOnlineAccountNow(null, null)
    }

    /** 改接口地址的结果：生效地址、是否因此退出登录、或校验错误。 */
    data class HostChange(
        val effective: String,
        val clearedLogin: Boolean = false,
        val error: String? = null,
    )

    /**
     * 设置接口地址（空串=恢复默认，审计 23）：
     * - 先解析校验，只接受 https（见 HostAddress），无效不改任何状态；
     * - 换到不同来源（主机/端口变化）时先清旧令牌与登录态，
     *   旧实例的令牌绝不发往新主机，界面应先提示用户将退出登录；
     * - 同来源只改路径不退出。
     */
    suspend fun setHost(address: String): HostChange {
        // 换地址判定要读真令牌：secrets 未灌入先等它，不拿空镜像判「未登录」
        store.awaitSecrets()
        if (client.token == null) client.token = store.onlineToken
        val target = when (val parsed = HostAddress.parse(address)) {
            is HostAddress.Result.Invalid -> return HostChange(host, error = context.getString(parsed.reasonRes))
            is HostAddress.Result.Default -> null
            is HostAddress.Result.Valid -> parsed.address
        }
        val effective = target ?: client.defaults.first()
        // 校验通过、确实要改地址才置 touched：无效输入不挡存量登录态刷新
        touched = true
        val cleared = client.token != null && !HostAddress.sameOrigin(host, effective)
        if (cleared) logout()
        client.preferred = target
        store.onlineHost = target
        return HostChange(effective, clearedLogin = cleared)
    }

    /** 请求成功后把客户端实际用的地址存下来，下次直接用。 */
    fun rememberHost() {
        store.onlineHost = client.preferred
    }
}
