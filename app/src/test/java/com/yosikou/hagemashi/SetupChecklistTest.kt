package com.yosikou.hagemashi

import androidx.health.connect.client.permission.HealthPermission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupChecklistTest {
    private val reads = healthReadPermissions.values.toSet()
    private val background = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

    @Test fun reinstalledAppWithOnlyReadGrantsIsMissingBackground() {
        val access = healthAccessOf(reads, backgroundSupported = true)
        assertTrue(access.readGranted)
        assertFalse(access.backgroundGranted)
        assertTrue(access.backgroundMissing)
    }

    @Test fun allGrantsAreComplete() {
        val access = healthAccessOf(reads + background, backgroundSupported = true)
        assertTrue(access.readGranted)
        assertTrue(access.backgroundGranted)
        assertFalse(access.backgroundMissing)
    }

    @Test fun partialReadGrantsAreNotEnough() {
        assertFalse(healthAccessOf(reads.drop(1).toSet(), backgroundSupported = true).readGranted)
    }

    @Test fun unsupportedBackgroundIsNeverReportedMissing() {
        val access = healthAccessOf(reads + background, backgroundSupported = false)
        assertFalse(access.backgroundGranted)
        assertFalse(access.backgroundMissing)
        assertFalse(HealthAccess().backgroundMissing)
    }

    @Test fun requestAddsBackgroundOnlyWhenWantedAndSupported() {
        val supported = healthAccessOf(emptySet(), backgroundSupported = true)
        assertEquals(reads + background, healthRequest(supported, includeBackground = true))
        assertEquals(reads, healthRequest(supported, includeBackground = false))
        assertEquals(reads, healthRequest(healthAccessOf(emptySet(), backgroundSupported = false), includeBackground = true))
    }
}
