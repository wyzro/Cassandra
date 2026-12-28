package com.wyzro.cassandra.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreflightTest {
    @Test
    fun downloadableUrlAcceptsWebLinksAndRejectsUnsafeValues() {
        assertTrue(DownloadGuard.isDownloadableUrl("https://example.test/watch?v=1"))
        assertTrue(DownloadGuard.isDownloadableUrl("http://127.0.0.1:8080/media"))
        assertTrue(
            DownloadGuard.isDownloadableUrl(
                "https://user:pass@example.test/media?token=abc",
            ),
        )
        assertFalse(DownloadGuard.isDownloadableUrl(""))
        assertFalse(DownloadGuard.isDownloadableUrl("example.test/watch"))
        assertFalse(DownloadGuard.isDownloadableUrl("file:///sdcard/movie.mp4"))
        assertFalse(DownloadGuard.isDownloadableUrl("-https://example.test"))
        assertFalse(DownloadGuard.isDownloadableUrl("https://exa mple.test"))
        assertFalse(DownloadGuard.isDownloadableUrl("https://"))
        assertFalse(
            DownloadGuard.isDownloadableUrl(
                "https://example.test/" + "a".repeat(DownloadGuard.MAX_URL_LENGTH),
            ),
        )
    }

    @Test
    fun storageReserveCoversEstimatePlusReserve() {
        val reserve = DownloadGuard.STORAGE_RESERVE_BYTES
        assertEquals(reserve, DownloadGuard.requiredFreeBytes(0))
        assertEquals(reserve + 100, DownloadGuard.requiredFreeBytes(100))
        // Already-downloaded bytes no longer need free space.
        assertEquals(reserve + 40, DownloadGuard.requiredFreeBytes(100, 60))
        assertEquals(reserve, DownloadGuard.requiredFreeBytes(100, 500))
        assertTrue(DownloadGuard.hasStorageReserve(null, Long.MAX_VALUE))
        assertTrue(DownloadGuard.hasStorageReserve(reserve + 100, 100))
        assertFalse(DownloadGuard.hasStorageReserve(reserve + 99, 100))
        assertFalse(DownloadGuard.hasStorageReserve(0, 0))
        // Overflow saturates instead of wrapping to a small requirement.
        assertEquals(
            Long.MAX_VALUE,
            DownloadGuard.requiredFreeBytes(Long.MAX_VALUE),
        )
        assertEquals(
            Long.MAX_VALUE,
            DownloadGuard.totalEstimatedBytes(listOf(Long.MAX_VALUE, 1)),
        )
        assertEquals(30, DownloadGuard.totalEstimatedBytes(listOf(10, -5, 20)))
    }

    @Test
    fun enqueueRejectionOrdersUrlFolderThenStorage() {
        assertNull(
            DownloadGuard.enqueueRejection(
                urls = listOf("https://example.test/a"),
                totalEstimatedBytes = 0,
                destinationWritable = true,
                availableBytes = DownloadGuard.STORAGE_RESERVE_BYTES,
            ),
        )
        assertEquals(
            PreflightRejection.INVALID_URL,
            DownloadGuard.enqueueRejection(
                urls = listOf("https://example.test/a", "not a link"),
                totalEstimatedBytes = 0,
                destinationWritable = false,
                availableBytes = 0,
            ),
        )
        assertEquals(
            PreflightRejection.DESTINATION_UNAVAILABLE,
            DownloadGuard.enqueueRejection(
                urls = listOf("https://example.test/a"),
                totalEstimatedBytes = 0,
                destinationWritable = false,
                availableBytes = 0,
            ),
        )
        assertEquals(
            PreflightRejection.INSUFFICIENT_STORAGE,
            DownloadGuard.enqueueRejection(
                urls = listOf("https://example.test/a"),
                totalEstimatedBytes = 1,
                destinationWritable = true,
                availableBytes = DownloadGuard.STORAGE_RESERVE_BYTES,
            ),
        )
        // An unprobed folder and unknown free space never refuse.
        assertNull(
            DownloadGuard.enqueueRejection(
                urls = listOf("https://example.test/a"),
                totalEstimatedBytes = Long.MAX_VALUE,
                destinationWritable = null,
                availableBytes = null,
            ),
        )
    }

    @Test
    fun deviceBlockDefersLowBatteryAndSevereHeat() {
        assertNull(DownloadGuard.deviceBlock(DeviceState()))
        assertNull(
            DownloadGuard.deviceBlock(
                DeviceState(batteryPercent = 80, thermalStatus = 2),
            ),
        )
        assertEquals(
            QueueBlockReason.LOW_BATTERY,
            DownloadGuard.deviceBlock(
                DeviceState(batteryPercent = DownloadGuard.LOW_BATTERY_PERCENT),
            ),
        )
        assertNull(
            DownloadGuard.deviceBlock(
                DeviceState(
                    batteryPercent = DownloadGuard.LOW_BATTERY_PERCENT + 1,
                ),
            ),
        )
        // Charging or an explicit resume bypasses the battery deferral.
        assertNull(
            DownloadGuard.deviceBlock(
                DeviceState(batteryPercent = 5, charging = true),
            ),
        )
        assertNull(
            DownloadGuard.deviceBlock(
                DeviceState(batteryPercent = 5),
                urgent = true,
            ),
        )
        // Severe heat defers even a manual resume while charging.
        assertEquals(
            QueueBlockReason.THERMAL,
            DownloadGuard.deviceBlock(
                DeviceState(
                    batteryPercent = 100,
                    charging = true,
                    thermalStatus = DownloadGuard.THERMAL_DEFER_STATUS,
                ),
                urgent = true,
            ),
        )
    }

    @Test
    fun numericRangesClampStoredOptionsWithoutTouchingValidOnes() {
        val valid = DownloadOptions()
        assertTrue(valid.numericRangesValid())
        assertEquals(valid, valid.withNumericRangesClamped())

        val stored = DownloadOptions(
            aria2cConnections = 99,
            concurrentFragments = 0,
            socketTimeoutSeconds = -5,
            retries = 10_000,
            fragmentRetries = -1,
            trimFilenames = 999,
            ageLimit = 200,
            sleepIntervalSeconds = 60,
            maxSleepIntervalSeconds = 30,
            minViews = 100,
            maxViews = 50,
            maxDownloads = -3,
            waitForVideoSeconds = Int.MAX_VALUE,
        )
        assertFalse(stored.numericRangesValid())
        val clamped = stored.withNumericRangesClamped()
        assertTrue(clamped.numericRangesValid())
        assertEquals(16, clamped.aria2cConnections)
        assertEquals(1, clamped.concurrentFragments)
        assertEquals(1, clamped.socketTimeoutSeconds)
        assertEquals(100, clamped.retries)
        assertEquals(0, clamped.fragmentRetries)
        assertEquals(255, clamped.trimFilenames)
        assertEquals(99, clamped.ageLimit)
        assertEquals(60, clamped.maxSleepIntervalSeconds)
        assertEquals(100, clamped.maxViews)
        assertEquals(0, clamped.maxDownloads)
        assertEquals(86_400, clamped.waitForVideoSeconds)
        // Non-numeric choices survive clamping.
        assertEquals(stored.mode, clamped.mode)
        assertEquals(stored.filenameTemplate, clamped.filenameTemplate)
    }

    @Test
    fun downloadableUrlAcceptsUnderscoreAndIdnHosts() {
        assertTrue(
            DownloadGuard.isDownloadableUrl(
                "https://my_host.example.test/watch?v=1",
            ),
        )
        assertTrue(
            DownloadGuard.isDownloadableUrl(
                "https://m\u00fcnchen.example/watch",
            ),
        )
        assertTrue(
            DownloadGuard.isDownloadableUrl("https://[::1]:8080/media"),
        )
        assertFalse(
            DownloadGuard.isDownloadableUrl("https://-bad-.example/watch"),
        )
        assertFalse(
            DownloadGuard.isDownloadableUrl("https://example..test/watch"),
        )
        assertFalse(
            DownloadGuard.isDownloadableUrl(
                "https://my_host.example.test:99999/watch",
            ),
        )
    }

}
