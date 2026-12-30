package com.onememu.app

import com.onememu.app.ui.text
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
            .setTitle(text("Önceki hata", "Previous error"))
            .setMessage(text("$message\n\nHata kodu: $code", "$message\n\nError code: $code"))
            .setCancelable(false)
            .setPositiveButton(text("Kopyala", "Copy")) { _, _ ->
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(
                    ClipData.newPlainText(
                        text("OneMEmu hata raporu", "OneMEmu error report"),
                        text("Hata kodu: $code\n$message", "Error code: $code\n$message")
                    )
                )
                Toast.makeText(context, text("Hata raporu kopyalandı", "Error report copied"), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(text("Kapat", "Close")) { _, _ -> }
            .show()
        file.delete()
    }
}
