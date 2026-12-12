package com.nlhaiuy.asplayer.data

import android.content.Context
import android.widget.Toast
import com.nlhaiuy.asplayer.core.AppJson
import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.core.Rules
import com.nlhaiuy.asplayer.core.SearchSyntax
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * 收藏的单一数据源：标签/声优/社团收藏、系列收藏，以及与云端的同步
 * （黑白名单和系列收藏跟收藏放在同一组分片里一起同步，见 [FavoriteSync]）。
 * 账号与设置经 [AccountRepository]/[SettingsRepository] 共享，
 * 云端规则变化经 [cloudRulesChanged] 通知在线浏览刷新列表。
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

    /** 收藏的作品系列：系列编号 → 系列名。 */
    private val _seriesFavorites = MutableStateFlow(
        runCatching { AppJson.decodeFromString<Map<String, String>>(store.seriesFavorites) }
            .getOrDefault(emptyMap())
    )
    val seriesFavorites: StateFlow<Map<String, String>> = _seriesFavorites.asStateFlow()

    /** 云端来的黑白名单是否变了（true 时在线列表要按新规则刷新）。 */
    private val _cloudRulesChanged = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    val cloudRulesChanged: SharedFlow<Boolean> = _cloudRulesChanged.asSharedFlow()

    private fun readRules() = Rules(
        settings.current.blockWords,
        settings.current.allowWords,
        _seriesFavorites.value,
    )

    private fun saveFavorites() {
        store.favorites = AppJson.encodeToString(_favorites.value)
    }

    private fun saveSeriesFavorites() {
        store.seriesFavorites = AppJson.encodeToString(_seriesFavorites.value)
    }

    /** 云端来的黑白名单和系列收藏。 */
    private fun applyRules(rules: Rules) {
        // 按词条集合比较，不按原始字符串：云端回来的顺序/空格不同不算规则变化，
        // 否则每次同步都会误判变更、触发列表刷新，滑动中的作品会消失。
        fun same(a: String, b: String) = SearchSyntax.tokens(a).toSet() == SearchSyntax.tokens(b).toSet()
        val filtersChanged = !same(rules.block, settings.current.blockWords) ||
            !same(rules.allow, settings.current.allowWords)
        if (filtersChanged) {
            settings.update { it.copy(blockWords = rules.block, allowWords = rules.allow) }
        }
        _seriesFavorites.value = rules.series
        saveSeriesFavorites()
        _cloudRulesChanged.tryEmit(filtersChanged)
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

    /** 回到前台时把没传上去的改动补推一次。 */
    fun flushFavorites() {
        val name = account.current ?: return
        scope.launch { runCatching { favoriteSync.flush(name) } }
    }

    /** 用站内目录补全收藏：只有名字的补编号（之后会同步），只有编号的补名字。目录没加载时什么也不做。 */
    fun resolveFavorites(catalog: List<CatalogItem>?) {
        if (catalog != null) lastCatalog = catalog
        val items = catalog ?: return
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
        if (gained) favoriteSync.changed(account.current)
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

    fun toggleSeriesFavorite(id: String, name: String) {
        _seriesFavorites.update { if (id in it) it - id else it + (id to name) }
        saveSeriesFavorites()
        rulesChanged()
    }

    /** 黑白名单或系列收藏变了，通知同步。 */
    fun rulesChanged() = favoriteSync.changed(account.current)
}
