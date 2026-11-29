package com.kotlinfoundation.koko.domain.model.drawing

/** An explicit local IPv4 endpoint and bearer credential; never log its connection text. */
data class RoomInvite(
    val host: String,
    val port: Int,
    val token: String,
) {
    init {
        require(isLocalAddress(host)) { "Use a local IPv4 address from the desktop room." }
        require(port in 1..MAX_PORT) { "The room port must be between 1 and 65535." }
        require(token.matches(Regex("[a-f0-9]{32}"))) { "Copy the complete room address, including its room key." }
    }

    fun asConnectionText(): String = "huddle://$host:$port/$token"

    // Deliberately redacted: generated data-class output would otherwise expose the room key.
    override fun toString(): String = "RoomInvite(host=$host, port=$port, token=<redacted>)"

    companion object {
        fun parse(text: String): RoomInvite {
            val match =
                Regex("huddle://([0-9.]+):([0-9]{1,5})/([a-f0-9]{32})")
                    .matchEntire(text.trim())
                    ?: throw IllegalArgumentException("Paste the complete huddle:// address shown on the desktop.")
            return RoomInvite(match.groupValues[1], match.groupValues[2].toInt(), match.groupValues[TOKEN_GROUP])
        }

        private fun isLocalAddress(host: String): Boolean {
            val parts = host.split('.')
            return if (parts.size != IPV4_OCTET_COUNT || parts.any(::invalidOctetText)) {
                false
            } else {
                val octets = parts.map(String::toInt)
                octets.all { it in 0..MAX_OCTET } && isLocalSubnet(octets[0], octets[1])
            }
        }

        private fun invalidOctetText(octet: String): Boolean {
            val invalidDigits = octet.isEmpty() || octet.length > MAX_OCTET_DIGITS || octet.any { it !in '0'..'9' }
            val padded = octet.length > 1 && octet.startsWith('0')
            return invalidDigits || padded
        }

        private fun isLocalSubnet(
            first: Int,
            second: Int,
        ): Boolean =
            when (first) {
                PRIVATE_CLASS_A, LOOPBACK -> true
                PRIVATE_CLASS_C -> second == PRIVATE_CLASS_C_SECOND
                PRIVATE_CLASS_B -> second in PRIVATE_CLASS_B_FIRST_SECOND..PRIVATE_CLASS_B_LAST_SECOND
                LINK_LOCAL -> second == LINK_LOCAL_SECOND
                else -> false
            }

        private const val MAX_PORT = 65535
        private const val TOKEN_GROUP = 3
        private const val IPV4_OCTET_COUNT = 4
        private const val MAX_OCTET_DIGITS = 3
        private const val MAX_OCTET = 255
        private const val PRIVATE_CLASS_A = 10
        private const val LOOPBACK = 127
        private const val PRIVATE_CLASS_C = 192
        private const val PRIVATE_CLASS_C_SECOND = 168
        private const val PRIVATE_CLASS_B = 172
        private const val PRIVATE_CLASS_B_FIRST_SECOND = 16
        private const val PRIVATE_CLASS_B_LAST_SECOND = 31
        private const val LINK_LOCAL = 169
        private const val LINK_LOCAL_SECOND = 254
    }
}
