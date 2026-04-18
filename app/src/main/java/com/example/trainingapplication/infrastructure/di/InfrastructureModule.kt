package com.example.trainingapplication.infrastructure.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.example.trainingapplication.domain.port.outbound.AssetStoragePort
import com.example.trainingapplication.domain.port.outbound.AudioEncoderPort
import com.example.trainingapplication.domain.port.outbound.ConfigurationPort
import com.example.trainingapplication.domain.port.outbound.GameDataPort
import com.example.trainingapplication.domain.port.outbound.OverlayRendererPort
import com.example.trainingapplication.domain.port.outbound.StreamPublisherPort
import com.example.trainingapplication.domain.port.outbound.VideoCapturePort
import com.example.trainingapplication.domain.port.outbound.VideoEncoderPort
import com.example.trainingapplication.infrastructure.camera.Camera2Adapter
import com.example.trainingapplication.infrastructure.encoder.MediaCodecAdapter
import com.example.trainingapplication.infrastructure.encoder.MediaCodecAudioAdapter
import com.example.trainingapplication.infrastructure.overlay.OpenGlOverlayAdapter
import com.example.trainingapplication.infrastructure.storage.DataStoreConfigAdapter
import com.example.trainingapplication.infrastructure.storage.RoomAssetAdapter
import com.example.trainingapplication.infrastructure.storage.db.AdvertisementDao
import com.example.trainingapplication.infrastructure.storage.db.AppDatabase
import com.example.trainingapplication.infrastructure.streaming.RtmpStreamAdapter
import com.example.trainingapplication.infrastructure.torneopal.TorneopalApiAdapter
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "floorball_streamer_prefs"
)

@Module
@InstallIn(SingletonComponent::class)
object InfrastructureModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "floorball_streamer.db")
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideAdvertisementDao(db: AppDatabase): AdvertisementDao = db.advertisementDao()

    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        context.dataStore
}

@Module
@InstallIn(SingletonComponent::class)
abstract class InfrastructureBindingsModule {

    @Binds @Singleton
    abstract fun bindVideoCapturePort(impl: Camera2Adapter): VideoCapturePort

    @Binds @Singleton
    abstract fun bindVideoEncoderPort(impl: MediaCodecAdapter): VideoEncoderPort

    @Binds @Singleton
    abstract fun bindAudioEncoderPort(impl: MediaCodecAudioAdapter): AudioEncoderPort

    @Binds @Singleton
    abstract fun bindStreamPublisherPort(impl: RtmpStreamAdapter): StreamPublisherPort

    @Binds @Singleton
    abstract fun bindGameDataPort(impl: TorneopalApiAdapter): GameDataPort

    @Binds @Singleton
    abstract fun bindOverlayRendererPort(impl: OpenGlOverlayAdapter): OverlayRendererPort

    @Binds @Singleton
    abstract fun bindAssetStoragePort(impl: RoomAssetAdapter): AssetStoragePort

    @Binds @Singleton
    abstract fun bindConfigurationPort(impl: DataStoreConfigAdapter): ConfigurationPort
}
