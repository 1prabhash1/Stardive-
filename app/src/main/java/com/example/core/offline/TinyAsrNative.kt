package com.example.core.offline

/**
 * Optional JNI bridge matching `dkaraush/tinyasr` (`include/tinyasr.h`).
 * Loads `libtinyasr.so` cleanly when present in jniLibs; never crashes if absent.
 */
object TinyAsrNative {

    val isNativeLoaded: Boolean by lazy {
        runCatching {
            System.loadLibrary("tinyasr")
            true
        }.getOrDefault(false)
    }

    external fun nativeVersion(): Int
    external fun nativeCreateModel(tzfPath: String): Long
    external fun nativeFreeModel(modelHandle: Long)
    external fun nativeCreateContext(modelHandle: Long, sampleRate: Int): Long
    external fun nativeFreeContext(ctxHandle: Long)
    external fun nativeFeedPcm16(ctxHandle: Long, samples: ShortArray, count: Int): String
    external fun nativeFinalize(ctxHandle: Long): String
}
