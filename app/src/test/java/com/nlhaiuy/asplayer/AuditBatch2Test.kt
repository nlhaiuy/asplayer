package com.nlhaiuy.asplayer

import com.nlhaiuy.asplayer.core.AccountScope
import com.nlhaiuy.asplayer.core.HostAddress
import com.nlhaiuy.asplayer.core.MediaSessionPolicy
import com.nlhaiuy.asplayer.data.MemberOp
import com.nlhaiuy.asplayer.data.memberCountDelta
import com.nlhaiuy.asplayer.data.opAfterLocalChange
import com.nlhaiuy.asplayer.update.ReleaseCandidate
import com.nlhaiuy.asplayer.update.digestMatches
import com.nlhaiuy.asplayer.update.isAllowedUpdateUrl
import com.nlhaiuy.asplayer.update.selectChannelRelease
import com.nlhaiuy.asplayer.update.signerMatches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 审计第二批（账号与安全）纯逻辑：地址校验、控制器授权、计数 delta、桶键、更新校验。 */
class AuditBatch2Test {

    // ---- 23 自定义接口地址 ----

    @Test fun hostAddressAcceptsHttpsAndNormalizes() {
        assertEquals(
            HostAddress.Result.Valid("https://api.example.com/api"),
            HostAddress.parse("  https://API.Example.com/api/  "),
        )
        assertEquals(
            HostAddress.Result.Valid("https://example.com:8443/api"),
            HostAddress.parse("https://example.com:8443/api"),
        )
        assertEquals(HostAddress.Result.Default, HostAddress.parse("  "))
    }

    @Test fun hostAddressRejectsHttpAndMalformed() {
        // http 明文会泄露密码与令牌，且被系统明文策略拦截，不设例外
        assertTrue(HostAddress.parse("http://192.168.1.10:3000/api") is HostAddress.Result.Invalid)
        assertTrue(HostAddress.parse("https://user:pass@example.com/api") is HostAddress.Result.Invalid)
        assertTrue(HostAddress.parse("https://example.com/api?x=1") is HostAddress.Result.Invalid)
        assertTrue(HostAddress.parse("https://example.com/api#frag") is HostAddress.Result.Invalid)
        assertTrue(HostAddress.parse("example.com/api") is HostAddress.Result.Invalid)
        assertTrue(HostAddress.parse("https://exa mple.com/api") is HostAddress.Result.Invalid)
        assertTrue(HostAddress.parse("httpevil://example.com") is HostAddress.Result.Invalid)
    }

    @Test fun hostOriginChangeDetection() {
        assertTrue(HostAddress.sameOrigin("https://a.com/api", "https://a.com/other"))
        assertTrue(HostAddress.sameOrigin("https://a.com/api", "https://a.com:443/api"))
        assertFalse(HostAddress.sameOrigin("https://a.com/api", "https://b.com/api"))
        assertFalse(HostAddress.sameOrigin("https://a.com/api", "https://a.com:8443/api"))
        assertFalse(HostAddress.sameOrigin("https://api.asmr.one/api", "https://api.asmr-200.com/api"))
    }

    // ---- 22 MediaSession 控制器 ----

    private fun controller(
        pkg: String, uid: Int, trusted: Boolean, verified: Boolean = true,
    ) = MediaSessionPolicy.Controller(pkg, uid, trusted, verified)

    @Test fun mediaSessionAcceptsTrustedRejectsThirdParty() {
        val own = "com.nlhaiuy.asplayer.test"
        val ownUid = 10234
        // 本应用、系统通知/媒体控件、蓝牙/车机（MEDIA_CONTENT_CONTROL）都放行
        assertTrue(MediaSessionPolicy.acceptConnection(controller(own, ownUid, true), own, ownUid))
        assertTrue(MediaSessionPolicy.acceptConnection(controller("com.android.systemui", 1000, true), own, ownUid))
        assertTrue(MediaSessionPolicy.acceptConnection(controller("com.android.bluetooth", 1002, true), own, ownUid))
        // 普通第三方应用拒绝
        assertFalse(MediaSessionPolicy.acceptConnection(controller("com.evil.app", 10300, false), own, ownUid))
        // 冒充本应用包名但 uid 不同且未验证：不算本应用
        assertFalse(MediaSessionPolicy.acceptConnection(controller(own, 10300, false, verified = false), own, ownUid))
    }

    @Test fun customCommandOnlyOwnOrSystem() {
        val own = "com.nlhaiuy.asplayer.test"
        val ownUid = 10234
        assertTrue(MediaSessionPolicy.allowCustomCommand(controller(own, ownUid, true), own, ownUid))
        assertTrue(MediaSessionPolicy.allowCustomCommand(controller("com.android.systemui", 1000, true), own, ownUid))
        // 蓝牙/车机 trusted 但不能改收藏/悬浮歌词
        assertFalse(MediaSessionPolicy.allowCustomCommand(controller("com.android.bluetooth", 1002, true), own, ownUid))
        assertFalse(MediaSessionPolicy.allowCustomCommand(controller("com.evil.app", 10300, false), own, ownUid))
    }

    @Test fun mediaUriWhitelistByController() {
        val own = "com.nlhaiuy.asplayer.test"
        val ownUid = 10234
        val ownC = controller(own, ownUid, true)
        val btC = controller("com.android.bluetooth", 1002, true)
        assertTrue(MediaSessionPolicy.allowMediaUri(ownC, own, ownUid, "file:///sdcard/a.mp3"))
        assertTrue(MediaSessionPolicy.allowMediaUri(ownC, own, ownUid, "content://media/1"))
        assertTrue(MediaSessionPolicy.allowMediaUri(ownC, own, ownUid, "https://example.com/a.mp3"))
        assertFalse(MediaSessionPolicy.allowMediaUri(ownC, own, ownUid, "javascript:alert(1)"))
        assertFalse(MediaSessionPolicy.allowMediaUri(ownC, own, ownUid, "no-scheme"))
        // 外部 trusted 控制器不许借播放器读本地文件
        assertFalse(MediaSessionPolicy.allowMediaUri(btC, own, ownUid, "file:///sdcard/a.mp3"))
        assertFalse(MediaSessionPolicy.allowMediaUri(btC, own, ownUid, "content://media/1"))
        assertTrue(MediaSessionPolicy.allowMediaUri(btC, own, ownUid, "https://example.com/a.mp3"))
    }

    // ---- 10 成员计数 delta ----

    private fun op(member: Boolean, base: Boolean) =
        MemberOp("fav", 1L, member, base, createdAt = 0L)

    @Test fun memberDeltaRepeatSameDirectionIsZero() {
        // 审计 10 实证路径：未全量同步时重复移除，第二次 delta 必须为 0
        val firstRemove = opAfterLocalChange(null, "fav", 1L, member = false, now = 1L, confirmed = false, pos = null)
        assertEquals(-1, memberCountDelta(null, firstRemove))
        val secondRemove = opAfterLocalChange(firstRemove, "fav", 1L, member = false, now = 2L, confirmed = false, pos = null)
        assertEquals(0, memberCountDelta(firstRemove, secondRemove))
        // 重复加入同理
        val firstAdd = opAfterLocalChange(null, "fav", 1L, member = true, now = 1L, confirmed = false, pos = null)
        assertEquals(1, memberCountDelta(null, firstAdd))
        val secondAdd = opAfterLocalChange(firstAdd, "fav", 1L, member = true, now = 2L, confirmed = false, pos = null)
        assertEquals(0, memberCountDelta(firstAdd, secondAdd))
    }

    @Test fun memberDeltaUndoRestoresCount() {
        // 移除后改回加入：操作删除，计数 +1 退回
        val removed = op(member = false, base = true)
        val undone = opAfterLocalChange(removed, "fav", 1L, member = true, now = 2L, confirmed = false, pos = null)
        assertNull(undone)
        assertEquals(1, memberCountDelta(removed, undone))
        // 加入后改回移除
        val added = op(member = true, base = false)
        val undoneAdd = opAfterLocalChange(added, "fav", 1L, member = false, now = 2L, confirmed = false, pos = null)
        assertNull(undoneAdd)
        assertEquals(-1, memberCountDelta(added, undoneAdd))
    }

    // ---- 12/37 作用域键与同步桶键 ----

    @Test fun scopedKeysDifferByAccountAndHost() {
        val a = AccountScope.of("https://api.asmr.one/api", "alice")
        val b = AccountScope.of("https://api.asmr.one/api", "bob")
        val c = AccountScope.of("https://self.example.com/api", "alice")
        assertTrue(AccountScope.historyKey(a) != AccountScope.historyKey(b))
        assertTrue(AccountScope.historyKey(a) != AccountScope.historyKey(c))
        assertTrue(AccountScope.tileCoverKey(a, "history") != AccountScope.tileCoverKey(b, "history"))
        assertEquals("history", AccountScope.legacyTileCoverSource("tileCover:history"))
        assertNull(AccountScope.legacyTileCoverSource(AccountScope.tileCoverKey(a, "history")))
    }

    @Test fun syncBucketKeyContainsHost() {
        // 同名账号不同实例不同桶；未登录桶也按站点分开
        val a = AccountScope.syncBucketKey("https://api.asmr.one/api", "alice")
        val b = AccountScope.syncBucketKey("https://self.example.com/api", "alice")
        assertTrue(a != b)
        assertEquals("alice", AccountScope.legacySyncBucketKey("alice"))
        assertEquals("__local__", AccountScope.legacySyncBucketKey(null))
        // owner 旧值（只有账号名）补成空间，已是空间原样
        assertEquals(a, AccountScope.syncOwnerScope("alice", "https://api.asmr.one/api"))
        assertEquals(a, AccountScope.syncOwnerScope(a, "https://other.example.com/api"))
        assertNull(AccountScope.syncOwnerScope(null, "https://api.asmr.one/api"))
    }

    // ---- 54 更新包校验 ----

    @Test fun updateUrlWhitelist() {
        assertTrue(isAllowedUpdateUrl(
            "https://github.com/nlhaiuy/asplayer/releases/download/v2.0.732/asplayer-test-932.apk"))
        assertTrue(isAllowedUpdateUrl("https://objects.githubusercontent.com/github-production-release-asset/x"))
        assertTrue(isAllowedUpdateUrl("https://release-assets.githubusercontent.com/x"))
        assertFalse(isAllowedUpdateUrl("https://github.com/evil/asplayer/releases/download/v1/a.apk"))
        assertFalse(isAllowedUpdateUrl("https://example.com/asplayer-932.apk"))
        assertFalse(isAllowedUpdateUrl("http://github.com/nlhaiuy/asplayer/releases/download/v1/a.apk"))
        assertFalse(isAllowedUpdateUrl("https://github.com@evil.com/nlhaiuy/asplayer/releases/download/v1/a.apk"))
    }

    @Test fun updateDigestAndSignerChecks() {
        val hex = "a".repeat(64)
        assertTrue(digestMatches("sha256:$hex", hex))
        assertTrue(digestMatches(null, hex))
        assertFalse(digestMatches("sha256:${"b".repeat(64)}", hex))
        assertFalse(digestMatches("sha256:not-hex", hex))
        assertTrue(signerMatches(listOf(
            "B9:01:ED:A5:62:D6:47:87:26:52:A7:07:98:B5:76:38:69:86:E2:E6:34:43:7B:59:53:09:65:71:81:33:2B:6D")))
        assertFalse(signerMatches(listOf("00".repeat(32))))
        assertFalse(signerMatches(emptyList()))
    }

    @Test fun channelReleaseSkipsNonWhitelistedAsset() {
        val evil = ReleaseCandidate(
            tag = "v2.0.832", prerelease = true, draft = false,
            assets = listOf(Triple("asplayer-test-932.apk", "https://example.com/asplayer-test-932.apk", null)),
        )
        val good = ReleaseCandidate(
            tag = "v2.0.831", prerelease = true, draft = false,
            assets = listOf(Triple(
                "asplayer-test-931.apk",
                "https://github.com/nlhaiuy/asplayer/releases/download/v2.0.831/asplayer-test-931.apk",
                "sha256:${"a".repeat(64)}",
            )),
        )
        val picked = selectChannelRelease(listOf(evil, good), isBeta = true)
        assertEquals(931, picked?.versionCode)
        assertEquals("sha256:${"a".repeat(64)}", picked?.digest)
    }
}
