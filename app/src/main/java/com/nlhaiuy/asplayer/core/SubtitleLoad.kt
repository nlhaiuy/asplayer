package com.nlhaiuy.asplayer.core

/**
 * 字幕加载的单飞与代次判定（纯逻辑，审计 14）。
 *
 * 播放事件对同一曲目反复触发加载：同一曲目只真正加载一次
 * （进行中或已完成都去重），手动改选字幕时以 [force] 强制重载。
 * 换曲或强制重载开启新代次，旧代次的慢返回（查库/下载后套用）
 * 一律作废，不把上一首的 cues 盖到当前曲目上。调用方配合
 * 单 Job 取消旧协程，本类只管判定、不管协程。
 */
class SubtitleLoadGate {
    private var generation = 0L
    private var loadedKey: String? = null
    private var hasLoadedKey = false

    /**
     * 开始一次加载：同曲目且非强制时返回 null（去重，不启动新加载）；
     * 否则开启新代次并返回代次号，旧代次随即失效。
     */
    fun begin(trackUri: String?, force: Boolean = false): Long? {
        if (!force && hasLoadedKey && loadedKey == trackUri) return null
        generation++
        loadedKey = trackUri
        hasLoadedKey = true
        return generation
    }

    /** [gen] 是否仍是当前代次且曲目未变：套用结果前校验。 */
    fun isCurrent(gen: Long, trackUri: String?): Boolean =
        gen == generation && hasLoadedKey && loadedKey == trackUri

    /**
     * 当前代次加载失败：清掉去重记录，下一次播放事件可重试，
     * 不让一次查库异常把这首曲目的字幕永久堵死。旧代次失败不影响当前。
     */
    fun fail(gen: Long) {
        if (gen == generation) hasLoadedKey = false
    }
}
