package com.nlhaiuy.asplayer.core

/**
 * UA / Referer 单一来源（审计 58）：各站点特殊 UA 保留差异，
 * 但只在这里定义、调用方引用，不再各写各的。
 * JPASMR 的 UA 是运行时从系统 WebView 默认 UA 派生（cookie 只认
 * 拿到它的那个 UA），见 data/JapaneseClient.userAgent，不在此写死。
 * 媒体 Referer 按域名判定在 [MediaReferer]（core/Site.kt）。
 */
object HttpIdentity {
    /** ASMRONE 接口与 DLsite 资料请求共用。 */
    const val APP_UA = "Mozilla/5.0 (Linux; Android) ASPlayer"

    /** GitHub Releases 更新检查。 */
    const val RELEASE_UA = "ASPlayer"

    /**
     * 在线字幕源浏览器式 UA：硬编码机型指纹（MEIZU 20 Pro / Chrome 140，
     * 2026-12 真机探针实测放行组合）。Chrome 大版本约每月递增，
     * 指纹过旧可能被 Cloudflare 重新拦截——每季度复查一次，
     * 或在线字幕源开始 403 时先更新这里再排查其他原因。
     */
    const val ONLINE_SUBS_UA =
        "Mozilla/5.0 (Linux; Android 16; MEIZU 20 Pro) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36"
    const val ONLINE_SUBS_REFERER = "https://asmr.one/"
    const val ONLINE_SUBS_ORIGIN = "https://asmr.one"

    /**
     * 验证 WebView 的主框架导航白名单（审计 57）：JPASMR 本站 +
     * Cloudflare 验证域名。验证流程只在这两类主机间跳转；
     * 其他主机一律拦下，不让被劫持/注入的页面把 WebView 带走。
     */
    fun webViewHostAllowed(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "japaneseasmr.com" || h.endsWith(".japaneseasmr.com") ||
            h == "cloudflare.com" || h.endsWith(".cloudflare.com")
    }
}
