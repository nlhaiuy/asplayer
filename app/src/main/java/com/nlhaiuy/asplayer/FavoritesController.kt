package com.nlhaiuy.asplayer

import androidx.compose.runtime.mutableStateListOf
import com.nlhaiuy.asplayer.core.CatalogItem
import com.nlhaiuy.asplayer.core.Favorite
import com.nlhaiuy.asplayer.core.Json
import com.nlhaiuy.asplayer.core.Rules
import com.nlhaiuy.asplayer.core.list
import com.nlhaiuy.asplayer.core.obj
import com.nlhaiuy.asplayer.core.str
import com.nlhaiuy.asplayer.data.FavoriteSync
import com.nlhaiuy.asplayer.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 收藏（标签、声优、社团）的状态与云端同步，从 PlayerViewModel 拆出。
 * 与账号、目录、黑白名单的联系都通过回调，避免和 ViewModel 互相引用。
 */
class FavoritesController(
    private val client: com.nlhaiuy.asplayer.data.OnlineClient,
    private val store: Store,
    private val scope: CoroutineScope,
    private val account: () -> String?,
    private val catalog: () -> List<CatalogItem>?,
    private val readRules: () -> Rules,
    private val applyRules: (Rules) -> Unit,
    private val loadCatalog: () -> Unit,
    private val toast: (String) -> Unit,
) {
    val favorites = mutableStateListOf<Favorite>().also { list ->
        runCatching {
            Json.parse(store.favorites).list().forEach { item ->
                val m = item.obj() ?: return@forEach
                list += Favorite(m.str("kind") ?: return@forEach, m.str("name").orEmpty(), m.str("id").orEmpty())
            }
        }
    }

    private fun sameFavorite(f: Favorite, kind: String, name: String, id: String) =
        f.kind == kind && if (id.isNotBlank() && f.id.isNotBlank()) f.id == id else f.name == name

    fun isFavorite(kind: String, name: String, id: String = "") =
        favorites.any { sameFavorite(it, kind, name, id) }

    private fun saveFavorites() {
        store.favorites = Json.write(favorites.map { mapOf("kind" to it.kind, "name" to it.name, "id" to it.id) })
    }

    /** 收藏的云端同步：本地为准，登录、启动和每次改动后对齐。 */
    private val favoriteSync = FavoriteSync(
        client, store, scope,
        read = { favorites.toList() },
        readRules = readRules,
        replace = { list, rules ->
            rules?.let(applyRules)
            // 云端只有编号：名字先沿用本地已有的，其余等站内目录加载后补；还没有编号的本地收藏原样留着
            val known = favorites.associateBy { it.key }
            val pending = favorites.filter { it.id.isBlank() }
            favorites.clear()
            favorites.addAll(list.map { f -> if (f.name.isBlank()) f.copy(name = known[f.key]?.name.orEmpty()) else f })
            favorites.addAll(pending)
            saveFavorites()
            resolveFavorites()
        },
    )

    fun syncFavorites() {
        val name = account() ?: return
        scope.launch {
            runCatching { favoriteSync.sync(name) }
            loadCatalog()
        }
    }

    /** 用站内目录补全收藏：只有名字的补编号（之后会同步），只有编号的补名字。目录没加载时什么也不做。 */
    fun resolveFavorites() {
        val catalog = catalog() ?: return
        var gained = false
        favorites.toList().forEachIndexed { i, f ->
            val hit = when {
                f.id.isBlank() -> catalog.firstOrNull { it.kind == f.kind && it.name == f.name && it.id.isNotBlank() }
                f.name.isBlank() -> catalog.firstOrNull { it.kind == f.kind && it.id == f.id }
                else -> null
            } ?: return@forEachIndexed
            if (f.id.isBlank()) gained = true
            favorites[i] = f.copy(name = hit.name, id = hit.id)
        }
        val unique = favorites.distinctBy { it.key }
        if (unique.size != favorites.size) { favorites.clear(); favorites.addAll(unique) }
        saveFavorites()
        if (gained) favoriteSync.changed(account())
    }

    fun toggleFavorite(kind: String, name: String, id: String = "") {
        val existing = favorites.firstOrNull { sameFavorite(it, kind, name, id) }
        val fav = existing ?: Favorite(
            kind, name,
            id.ifBlank { catalog()?.firstOrNull { it.kind == kind && it.name == name }?.id.orEmpty() },
        )
        if (existing != null) favorites.remove(existing) else favorites.add(0, fav)
        saveFavorites()
        favoriteSync.changed(account())
        toast(if (existing == null) "已收藏 $name" else "已取消收藏")
    }

    /** 回到前台时把没传上去的改动补推一次。 */
    fun flushFavorites() {
        val name = account() ?: return
        scope.launch { runCatching { favoriteSync.flush(name) } }
    }

    /** 黑白名单或系列收藏变了，通知同步。 */
    fun rulesChanged() = favoriteSync.changed(account())
}
