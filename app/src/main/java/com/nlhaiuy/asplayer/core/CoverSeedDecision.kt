package com.nlhaiuy.asplayer.core

/**
 * 冷启动封面种子色的发布决定。
 *
 * 根源约束：`resolved` 只表示 MediaController 已连接并读过一次当前状态，
 * 不表示上次队列已经恢复。恢复完成前，`track == null` / 封面地址为空都只是
 * 「还不知道」，不能发布成「确认无封面」而清掉持久化种子；否则首帧封面色会
 * 先切到壁纸主题色，队列/封面回来后再切回封面色。只有恢复落定后，
 * 无曲目、视频或无封面才确认回退。
 */
enum class CoverSeedAction { RETAIN, CLEAR, LOAD }

object CoverSeedDecision {
    fun decide(
        coverColorEnabled: Boolean,
        resolved: Boolean,
        restoreSettled: Boolean,
        hasTrack: Boolean,
        hasVideo: Boolean,
        coverUri: String?,
    ): CoverSeedAction = when {
        !coverColorEnabled -> CoverSeedAction.RETAIN
        !resolved || !restoreSettled -> CoverSeedAction.RETAIN
        !hasTrack || hasVideo || coverUri == null -> CoverSeedAction.CLEAR
        else -> CoverSeedAction.LOAD
    }
}
