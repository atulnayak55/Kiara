package dev.kiara

import android.util.Log

object KiaraLog {
    private const val TAG = "KiaraAgent"
    private const val CHUNK_SIZE = 3000

    fun d(label: String, message: String) {
        if (message.length <= CHUNK_SIZE) {
            Log.d(TAG, "$label: $message")
            return
        }

        Log.d(TAG, "$label: BEGIN length=${message.length}")
        message.chunked(CHUNK_SIZE).forEachIndexed { index, chunk ->
            Log.d(TAG, "$label[$index]: $chunk")
        }
        Log.d(TAG, "$label: END")
    }

    fun e(label: String, message: String, throwable: Throwable? = null) {
        if (throwable == null) {
            Log.e(TAG, "$label: $message")
        } else {
            Log.e(TAG, "$label: $message", throwable)
        }
    }
}
