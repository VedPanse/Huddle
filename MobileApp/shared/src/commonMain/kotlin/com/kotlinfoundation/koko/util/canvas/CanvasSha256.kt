package com.kotlinfoundation.koko.util.canvas

/** Portable SHA-256 for content-addressed assets; no provider/network or platform API is required. */
internal fun canvasSha256(bytes: ByteArray): String {
    require(bytes.size <= MAX_HASH_INPUT_BYTES)
    val padded = ByteArray(((bytes.size + PADDING_OVERHEAD + LAST_BLOCK_BYTE) / BLOCK_BYTES) * BLOCK_BYTES)
    bytes.copyInto(padded)
    padded[bytes.size] = PADDING_START.toByte()
    val bits = bytes.size.toLong() * BITS_PER_BYTE
    repeat(LENGTH_BYTES) { padded[padded.lastIndex - it] = (bits ushr (it * BITS_PER_BYTE)).toByte() }
    val state = SHA256_INITIAL.copyOf()
    val words = IntArray(ROUND_COUNT)
    for (offset in padded.indices step BLOCK_BYTES) {
        repeat(INPUT_WORD_COUNT) { i ->
            words[i] =
                (0 until WORD_BYTES).fold(0) { value, j ->
                    (value shl BITS_PER_BYTE) or (padded[offset + i * WORD_BYTES + j].toInt() and BYTE_MASK)
                }
        }
        for (i in INPUT_WORD_COUNT until ROUND_COUNT) {
            val x = words[i - SCHEDULE_PREVIOUS_FIFTEENTH]
            val y = words[i - 2]
            words[i] = words[i - INPUT_WORD_COUNT] + smallSigmaZero(x) + words[i - SCHEDULE_PREVIOUS_SEVENTH] + smallSigmaOne(y)
        }
        var a = state[0]
        var b = state[1]
        var c = state[STATE_C]
        var d = state[STATE_D]
        var e = state[STATE_E]
        var f = state[STATE_F]
        var g = state[STATE_G]
        var h = state[STATE_H]
        repeat(ROUND_COUNT) { i ->
            val t1 = h + largeSigmaOne(e) + ((e and f) xor (e.inv() and g)) + SHA256_ROUND[i] + words[i]
            val t2 = largeSigmaZero(a) + ((a and b) xor (a and c) xor (b and c))
            h = g
            g = f
            f = e
            e = d + t1
            d = c
            c = b
            b = a
            a = t1 + t2
        }
        state[0] += a
        state[1] += b
        state[STATE_C] += c
        state[STATE_D] += d
        state[STATE_E] += e
        state[STATE_F] += f
        state[STATE_G] += g
        state[STATE_H] += h
    }
    return state.joinToString("") { it.toUInt().toString(HEX_RADIX).padStart(WORD_HEX_DIGITS, '0') }
}

private val SHA256_ROUND =
    longArrayOf(
        0x428a2f98,
        0x71374491,
        0xb5c0fbcf,
        0xe9b5dba5,
        0x3956c25b,
        0x59f111f1,
        0x923f82a4,
        0xab1c5ed5,
        0xd807aa98,
        0x12835b01,
        0x243185be,
        0x550c7dc3,
        0x72be5d74,
        0x80deb1fe,
        0x9bdc06a7,
        0xc19bf174,
        0xe49b69c1,
        0xefbe4786,
        0x0fc19dc6,
        0x240ca1cc,
        0x2de92c6f,
        0x4a7484aa,
        0x5cb0a9dc,
        0x76f988da,
        0x983e5152,
        0xa831c66d,
        0xb00327c8,
        0xbf597fc7,
        0xc6e00bf3,
        0xd5a79147,
        0x06ca6351,
        0x14292967,
        0x27b70a85,
        0x2e1b2138,
        0x4d2c6dfc,
        0x53380d13,
        0x650a7354,
        0x766a0abb,
        0x81c2c92e,
        0x92722c85,
        0xa2bfe8a1,
        0xa81a664b,
        0xc24b8b70,
        0xc76c51a3,
        0xd192e819,
        0xd6990624,
        0xf40e3585,
        0x106aa070,
        0x19a4c116,
        0x1e376c08,
        0x2748774c,
        0x34b0bcb5,
        0x391c0cb3,
        0x4ed8aa4a,
        0x5b9cca4f,
        0x682e6ff3,
        0x748f82ee,
        0x78a5636f,
        0x84c87814,
        0x8cc70208,
        0x90befffa,
        0xa4506ceb,
        0xbef9a3f7,
        0xc67178f2,
    ).map(Long::toInt).toIntArray()

// FIPS 180-4 SHA-256 block layout and the standard sigma rotation parameters.
private const val MAX_HASH_INPUT_BYTES = 20 * 1024 * 1024
private const val BLOCK_BYTES = 64
private const val LAST_BLOCK_BYTE = BLOCK_BYTES - 1
private const val LENGTH_BYTES = 8
private const val PADDING_OVERHEAD = 1 + LENGTH_BYTES
private const val PADDING_START = 0x80
private const val BITS_PER_BYTE = 8
private const val BYTE_MASK = 255
private const val WORD_BYTES = 4
private const val INPUT_WORD_COUNT = 16
private const val ROUND_COUNT = 64
private const val HEX_RADIX = 16
private const val WORD_HEX_DIGITS = 8
private const val STATE_C = 2
private const val STATE_D = 3
private const val STATE_E = 4
private const val STATE_F = 5
private const val STATE_G = 6
private const val STATE_H = 7
private const val SCHEDULE_PREVIOUS_FIFTEENTH = 15
private const val SCHEDULE_PREVIOUS_SEVENTH = 7
private const val SMALL_SIGMA_0_ROTATE_A = 7
private const val SMALL_SIGMA_0_ROTATE_B = 18
private const val SMALL_SIGMA_0_SHIFT = 3
private const val SMALL_SIGMA_1_ROTATE_A = 17
private const val SMALL_SIGMA_1_ROTATE_B = 19
private const val SMALL_SIGMA_1_SHIFT = 10
private const val LARGE_SIGMA_0_ROTATE_A = 2
private const val LARGE_SIGMA_0_ROTATE_B = 13
private const val LARGE_SIGMA_0_ROTATE_C = 22
private const val LARGE_SIGMA_1_ROTATE_A = 6
private const val LARGE_SIGMA_1_ROTATE_B = 11
private const val LARGE_SIGMA_1_ROTATE_C = 25
private val SHA256_INITIAL =
    intArrayOf(0x6a09e667, 0xbb67ae85.toInt(), 0x3c6ef372, 0xa54ff53a.toInt(), 0x510e527f, 0x9b05688c.toInt(), 0x1f83d9ab, 0x5be0cd19)

private fun smallSigmaZero(value: Int): Int =
    value.rotateRight(SMALL_SIGMA_0_ROTATE_A) xor value.rotateRight(SMALL_SIGMA_0_ROTATE_B) xor (value ushr SMALL_SIGMA_0_SHIFT)

private fun smallSigmaOne(value: Int): Int =
    value.rotateRight(SMALL_SIGMA_1_ROTATE_A) xor value.rotateRight(SMALL_SIGMA_1_ROTATE_B) xor (value ushr SMALL_SIGMA_1_SHIFT)

private fun largeSigmaZero(value: Int): Int =
    value.rotateRight(LARGE_SIGMA_0_ROTATE_A) xor value.rotateRight(LARGE_SIGMA_0_ROTATE_B) xor value.rotateRight(LARGE_SIGMA_0_ROTATE_C)

private fun largeSigmaOne(value: Int): Int =
    value.rotateRight(LARGE_SIGMA_1_ROTATE_A) xor value.rotateRight(LARGE_SIGMA_1_ROTATE_B) xor value.rotateRight(LARGE_SIGMA_1_ROTATE_C)
