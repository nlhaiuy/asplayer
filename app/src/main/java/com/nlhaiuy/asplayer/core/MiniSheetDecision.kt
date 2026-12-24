package com.nlhaiuy.asplayer.core

/**
 * 迷你栏 sheet 的首次落位决定（Sona 三态：恢复落定前未知，sheet 不动）。
 *
 * 根源约束：`resolved` 只表示 MediaController 已连接，队列恢复未落定时
 * 曲目暂空是「还不知道有没有曲目」，不能据此把 sheet 先落到空位，
 * 否则恢复出的曲目只能整栏滑入。落定后首次直接 snap 到停靠点/空位；
 * 之后曲目到来/消失才滑入滑出。
 */
enum class MiniSheetAction { WAIT, SNAP, SLIDE_IN, SLIDE_OUT }

object MiniSheetDecision {
    fun decide(
        restoreSettled: Boolean,
        sheetPlaced: Boolean,
        hasTrack: Boolean,
    ): MiniSheetAction = when {
        !restoreSettled -> MiniSheetAction.WAIT
        !sheetPlaced -> MiniSheetAction.SNAP
        hasTrack -> MiniSheetAction.SLIDE_IN
        else -> MiniSheetAction.SLIDE_OUT
    }
}
