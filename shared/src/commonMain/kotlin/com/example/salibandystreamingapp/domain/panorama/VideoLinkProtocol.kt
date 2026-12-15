package com.example.salibandystreamingapp.domain.panorama

/**
 * Wire format between the camera phone (sender) and the main phone (receiver).
 *
 * Connection: the sender opens a TCP connection to the main phone and first writes
 * the 8-byte [HELLO] ("PANO" + version). After that, a stream of messages follows,
 * each a 16-byte header then `length` payload bytes:
 *
 * ```
 *  0  u8   type     (TYPE_META / TYPE_CONFIG / TYPE_VIDEO)
 *  1  u8   flags    (FLAG_KEYFRAME)
 *  2  u16  reserved (0)
 *  4  i64  ptsUs    big-endian
 * 12  i32  length   big-endian, 0..MAX_PAYLOAD
 * ```
 *
 * The receiver may write single bytes back: [REQUEST_KEYFRAME] asks the sender for
 * an IDR frame (sent on connect and after a decoder reset).
 */
object VideoLinkProtocol {
    const val DEFAULT_PORT = 47800
    const val VERSION: Byte = 1
    val HELLO: ByteArray = byteArrayOf('P'.code.toByte(), 'A'.code.toByte(), 'N'.code.toByte(), 'O'.code.toByte(), VERSION, 0, 0, 0)

    const val HEADER_SIZE = 16
    const val MAX_PAYLOAD = 4 * 1024 * 1024

    const val TYPE_META: Int = 1
    const val TYPE_CONFIG: Int = 2
    const val TYPE_VIDEO: Int = 3

    const val FLAG_KEYFRAME: Int = 0x01

    const val REQUEST_KEYFRAME: Int = 'K'.code

    data class Header(val type: Int, val flags: Int, val ptsUs: Long, val length: Int) {
        val isKeyFrame: Boolean get() = flags and FLAG_KEYFRAME != 0
    }

    class ProtocolException(message: String) : Exception(message)

    fun isValidHello(bytes: ByteArray): Boolean =
        bytes.size == HELLO.size && (0 until 5).all { bytes[it] == HELLO[it] }

    fun encodeHeader(type: Int, flags: Int, ptsUs: Long, length: Int): ByteArray {
        require(length in 0..MAX_PAYLOAD) { "payload too large: $length" }
        val b = ByteArray(HEADER_SIZE)
        b[0] = type.toByte()
        b[1] = flags.toByte()
        putLong(b, 4, ptsUs)
        putInt(b, 12, length)
        return b
    }

    fun decodeHeader(b: ByteArray): Header {
        if (b.size < HEADER_SIZE) throw ProtocolException("short header")
        val type = b[0].toInt() and 0xFF
        if (type != TYPE_META && type != TYPE_CONFIG && type != TYPE_VIDEO) throw ProtocolException("unknown type $type")
        val length = getInt(b, 12)
        if (length < 0 || length > MAX_PAYLOAD) throw ProtocolException("bad length $length")
        return Header(type, b[1].toInt() and 0xFF, getLong(b, 4), length)
    }

    /** META payload: `w=1920;h=1080;rot=0;hfov=68.5` (UTF-8). */
    fun encodeInfo(info: RemoteCameraInfo): ByteArray =
        "w=${info.width};h=${info.height};rot=${info.rotationDeg};hfov=${info.hfovDeg}".encodeToByteArray()

    fun decodeInfo(payload: ByteArray): RemoteCameraInfo? {
        val map = payload.decodeToString().split(';').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
        }.toMap()
        val w = map["w"]?.toIntOrNull() ?: return null
        val h = map["h"]?.toIntOrNull() ?: return null
        val rot = map["rot"]?.toIntOrNull() ?: 0
        val hfov = map["hfov"]?.toFloatOrNull() ?: return null
        if (w <= 0 || h <= 0) return null
        return RemoteCameraInfo(w, h, rot, hfov)
    }

    /** CONFIG payload: u32 spsLen | sps | u32 ppsLen | pps (both as MediaCodec csd-0/csd-1, start codes kept). */
    fun encodeConfig(sps: ByteArray, pps: ByteArray): ByteArray {
        val out = ByteArray(8 + sps.size + pps.size)
        putInt(out, 0, sps.size)
        sps.copyInto(out, 4)
        putInt(out, 4 + sps.size, pps.size)
        pps.copyInto(out, 8 + sps.size)
        return out
    }

    fun decodeConfig(payload: ByteArray): Pair<ByteArray, ByteArray>? {
        if (payload.size < 8) return null
        val spsLen = getInt(payload, 0)
        if (spsLen < 0 || 4 + spsLen + 4 > payload.size) return null
        val ppsLen = getInt(payload, 4 + spsLen)
        if (ppsLen < 0 || 8 + spsLen + ppsLen != payload.size) return null
        val sps = payload.copyOfRange(4, 4 + spsLen)
        val pps = payload.copyOfRange(8 + spsLen, 8 + spsLen + ppsLen)
        return sps to pps
    }

    // ── big-endian helpers ────────────────────────────────────────────────────

    private fun putInt(b: ByteArray, o: Int, v: Int) {
        b[o] = (v ushr 24).toByte(); b[o + 1] = (v ushr 16).toByte()
        b[o + 2] = (v ushr 8).toByte(); b[o + 3] = v.toByte()
    }

    private fun getInt(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)

    private fun putLong(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 8) b[o + i] = (v ushr (56 - 8 * i)).toByte()
    }

    private fun getLong(b: ByteArray, o: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[o + i].toLong() and 0xFF)
        return v
    }
}
