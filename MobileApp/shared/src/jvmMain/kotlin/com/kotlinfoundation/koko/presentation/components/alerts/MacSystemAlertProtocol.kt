package com.kotlinfoundation.koko.presentation.components.alerts

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Bounded local UI copy and exact button results, separate from Nearby's data protocol. */
internal object MacSystemAlertProtocol {
    const val MAX_RESPONSE_BYTES = 512

    fun encode(alert: HuddleSystemAlert): ByteArray {
        require(alert.title.isNotBlank() && alert.title.encodeToByteArray().size <= 512)
        require(alert.message.encodeToByteArray().size <= 4096)
        require(listOf(alert.primaryLabel, alert.secondaryLabel).all { it.isNotBlank() && it.encodeToByteArray().size <= 128 })
        return Json.encodeToString(Request(alert.title, alert.message, alert.primaryLabel, alert.secondaryLabel))
            .encodeToByteArray().also { require(it.size <= 8192) }
    }

    fun decode(bytes: ByteArray): HuddleAlertResult {
        require(bytes.size in 1..MAX_RESPONSE_BYTES)
        return when (Json.decodeFromString<Response>(bytes.decodeToString(throwOnInvalidSequence = true)).action) {
            "primary" -> HuddleAlertResult.PRIMARY
            "secondary" -> HuddleAlertResult.SECONDARY
            else -> error("Unknown native alert response.")
        }
    }

    @Serializable
    private data class Request(
        @SerialName("title") val title: String,
        @SerialName("message") val message: String,
        @SerialName("primary_label") val primaryLabel: String,
        @SerialName("secondary_label") val secondaryLabel: String,
    )

    @Serializable
    private data class Response(@SerialName("action") val action: String)
}
