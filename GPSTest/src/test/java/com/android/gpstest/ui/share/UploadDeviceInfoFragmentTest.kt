package com.android.gpstest.ui.share

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class UploadDeviceInfoFragmentTest {
    @Test
    fun countryLookupRunsOffCallerThread() = runBlocking {
        val caller = Thread.currentThread()
        val country = lookupUploadCountry {
            assertNotSame(caller, Thread.currentThread())
            "US"
        }
        assertEquals("US", country)
        assertEquals("", lookupUploadCountry { null })
    }
}
