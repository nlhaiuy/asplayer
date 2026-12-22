package com.nlhaiuy.asplayer.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.widget.Toast
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.core.Rules
import com.nlhaiuy.asplayer.core.SearchSyntax
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * 收藏的单一数据源：标签/声优/社团收藏与黑白名单跟云端同步（见 [FavoriteSync]）。
 * 账号与设置经 [AccountRepository]/[SettingsRepository] 共享。
 * 云端来的黑白名单不刷新当前列表（滑动中途整表刷新会让已显示作品消失），
 * 新规则影响之后取的页；用户显式改规则时才主动刷新。
 */
class FavoritesRepository(
    private val context: Context,
    private val store: Store,
    client: OnlineClient,
    private val account: AccountRepository,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val _favorites = MutableStateFlow(
        runCatching { AppJson.decodeFromString<List<Favorite>>(store.favorites) }
            .getOrDefault(emptyList()).filter { it.kind.isNotBlank() }
    )
    val favorites: StateFlow<List<Favorite>> = _favorites.asStateFlow()

    private fun readRules() = Rules(
        settings.current.blockWords,
        settings.current.allowWords,
    )

    private fun saveFavorites() {
        store.favorites = AppJson.encodeToString(_favorites.value)
    }

    /** 云端来的黑白名单。 */
    private fun applyRules(rules: Rules) {
        // 按词条集合比较，不按原始字符串：云端回来的顺序/空格不同不算规则变化，
        // 否则每次同步都会误判变更、触发列表刷新，滑动中的作品会消失。
        fun same(a: String, b: String) = SearchSyntax.tokens(a).toSet() == SearchSyntax.tokens(b).toSet()
        val filtersChanged = !same(rules.block, settings.current.blockWords) ||
            !same(rules.allow, settings.current.allowWords)
        if (filtersChanged) {
            settings.update { it.copy(blockWords = rules.block, allowWords = rules.allow) }
        }
    }

    private val favoriteSync = FavoriteSync(
        client, store, scope,
        read = { _favorites.value },
        readRules = ::readRules,
        replace = { list, rules ->
            rules?.let(::applyRules)
            // 云端只有编号：名字先沿用本地已有的，其余等站内目录加载后补；还没有编号的本地收藏原样留着
            val known = _favorites.value.associateBy { it.key }
            val pending = _favorites.value.filter { it.id.isBlank() }
            _favorites.value =
                list.map { f -> if (f.name.isBlank()) f.copy(name = known[f.key]?.name.orEmpty()) else f } + pending
            saveFavorites()
            resolveFavorites(lastCatalog)
        },
    )

    /** 最近一次加载到的站内目录，同步回来时用它补全收藏。 */
    @Volatile
    private var lastCatalog: List<CatalogItem>? = null

    /** 登录后、启动时同步收藏；[onSynced] 在同步尝试结束后调用（用来接着加载目录）。 */
    fun syncFavorites(onSynced: () -> Unit = {}) {
        val name = account.current ?: return
        scope.launch {
            runCatching { favoriteSync.sync(name) }
            onSynced()
        }
    }

    /** 回到前台：补推未传改动，距上次同步超 5 分钟顺带拉取其他设备的改动。 */
    fun flushFavorites() {
        val name = account.current ?: return
        favoriteSync.foreground(name)
    }

    /** 同步状态（设置页显示上次成功/失败原因/是否待修复）。 */
    val syncStatus: StateFlow<SyncStatus> get() = favoriteSync.status

    /** 设置页手动同步。 */
    fun manualSync() {
        val name = account.current ?: return
        scope.launch { runCatching { favoriteSync.sync(name) } }
    }

    /** 设置页确认修复：云端分片损坏时以本地整组覆盖。 */
    fun repairSync() {
        val name = account.current ?: return
        scope.launch { runCatching { favoriteSync.repair(name) } }
    }

    /** 退出登录：同步条目归未登录桶并清 owner，换账号不串数据。 */
    fun onLogout() = favoriteSync.onLogout(account.current)

    init {
        // 网络恢复时触发同步（内部限频，重复触发无害）
        runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    account.current?.let { favoriteSync.foreground(it) }
                }
            })
        }
    }

    /** 用站内目录补全收藏：只有名字的补编号（之后会同步），只有编号的补名字。目录没加载时什么也不做。 */
    fun resolveFavorites(catalog: List<CatalogItem>?) {
        // 目录为空视为没加载成功：不解析、不剔除，等确认失败后走 dropUnresolvedRules
        if (!catalog.isNullOrEmpty()) lastCatalog = catalog
        val items = catalog?.takeIf { it.isNotEmpty() } ?: return
        var gained = false
        val resolved = _favorites.value.map { f ->
            val hit = when {
                f.id.isBlank() -> items.firstOrNull { it.kind == f.kind && it.name == f.name && it.id.isNotBlank() }
                f.name.isBlank() -> items.firstOrNull { it.kind == f.kind && it.id == f.id }
                else -> null
            } ?: return@map f
            if (f.id.isBlank()) gained = true
            f.copy(name = hit.name, id = hit.id)
        }.distinctBy { it.key }
        _favorites.value = resolved
        saveFavorites()
        // 目录已加载：黑白名单词条靠目录补 id、云端来的 #id 占位靠目录补名；
        // 目录里解析不到 id 的词条直接剔除，不留本地兜底
        var dropped = 0
        fun enrichRules(text: String): String =
            SearchSyntax.parse(SearchSyntax.onlyRuleTerms(text)).mapNotNull { term ->
                val byId = term.id?.let { id -> items.firstOrNull { it.kind == term.kind && it.id == id } }
                val byName = if (term.id.isNullOrBlank())
                    items.firstOrNull { it.kind == term.kind && it.name.equals(term.value, true) && it.id.isNotBlank() }
                else null
                val id = term.id ?: byName?.id
                if (id.isNullOrBlank()) { dropped++; null }
                else {
                    if (byName != null) gained = true
                    SearchSyntax.token(term.kind!!, byId?.name ?: term.value, id)
                }
            }.joinToString(" ")
        val block = enrichRules(settings.current.blockWords)
        val allow = enrichRules(settings.current.allowWords)
        if (block != settings.current.blockWords || allow != settings.current.allowWords) {
            settings.update { it.copy(blockWords = block, allowWords = allow) }
        }
        if (dropped > 0) toastDropped(dropped)
        if (gained || dropped > 0) favoriteSync.changed(account.current)
    }

    private fun sameFavorite(f: Favorite, kind: String, name: String, id: String) =
        f.kind == kind && if (id.isNotBlank() && f.id.isNotBlank()) f.id == id else f.name == name

    fun isFavorite(kind: String, name: String, id: String = "") =
        _favorites.value.any { sameFavorite(it, kind, name, id) }

    fun toggleFavorite(kind: String, name: String, id: String = "") {
        val existing = _favorites.value.firstOrNull { sameFavorite(it, kind, name, id) }
        val fav = existing ?: Favorite(
            kind, name,
            id.ifBlank { lastCatalog?.firstOrNull { it.kind == kind && it.name == name }?.id.orEmpty() },
        )
        _favorites.update { if (existing != null) it - existing else listOf(fav) + it }
        saveFavorites()
        favoriteSync.changed(account.current)
        Toast.makeText(
            context,
            if (existing == null) "已收藏 $name" else "已取消收藏",
            Toast.LENGTH_SHORT,
        ).show()
    }

    /**
     * 目录加载失败时清理黑白名单：没解析到 id 的词条剔除并提示，不留本地兜底。
     * 只在确认加载失败后调用，目录还没加载完时不能调（会误删有效词条）。
     */
    fun dropUnresolvedRules() {
        var dropped = 0
        fun clean(text: String): String =
            SearchSyntax.parse(SearchSyntax.onlyRuleTerms(text)).filter { term ->
                val keep = !term.id.isNullOrBlank()
                if (!keep) dropped++
                keep
            }.joinToString(" ") { SearchSyntax.token(it.kind!!, it.value, it.id) }
        val block = clean(settings.current.blockWords)
        val allow = clean(settings.current.allowWords)
        if (block != settings.current.blockWords || allow != settings.current.allowWords) {
            settings.update { it.copy(blockWords = block, allowWords = allow) }
            favoriteSync.changed(account.current)
        }
        if (dropped > 0) toastDropped(dropped)
    }

    private fun toastDropped(count: Int) {
        Toast.makeText(context, "已剔除 $count 条未找到的标签/声优/社团", Toast.LENGTH_SHORT).show()
    }

    /** 黑白名单变了，通知同步。 */
    fun rulesChanged() = favoriteSync.changed(account.current)
}
