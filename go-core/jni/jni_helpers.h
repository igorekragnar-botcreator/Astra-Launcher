#ifndef ASTRA_JNI_HELPERS_H
#define ASTRA_JNI_HELPERS_H

#include <jni.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Creates a Java string from standard UTF-8 (handles 4-byte sequences / emoji). */
jstring astra_new_string(JNIEnv* env, const char* utf8);

/* Converts a Java string to a malloc'd standard UTF-8 buffer; free() it in Go. */
char* astra_jstring_to_utf8(JNIEnv* env, jstring value);

/* Stores a global ref to the Kotlin callback (method void onEvent(String)). */
int astra_set_callback(JNIEnv* env, jobject callback);
void astra_clear_callback(JNIEnv* env);

/* Calls callback.onEvent(json) from any thread; attaches the thread if needed. */
void astra_emit(const char* json);

#ifdef __cplusplus
}
#endif

#endif
