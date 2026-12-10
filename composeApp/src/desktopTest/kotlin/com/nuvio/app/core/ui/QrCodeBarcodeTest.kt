package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class QrCodeBarcodeTest {
    @Test
    fun encodesADeviceLinkUrl() {
        val modules = encodeQrCodeModules("https://nuvio.tv/link?code=ABCD-1234")

        assertNotNull(modules)
        assertTrue(modules.isNotEmpty)
        assertTrue(modules.size >= 21)
    }
}
