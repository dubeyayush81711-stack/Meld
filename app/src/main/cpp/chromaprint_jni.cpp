// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
// JNI bridge to Chromaprint (LGPL-2.1+, see cpp/chromaprint/LICENSE.md). Wavy feeds it PCM it already decoded,
// so no audio decoder from Chromaprint is linked in.
#include <jni.h>
#include <string>
#include <vector>
#include "chromaprint/chromaprint.h"

extern "C" JNIEXPORT jstring JNICALL
Java_com_metrolist_music_wavy_Fingerprint_nativeFingerprint(JNIEnv *env, jobject, jshortArray pcm, jint sampleRate, jint channels) {
    if (pcm == nullptr || sampleRate <= 0) return nullptr;
    const jsize n = env->GetArrayLength(pcm);
    if (n < sampleRate / 2) return nullptr;   // under half a second is not enough for a fingerprint
    std::vector<jshort> buf(static_cast<size_t>(n));
    env->GetShortArrayRegion(pcm, 0, n, buf.data());

    ChromaprintContext *ctx = chromaprint_new(CHROMAPRINT_ALGORITHM_DEFAULT);
    if (ctx == nullptr) return nullptr;
    jstring out = nullptr;
    if (chromaprint_start(ctx, sampleRate, channels > 0 ? channels : 1) == 1 &&
        chromaprint_feed(ctx, buf.data(), n) == 1 &&
        chromaprint_finish(ctx) == 1) {
        char *fp = nullptr;
        if (chromaprint_get_fingerprint(ctx, &fp) == 1 && fp != nullptr) {
            out = env->NewStringUTF(fp);
            chromaprint_dealloc(fp);
        }
    }
    chromaprint_free(ctx);
    return out;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_metrolist_music_wavy_Fingerprint_nativeVersion(JNIEnv *, jobject) {
    return chromaprint_get_version()[0] == '\0' ? 0 : 1;
}
