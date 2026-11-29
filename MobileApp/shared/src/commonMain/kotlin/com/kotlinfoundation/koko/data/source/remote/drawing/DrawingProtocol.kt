package com.kotlinfoundation.koko.data.source.remote.drawing

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/** Shared, versioned wire-format configuration for local rooms. No external service is involved. */
object DrawingProtocol {
    const val VERSION = 1
    const val MAX_FRAME_BYTES = 262_144

    @OptIn(ExperimentalSerializationApi::class)
    val json: Json =
        Json {
            ignoreUnknownKeys = false
            encodeDefaults = true
            isLenient = false
            allowSpecialFloatingPointValues = false
            classDiscriminator = "type"
            // Frames can contain profile data or private resume credentials. Parser failures must
            // never copy their source JSON into logs or user-facing errors.
            exceptionsWithDebugInfo = false
        }
}
