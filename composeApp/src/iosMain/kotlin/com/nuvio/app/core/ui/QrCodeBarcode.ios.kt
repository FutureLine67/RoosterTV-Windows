package com.nuvio.app.core.ui

/**
 * The iOS build has no QR writer in this shared module. The login page still shows the
 * link and the short code, so sign-in works without the barcode.
 */
internal actual fun encodeQrCodeModules(content: String): QrCodeModules? = null
