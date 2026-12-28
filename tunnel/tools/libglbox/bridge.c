#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <pthread.h>
#include <android/log.h>

void glbox_android_log(const char *msg) {
    if (msg != NULL) {
        __android_log_print(ANDROID_LOG_WARN, "GlBox", "%s", msg);
    }
}

static JavaVM *g_jvm = NULL;
static pthread_mutex_t g_cb_mutex = PTHREAD_MUTEX_INITIALIZER;
static jobject g_protector = NULL;
static jmethodID g_protect_mid = NULL;
static jobject g_log_cb = NULL;
static jmethodID g_log_mid = NULL;

extern char *glboxStart(const char *config_json, int tun_fd, int mtu, const char *tun_addr_v4);
extern void glboxStop(void);
extern void glboxGetStats(int64_t *rx_out, int64_t *tx_out);
extern int glboxUrlTest(const char *config_json, const char *outbound_tag, const char *test_url, int timeout_ms);
extern char *glboxVersion(void);

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    g_jvm = vm;
    return JNI_VERSION_1_6;
}

static void clear_callbacks(JNIEnv *env) {
    pthread_mutex_lock(&g_cb_mutex);
    if (g_protector != NULL) {
        (*env)->DeleteGlobalRef(env, g_protector);
        g_protector = NULL;
        g_protect_mid = NULL;
    }
    if (g_log_cb != NULL) {
        (*env)->DeleteGlobalRef(env, g_log_cb);
        g_log_cb = NULL;
        g_log_mid = NULL;
    }
    pthread_mutex_unlock(&g_cb_mutex);
}

int glbox_protect_fd(int fd) {
    if (g_jvm == NULL) return 0;
    pthread_mutex_lock(&g_cb_mutex);
    jobject protector = g_protector;
    jmethodID mid = g_protect_mid;
    if (protector == NULL || mid == NULL) {
        pthread_mutex_unlock(&g_cb_mutex);
        return 0;
    }
    JNIEnv *env = NULL;
    int detach = 0;
    jint status = (*g_jvm)->GetEnv(g_jvm, (void **)&env, JNI_VERSION_1_6);
    if (status == JNI_EDETACHED) {
        if ((*g_jvm)->AttachCurrentThread(g_jvm, &env, NULL) != JNI_OK) {
            pthread_mutex_unlock(&g_cb_mutex);
            return 0;
        }
        detach = 1;
    } else if (status != JNI_OK) {
        pthread_mutex_unlock(&g_cb_mutex);
        return 0;
    }

    jboolean ok = (*env)->CallBooleanMethod(env, protector, mid, (jint)fd);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        ok = JNI_FALSE;
    }
    if (detach) {
        (*g_jvm)->DetachCurrentThread(g_jvm);
    }
    pthread_mutex_unlock(&g_cb_mutex);
    return ok == JNI_TRUE ? 1 : 0;
}

void glbox_emit_log(int level, const char *msg) {
    if (g_jvm == NULL || msg == NULL) return;
    pthread_mutex_lock(&g_cb_mutex);
    jobject cb = g_log_cb;
    jmethodID mid = g_log_mid;
    if (cb == NULL || mid == NULL) {
        pthread_mutex_unlock(&g_cb_mutex);
        return;
    }
    JNIEnv *env = NULL;
    int detach = 0;
    jint status = (*g_jvm)->GetEnv(g_jvm, (void **)&env, JNI_VERSION_1_6);
    if (status == JNI_EDETACHED) {
        if ((*g_jvm)->AttachCurrentThread(g_jvm, &env, NULL) != JNI_OK) {
            pthread_mutex_unlock(&g_cb_mutex);
            return;
        }
        detach = 1;
    } else if (status != JNI_OK) {
        pthread_mutex_unlock(&g_cb_mutex);
        return;
    }

    jstring jmsg = (*env)->NewStringUTF(env, msg);
    if (jmsg != NULL) {
        (*env)->CallVoidMethod(env, cb, mid, (jint)level, jmsg);
        (*env)->DeleteLocalRef(env, jmsg);
    }
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
    if (detach) {
        (*g_jvm)->DetachCurrentThread(g_jvm);
    }
    pthread_mutex_unlock(&g_cb_mutex);
}

JNIEXPORT jstring JNICALL Java_org_glwarp_box_GlBoxNative_start(
    JNIEnv *env,
    jobject thiz,
    jstring configJson,
    jint tunFd,
    jint mtu,
    jstring tunAddressV4,
    jobject protector,
    jobject logCallback
) {
    (void)thiz;
    clear_callbacks(env);

    pthread_mutex_lock(&g_cb_mutex);
    if (protector != NULL) {
        jclass cls = (*env)->GetObjectClass(env, protector);
        g_protect_mid = (*env)->GetMethodID(env, cls, "protect", "(I)Z");
        (*env)->DeleteLocalRef(env, cls);
        if (g_protect_mid != NULL) {
            g_protector = (*env)->NewGlobalRef(env, protector);
        }
    }
    if (logCallback != NULL) {
        jclass cls = (*env)->GetObjectClass(env, logCallback);
        g_log_mid = (*env)->GetMethodID(env, cls, "onLog", "(ILjava/lang/String;)V");
        (*env)->DeleteLocalRef(env, cls);
        if (g_log_mid != NULL) {
            g_log_cb = (*env)->NewGlobalRef(env, logCallback);
        }
    }
    pthread_mutex_unlock(&g_cb_mutex);

    const char *cfg_str = (*env)->GetStringUTFChars(env, configJson, 0);
    const char *addr_str = (*env)->GetStringUTFChars(env, tunAddressV4, 0);

    char *err = glboxStart(cfg_str, (int)tunFd, (int)mtu, addr_str);

    (*env)->ReleaseStringUTFChars(env, configJson, cfg_str);
    (*env)->ReleaseStringUTFChars(env, tunAddressV4, addr_str);

    if (err != NULL) {
        clear_callbacks(env);
        jstring jerr = (*env)->NewStringUTF(env, err);
        free(err);
        return jerr;
    }
    return NULL;
}

JNIEXPORT void JNICALL Java_org_glwarp_box_GlBoxNative_stop(JNIEnv *env, jobject thiz) {
    (void)thiz;
    glboxStop();
    clear_callbacks(env);
}

JNIEXPORT jlongArray JNICALL Java_org_glwarp_box_GlBoxNative_getStats(JNIEnv *env, jobject thiz) {
    (void)thiz;
    int64_t rx = 0;
    int64_t tx = 0;
    glboxGetStats(&rx, &tx);
    jlongArray arr = (*env)->NewLongArray(env, 2);
    if (arr != NULL) {
        jlong vals[2] = { (jlong)rx, (jlong)tx };
        (*env)->SetLongArrayRegion(env, arr, 0, 2, vals);
    }
    return arr;
}

JNIEXPORT jint JNICALL Java_org_glwarp_box_GlBoxNative_urlTest(
    JNIEnv *env,
    jobject thiz,
    jstring configJson,
    jstring outboundTag,
    jstring testUrl,
    jint timeoutMs
) {
    (void)thiz;
    const char *cfg_str = (*env)->GetStringUTFChars(env, configJson, 0);
    const char *tag_str = (*env)->GetStringUTFChars(env, outboundTag, 0);
    const char *url_str = (*env)->GetStringUTFChars(env, testUrl, 0);

    int delay = glboxUrlTest(cfg_str, tag_str, url_str, (int)timeoutMs);

    (*env)->ReleaseStringUTFChars(env, configJson, cfg_str);
    (*env)->ReleaseStringUTFChars(env, outboundTag, tag_str);
    (*env)->ReleaseStringUTFChars(env, testUrl, url_str);
    return (jint)delay;
}

JNIEXPORT jstring JNICALL Java_org_glwarp_box_GlBoxNative_version(JNIEnv *env, jobject thiz) {
    (void)thiz;
    char *v = glboxVersion();
    if (v == NULL) return NULL;
    jstring jv = (*env)->NewStringUTF(env, v);
    free(v);
    return jv;
}
