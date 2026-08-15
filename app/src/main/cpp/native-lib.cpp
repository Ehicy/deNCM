// deNCM JNI 桥（M7：decrypt + readMeta + convert，均支持进度回调）
#include <jni.h>
#include <stdexcept>
#include <string>

#include "libncmdump.h"
#include "transcode.h"

// 错误码约定（与 docs/plan-m0-skeleton.md 一致）
//   0 成功 | -1 参数错误 | -3 打开失败/非 ncm | -4 C++ 异常 | -5 未知异常 | 1 lib 返回错误
// convert 扩展错误码见 transcode.h。

// ---- 进度回调通道（GlobalRef 随调用生命周期；native 侧已节流，此处双保险） ----
struct JniProgress {
    JNIEnv* env = nullptr;
    jobject cb = nullptr;      // GlobalRef（本结构体持有）
    jmethodID mid = nullptr;
    float last = 0.0f;

    bool init(JNIEnv* e, jobject callback) {
        env = e;
        if (callback == nullptr) return true; // 无回调：直通
        jclass cls = e->FindClass("com/example/dencm/decrypt/ProgressCallback");
        if (cls == nullptr) return false;
        mid = e->GetMethodID(cls, "onProgress", "(F)V");
        e->DeleteLocalRef(cls);
        if (mid == nullptr) return false;
        cb = e->NewGlobalRef(callback);
        return cb != nullptr;
    }

    void dispose() {
        if (cb != nullptr && env != nullptr) {
            env->DeleteGlobalRef(cb);
            cb = nullptr;
        }
    }

    void fire(float f) {
        if (cb == nullptr || env == nullptr) return;
        if (f - last < 0.005f && f < 1.0f) return; // 双保险节流（0.5%）
        last = f;
        env->CallVoidMethod(cb, mid, (jfloat)f);
        if (env->ExceptionCheck()) env->ExceptionClear();
    }
};

static void decryptProgressBridge(void* user, unsigned long long done, unsigned long long total) {
    auto* p = static_cast<JniProgress*>(user);
    if (p == nullptr || total == 0) return;
    float f = done >= total ? 1.0f : (float)((double)done / (double)total);
    p->fire(f);
}

static void convertProgressBridge(void* user, float fraction) {
    if (user != nullptr) static_cast<JniProgress*>(user)->fire(fraction);
}

static int jniDecryptImpl(JNIEnv* env, jstring input, jstring outputDir, jobject callback) {
    if (input == nullptr || outputDir == nullptr) return -1;

    const char* in = env->GetStringUTFChars(input, nullptr);
    const char* out = env->GetStringUTFChars(outputDir, nullptr);
    if (in == nullptr || out == nullptr) {
        if (in != nullptr) env->ReleaseStringUTFChars(input, in);
        if (out != nullptr) env->ReleaseStringUTFChars(outputDir, out);
        return -1;
    }

    JniProgress jp;
    if (!jp.init(env, callback)) {
        env->ReleaseStringUTFChars(input, in);
        env->ReleaseStringUTFChars(outputDir, out);
        return -1;
    }

    int rc = -5;
    try {
        // lib 的 C API：Dump 第二参数是"目录"，输出文件名 = 源名换扩展名
        NeteaseCrypt* crypt = CreateNeteaseCrypt(in);
        if (crypt == nullptr) {
            rc = -3;
        } else {
            SetProgressCallback(crypt, decryptProgressBridge, &jp);
            rc = Dump(crypt, out);
            DestroyNeteaseCrypt(crypt);
        }
        if (rc == 0) jp.fire(1.0f);
    } catch (const std::exception&) {
        rc = -4;
    } catch (...) {
        rc = -5;
    }

    jp.dispose();
    env->ReleaseStringUTFChars(input, in);
    env->ReleaseStringUTFChars(outputDir, out);
    return rc;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_dencm_decrypt_NativeBridge_decrypt(
        JNIEnv* env, jclass clazz, jstring input, jstring outputDir, jobject callback) {
    return jniDecryptImpl(env, input, outputDir, callback);
}

// readMeta：构造 NeteaseCrypt 时 lib 已解析元数据与封面，经补丁访问器取出。
// 打开失败/非 ncm → 返回 null；能打开但无元数据 → 字段为空的 NcmMeta。
extern "C" JNIEXPORT jobject JNICALL
Java_com_example_dencm_decrypt_NativeBridge_readMeta(
        JNIEnv* env, jclass /*clazz*/, jstring input) {
    if (input == nullptr) return nullptr;

    const char* in = env->GetStringUTFChars(input, nullptr);
    if (in == nullptr) return nullptr;

    jobject result = nullptr;
    try {
        NeteaseCrypt* crypt = CreateNeteaseCrypt(in);
        if (crypt == nullptr) {
            env->ReleaseStringUTFChars(input, in);
            return nullptr;
        }

        const NeteaseMusicMetadata* meta = crypt->metadata();
        const std::string& img = crypt->imageData();

        std::string title, artist, album, format;
        int bitrate = 0, duration = 0;
        if (meta != nullptr) {
            title = meta->name();
            artist = meta->artist();
            album = meta->album();
            format = meta->format();
            bitrate = meta->bitrate();
            duration = meta->duration();
        }

        jclass cls = env->FindClass("com/example/dencm/decrypt/NcmMeta");
        if (cls != nullptr) {
            jmethodID ctor = env->GetMethodID(cls, "<init>",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;II[B)V");
            if (ctor != nullptr) {
                jstring jTitle = env->NewStringUTF(title.c_str());
                jstring jArtist = env->NewStringUTF(artist.c_str());
                jstring jAlbum = env->NewStringUTF(album.c_str());
                jstring jFormat = env->NewStringUTF(format.c_str());
                jbyteArray jCover = nullptr;
                if (!img.empty()) {
                    jCover = env->NewByteArray((jsize)img.size());
                    if (jCover != nullptr) {
                        env->SetByteArrayRegion(jCover, 0, (jsize)img.size(),
                                                reinterpret_cast<const jbyte*>(img.data()));
                    }
                }
                result = env->NewObject(cls, ctor, jTitle, jArtist, jAlbum, jFormat,
                                        (jint)bitrate, (jint)duration, jCover);
                if (jTitle != nullptr) env->DeleteLocalRef(jTitle);
                if (jArtist != nullptr) env->DeleteLocalRef(jArtist);
                if (jAlbum != nullptr) env->DeleteLocalRef(jAlbum);
                if (jFormat != nullptr) env->DeleteLocalRef(jFormat);
                if (jCover != nullptr) env->DeleteLocalRef(jCover);
            }
            env->DeleteLocalRef(cls);
        }

        DestroyNeteaseCrypt(crypt);
    } catch (...) {
        result = nullptr;
    }

    env->ReleaseStringUTFChars(input, in);
    return result;
}

// convert：转码或直通（全部 C++）。源格式由 native 从文件魔数识别（ID3/0xFFEx→mp3，fLaC→flac）。
extern "C" JNIEXPORT jint JNICALL
Java_com_example_dencm_decrypt_NativeBridge_convert(
        JNIEnv* env, jclass /*clazz*/,
        jstring input, jstring output, jint target,
        jstring title, jstring artist, jstring album,
        jbyteArray cover, jobject callback) {
    if (input == nullptr || output == nullptr) return -1;

    const char* in = env->GetStringUTFChars(input, nullptr);
    const char* out = env->GetStringUTFChars(output, nullptr);
    const char* t = (title != nullptr) ? env->GetStringUTFChars(title, nullptr) : nullptr;
    const char* a = (artist != nullptr) ? env->GetStringUTFChars(artist, nullptr) : nullptr;
    const char* al = (album != nullptr) ? env->GetStringUTFChars(album, nullptr) : nullptr;
    if (in == nullptr || out == nullptr) {
        if (in != nullptr) env->ReleaseStringUTFChars(input, in);
        if (out != nullptr) env->ReleaseStringUTFChars(output, out);
        if (t != nullptr) env->ReleaseStringUTFChars(title, t);
        if (a != nullptr) env->ReleaseStringUTFChars(artist, a);
        if (al != nullptr) env->ReleaseStringUTFChars(album, al);
        return -1;
    }

    const uint8_t* coverData = nullptr;
    size_t coverSize = 0;
    jbyte* coverBytes = nullptr;
    if (cover != nullptr) {
        coverSize = (size_t)env->GetArrayLength(cover);
        coverBytes = env->GetByteArrayElements(cover, nullptr);
        coverData = reinterpret_cast<const uint8_t*>(coverBytes);
    }

    JniProgress jp;
    if (!jp.init(env, callback)) {
        if (coverBytes != nullptr) env->ReleaseByteArrayElements(cover, coverBytes, JNI_ABORT);
        env->ReleaseStringUTFChars(input, in);
        env->ReleaseStringUTFChars(output, out);
        if (t != nullptr) env->ReleaseStringUTFChars(title, t);
        if (a != nullptr) env->ReleaseStringUTFChars(artist, a);
        if (al != nullptr) env->ReleaseStringUTFChars(album, al);
        return -1;
    }

    int rc = -5;
    try {
        rc = dencm::convert(
            in, out, (int)target,
            t != nullptr ? t : "", a != nullptr ? a : "", al != nullptr ? al : "",
            coverData, coverSize,
            convertProgressBridge, &jp);
        if (rc == 0) jp.fire(1.0f);
    } catch (const std::exception&) {
        rc = -4;
    } catch (...) {
        rc = -5;
    }

    jp.dispose();
    if (coverBytes != nullptr) env->ReleaseByteArrayElements(cover, coverBytes, JNI_ABORT);
    env->ReleaseStringUTFChars(input, in);
    env->ReleaseStringUTFChars(output, out);
    if (t != nullptr) env->ReleaseStringUTFChars(title, t);
    if (a != nullptr) env->ReleaseStringUTFChars(artist, a);
    if (al != nullptr) env->ReleaseStringUTFChars(album, al);
    return rc;
}
