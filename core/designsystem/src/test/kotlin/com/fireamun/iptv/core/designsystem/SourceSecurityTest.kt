package com.fireamun.iptv.core.designsystem

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceSecurityTest {
    @Test fun onlyPlainHttpAddressesAreUnencrypted() {
        assertTrue(isUnencryptedAddress("http://example.invalid/list.m3u"))
        assertTrue(isUnencryptedAddress("  HTTP://example.invalid:8080 "))
        assertFalse(isUnencryptedAddress("https://example.invalid/list.m3u"))
        assertFalse(isUnencryptedAddress("http"))
        assertFalse(isUnencryptedAddress("example.invalid"))
        assertFalse(isUnencryptedAddress(""))
    }
}
