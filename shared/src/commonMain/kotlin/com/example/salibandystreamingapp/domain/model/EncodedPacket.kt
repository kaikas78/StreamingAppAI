package com.example.salibandystreamingapp.domain.model

data class EncodedPacket(
    val data: ByteArray,
    val timestampUs: Long,
    val isKeyFrame: Boolean,
    val isVideo: Boolean
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EncodedPacket) return false
        return timestampUs == other.timestampUs && isKeyFrame == other.isKeyFrame && isVideo == other.isVideo
    }

    override fun hashCode(): Int = timestampUs.hashCode()
}
