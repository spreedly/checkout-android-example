package com.spreedly.example.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RetainPaymentMethodRequest(
    @SerialName("owner_secret")
    val ownerSecret: String,
)