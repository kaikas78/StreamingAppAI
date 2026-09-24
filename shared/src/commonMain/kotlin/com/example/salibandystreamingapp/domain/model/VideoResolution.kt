package com.example.salibandystreamingapp.domain.model

data class VideoResolution(
    val width: Int,
    val height: Int
) {
    companion object {
        val HD_720P = VideoResolution(1280, 720)
        val FHD_1080P = VideoResolution(1920, 1080)
    }
}
