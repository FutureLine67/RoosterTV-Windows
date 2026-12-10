package com.nuvio.app.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A QR code as a square grid of modules, ready to draw with Compose. */
internal class QrCodeModules(
    val size: Int,
    private val cells: BooleanArray,
) {
    val isNotEmpty: Boolean get() = size > 0 && cells.any { it }

    operator fun get(x: Int, y: Int): Boolean =
        x in 0 until size && y in 0 until size && cells[y * size + x]
}

/**
 * Encodes [content] as a QR code. Desktop and Android use ZXing; platforms without an
 * encoder return null and the login page still shows the code and the link.
 */
internal expect fun encodeQrCodeModules(content: String): QrCodeModules?

/**
 * The scan target for a device login. The white quiet zone is part of the image so phone
 * cameras can find the code against the dark login screen.
 */
@Composable
internal fun QrCodeBarcode(
    content: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val modules = remember(content) { encodeQrCodeModules(content) }
    Box(
        modifier = modifier
            .size(size)
            .background(Color.White, RoundedCornerShape(16.dp))
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (modules == null || !modules.isNotEmpty) {
            Text(
                text = "Use the link below",
                color = Color(0xFF333333),
            )
        } else {
            Canvas(Modifier.size(size - 24.dp)) {
                val quiet = 4
                val cells = modules.size + quiet * 2
                val cell = this.size.minDimension / cells
                for (y in 0 until modules.size) {
                    for (x in 0 until modules.size) {
                        if (!modules[x, y]) continue
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset((x + quiet) * cell, (y + quiet) * cell),
                            size = Size(cell + 0.2f, cell + 0.2f),
                        )
                    }
                }
            }
        }
    }
}
