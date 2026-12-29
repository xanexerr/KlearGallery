package com.kleargallery.core.ui.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormattersTest {

    @Test
    fun `formatFileSize formats bytes, kilobytes, and megabytes`() {
        assertEquals("0 B", formatFileSize(0L))
        assertEquals("512 B", formatFileSize(512L))
        assertEquals("2 KB", formatFileSize(2048L))
        assertEquals("1.5 MB", formatFileSize((1.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun `formatDuration formats mm ss and hh mm ss`() {
        assertEquals("0:09", formatDuration(9_000L))
        assertEquals("2:05", formatDuration(125_000L))
        assertEquals("1:01:05", formatDuration(3_665_000L))
    }

    @Test
    fun `formatDayHeader identifies Today and Yesterday`() {
        val now = 1_735_200_000_000L // fixed reference timestamp
        assertEquals("Today", formatDayHeader(now, nowMs = now))
        assertEquals("Yesterday", formatDayHeader(now - 24L * 60 * 60 * 1000L, nowMs = now))
    }
}
