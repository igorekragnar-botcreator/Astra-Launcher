#include "jni_helpers.h"

#include <pthread.h>
#include <stdlib.h>
#include <string.h>

static JavaVM* g_jvm = NULL;
static jobject g_cb = NULL;
static jmethodID g_on_event = NULL;
static pthread_mutex_t g_cb_lock = PTHREAD_MUTEX_INITIALIZER;

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* reserved) {
    (void)reserved;
    g_jvm = vm;
    return JNI_VERSION_1_6;
}

jstring astra_new_string(JNIEnv* env, const char* utf8) {
    if (!env || !utf8) {
        return NULL;
    }
    size_t n = strlen(utf8);
    /* Every UTF-8 byte yields at most one UTF-16 code unit; a 4-byte sequence
       (4 bytes) yields a surrogate pair (2 units). n + 1 is always enough. */
    jchar* buf = (jchar*)malloc((n + 1) * sizeof(jchar));
    if (!buf) {
        return NULL;
    }
    size_t out = 0;
    const unsigned char* p = (const unsigned char*)utf8;
    const unsigned char* end = p + n;
    while (p < end) {
        unsigned int cp = 0;
        unsigned char c = *p++;
        if (c < 0x80) {
            cp = c;
        } else if ((c & 0xE0) == 0xC0 && p < end) {
            cp = ((unsigned int)(c & 0x1F) << 6) | (unsigned int)(*p++ & 0x3F);
        } else if ((c & 0xF0) == 0xE0 && p + 1 < end) {
            cp = ((unsigned int)(c & 0x0F) << 12) | ((unsigned int)(p[0] & 0x3F) << 6) |
                 (unsigned int)(p[1] & 0x3F);
            p += 2;
        } else if ((c & 0xF8) == 0xF0 && p + 2 < end) {
            cp = ((unsigned int)(c & 0x07) << 18) | ((unsigned int)(p[0] & 0x3F) << 12) |
                 ((unsigned int)(p[1] & 0x3F) << 6) | (unsigned int)(p[2] & 0x3F);
            p += 3;
        } else {
            cp = 0xFFFD;
        }
        if (cp >= 0x10000) {
            cp -= 0x10000;
            buf[out++] = (jchar)(0xD800 + (cp >> 10));
            buf[out++] = (jchar)(0xDC00 + (cp & 0x3FF));
        } else {
            buf[out++] = (jchar)cp;
        }
    }
    jstring result = (*env)->NewString(env, buf, (jsize)out);
    free(buf);
    return result;
}

char* astra_jstring_to_utf8(JNIEnv* env, jstring value) {
    if (!env || !value) {
        return NULL;
    }
    jsize len = (*env)->GetStringLength(env, value);
    const jchar* chars = (*env)->GetStringChars(env, value, NULL);
    if (!chars) {
        return NULL;
    }
    char* out = (char*)malloc((size_t)len * 3 + 1);
    if (!out) {
        (*env)->ReleaseStringChars(env, value, chars);
        return NULL;
    }
    size_t o = 0;
    for (jsize i = 0; i < len; i++) {
        unsigned int cp = chars[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < len) {
            unsigned int lo = chars[i + 1];
            if (lo >= 0xDC00 && lo <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (lo - 0xDC00);
                i++;
            }
        }
        if (cp < 0x80) {
            out[o++] = (char)cp;
        } else if (cp < 0x800) {
            out[o++] = (char)(0xC0 | (cp >> 6));
            out[o++] = (char)(0x80 | (cp & 0x3F));
        } else if (cp < 0x10000) {
            out[o++] = (char)(0xE0 | (cp >> 12));
            out[o++] = (char)(0x80 | ((cp >> 6) & 0x3F));
            out[o++] = (char)(0x80 | (cp & 0x3F));
        } else {
            out[o++] = (char)(0xF0 | (cp >> 18));
            out[o++] = (char)(0x80 | ((cp >> 12) & 0x3F));
            out[o++] = (char)(0x80 | ((cp >> 6) & 0x3F));
            out[o++] = (char)(0x80 | (cp & 0x3F));
        }
    }
    out[o] = '\0';
    (*env)->ReleaseStringChars(env, value, chars);
    return out;
}

int astra_set_callback(JNIEnv* env, jobject callback) {
    if (!env) {
        return -1;
    }
    if (!g_jvm) {
        JavaVM* vm = NULL;
        if ((*env)->GetJavaVM(env, &vm) == 0) {
            g_jvm = vm;
        }
    }
    pthread_mutex_lock(&g_cb_lock);
    if (g_cb) {
        (*env)->DeleteGlobalRef(env, g_cb);
        g_cb = NULL;
        g_on_event = NULL;
    }
    if (callback) {
        jclass cls = (*env)->GetObjectClass(env, callback);
        if (cls) {
            jmethodID mid = (*env)->GetMethodID(env, cls, "onEvent", "(Ljava/lang/String;)V");
            if (mid) {
                g_cb = (*env)->NewGlobalRef(env, callback);
                g_on_event = mid;
            }
            (*env)->DeleteLocalRef(env, cls);
        }
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
            g_cb = NULL;
            g_on_event = NULL;
        }
    }
    int ok = g_cb != NULL ? 0 : -1;
    pthread_mutex_unlock(&g_cb_lock);
    return ok;
}

void astra_clear_callback(JNIEnv* env) {
    pthread_mutex_lock(&g_cb_lock);
    if (g_cb && env) {
        (*env)->DeleteGlobalRef(env, g_cb);
    }
    g_cb = NULL;
    g_on_event = NULL;
    pthread_mutex_unlock(&g_cb_lock);
}

void astra_emit(const char* json) {
    if (!json) {
        return;
    }
    pthread_mutex_lock(&g_cb_lock);
    jobject cb = g_cb;
    jmethodID mid = g_on_event;
    JavaVM* vm = g_jvm;
    pthread_mutex_unlock(&g_cb_lock);
    if (!vm || !cb || !mid) {
        return;
    }
    JNIEnv* env = NULL;
    int attached = 0;
    jint rc = (*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6);
    if (rc == JNI_EDETACHED) {
        if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK) {
            return;
        }
        attached = 1;
    } else if (rc != JNI_OK) {
        return;
    }
    jstring s = astra_new_string(env, json);
    if (s) {
        /* keep a local copy: the global ref could be replaced concurrently */
        (*env)->CallVoidMethod(env, cb, mid, s);
        (*env)->DeleteLocalRef(env, s);
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
        }
    }
    if (attached) {
        (*vm)->DetachCurrentThread(vm);
    }
}
