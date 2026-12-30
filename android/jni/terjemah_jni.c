#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include "tinytranslate.h"

static tinytranslate_core *g_core = NULL;
static char g_dir[1024];
#define MAX_TR 8
static struct { char key[16]; tinytranslate_translator *tr; } g_cache[MAX_TR];
static int g_n = 0;

JNIEXPORT jstring JNICALL
Java_id_terjemah_app_MainActivity_nativeInit(JNIEnv *env, jobject thiz, jstring dir) {
    const char *d = (*env)->GetStringUTFChars(env, dir, NULL);
    snprintf(g_dir, sizeof g_dir, "%s", d);
    (*env)->ReleaseStringUTFChars(env, dir, d);
    if (g_core) return (*env)->NewStringUTF(env, "core loaded");
    char path[1200], err[512]; err[0] = 0;
    snprintf(path, sizeof path, "%s/core.ttpack", g_dir);
    g_core = tinytranslate_core_load_file(path, err, sizeof err);
    if (!g_core) {
        char msg[600]; snprintf(msg, sizeof msg, "core load FAIL: %s", err);
        return (*env)->NewStringUTF(env, msg);
    }
    return (*env)->NewStringUTF(env, "core loaded");
}

JNIEXPORT jstring JNICALL
Java_id_terjemah_app_MainActivity_nativeTranslate(JNIEnv *env, jobject thiz,
        jstring srcJ, jstring tgtJ, jstring text, jboolean html, jint beam) {
    const char *src = (*env)->GetStringUTFChars(env, srcJ, NULL);
    const char *tgt = (*env)->GetStringUTFChars(env, tgtJ, NULL);
    char key[16]; snprintf(key, sizeof key, "%s>%s", src, tgt);
    tinytranslate_translator *tr = NULL;
    for (int i = 0; i < g_n; i++)
        if (strcmp(g_cache[i].key, key) == 0) tr = g_cache[i].tr;
    if (!tr) {
        char p1[1200], p2[1200], p3[1200], p4[1200], err[512]; err[0] = 0;
        snprintf(p1, sizeof p1, "%s/%s.ttpack", g_dir, src);
        snprintf(p2, sizeof p2, "%s/%s_in.ttpack", g_dir, src);
        snprintf(p3, sizeof p3, "%s/%s.ttpack", g_dir, tgt);
        snprintf(p4, sizeof p4, "%s/%s_out.ttpack", g_dir, tgt);
        tr = tinytranslate_load_file(g_core, p1, p2, p3, p4, err, sizeof err);
        if (!tr) {
            char msg[600]; snprintf(msg, sizeof msg, "load FAIL: %s", err);
            (*env)->ReleaseStringUTFChars(env, srcJ, src);
            (*env)->ReleaseStringUTFChars(env, tgtJ, tgt);
            return (*env)->NewStringUTF(env, msg);
        }
        tinytranslate_set_threads(tr, 4);
        if (g_n < MAX_TR) {
            snprintf(g_cache[g_n].key, sizeof g_cache[g_n].key, "%s", key);
            g_cache[g_n++].tr = tr;
        }
    }
    (*env)->ReleaseStringUTFChars(env, srcJ, src);
    (*env)->ReleaseStringUTFChars(env, tgtJ, tgt);
    const char *t = (*env)->GetStringUTFChars(env, text, NULL);
    size_t out_len = 0;
    char *out = tinytranslate_translate(tr, t, strlen(t), html ? 1 : 0, (uint32_t)beam, 0, &out_len);
    (*env)->ReleaseStringUTFChars(env, text, t);
    if (!out) return (*env)->NewStringUTF(env, "(NULL output)");
    jstring res = (*env)->NewStringUTF(env, out);
    tinytranslate_string_free(out);
    return res;
}
