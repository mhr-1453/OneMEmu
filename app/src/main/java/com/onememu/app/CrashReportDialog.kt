package com.onememu.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import java.io.File

object CrashReportDialog {
    fun showStored(context: Context) {
        val file = File(context.getExternalFilesDir(null) ?: context.filesDir, CrashReport.FILE_NAME)
        if (!file.exists() || file.length() == 0L) return
        val report = try {
            file.readText()
        } catch (_: Exception) {
            return
        }
        val code = report.lineSequence()
            .firstOrNull { it.startsWith("error_code: ") }
            ?.removePrefix("error_code: ")
            ?: CrashReport.code(report)
        val message = report.lineSequence()
            .filterNot { it.startsWith("error_code: ") }
            .joinToString("\n")
            .ifBlank { report }
        AlertDialog.Builder(context)
            .setTitle("Önceki hata")
            .setMessage("$message\n\nHata kodu: $code")
            .setCancelable(false)
            .setPositiveButton("Kopyala") { _, _ ->
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(
                    ClipData.newPlainText(
                        "OneMEmu hata raporu",
                        "Hata kodu: $code\n$message"
                    )
                )
                Toast.makeText(context, "Hata raporu kopyalandı", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Kapat") { _, _ -> }
            .show()
        file.delete()
    }
}
