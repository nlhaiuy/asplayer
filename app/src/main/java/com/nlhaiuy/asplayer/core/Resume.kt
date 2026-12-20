package com.nlhaiuy.asplayer.core

/** 继续收听/进度保存的纯逻辑，服务层与界面共用同一判断。 */
object Resume {
    /** 距结尾不足 10 秒（且曲目长于 20 秒）视为已听完。 */
    fun nearEnd(positionMs: Long, durationMs: Long): Boolean =
        durationMs > 20_000 && durationMs - positionMs < 10_000

    /**
     * 继续收听选曲：优先上次听的那首（仍在组内、且没听完或留有进度），
     * 否则第一首有进度的，再否则第一首未听完的，全听完回第一首。
     */
    fun resumeIndex(
        uris: List<String>,
        lastTrack: String?,
        position: (String) -> Long,
        finished: Set<String>,
    ): Int {
        if (uris.isEmpty()) return -1
        val last = uris.indexOf(lastTrack)
        if (last >= 0 && (position(uris[last]) > 0 || uris[last] !in finished)) return last
        val withProgress = uris.indexOfFirst { position(it) > 0 }
        if (withProgress >= 0) return withProgress
        val unfinished = uris.indexOfFirst { it !in finished }
        return if (unfinished >= 0) unfinished else 0
    }

    /** 作品是否听完：任一版本目录（同 folderPath 一组）全部已听即算听完。 */
    fun workFinished(tracks: List<Track>, finished: Set<String>): Boolean =
        tracks.isNotEmpty() && tracks.groupBy { it.folderPath }.values.any { group ->
            group.all { it.uri in finished }
        }

    /** 继续收听进度 0..1：按恢复曲目所在版本目录算，已听曲目计满、当前曲目计保存位置。 */
    fun progressFraction(
        tracks: List<Track>,
        resumeUri: String?,
        position: (String) -> Long,
        finished: Set<String>,
    ): Float {
        val resume = tracks.firstOrNull { it.uri == resumeUri } ?: return 0f
        val group = tracks.filter { it.folderPath == resume.folderPath }
        val total = group.sumOf { it.durationMs }
        if (total <= 0) return 0f
        val done = group.sumOf { track ->
            when {
                track.uri == resumeUri -> position(track.uri).coerceIn(0, track.durationMs)
                track.uri in finished -> track.durationMs
                else -> 0L
            }
        }
        return (done.toFloat() / total).coerceIn(0f, 1f)
    }
}
