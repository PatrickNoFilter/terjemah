/* JNI shim: Java <-> tinyasr C API. One model, one session at a time. */
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"

static tinyasr_models *g_models = NULL;
static tinyasr_session *g_session = NULL;
static tinyasr_file *g_file = NULL;

JNIEXPORT jstring JNICALL
Java_id_terjemah_app_MainActivity_nativeLoad(JNIEnv *env, jobject thiz,
                                              jstring model_path, jstring vad_path,
                                              jint threads) {
    (void)thiz;
    char err[512] = {0};
    const char *mp = (*env)->GetStringUTFChars(env, model_path, NULL);
    const char *vp = (*env)->GetStringUTFChars(env, vad_path, NULL);
    if (g_session) { tinyasr_session_free(g_session); g_session = NULL; }
    if (g_models) { tinyasr_free(g_models); g_models = NULL; }
    g_models = tinyasr_load_file(mp, vp, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, model_path, mp);
    (*env)->ReleaseStringUTFChars(env, vad_path, vp);
    if (!g_models) {
        char buf[600];
        snprintf(buf, sizeof buf, "ERROR: %s", err[0] ? err : "load failed");
        return (*env)->NewStringUTF(env, buf);
    }
    tinyasr_set_threads(g_models, (uint32_t)threads);
    char buf[256];
    int off = snprintf(buf, sizeof buf, "v%u langs=", tinyasr_version());
    for (uint32_t i = 0; i < tinyasr_lang_count(g_models) && off < (int)sizeof buf - 32; i++)
        off += snprintf(buf + off, sizeof buf - off, "%s%s", i ? "," : "", tinyasr_lang(g_models, i));
    snprintf(buf + off, sizeof buf - off, " chunk=%ums", tinyasr_chunk_ms(g_models));
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT void JNICALL
Java_id_terjemah_app_MainActivity_nativeSetThreads(JNIEnv *env, jobject thiz, jint threads) {
    (void)env; (void)thiz;
    if (g_models && !g_session) tinyasr_set_threads(g_models, (uint32_t)threads);
}

JNIEXPORT jstring JNICALL
Java_id_terjemah_app_MainActivity_nativeStart(JNIEnv *env, jobject thiz, jstring lang, jint beam) {
    (void)thiz;
    char err[512] = {0};
    if (!g_models) return (*env)->NewStringUTF(env, "ERROR: model not loaded");
    if (g_session) { tinyasr_session_free(g_session); g_session = NULL; }
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL);
    g_session = tinyasr_session_new(g_models, l, NULL, (uint32_t)beam, 0, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, lang, l);
    if (!g_session) {
        char buf[600];
        snprintf(buf, sizeof buf, "ERROR: %s", err[0] ? err : "session failed");
        return (*env)->NewStringUTF(env, buf);
    }
    return (*env)->NewStringUTF(env, "OK");
}

JNIEXPORT jstring JNICALL
Java_id_terjemah_app_MainActivity_nativePush(JNIEnv *env, jobject thiz, jfloatArray pcm, jint n) {
    (void)thiz;
    if (!g_session) return (*env)->NewStringUTF(env, "[]");
    jfloat *buf = (*env)->GetFloatArrayElements(env, pcm, NULL);
    const char *json = tinyasr_session_push(g_session, buf, (size_t)n);
    jstring out = (*env)->NewStringUTF(env, json ? json : "[]");
    (*env)->ReleaseFloatArrayElements(env, pcm, buf, JNI_ABORT);
    return out;
}

JNIEXPORT jstring JNICALL
Java_id_terjemah_app_MainActivity_nativeFinish(JNIEnv *env, jobject thiz) {
    (void)thiz;
    if (!g_session) return (*env)->NewStringUTF(env, "[]");
    const char *json = tinyasr_session_finish(g_session);
    jstring out = (*env)->NewStringUTF(env, json ? json : "[]");
    tinyasr_session_free(g_session);
    g_session = NULL;
    return out;
}

/* ---- file transcription (full-context pass) ---- */
/* Drain ready pieces into one string, one JSON array per line. */
static jstring drain_file(JNIEnv *env) {
    size_t cap = 65536, len = 0;
    char *out = malloc(cap);
    out[0] = 0;
    const char *piece;
    while ((piece = tinyasr_file_next(g_file)) != NULL) {
        size_t plen = strlen(piece);
        if (len + plen + 2 > cap) {
            while (len + plen + 2 > cap) cap *= 2;
            out = realloc(out, cap);
        }
        memcpy(out + len, piece, plen);
        len += plen;
        out[len++] = '\n';
        out[len] = 0;
    }
    jstring s = (*env)->NewStringUTF(env, out);
    free(out);
    return s;
}

JNIEXPORT jstring JNICALL
Java_id_terjemah_app_MainActivity_nativeFileStart(JNIEnv *env, jobject thiz, jstring lang, jint beam) {
    (void)thiz;
    char err[512] = {0};
    if (!g_models) return (*env)->NewStringUTF(env, "ERROR: model not loaded");
    if (g_file) { tinyasr_file_free(g_file); g_file = NULL; }
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL);
    g_file = tinyasr_file_new(g_models, l, (uint32_t)beam, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, lang, l);
    if (!g_file) {
        char buf[600];
        snprintf(buf, sizeof buf, "ERROR: %s", err[0] ? err : "file session failed");
        return (*env)->NewStringUTF(env, buf);
    }
    return (*env)->NewStringUTF(env, "OK");
}

JNIEXPORT jstring JNICALL
Java_id_terjemah_app_MainActivity_nativeFilePush(JNIEnv *env, jobject thiz, jfloatArray pcm, jint n) {
    (void)thiz;
    if (!g_file) return (*env)->NewStringUTF(env, "");
    jfloat *buf = (*env)->GetFloatArrayElements(env, pcm, NULL);
    tinyasr_file_push(g_file, buf, (size_t)n);
    (*env)->ReleaseFloatArrayElements(env, pcm, buf, JNI_ABORT);
    return drain_file(env);
}

JNIEXPORT jstring JNICALL
Java_id_terjemah_app_MainActivity_nativeFileFinish(JNIEnv *env, jobject thiz) {
    (void)thiz;
    if (!g_file) return (*env)->NewStringUTF(env, "");
    tinyasr_file_finish(g_file);
    jstring out = drain_file(env);
    tinyasr_file_free(g_file);
    g_file = NULL;
    return out;
}
