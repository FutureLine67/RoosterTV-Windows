package com.nuvio.app.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

class QrCodeBarcodeRenderTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theRenderedBarcodeScansBackToTheLoginLink() {
        val url = "https://nuvio.tv/link?code=ABCD-1234"
        compose.setContent {
            NuvioTheme(desktopUiScale = 1f) {
                Box(Modifier.size(300.dp)) {
                    QrCodeBarcode(content = url, size = 260.dp)
                }
            }
        }
        compose.waitForIdle()

        val image = compose.onRoot().captureToImage().toAwtImage()
        val pixels = IntArray(image.width * image.height) { index ->
            image.getRGB(index % image.width, index / image.width)
        }
        val source = RGBLuminanceSource(image.width, image.height, pixels)
        val decoded = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)))

        assertEquals(url, decoded.text)
    }
}
