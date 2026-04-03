package com.example.trainingapplication.infrastructure.camera

import android.util.Size
import com.example.trainingapplication.domain.model.VideoResolution

object VideoResolutionMapper {
    fun toAndroidSize(resolution: VideoResolution): Size =
        Size(resolution.width, resolution.height)

    fun fromAndroidSize(size: Size): VideoResolution =
        VideoResolution(size.width, size.height)
}
