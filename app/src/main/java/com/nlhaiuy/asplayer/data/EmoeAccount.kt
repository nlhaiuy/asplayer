package com.nlhaiuy.asplayer.data

import com.nlhaiuy.asplayer.core.PROGRESS
import com.nlhaiuy.asplayer.core.SitePost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.nlhaiuy.asplayer.R

/**
 * EMOE 账号的单一数据源：登录状态、令牌存取、云端标记/历史的拉取与推送。
 * 架子（收藏/进度/历史）的合并与落盘在 [SiteBrowse]，这里只管账号与接口。
 *
 * 语义与 ASMRONE 对齐：收藏 = 云端标记 marked（想听），进度五档同 PROGRESS；
 * EMOE 没有 ASMRONE 的系统播放列表，收藏与想听是同一状态，界面两处同步显示。
 */
class EmoeAccountRepository(
    private val context: android.content.Context,
    private val store: Store,
    private val client: EmoeClient,
) {
    private val _account = MutableStateFlow(store.emoeUser)
    val account: StateFlow<String?> = _account.asStateFlow()

    val current: String? get() = _account.value
    val loggedIn: Boolean get() = _account.value != null && client.token != null

    /** 登录/退出先于 secrets 灌入发生时，后台刷新不得覆盖新状态。 */
    @Volatile private var touched = false

    init {
        client.token = store.emoeToken
        if (client.token == null) _account.value = null
        // 冷启动治本：secrets 后台灌入后刷新登录态，空镜像不缓存成真值
        if (!store.secretsLoaded.value) {
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
                store.awaitSecrets()
                if (!touched) {
                    client.token = store.emoeToken
                    _account.value = if (client.token == null) null else store.emoeUser
                }
            }
        }
    }

    /** 返回错误提示，成功时为 null。账号由站长创建，无自助注册。令牌等落盘（审计 7）。 */
    suspend fun login(name: String, password: String): String? = try {
        val result = client.login(name.trim(), password)
        // 成功才置 touched：失败不挡 secrets 灌入后的存量登录态刷新
        touched = true
        store.saveEmoeAccountNow(result.token, result.name)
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
        store.saveEmoeAccountNow(null, null)
    }

    /**
     * 启动/同步前验令牌：游客或失效就清掉本地登录态，返回是否仍登录。
     * 验证途中账号已切换（令牌变了）时不登出新账号，直接报未登录让调用方中止。
     */
    suspend fun verify(): Boolean {
        if (!loggedIn) return false
        val token = client.token
        val name = client.me()
        if (client.token != token) return false
        if (name == null) {
            logout()
            return false
        }
        if (name != _account.value) {
            store.saveEmoeAccountNow(client.token, name)
            _account.value = name
        }
        return true
    }

    /** 异步请求途中账号切换的守卫：令牌或账号变了就抛错，旧结果不写进新空间。 */
    private fun checkSameAccount(user: String?, token: String?) {
        if (_account.value != user || client.token != token) {
            throw IllegalStateException(context.getString(R.string.emoe_account_check_same_account_1))
        }
    }

    /**
     * 云端全部收听标记：五档逐档拉完（每档最多 20 页，防异常分页无限拉），
     * 按档位顺序合并去重。收藏架就是其中 progress=marked 的子集。
     */
    suspend fun fetchMarked(): List<SitePost> {
        val user = current
        val token = client.token
        val all = mutableListOf<SitePost>()
        for ((progress, _) in PROGRESS) {
            var page = 1
            while (page <= 20) {
                checkSameAccount(user, token)
                val result = client.reviews(progress, page)
                all += result.items
                if (!result.hasNext || result.items.isEmpty()) break
                page++
            }
        }
        return all.distinctBy { it.key }
    }

    suspend fun fetchHistory(): List<SitePost> {
        val user = current
        val token = client.token
        val history = client.history()
        checkSameAccount(user, token)
        return history
    }

    /** 播放上报云端历史；未登录直接返回，失败由调用方吞掉不打扰播放。 */
    suspend fun pushHistory(post: SitePost, titles: List<String>, index: Int, seconds: Int) {
        if (!loggedIn) return
        checkSameAccount(current, client.token)
        val id = post.key.removePrefix("emoe:").toLongOrNull() ?: return
        client.reportHistory(id, titles, index, seconds)
    }

    /** 推送一部的标记变更（null 清除）；未登录直接返回。 */
    suspend fun pushProgress(post: SitePost, progress: String?) {
        val user = current ?: return
        checkSameAccount(user, client.token)
        val id = post.key.removePrefix("emoe:").toLongOrNull() ?: return
        client.setProgress(user, id, progress)
    }
}
