package com.nlhaiuy.asplayer.diagnostics

/** 界面某一时刻不对劲的地方；持续 [holdMs] 仍存在才算异常。 */
data class UiProblem(val key: String, val description: String, val holdMs: Long = 1_000)

/**
 * 异常判定（纯逻辑，可测）：同一问题持续够久才报，一次出现只报一次，
 * 消失后再出现也要过了 [cooldownMs] 才再报，避免刷屏。
 */
class AnomalyDetector(private val cooldownMs: Long = 60_000) {
    private val since = HashMap<String, Long>()
    private val fired = HashSet<String>()
    private val reportedAt = HashMap<String, Long>()

    fun evaluate(now: Long, problems: List<UiProblem>): List<UiProblem> {
        val present = problems.mapTo(HashSet()) { it.key }
        since.keys.retainAll(present)
        fired.retainAll(present)
        return problems.filter { problem ->
            val start = since.getOrPut(problem.key) { now }
            val last = reportedAt[problem.key]
            val report = problem.key !in fired && now - start >= problem.holdMs &&
                (last == null || now - last >= cooldownMs)
            if (report) {
                fired += problem.key
                reportedAt[problem.key] = now
            }
            report
        }
    }

    /** 回到前台时调用：后台期间界面不出帧，计时作废；冷却时间保留。 */
    fun reset() {
        since.clear()
        fired.clear()
    }
}

/** 当前挂载着的界面检查项。只在主线程读写。 */
object UiWatch {
    /** 手指按着屏幕、返回手势进行中时，界面停在中间状态是正常的。 */
    var touching = false
    var backGesture = false

    private val checks = LinkedHashSet<() -> UiProblem?>()

    /** 返回注销函数。 */
    fun register(check: () -> UiProblem?): () -> Unit {
        checks += check
        return { checks -= check }
    }

    fun problems(): List<UiProblem> =
        if (backGesture) emptyList() else checks.mapNotNull { runCatching(it).getOrNull() }
}
