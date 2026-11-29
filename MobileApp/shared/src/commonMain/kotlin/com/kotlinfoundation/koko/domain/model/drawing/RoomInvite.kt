package com.kotlinfoundation.koko.domain.model.drawing

/** An explicit local IPv4 endpoint and bearer credential; never log its connection text. */
data class RoomInvite(
    val host: String,
    val port: Int,
    val token: String,
) {
    init {
        require(isLocalAddress(host)) { "Use a local IPv4 address from the desktop room." }
        require(port in 1..65535) { "The room port must be between 1 and 65535." }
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
            return RoomInvite(match.groupValues[1], match.groupValues[2].toInt(), match.groupValues[3])
        }

        private fun isLocalAddress(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            if (parts.any { octet -> octet.isEmpty() || octet.length > 3 || octet.any { it !in '0'..'9' } }) return false
            if (parts.any { it.length > 1 && it.startsWith('0') }) return false
            val octets = parts.map(String::toInt)
            if (octets.any { it !in 0..255 }) return false
            return octets[0] == 10 || octets[0] == 127 ||
                (octets[0] == 192 && octets[1] == 168) ||
                (octets[0] == 172 && octets[1] in 16..31) ||
                (octets[0] == 169 && octets[1] == 254)
        }
    }
}
