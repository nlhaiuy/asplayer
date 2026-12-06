package com.nlhaiuy.asplayer.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.ui.platform.UriHandler

/** 网页链接在应用内的浏览器标签页里打开（Custom Tabs），不用跳出软件；打不开时才交给系统。 */
class InAppBrowser(private val context: Context) : UriHandler {
    override fun openUri(uri: String) {
        val parsed = Uri.parse(uri)
        if (parsed.scheme == "http" || parsed.scheme == "https") {
            val opened = runCatching {
                CustomTabsIntent.Builder().setShowTitle(true).setShareState(CustomTabsIntent.SHARE_STATE_ON).build()
                    .also { it.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    .launchUrl(context, parsed)
            }.isSuccess
            if (opened) return
        }
        context.startActivity(Intent(Intent.ACTION_VIEW, parsed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
