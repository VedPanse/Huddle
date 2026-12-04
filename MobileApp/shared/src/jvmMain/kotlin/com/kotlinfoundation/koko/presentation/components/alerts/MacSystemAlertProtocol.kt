package com.kotlinfoundation.koko.presentation.components.alerts

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Bounded local UI copy and exact button results, separate from Nearby's data protocol. */
internal object MacSystemAlertProtocol {
    const val MAX_RESPONSE_BYTES = 512
    private const val MAX_TITLE_BYTES = 512
    private const val MAX_MESSAGE_BYTES = 4096
    private const val MAX_BUTTON_LABEL_BYTES = 128
    private const val MAX_REQUEST_BYTES = 8192

    fun encode(alert: HuddleSystemAlert): ByteArray {
        require(alert.title.isNotBlank() && alert.title.encodeToByteArray().size <= MAX_TITLE_BYTES)
        require(alert.message.encodeToByteArray().size <= MAX_MESSAGE_BYTES)
        require(
            listOf(alert.primaryLabel, alert.secondaryLabel).all {
                it.isNotBlank() &&
                    it.encodeToByteArray().size <= MAX_BUTTON_LABEL_BYTES
            },
        )
        return Json
            .encodeToString(Request(alert.title, alert.message, alert.primaryLabel, alert.secondaryLabel))
            .encodeToByteArray()
            .also { require(it.size <= MAX_REQUEST_BYTES) }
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
    private data class Response(
        @SerialName("action") val action: String,
    )
}
