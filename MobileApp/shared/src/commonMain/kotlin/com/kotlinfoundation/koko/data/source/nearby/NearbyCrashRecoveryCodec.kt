package com.kotlinfoundation.koko.data.source.nearby

import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryConfiguration
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryTerminal
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryTerminalKind
import com.kotlinfoundation.koko.data.repository.NearbyCrashRecoveryValue
import com.kotlinfoundation.koko.data.repository.NearbyRecoverySourcePatch
import com.kotlinfoundation.koko.data.repository.pendingRecoverySources
import com.kotlinfoundation.koko.data.source.local.canvas.CanvasDocumentCodec
import com.kotlinfoundation.koko.domain.model.CanvasHuddleAncestor
import com.kotlinfoundation.koko.domain.model.CanvasRecoveryLimits
import com.kotlinfoundation.koko.domain.model.canvas.CanvasDocument
import com.kotlinfoundation.koko.domain.model.drawing.Participant
import com.kotlinfoundation.koko.util.canvas.canvasSha256
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** Strict public checkpoint codec. No endpoint, private clue, credential, or native key has a field. */
internal object NearbyCrashRecoveryCodec {
    @OptIn(ExperimentalSerializationApi::class)
    private val json =
        Json {
            encodeDefaults = true
            exceptionsWithDebugInfo = false
        }

    // The full value is hashed and persisted verbatim. Only the separate proposal metadata may omit defaults.
    private val wireMetadata = Json(json) { encodeDefaults = false }

    fun configuration(configuration: NearbyCrashRecoveryConfiguration): String =
        json
            .encodeToString(
                configuration.dto(),
            ).also { require(it.encodeToByteArray().size <= CanvasRecoveryLimits.MAX_CONFIGURATION_BYTES) }

    fun configuration(encoded: String): NearbyCrashRecoveryConfiguration {
        require(encoded.encodeToByteArray().size in 1..CanvasRecoveryLimits.MAX_CONFIGURATION_BYTES)
        return json.decodeFromString<ConfigurationDto>(encoded).domain()
    }

    fun value(value: NearbyCrashRecoveryValue): String {
        boundedMetadata(json.encodeToString(value.dto(encodedDocument = null)))
        return json.encodeToString(value.dto()).also { require(it.encodeToByteArray().size <= CanvasRecoveryLimits.MAX_VALUE_BYTES) }
    }

    fun value(encoded: String): NearbyCrashRecoveryValue {
        require(encoded.encodeToByteArray().size in 1..CanvasRecoveryLimits.MAX_VALUE_BYTES)
        return json.decodeFromString<ValueDto>(encoded).domain().also {
            boundedMetadata(json.encodeToString(it.dto(encodedDocument = null)))
            pendingRecoverySources(it)
        }
    }

    fun metadata(value: NearbyCrashRecoveryValue): String {
        val host = value.documentHostProfileId.takeUnless { it == value.leaderProfileId }
        val dto = value.dto(encodedDocument = null).copy(documentHostProfileId = host)
        return boundedMetadata(wireMetadata.encodeToString(dto))
    }

    fun withDocument(
        metadata: String,
        document: CanvasDocument,
    ): NearbyCrashRecoveryValue {
        require(metadata.encodeToByteArray().size <= MAX_METADATA_BYTES)
        val dto = json.decodeFromString<ValueDto>(metadata)
        require(dto.document == null)
        return dto.domain(document)
    }

    fun hash(value: NearbyCrashRecoveryValue): String = canvasSha256(this.value(value).encodeToByteArray())

    private fun NearbyCrashRecoveryConfiguration.dto() =
        ConfigurationDto(
            groupId,
            initialActivityId,
            members.map { MemberDto(it.id, it.name) },
            parentGroupId,
            parentValueSha256,
        )

    private fun ConfigurationDto.domain() =
        NearbyCrashRecoveryConfiguration(
            groupId,
            initialActivityId,
            members.map { Participant(it.id, it.name) },
            parentGroupId,
            parentValueSha256,
        )

    private fun NearbyCrashRecoveryValue.dto(
        encodedDocument: JsonElement? = json.parseToJsonElement(CanvasDocumentCodec.encode(document)),
    ) = ValueDto(
        encodedDocument,
        leaderProfileId,
        operationId,
        actorId,
        ancestors.map { AncestorDto(it.documentId, it.generation, it.revision, it.checkpointSha256) },
        terminal?.let { TerminalDto(it.kind.name, it.configuration?.dto(), it.leaderProfileId, it.configurationValueSha256) },
        documentHostProfileId,
        sources.map {
            SourceDto(
                json.parseToJsonElement(CanvasDocumentCodec.encode(it.originalWidgets)),
                it.checkpointSha256,
                it.documentHostProfileId,
            )
        },
    )

    private fun ValueDto.domain(canvas: CanvasDocument = CanvasDocumentCodec.decode(requireNotNull(document).toString())) =
        NearbyCrashRecoveryValue(
            canvas,
            leaderProfileId,
            operationId,
            actorId,
            ancestors.map { CanvasHuddleAncestor(it.documentId, it.generation, it.revision, it.checkpointSha256) },
            terminal?.let {
                NearbyCrashRecoveryTerminal(
                    NearbyCrashRecoveryTerminalKind.valueOf(it.kind),
                    it.configuration?.domain(),
                    it.leaderProfileId,
                    it.configurationValueSha256,
                )
            },
            documentHostProfileId ?: leaderProfileId,
            sources.map {
                NearbyRecoverySourcePatch(
                    CanvasDocumentCodec.decode(it.originalWidgets.toString()),
                    it.sha256,
                    it.hostProfileId,
                )
            },
        )

    @Serializable
    private data class ConfigurationDto(
        @SerialName("group_id") val groupId: String,
        @SerialName("initial_activity_id") val initialActivityId: String,
        @SerialName("members") val members: List<MemberDto>,
        @SerialName("parent_group_id") val parentGroupId: String? = null,
        @SerialName("parent_value_sha256") val parentValueSha256: String? = null,
    )

    @Serializable
    private data class MemberDto(
        @SerialName("id") val id: String,
        @SerialName("name") val name: String,
    )

    @Serializable
    private data class AncestorDto(
        @SerialName("document_id") val documentId: String,
        @SerialName("generation") val generation: Long,
        @SerialName("revision") val revision: Long,
        @SerialName("checkpoint_sha256") val checkpointSha256: String,
    )

    @Serializable
    private data class TerminalDto(
        @SerialName("kind") val kind: String,
        @SerialName("configuration") val configuration: ConfigurationDto?,
        @SerialName("leader_profile_id") val leaderProfileId: String?,
        @SerialName("configuration_value_sha256") val configurationValueSha256: String?,
    )

    @Serializable
    private data class SourceDto(
        @SerialName("original_widgets") val originalWidgets: JsonElement,
        @SerialName("sha256") val sha256: String,
        @SerialName("host_profile_id") val hostProfileId: String,
    )

    @Serializable
    private data class ValueDto(
        @SerialName("document") val document: JsonElement?,
        @SerialName("leader_profile_id") val leaderProfileId: String,
        @SerialName("operation_id") val operationId: String,
        @SerialName("actor_id") val actorId: String,
        @SerialName("ancestors") val ancestors: List<AncestorDto> = emptyList(),
        @SerialName("terminal") val terminal: TerminalDto? = null,
        @SerialName("document_host_profile_id") val documentHostProfileId: String? = null,
        @SerialName("pending_sources") val sources: List<SourceDto> = emptyList(),
    )
}

private const val MAX_METADATA_BYTES = 64 * 1024

private fun boundedMetadata(encoded: String): String =
    encoded.also {
        require(it.encodeToByteArray().size <= MAX_METADATA_BYTES) { "The recovery ancestry/game-reset metadata is too large." }
    }
