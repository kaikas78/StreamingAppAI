package com.example.salibandystreamingapp.domain.model

data class EncoderConfig(
    val resolution: VideoResolution = VideoResolution.FHD_1080P,
    val bitrateBps: Int = 4_000_000,
    val frameRate: Int = 30,
    val keyFrameIntervalSeconds: Int = 2
)
