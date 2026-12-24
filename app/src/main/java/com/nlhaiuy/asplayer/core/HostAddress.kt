package com.nlhaiuy.asplayer.core

import java.net.URI

/**
 * 自定义接口地址校验（审计 23）：登录密码与 Bearer 令牌会发往这个地址，
 * 只接受 https。局域网 http 自建实例本就被 Android 明文流量策略拦截
 * （应用未开 usesCleartextTraffic），放行 http 只会让密码明文上路且实际连不上，
 * 故不设 http 例外；自建实例请走 https（反向代理/域名证书）。
 */
object HostAddress {

    sealed interface Result {
        /** 校验通过的规范化地址（去尾斜杠、主机小写）。 */
        data class Valid(val address: String) : Result
        /** 空输入：恢复默认镜像。 */
        data object Default : Result
        data class Invalid(@androidx.annotation.StringRes val reasonRes: Int) : Result
    }

    fun parse(raw: String): Result {
        val value = raw.trim()
        if (value.isEmpty()) return Result.Default
        if (value.any { it.isWhitespace() }) return Result.Invalid(com.nlhaiuy.asplayer.R.string.host_err_space)
        val uri = runCatching { URI(value) }.getOrNull()
            ?: return Result.Invalid(com.nlhaiuy.asplayer.R.string.host_err_format)
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return Result.Invalid(com.nlhaiuy.asplayer.R.string.host_err_https)
        }
        if (uri.userInfo != null) return Result.Invalid(com.nlhaiuy.asplayer.R.string.host_err_userinfo)
        if (uri.query != null || uri.fragment != null) {
            return Result.Invalid(com.nlhaiuy.asplayer.R.string.host_err_query)
        }
        val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() }
            ?: return Result.Invalid(com.nlhaiuy.asplayer.R.string.host_err_host)
        if (uri.port == 0 || uri.port > 65535) return Result.Invalid(com.nlhaiuy.asplayer.R.string.host_err_port)
        val path = (uri.path ?: "").trimEnd('/')
        if (path.contains("//")) return Result.Invalid(com.nlhaiuy.asplayer.R.string.host_err_path)
        val port = if (uri.port > 0 && uri.port != 443) ":${uri.port}" else ""
        return Result.Valid("https://$host$port$path")
    }

    /** 地址的来源（scheme+主机+端口）：换来源即换实例，旧令牌不能跟过去。 */
    fun origin(address: String): String? {
        val uri = runCatching { URI(address.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val port = when {
            uri.port > 0 -> uri.port
            scheme == "https" -> 443
            scheme == "http" -> 80
            else -> -1
        }
        return "$scheme://$host:$port"
    }

    /** 两个地址是否同一来源（路径不同不算换实例）。 */
    fun sameOrigin(a: String, b: String): Boolean {
        val oa = origin(a) ?: return false
        return oa == origin(b)
    }
}
