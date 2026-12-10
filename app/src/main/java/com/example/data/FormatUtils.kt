package com.example.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {

    fun formatScanTimestamp(epochMillis: Long): String {
        val dateFormat = SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.getDefault())
        return dateFormat.format(Date(epochMillis))
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        return when {
            kb < 1024.0 -> "${kb.toInt().coerceAtLeast(1)} KB"
            else -> String.format(Locale.getDefault(), "%.1f MB", kb / 1024.0)
        }
    }
}
