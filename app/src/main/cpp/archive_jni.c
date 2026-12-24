/*
 * libarchive 的最小 JNI 绑定：打开（可多卷）/逐条读/读内容/加密判定/关闭。
 * 文件名以原始字节返回，编码探测在 Kotlin 侧（core/Subpack.kt）；
 * libarchive 编译时关闭 iconv，避免它先把 GBK/Shift-JIS 名转坏。
 */
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <archive.h>
#include <archive_entry.h>

static struct archive *from_handle(jlong handle) {
    return (struct archive *) (intptr_t) handle;
}

JNIEXPORT jlong JNICALL
Java_com_nlhaiuy_asplayer_data_ArchiveNative_nativeOpen(
        JNIEnv *env, jobject thiz, jobjectArray paths) {
    (void) thiz;
    struct archive *a = archive_read_new();
    if (!a) return 0;
    /* 只注册字幕包实际需要的格式（审计 65）：zip/rar/rar5/7z，
     * libarchive 按内容魔数嗅探，扩展名伪装（rar5/7z 改名 .zip 等）
     * 照样能读；上层 Kotlin 再按魔数决定是否递归。
     * tar/cpio/iso 等格式不注册，解析面不大于需要。
     * 过滤器保留 gzip/bzip2/xz：外层再压一层的 zip/rar/7z 仍可读；
     * zip/7z 条目内的 deflate/bzip2/LZMA 方法由格式读者内部处理，
     * 不走过滤器链。lzma 过滤器（.lzma 裸流）无实际需要，不注册。 */
    archive_read_support_format_zip(a);
    archive_read_support_format_rar(a);
    archive_read_support_format_rar5(a);
    archive_read_support_format_7zip(a);
    archive_read_support_filter_gzip(a);
    archive_read_support_filter_bzip2(a);
    archive_read_support_filter_xz(a);

    jsize count = (*env)->GetArrayLength(env, paths);
    const char **names = calloc((size_t) count + 1, sizeof(char *));
    if (!names) {
        archive_read_free(a);
        return 0;
    }
    for (jsize i = 0; i < count; i++) {
        jstring s = (jstring) (*env)->GetObjectArrayElement(env, paths, i);
        names[i] = (*env)->GetStringUTFChars(env, s, NULL);
        (*env)->DeleteLocalRef(env, s);
    }
    names[count] = NULL;
    int r = archive_read_open_filenames(a, names, 65536);
    for (jsize i = 0; i < count; i++) {
        jstring s = (jstring) (*env)->GetObjectArrayElement(env, paths, i);
        (*env)->ReleaseStringUTFChars(env, s, names[i]);
        (*env)->DeleteLocalRef(env, s);
    }
    free(names);
    if (r != ARCHIVE_OK) {
        /* 打开失败也把句柄交回，Kotlin 侧读 nativeError 拿到原因后关闭 */
        return (jlong) (intptr_t) a;
    }
    return (jlong) (intptr_t) a;
}

/* 宽字符路径（UTF-32）转 UTF-8 字节，pathname 为空时兜底。 */
static jbyteArray wide_to_utf8(JNIEnv *env, const wchar_t *wide) {
    size_t cap = 0;
    for (const wchar_t *p = wide; *p; p++) cap += 4;
    char *buf = malloc(cap + 1);
    if (!buf) return NULL;
    size_t len = 0;
    for (const wchar_t *p = wide; *p; p++) {
        unsigned int cp = (unsigned int) *p;
        if (cp < 0x80) {
            buf[len++] = (char) cp;
        } else if (cp < 0x800) {
            buf[len++] = (char) (0xC0 | (cp >> 6));
            buf[len++] = (char) (0x80 | (cp & 0x3F));
        } else if (cp < 0x10000) {
            buf[len++] = (char) (0xE0 | (cp >> 12));
            buf[len++] = (char) (0x80 | ((cp >> 6) & 0x3F));
            buf[len++] = (char) (0x80 | (cp & 0x3F));
        } else {
            buf[len++] = (char) (0xF0 | (cp >> 18));
            buf[len++] = (char) (0x80 | ((cp >> 12) & 0x3F));
            buf[len++] = (char) (0x80 | ((cp >> 6) & 0x3F));
            buf[len++] = (char) (0x80 | (cp & 0x3F));
        }
    }
    jbyteArray out = (*env)->NewByteArray(env, (jsize) len);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, (jsize) len, (const jbyte *) buf);
    free(buf);
    return out;
}

/*
 * 读下一条。返回 ArchiveEntry，或 null（结束/出错，靠 nativeError 区分：
 * 正常结束时 error 为空串）。
 */
JNIEXPORT jobject JNICALL
Java_com_nlhaiuy_asplayer_data_ArchiveNative_nativeNext(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void) thiz;
    struct archive *a = from_handle(handle);
    struct archive_entry *entry = NULL;
    int r = archive_read_next_header(a, &entry);
    if (r == ARCHIVE_EOF) return NULL;
    if (r < ARCHIVE_WARN || entry == NULL) return NULL;

    jbyteArray path = NULL;
    const char *pathname = archive_entry_pathname(entry);
    if (pathname) {
        size_t len = strlen(pathname);
        path = (*env)->NewByteArray(env, (jsize) len);
        if (path) (*env)->SetByteArrayRegion(env, path, 0, (jsize) len, (const jbyte *) pathname);
    } else if (archive_entry_pathname_w(entry)) {
        path = wide_to_utf8(env, archive_entry_pathname_w(entry));
    }
    if (!path) path = (*env)->NewByteArray(env, 0);

    jclass cls = (*env)->FindClass(env, "com/nlhaiuy/asplayer/data/ArchiveEntry");
    if (!cls) return NULL;
    jmethodID ctor = (*env)->GetMethodID(env, cls, "<init>", "([BJZZ)V");
    if (!ctor) return NULL;
    jlong size = archive_entry_size_is_set(entry) ? (jlong) archive_entry_size(entry) : -1;
    jboolean encrypted = archive_entry_is_encrypted(entry) == 1 ? JNI_TRUE : JNI_FALSE;
    jboolean dir = archive_entry_filetype(entry) == AE_IFDIR ? JNI_TRUE : JNI_FALSE;
    return (*env)->NewObject(env, cls, ctor, path, size, encrypted, dir);
}

/* 读当前条目内容到 buffer，返回字节数；0=条目读完，-1=出错。 */
JNIEXPORT jint JNICALL
Java_com_nlhaiuy_asplayer_data_ArchiveNative_nativeRead(
        JNIEnv *env, jobject thiz, jlong handle, jbyteArray buffer) {
    (void) thiz;
    struct archive *a = from_handle(handle);
    jsize cap = (*env)->GetArrayLength(env, buffer);
    void *buf = malloc((size_t) cap);
    if (!buf) return -1;
    la_ssize_t n = archive_read_data(a, buf, (size_t) cap);
    if (n > 0) (*env)->SetByteArrayRegion(env, buffer, 0, (jsize) n, (const jbyte *) buf);
    free(buf);
    if (n < 0) return -1;
    return (jint) n;
}

/*
 * 整包加密判定原始值：1=有加密条目，0=已确认没有，负值=尚不知道/
 * 格式不支持判定（ARCHIVE_READ_FORMAT_ENCRYPTION_DONT_KNOW 等）。
 * 读任何条目前必然是负值，绝不能把非零当真——v2.0.807 正是这样把
 * 每个包都误判加密整包跳过。语义解释在 Kotlin 侧 SubpackRules。
 */
JNIEXPORT jint JNICALL
Java_com_nlhaiuy_asplayer_data_ArchiveNative_nativeEncryptedRaw(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void) env;
    (void) thiz;
    return archive_read_has_encrypted_entries(from_handle(handle));
}

JNIEXPORT jstring JNICALL
Java_com_nlhaiuy_asplayer_data_ArchiveNative_nativeError(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void) thiz;
    const char *msg = archive_error_string(from_handle(handle));
    return (*env)->NewStringUTF(env, msg ? msg : "");
}

JNIEXPORT void JNICALL
Java_com_nlhaiuy_asplayer_data_ArchiveNative_nativeClose(
        JNIEnv *env, jobject thiz, jlong handle) {
    (void) env;
    (void) thiz;
    if (handle) archive_read_free(from_handle(handle));
}
