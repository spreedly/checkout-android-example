package com.spreedly.example.samplebackend

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
fun rememberSampleAppOwnerSecret(): SampleAppOwnerSecret {
    val context = LocalContext.current
    return remember(context) { SampleAppOwnerSecret.from(context) }
}