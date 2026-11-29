package com.kotlinfoundation.koko.domain.model

/** The chosen Orbital identity; stable IDs cross local storage and nearby profile boundaries. */
enum class OrbColor(
    val id: String,
) {
    EMERALD("emerald"),
    LAVA("lava"),
    AMBER("amber"),
    ROSE("rose"),
    GLACIER("glacier"),
    VIOLET("violet"),
    ;

    companion object {
        fun fromId(id: String): OrbColor = entries.firstOrNull { it.id == id } ?: EMERALD
    }
}
