package com.kotlinfoundation.koko.data.repository

import com.kotlinfoundation.koko.data.source.nearby.ActivityAnswerRequest
import com.kotlinfoundation.koko.data.source.nearby.ActivityInviteRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewRequest
import com.kotlinfoundation.koko.data.source.nearby.CanvasPreviewResponse
import com.kotlinfoundation.koko.data.source.nearby.NearbyMessage
import com.kotlinfoundation.koko.util.isDebug
import io.github.aakira.napier.Napier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.TimeSource

/** Debug console spans. Keys contain only code-defined stages/types; high-rate traffic is sampled per stage/type. */
internal object NearbySessionTrace {
    private const val REFERENCE_RADIX = 16
    private const val SAMPLE_INTERVAL_MILLIS = 1_000

    private val start = TimeSource.Monotonic.markNow()
    private val samples = MutableStateFlow(emptyMap<String, Long>())

    fun invitation(
        stage: String,
        id: String,
    ) = log("invite stage=$stage ref=${reference(id)}")

    fun log(fields: String) = Napier.d("t_ms=${start.elapsedNow().inWholeMilliseconds} $fields", tag = "HuddleNearby")

    data class Packet(
        val type: String,
        val invite: String?,
        val ink: String,
    )

    fun describe(message: NearbyMessage): Packet {
        val invitation =
            when (message) {
                is ActivityInviteRequest -> message.id
                is ActivityAnswerRequest -> message.id
                else -> null
            }
        val ink =
            when (message) {
                is CanvasPreviewRequest -> message.ink
                is CanvasPreviewResponse -> message.ink
                else -> null
            }
        return Packet(
            message::class.simpleName ?: "packet",
            invitation?.let(::reference),
            ink
                ?.let {
                    " stroke=${reference(it.gestureId)} gesture=${it.gestureOrdinal} seq=${it.sequence}"
                }.orEmpty(),
        )
    }

    fun packet(
        packet: Packet,
        stage: String,
        details: () -> String,
    ) {
        if (!isDebug || (packet.invite == null && !sample("$stage/${packet.type}"))) return
        val ref = packet.invite?.let { " ref=$it" }.orEmpty()
        log("packet=${packet.type} stage=$stage$ref${packet.ink} ${details()}")
    }

    /** One mark per renderer lifetime, for matching the first drawn frame in a physical trial. */
    fun firstPaint(
        stage: String,
        id: String,
    ): () -> Unit {
        if (!isDebug) return {}
        var pending = true
        return {
            if (pending) {
                pending = false
                strokeMark(stage, id)
            }
        }
    }

    fun strokeMark(
        stage: String,
        id: String,
    ) {
        if (!isDebug) return
        val wallMillis =
            kotlin.time.Clock.System
                .now()
                .toEpochMilliseconds()
        log("stage=$stage stroke=${reference(id)} wall_ms=$wallMillis")
    }

    fun ink(
        stage: String,
        id: String,
        points: Int,
    ) {
        if (sample(stage)) log("stage=$stage stroke=${reference(id)} points=$points")
    }

    private fun reference(id: String) = id.hashCode().toUInt().toString(REFERENCE_RADIX)

    fun sample(key: String): Boolean {
        if (!isDebug) return false
        val now = start.elapsedNow().inWholeMilliseconds
        var recorded = false
        var retry = true
        while (retry) {
            val before = samples.value
            val lastSample = before[key]
            if (lastSample != null && now - lastSample < SAMPLE_INTERVAL_MILLIS) {
                retry = false
            } else {
                recorded = samples.compareAndSet(before, before + (key to now))
                retry = !recorded
            }
        }
        return recorded
    }
}
