package com.example.salibandystreamingapp.domain.panorama

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class VideoLinkProtocolTest {

    @Test
    fun `header round trip`() {
        val bytes = VideoLinkProtocol.encodeHeader(VideoLinkProtocol.TYPE_VIDEO, VideoLinkProtocol.FLAG_KEYFRAME, 123_456_789_012L, 65_000)
        val h = VideoLinkProtocol.decodeHeader(bytes)
        assertEquals(VideoLinkProtocol.TYPE_VIDEO, h.type)
        assertTrue(h.isKeyFrame)
        assertEquals(123_456_789_012L, h.ptsUs)
        assertEquals(65_000, h.length)
    }

    @Test
    fun `unknown type is rejected`() {
        val bytes = VideoLinkProtocol.encodeHeader(VideoLinkProtocol.TYPE_META, 0, 0, 0)
        bytes[0] = 99
        assertThrows<VideoLinkProtocol.ProtocolException> { VideoLinkProtocol.decodeHeader(bytes) }
    }

    @Test
    fun `oversize length is rejected`() {
        val bytes = VideoLinkProtocol.encodeHeader(VideoLinkProtocol.TYPE_VIDEO, 0, 0, 10)
        bytes[12] = 0x7F
        assertThrows<VideoLinkProtocol.ProtocolException> { VideoLinkProtocol.decodeHeader(bytes) }
    }

    @Test
    fun `hello validation`() {
        assertTrue(VideoLinkProtocol.isValidHello(VideoLinkProtocol.HELLO.copyOf()))
        assertFalse(VideoLinkProtocol.isValidHello(ByteArray(8)))
    }

    @Test
    fun `info round trip`() {
        val info = RemoteCameraInfo(1920, 1080, 180, 68.5f)
        assertEquals(info, VideoLinkProtocol.decodeInfo(VideoLinkProtocol.encodeInfo(info)))
    }

    @Test
    fun `malformed info is null`() {
        assertNull(VideoLinkProtocol.decodeInfo("w=abc;h=1080".encodeToByteArray()))
    }

    @Test
    fun `config round trip`() {
        val sps = byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 3)
        val pps = byteArrayOf(0, 0, 0, 1, 0x68, 9)
        val (s, p) = VideoLinkProtocol.decodeConfig(VideoLinkProtocol.encodeConfig(sps, pps))!!
        assertArrayEquals(sps, s)
        assertArrayEquals(pps, p)
    }

    @Test
    fun `truncated config is null`() {
        val enc = VideoLinkProtocol.encodeConfig(byteArrayOf(1, 2, 3), byteArrayOf(4))
        assertNull(VideoLinkProtocol.decodeConfig(enc.copyOf(enc.size - 1)))
    }
}
