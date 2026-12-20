package com.nlhaiuy.asplayer.core

/** 继续收听/进度保存的纯逻辑，服务层与界面共用同一判断。 */
object Resume {
    /** 距结尾不足 10 秒（且曲目长于 20 秒）视为已听完。 */
    fun nearEnd(positionMs: Long, durationMs: Long): Boolean =
        durationMs > 20_000 && durationMs - positionMs < 10_000

    /**
     * 继续收听选曲：[lastTrack] 是该作品自己的上次曲目（多文件夹时决定听哪个版本）。
     * 记录曲目未听完/有进度就从它续；已听完则在同一文件夹里找下一首未听完的，
     * 该文件夹全听完回其第一首重播。无有效记录才回退第一首有进度/未听完的。
     */
    fun resumeIndex(
        tracks: List<Track>,
        lastTrack: String?,
        position: (String) -> Long,
        finished: Set<String>,
    ): Int {
        if (tracks.isEmpty()) return -1
        val last = tracks.indexOfFirst { it.uri == lastTrack }
        if (last >= 0) {
            if (position(tracks[last].uri) > 0 || tracks[last].uri !in finished) return last
            val folder = tracks[last].folderPath
            val next = tracks.indexOfFirst { it.folderPath == folder && it.uri !in finished }
            if (next >= 0) return next
            return tracks.indexOfFirst { it.folderPath == folder }
        }
        val withProgress = tracks.indexOfFirst { position(it.uri) > 0 }
        if (withProgress >= 0) return withProgress
        val unfinished = tracks.indexOfFirst { it.uri !in finished }
        return if (unfinished >= 0) unfinished else 0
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
        // 该版本全听完（含重播落点在第一首）进度条显示满，与点击重播一致
        if (group.all { it.uri in finished }) return 1f
        val done = group.sumOf { track ->
            when {
                track.uri in finished -> track.durationMs
                track.uri == resumeUri -> position(track.uri).coerceIn(0, track.durationMs)
                else -> 0L
            }
        }
        return (done.toFloat() / total).coerceIn(0f, 1f)
    }
}
