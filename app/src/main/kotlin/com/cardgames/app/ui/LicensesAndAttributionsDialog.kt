package com.cardgames.app.ui

import com.cardgames.app.ui.theme.keyboardFocusRing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cardgames.core.catalog.GameplayLocalization

/**
 * In-app Legal, Open-Source Licenses, Bundled Font Notices (SIL OFL 1.1), Apache-2.0 text,
 * and Trademark Attributions viewer required for license compliance in distributed builds.
 */
@Composable
fun LicensesAndAttributionsDialog(
    onDismiss: () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    val context = LocalContext.current
    var showOflText by remember { mutableStateOf(false) }
    var showApacheText by remember { mutableStateOf(false) }

    val oflText = remember(context) {
        runCatching {
            context.assets.open("licenses/OFL-1.1.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrElse {
            "SIL Open Font License, Version 1.1 (https://scripts.sil.org/OFL)"
        }
    }
    val apacheText = remember(context) {
        runCatching {
            context.assets.open("licenses/APACHE-2.0.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrElse {
            "Apache License, Version 2.0 (https://www.apache.org/licenses/LICENSE-2.0)"
        }
    }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text(GameplayLocalization.app("licensesCopyrightsTrademarks", uiLoc), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LicenseSectionCard(
                    title = "Multiplayer Card Games (MIT License)",
                    body = "Copyright (c) 2026 Multiplayer Card Games Contributors.\n\n" +
                        "Source code, procedural card & suit artwork, procedural audio, and clean-room open-standard implementations (Ed25519 RFC 8032, ISO/IEC 18004 QR, Goertzel 4-FSK audio, RFC 6455 WebSocket) are licensed under the MIT License:\n\n" +
                        "Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the \"Software\"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:\n\n" +
                        "The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.\n\n" +
                        "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE."
                )

                LicenseSectionCard(
                    title = "Bundled Fonts — SIL Open Font License 1.1",
                    body = "• Fraunces (v1.000)\n" +
                        "  Copyright 2020 The Fraunces Project Authors (github.com/undercasetype/Fraunces) — Undercase Type. Licensed under SIL OFL 1.1.\n\n" +
                        "• Plus Jakarta Sans (v2.071)\n" +
                        "  Copyright 2020 The Plus Jakarta Sans Project Authors (github.com/tokotype/PlusJakartaSans) — Tokotype. Licensed under SIL OFL 1.1."
                ) {
                    OutlinedButton(
                        onClick = { showOflText = !showOflText },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (showOflText) GameplayLocalization.app("hideSilOfl11", uiLoc) else GameplayLocalization.app("viewFullSilOfl1", uiLoc))
                    }
                    if (showOflText) {
                        VerbatimLicenseBox(text = oflText)
                    }
                }

                LicenseSectionCard(
                    title = "Open-Source Libraries & Platform APIs",
                    body = "• AndroidX & Jetpack (Compose, Material 3, Navigation, Core, Activity, Lifecycle, WindowManager)\n" +
                        "  Copyright (c) The Android Open Source Project — Apache License 2.0.\n\n" +
                        "• Kotlin Standard Library, Kotlinx Coroutines, Kotlinx Serialization & JetBrains Annotations\n" +
                        "  Copyright (c) 2010–present JetBrains s.r.o. and contributors — Apache License 2.0.\n\n" +
                        "• OkHttp (4.12.0) & Okio (3.6.0)\n" +
                        "  Copyright (c) 2019–present Square, Inc. — Apache License 2.0.\n\n" +
                        "• Guava ListenableFuture\n" +
                        "  Copyright (c) The Guava Authors / Google LLC — Apache License 2.0.\n\n" +
                        "• Google Play Services Nearby Connections\n" +
                        "  Copyright (c) Google LLC — Google APIs Terms of Service."
                ) {
                    OutlinedButton(
                        onClick = { showApacheText = !showApacheText },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (showApacheText) GameplayLocalization.app("hideApache20Text", uiLoc) else GameplayLocalization.app("viewFullApacheLicense2", uiLoc))
                    }
                    if (showApacheText) {
                        VerbatimLicenseBox(text = apacheText)
                    }
                }

                LicenseSectionCard(
                    title = "Card Game Rules & Historical Sources",
                    body = "All included card games implement traditional, public-domain, or originally authored mechanics and rules summaries. " +
                        "Historical notes cite reference works (David Parlett, John McLeod / Pagat.com, Edmond Hoyle, Sid Sackson, Sir Michael Dummett, Encyclopædia Britannica, IPCS, WOPC) solely for educational attribution and do not imply endorsement."
                )

                LicenseSectionCard(
                    title = "Trademarks & Non-Affiliation",
                    body = "Multiplayer Card Games is an independent open-source project and is not affiliated with, sponsored by, or endorsed by any commercial game publisher, playing-card manufacturer, or platform vendor.\n\n" +
                        "• QR Code® is a registered trademark of DENSO WAVE INCORPORATED in Japan and other countries.\n" +
                        "• Bluetooth® is a registered trademark of Bluetooth SIG, Inc.\n" +
                        "• Wi-Fi® and Wi-Fi Direct® are registered trademarks of Wi-Fi Alliance®.\n" +
                        "• Android™, Google Play™, and Nearby Connections are trademarks of Google LLC.\n" +
                        "• iOS is a trademark or registered trademark of Cisco in the U.S. and other countries and is used under license by Apple Inc.\n" +
                        "• USB-C® is a registered trademark of USB Implementers Forum (USB-IF).\n" +
                        "• Kotlin™ is a trademark of the Kotlin Foundation. Java™ is a trademark of Oracle and/or its affiliates."
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(GameplayLocalization.ui("close", uiLoc))
            }
        }
    )
}

@Composable
private fun LicenseSectionCard(
    title: String,
    body: String,
    extra: (@Composable ColumnScope.() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            extra?.invoke(this)
        }
    }
}

@Composable
private fun VerbatimLicenseBox(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(10.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * In-app Privacy Policy viewer reading the bundled plain-text mirror of docs/PRIVACY_POLICY.md
 * so users can inspect every data and permission disclosure offline at any time.
 */
@Composable
fun PrivacyPolicyDialog(
    onDismiss: () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    val context = LocalContext.current
    val policyText = remember(context) {
        runCatching {
            context.assets.open("licenses/PRIVACY_POLICY.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrElse {
            GameplayLocalization.app("theOfflineCopyOfThe", uiLoc)
        }
    }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text(GameplayLocalization.app("privacyPolicy", uiLoc), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = policyText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(GameplayLocalization.ui("close", uiLoc))
            }
        }
    )
}

