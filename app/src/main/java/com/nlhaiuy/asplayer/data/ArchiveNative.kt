package com.nlhaiuy.asplayer.data

/** libarchive 一条条目：路径为原始字节，编码由上层探测。 */
class ArchiveEntry(
    val pathBytes: ByteArray,
    val size: Long,
    val encrypted: Boolean,
    val directory: Boolean,
)

/**
 * libarchive（zip/rar/rar5/7z，含分卷）的 JNI 绑定，见 cpp/archive_jni.c。
 * 源码版本钉死在 CI 工作流：libarchive 3.8.11 / xz 5.8.5 / bzip2 1.0.8。
 */
object ArchiveNative {
    init {
        System.loadLibrary("asarchive")
    }

    /** 打开一个或多个分卷文件，返回句柄（0=内存不足）；失败也返回句柄读 [nativeError]。 */
    external fun nativeOpen(paths: Array<String>): Long

    /** 下一条目；null=结束或出错，用 [nativeError] 是否为空区分。 */
    external fun nativeNext(handle: Long): ArchiveEntry?

    /** 读当前条目内容，返回字节数；0=读完，-1=出错。 */
    external fun nativeRead(handle: Long, buffer: ByteArray): Int

    /** 整包加密原始值：1=有，0=确认没有，负值=尚不知道，见 SubpackRules.isEncryptedArchive。 */
    external fun nativeEncryptedRaw(handle: Long): Int

    external fun nativeError(handle: Long): String

    external fun nativeClose(handle: Long)
}
