package org.arogyasathi.app.agent

import android.util.Log

/**
 * [NativeSlmRunner] backed by our custom `llama.cpp` b9018 JNI bridge (`libasha_slm_jni.so`):
 * - **Vulkan GPU offload** (`gpuLayers = 99`) with automatic CPU fallback (`gpuLayers = 0`).
 * - **KV-prefix caching** of the static ~200-token `SYSTEM_PROMPT`, so every voice command
 *   decodes only the short user utterance instead of re-evaluating the whole system prompt.
 * - **Strict GBNF grammar** decoding at `temperature = 0` (greedy).
 */
class LlamaVulkanSlmRunner(
    private val systemPrefix: String,
    private val threads: Int = 4,
    private val gpuLayers: Int = 99,
) : NativeSlmRunner {

    private var handle: Long = 0L

    @Synchronized
    override fun load(modelPath: String, grammar: String): Boolean {
        if (handle != 0L) return true
        if (!nativeAvailable) {
            Log.w(TAG, "libasha_slm_jni.so not bundled yet; cannot use Vulkan runner")
            return false
        }
        return runCatching {
            val t0 = System.currentTimeMillis()
            handle = nativeLoad(modelPath, grammar, systemPrefix, threads, gpuLayers)
            if (handle == 0L) {
                Log.e(TAG, "nativeLoad returned 0 for $modelPath")
                false
            } else {
                Log.i(TAG, "Vulkan/KV SLM loaded in ${System.currentTimeMillis() - t0}ms: ${nativeBackendInfo(handle)}")
                true
            }
        }.getOrElse { e ->
            Log.e(TAG, "LlamaVulkanSlmRunner load failed: ${e.message}", e)
            handle = 0L
            false
        }
    }

    @Synchronized
    override fun complete(prompt: String, maxNewTokens: Int): String? {
        if (handle == 0L) return null
        val suffix = if (systemPrefix.isNotEmpty() && prompt.startsWith(systemPrefix)) {
            prompt.substring(systemPrefix.length)
        } else {
            prompt
        }
        return runCatching {
            val t0 = System.currentTimeMillis()
            val out = nativeComplete(handle, suffix, maxNewTokens)
            Log.i(TAG, "SLM output (${System.currentTimeMillis() - t0}ms, ${nativeBackendInfo(handle)}): $out")
            out
        }.getOrElse { e ->
            Log.e(TAG, "LlamaVulkanSlmRunner complete failed: ${e.message}", e)
            null
        }
    }

    @Synchronized
    override fun close() {
        if (handle != 0L) {
            runCatching { nativeClose(handle) }
            handle = 0L
        }
    }

    private external fun nativeLoad(
        modelPath: String,
        grammar: String,
        systemPrefix: String,
        threads: Int,
        gpuLayers: Int,
    ): Long

    private external fun nativeComplete(
        handle: Long,
        userSuffix: String,
        maxNewTokens: Int,
    ): String?

    private external fun nativeBackendInfo(handle: Long): String

    private external fun nativeClose(handle: Long)

    companion object {
        private const val TAG = "AshaSLM"

        val nativeAvailable: Boolean by lazy {
            runCatching {
                System.loadLibrary("asha_slm_jni")
                true
            }.getOrElse { e ->
                Log.w(TAG, "Native Vulkan library unavailable: ${e.message}")
                false
            }
        }
    }
}
