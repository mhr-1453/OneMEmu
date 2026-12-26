package com.onememu.app

import android.content.Context
import android.util.Log
import com.onememu.app.core.OnememuNative
import java.io.File
import java.security.MessageDigest

object CrashReport {
    const val FILE_NAME = "last_crash.txt"

    private var installed = false

    @Synchronized
    fun install(context: Context) {
        if (installed) return
        val appContext = context.applicationContext
        try {
            val dir = appContext.getExternalFilesDir(null) ?: appContext.filesDir
            OnememuNative.nativeSetCrashReportPath(File(dir, FILE_NAME).absolutePath)
        } catch (_: LinkageError) {
        } catch (_: Exception) {
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val message = "${thread.name}: ${throwable.javaClass.name}: ${throwable.message ?: "bilinmeyen hata"}"
            val errorCode = code(message, throwable)
            write(appContext, errorCode, message, throwable)
            previous?.uncaughtException(thread, throwable)
        }
        installed = true
    }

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
