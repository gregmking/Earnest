package com.gregmking.earnest.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OutputNameTest {
    @Test fun `drops the prefix Android puts before a USB device's name`() {
        assertEquals("USB-C to 3.5mm Headphone Jack Adapter", outputName("USB-Audio - USB-C to 3.5mm Headphone Jack Adapter"))
    }

    @Test fun `other names are kept as they are`() {
        assertEquals("Pixel Buds Pro 2", outputName("Pixel Buds Pro 2"))
        assertEquals("My USB-Audio - DAC", outputName("My USB-Audio - DAC"))
    }

    @Test fun `no name to show falls back`() {
        assertNull(outputName(null))
        assertNull(outputName("  "))
        assertNull(outputName("USB-Audio - "))
    }
}
