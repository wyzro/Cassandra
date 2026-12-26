package com.wyzro.cassandra.core.util

import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

object Formatting {
    fun bytes(value: Long): String {
        if (value <= 0) return "Unknown size"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val exponent = (ln(value.toDouble()) / ln(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val amount = value / 1024.0.pow(exponent.toDouble())
        return if (exponent == 0) {
            "$value B"
        } else {
            String.format(Locale.US, "%.1f %s", amount, units[exponent])
        }
    }

    fun speed(bytesPerSecond: Long): String {
        return if (bytesPerSecond > 0) "${bytes(bytesPerSecond)}/s" else ""
    }

    fun duration(totalSeconds: Long): String {
        if (totalSeconds <= 0) return ""
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun eta(seconds: Long): String {
        if (seconds <= 0) return ""
        return "ETA ${duration(seconds)}"
    }

    fun percent(value: Float): String {
        return String.format(Locale.US, "%.0f%%", value.coerceIn(0f, 100f))
    }

    fun dateTime(millis: Long): String {
        if (millis <= 0) return ""
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
    }

    fun date(millis: Long): String {
        if (millis <= 0) return ""
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))
    }

    fun compactCount(value: Long): String {
        if (value <= 0) return ""
        val units = arrayOf("", "K", "M", "B", "T")
        var amount = value.toDouble()
        var index = 0
        while (amount >= 1000 && index < units.lastIndex) {
            amount /= 1000
            index++
        }
        return if (index == 0) {
            value.toString()
        } else {
            String.format(Locale.US, "%.1f%s", amount, units[index]).replace(".0", "")
        }
    }
}
