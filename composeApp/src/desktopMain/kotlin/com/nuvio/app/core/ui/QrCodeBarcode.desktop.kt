package com.nuvio.app.core.ui

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

internal actual fun encodeQrCodeModules(content: String): QrCodeModules? =
    runCatching {
        val matrix = QRCodeWriter().encode(
            content,
            BarcodeFormat.QR_CODE,
            0,
            0,
            mapOf(
                EncodeHintType.MARGIN to 0,
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            ),
        )
        val size = matrix.width
        QrCodeModules(
            size = size,
            cells = BooleanArray(size * size) { index ->
                matrix[index % size, index / size]
            },
        )
    }.getOrNull()
