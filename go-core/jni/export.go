//go:build android && cgo

package main

/*
#include <jni.h>
#include <stdlib.h>
#include "jni_helpers.h"
*/
import "C"

import "unsafe"

// The exported names follow the JNI convention for
// com.movtery.zalithlauncher.core.NativeCore (Kotlin object, instance methods).
// Do not rename the package or the class on the Kotlin side without renaming
// these symbols: Java_<package with _>_<Class>_<method>.

func init() {
	emitHook = func(ev string) {
		cs := C.CString(ev)
		C.astra_emit(cs)
		C.free(unsafe.Pointer(cs))
	}
}

func toJString(env *C.JNIEnv, s string) C.jstring {
	cs := C.CString(s)
	defer C.free(unsafe.Pointer(cs))
	return C.astra_new_string(env, cs)
}

func fromJString(env *C.JNIEnv, s C.jstring) string {
	if unsafe.Pointer(s) == nil {
		return ""
	}
	cs := C.astra_jstring_to_utf8(env, s)
	if cs == nil {
		return ""
	}
	defer C.free(unsafe.Pointer(cs))
	return C.GoString(cs)
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeInit
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeInit(env *C.JNIEnv, thiz C.jobject, filesDir C.jstring, callback C.jobject) C.jstring {
	C.astra_set_callback(env, callback)
	return toJString(env, bridgeInit(fromJString(env, filesDir)))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeVersion
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeVersion(env *C.JNIEnv, thiz C.jobject) C.jstring {
	return toJString(env, bridgeVersion())
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeResolve
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeResolve(env *C.JNIEnv, thiz C.jobject, req C.jstring) C.jstring {
	return toJString(env, bridgeResolve(fromJString(env, req)))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativePlanDownload
func Java_com_movtery_zalithlauncher_core_NativeCore_nativePlanDownload(env *C.JNIEnv, thiz C.jobject, req C.jstring) C.jstring {
	return toJString(env, bridgePlanDownload(fromJString(env, req)))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeDownload
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeDownload(env *C.JNIEnv, thiz C.jobject, taskID C.jstring, req C.jstring) C.jstring {
	return toJString(env, bridgeDownload(fromJString(env, taskID), fromJString(env, req)))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeCancel
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeCancel(env *C.JNIEnv, thiz C.jobject, taskID C.jstring) {
	bridgeCancel(fromJString(env, taskID))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeBuildLaunch
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeBuildLaunch(env *C.JNIEnv, thiz C.jobject, req C.jstring) C.jstring {
	return toJString(env, bridgeBuildLaunch(fromJString(env, req)))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeStartGame
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeStartGame(env *C.JNIEnv, thiz C.jobject, req C.jstring) C.jstring {
	return toJString(env, bridgeStartGame(fromJString(env, req)))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeStopGame
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeStopGame(env *C.JNIEnv, thiz C.jobject, sessionID C.jstring, force C.jboolean) C.jstring {
	return toJString(env, bridgeStopGame(fromJString(env, sessionID), force != 0))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeDetectJava
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeDetectJava(env *C.JNIEnv, thiz C.jobject, javaHome C.jstring) C.jstring {
	return toJString(env, bridgeDetectJava(fromJString(env, javaHome)))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeSelectJava
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeSelectJava(env *C.JNIEnv, thiz C.jobject, req C.jstring) C.jstring {
	return toJString(env, bridgeSelectJava(fromJString(env, req)))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeLaunchPolicy
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeLaunchPolicy(env *C.JNIEnv, thiz C.jobject, req C.jstring) C.jstring {
	return toJString(env, bridgeLaunchPolicy(fromJString(env, req)))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeDownloadSingle
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeDownloadSingle(env *C.JNIEnv, thiz C.jobject, taskID C.jstring, req C.jstring) C.jstring {
	return toJString(env, bridgeDownloadSingle(fromJString(env, taskID), fromJString(env, req)))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeExportBundle
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeExportBundle(env *C.JNIEnv, thiz C.jobject, req C.jstring) C.jstring {
	return toJString(env, bridgeExportBundle(fromJString(env, req)))
}

//export Java_com_movtery_zalithlauncher_core_NativeCore_nativeRunProcessors
func Java_com_movtery_zalithlauncher_core_NativeCore_nativeRunProcessors(env *C.JNIEnv, thiz C.jobject, req C.jstring) C.jstring {
	return toJString(env, bridgeRunProcessors(fromJString(env, req)))
}

// main is required for -buildmode=c-shared and never runs.
func main() {}
