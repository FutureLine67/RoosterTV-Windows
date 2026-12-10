package com.nuvio.app.features.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nuvio.app.core.auth.DeviceLinkAuthFailure
import com.nuvio.app.core.auth.DeviceLinkAuthState
import com.nuvio.app.core.ui.QrCodeBarcode

/**
 * "Login with link": a short code and a barcode for the phone. The code page is shown in a
 * focused dialog so the login form cannot be changed while the code waits for approval.
 */
@Composable
internal fun DeviceLinkAuthSection(
    state: DeviceLinkAuthState,
    enabled: Boolean,
    height: Dp,
    scale: Float,
    onStart: () -> Unit,
    onCancel: () -> Unit,
) {
    when (state) {
        DeviceLinkAuthState.Idle -> {
            AuthSecondaryButton(
                text = "Login with link",
                enabled = enabled,
                height = height,
                scale = scale,
                onClick = onStart,
            )
        }

        DeviceLinkAuthState.Starting -> {
            AuthSecondaryButton(
                text = "Creating a link code…",
                enabled = false,
                height = height,
                scale = scale,
                onClick = {},
            )
        }

        is DeviceLinkAuthState.Waiting -> {
            DeviceLinkDialog(
                state = state,
                onCancel = onCancel,
            )
        }

        is DeviceLinkAuthState.Failed -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = when (state.reason) {
                        DeviceLinkAuthFailure.Expired -> "That link code expired. Make a new one."
                        DeviceLinkAuthFailure.Start,
                        DeviceLinkAuthFailure.Complete,
                        -> "The link sign-in did not finish. Try again."
                    },
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.error,
                        fontSize = (13f * scale).sp,
                        lineHeight = (18f * scale).sp,
                    ),
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(12.dp * scale))
                AuthSecondaryButton(
                    text = "Try again",
                    enabled = enabled,
                    height = height,
                    scale = scale,
                    onClick = onStart,
                )
            }
        }
    }
}

@Composable
private fun DeviceLinkDialog(
    state: DeviceLinkAuthState.Waiting,
    onCancel: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    var openFailed by remember(state) { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.width(430.dp),
            shape = RoundedCornerShape(24.dp),
            color = Color0F1216,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Login with link",
                    style = MaterialTheme.typography.headlineSmall,
                    color = AuthTextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Scan the barcode with your phone camera. Or open the link and enter the code.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AuthTextSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(18.dp))

                QrCodeBarcode(
                    content = state.verificationUrl,
                    size = 238.dp,
                )

                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = state.code,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(AuthFieldBackground)
                        .border(1.dp, AuthFieldBorder, RoundedCornerShape(14.dp))
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        color = AuthTextPrimary,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 3.sp,
                    ),
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(16.dp))

                AuthPrimaryButton(
                    text = "Open the link",
                    isLoading = state.isCompleting,
                    enabled = !state.isCompleting,
                    height = 52.dp,
                    scale = 1f,
                    onClick = {
                        openFailed = runCatching {
                            uriHandler.openUri(state.verificationUrl)
                        }.isFailure
                    },
                )

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = if (state.isCompleting) {
                        "Signed in. Finishing the connection…"
                    } else {
                        "This page updates by itself after you approve."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = AuthTextSecondary,
                    textAlign = TextAlign.Center,
                )

                if (openFailed) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Could not open the link. Copy the code and open nuvio.tv/link.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }

                if (!state.isCompleting) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = "Cancel",
                            modifier = Modifier.clickable(onClick = onCancel).padding(8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = AuthTextPrimary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

private val Color0F1216 = androidx.compose.ui.graphics.Color(0xFF101216)
