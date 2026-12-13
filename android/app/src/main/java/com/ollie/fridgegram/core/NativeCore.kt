package com.ollie.fridgegram.core

/**
 * Raw JNI surface. Everything here is blocking; call it from an IO dispatcher
 * through [FridgeClient]. The native side returns JSON envelopes and ARGB blobs
 * only, so there is no shared object graph across the bridge.
 */
object NativeCore {
    init {
        System.loadLibrary("ig_android")
    }

    @JvmStatic
    external fun nativeCreateEngine(filesDir: String, cacheDir: String): Long

    @JvmStatic
    external fun nativeDestroyEngine(handle: Long)

    @JvmStatic
    external fun nativeCall(handle: Long, method: String, argsJson: String): String

    @JvmStatic
    external fun nativeFetchImage(handle: Long, url: String, maxPx: Int): ByteArray?

    @JvmStatic
    external fun nativePing(): Boolean
}
