package com.kleargallery.core.ui.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
    val value = bytes / 1024.0.pow(digitGroups.toDouble())
    return String.format(Locale.US, if (digitGroups >= 2) "%.1f %s" else "%.0f %s", value, units[digitGroups])
}

fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

fun formatDateTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "-"
    val sdf = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
    return sdf.format(Date(timestampMs))
}

fun formatDateDayKey(timestampMs: Long): String {
    if (timestampMs <= 0L) return "unknown"
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    return sdf.format(Date(timestampMs))
}

fun formatMonthYear(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Unknown"
    val sdf = SimpleDateFormat("MMM yyyy", Locale.getDefault())
    return sdf.format(Date(timestampMs))
}

fun formatDayHeader(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (timestampMs <= 0L) return "Unknown Date"
    val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
    val yearFmt = SimpleDateFormat("yyyy", Locale.US)
    val targetDay = dayFmt.format(Date(timestampMs))
    val today = dayFmt.format(Date(nowMs))
    val yesterday = dayFmt.format(Date(nowMs - 24L * 60L * 60L * 1000L))
    return when {
        targetDay == today -> "Today"
        targetDay == yesterday -> "Yesterday"
        yearFmt.format(Date(timestampMs)) == yearFmt.format(Date(nowMs)) ->
            SimpleDateFormat("EEE, dd MMM", Locale.getDefault()).format(Date(timestampMs))
        else -> SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(timestampMs))
    }
}
