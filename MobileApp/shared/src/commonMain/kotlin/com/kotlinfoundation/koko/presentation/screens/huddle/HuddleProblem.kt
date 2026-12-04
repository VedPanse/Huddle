package com.kotlinfoundation.koko.presentation.screens.huddle

/** Presentation categories keep native diagnostics out of the scene while retaining useful recovery advice. */
internal enum class HuddleProblem {
    BLUETOOTH_OFF,
    BLUETOOTH_PERMISSION,
    NEARBY,
    EXPLAINED,
    OTHER,
}

internal fun huddleProblem(message: String): HuddleProblem {
    val detail = message.lowercase()
    return when {
        "turn on bluetooth" in detail || "powered off" in detail -> {
            HuddleProblem.BLUETOOTH_OFF
        }

        "bluetooth" in detail && listOf("denied", "unauthorized", "allow", "access").any { it in detail } -> {
            HuddleProblem.BLUETOOTH_PERMISSION
        }

        listOf("bluetooth", "nearby", "helper", "connection", "discovery").any { it in detail } -> {
            HuddleProblem.NEARBY
        }

        listOf("the canvas", "select ", "choose ", "enter ", "make a ", "you ", "accept ", "wait ").any {
            detail.startsWith(it)
        } && !detail.contains("exception") && '\n' !in detail -> {
            HuddleProblem.EXPLAINED
        }

        else -> {
            HuddleProblem.OTHER
        }
    }
}
