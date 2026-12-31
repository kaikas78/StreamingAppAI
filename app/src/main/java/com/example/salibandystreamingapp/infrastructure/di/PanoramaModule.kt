package com.example.salibandystreamingapp.infrastructure.di

import com.example.salibandystreamingapp.domain.port.outbound.ActionCameraReceiverPort
import com.example.salibandystreamingapp.domain.port.outbound.ObjectDetectorPort
import com.example.salibandystreamingapp.infrastructure.actioncam.WifiActionCameraReceiver
import com.example.salibandystreamingapp.domain.port.outbound.PanoramaCompositorPort
import com.example.salibandystreamingapp.domain.port.outbound.RemoteCameraReceiverPort
import com.example.salibandystreamingapp.domain.port.outbound.RemoteCameraSenderPort
import com.example.salibandystreamingapp.infrastructure.ai.LiteRtYoloDetector
import com.example.salibandystreamingapp.infrastructure.overlay.OpenGlOverlayAdapter
import com.example.salibandystreamingapp.infrastructure.remotecamera.TcpRemoteCameraReceiver
import com.example.salibandystreamingapp.infrastructure.remotecamera.TcpRemoteCameraSender
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Two-phone panorama bindings — see specs/features/panorama-virtual-camera.md. */
@Module
@InstallIn(SingletonComponent::class)
abstract class PanoramaModule {

    // Same @Singleton instance as OverlayRendererPort (OpenGlOverlayAdapter is @Singleton itself).
    @Binds @Singleton
    abstract fun bindPanoramaCompositorPort(impl: OpenGlOverlayAdapter): PanoramaCompositorPort

    @Binds @Singleton
    abstract fun bindRemoteCameraReceiverPort(impl: TcpRemoteCameraReceiver): RemoteCameraReceiverPort

    @Binds @Singleton
    abstract fun bindRemoteCameraSenderPort(impl: TcpRemoteCameraSender): RemoteCameraSenderPort

    @Binds @Singleton
    abstract fun bindActionCameraReceiverPort(impl: WifiActionCameraReceiver): ActionCameraReceiverPort

    @Binds @Singleton
    abstract fun bindObjectDetectorPort(impl: LiteRtYoloDetector): ObjectDetectorPort
}
