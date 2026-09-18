package com.example.salibandystreamingapp

import android.app.Application
import com.serenegiant.utils.UVCUtils
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class FloorballStreamerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // The UVC camera library (see UsbUvcCameraAdapter) falls back to reflecting
        // into ActivityThread to find the Application context if it's never told
        // one explicitly. That reflection trick can be blocked on stricter Android
        // versions/OEM builds, so give it a real Application reference up front.
        UVCUtils.init(this)
    }
}
