package com.nlhaiuy.asplayer.core

/**
 * 有界 LRU 缓存（审计 17）：访问顺序淘汰最久未用的一条，容量恒定。
 *
 * 淘汰只摘掉缓存里的引用，不取消、不关闭被淘汰的值本身：界面正收集的
 * 分页流/成员流、正在显示的网格状态对象都由界面自己持有引用，淘汰后
 * 照常工作，只是下次回来按缓存未命中重建（重新取数/回顶部）。
 * 调用方以当前正在显示的那条为最近访问（get/getOrPut 都会刷新顺序），
 * 正在显示的条目不会是最久未用的那条。
 */
class LruMap<K, V>(private val maxSize: Int) {
    init { require(maxSize > 0) { "maxSize 必须为正" } }

    // accessOrder=true：get/put 都把条目移到最近使用端
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)

    val size: Int get() = synchronized(map) { map.size }

    operator fun get(key: K): V? = synchronized(map) { map[key] }

    operator fun contains(key: K): Boolean = synchronized(map) { map.containsKey(key) }

    operator fun set(key: K, value: V) {
        synchronized(map) {
            map[key] = value
            trimLocked()
        }
    }

    fun getOrPut(key: K, defaultValue: () -> V): V = synchronized(map) {
        map[key]?.let { return it }
        val value = defaultValue()
        map[key] = value
        trimLocked()
        value
    }

    fun remove(key: K): V? = synchronized(map) { map.remove(key) }

    /** 当前键的快照（最久未用到最近使用），测试与诊断用。 */
    fun keysSnapshot(): List<K> = synchronized(map) { map.keys.toList() }

    private fun trimLocked() {
        while (map.size > maxSize) {
            // 迭代器首个即最久未用；刚写入/读到的在最近使用端，不会被摘
            map.remove(map.keys.first())
        }
    }
}

/**
 * 不可变 Map 的有界版（UiState 里的缓存字段用，审计 17）：
 * 写入 [key] 后超过 [maxSize] 就按插入顺序摘最旧的（[keep] 永不摘）。
 * 已存在的键重写时移到最新端，与 LRU 的最近使用语义一致。
 */
fun <K, V> Map<K, V>.putBounded(key: K, value: V, maxSize: Int, keep: K = key): Map<K, V> {
    val next = LinkedHashMap(this)
    next.remove(key)
    next[key] = value
    while (next.size > maxSize) {
        val eldest = next.keys.firstOrNull { it != keep } ?: break
        next.remove(eldest)
    }
    return next
}
