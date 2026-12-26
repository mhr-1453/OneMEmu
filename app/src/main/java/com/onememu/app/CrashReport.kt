package com.onememu.app

import android.content.Context
import android.util.Log
import java.io.File
import java.security.MessageDigest

object CrashReport {
    const val FILE_NAME = "last_crash.txt"

    fun code(message: String, throwable: Throwable? = null): String {
        val kind = throwable?.javaClass?.simpleName ?: "ERROR"
        val input = "$kind|$message|${throwable?.message ?: ""}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        val hash = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            .take(12)
            .uppercase()
        return "ONEMEMU-$kind-$hash"
    }

    fun write(context: Context, code: String, message: String, throwable: Throwable? = null) {
        try {
            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            val report = buildString {
                append("error_code: ").append(code).append('\n')
                append("message: ").append(message).append('\n')
                if (throwable != null) {
                    append("throwable: ").append(throwable.javaClass.name).append('\n')
                    append(Log.getStackTraceString(throwable)).append('\n')
                }
            }
            File(dir, FILE_NAME).writeText(report)
        } catch (_: Exception) {
        }
    }
}
