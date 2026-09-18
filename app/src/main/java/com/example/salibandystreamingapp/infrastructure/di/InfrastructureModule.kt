package com.example.salibandystreamingapp.infrastructure.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.example.salibandystreamingapp.domain.port.outbound.AssetStoragePort
import com.example.salibandystreamingapp.domain.port.outbound.YouTubeApiPort
import com.example.salibandystreamingapp.infrastructure.youtube.YouTubeApiAdapter
import com.example.salibandystreamingapp.domain.port.outbound.AudioEncoderPort
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import com.example.salibandystreamingapp.domain.port.outbound.OverlayRendererPort
import com.example.salibandystreamingapp.domain.port.outbound.ReplayStoragePort
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoCapturePort
import com.example.salibandystreamingapp.domain.port.outbound.VideoEncoderPort
import com.example.salibandystreamingapp.infrastructure.camera.Camera2Adapter
import com.example.salibandystreamingapp.infrastructure.encoder.MediaCodecAdapter
import com.example.salibandystreamingapp.infrastructure.encoder.MediaCodecAudioAdapter
import com.example.salibandystreamingapp.infrastructure.overlay.OpenGlOverlayAdapter
import com.example.salibandystreamingapp.infrastructure.storage.DataStoreConfigAdapter
import com.example.salibandystreamingapp.infrastructure.storage.RoomAssetAdapter
import com.example.salibandystreamingapp.infrastructure.storage.db.AdvertisementDao
import com.example.salibandystreamingapp.infrastructure.storage.db.AppDatabase
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedTeamDao
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedStreamKeyDao
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedTorneopalApiKeyDao
import com.example.salibandystreamingapp.infrastructure.storage.db.SavedTorneopalTeamIdDao
import com.example.salibandystreamingapp.infrastructure.streaming.MediaMuxerReplayStorage
import com.example.salibandystreamingapp.infrastructure.streaming.RtmpStreamAdapter
import com.example.salibandystreamingapp.infrastructure.torneopal.TorneopalApiAdapter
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
    fun provideSavedTeamDao(db: AppDatabase): SavedTeamDao = db.savedTeamDao()

    @Provides
    fun provideSavedStreamKeyDao(db: AppDatabase): SavedStreamKeyDao = db.savedStreamKeyDao()

    @Provides
    fun provideSavedTorneopalApiKeyDao(db: AppDatabase): SavedTorneopalApiKeyDao =
        db.savedTorneopalApiKeyDao()

    @Provides
    fun provideSavedTorneopalTeamIdDao(db: AppDatabase): SavedTorneopalTeamIdDao =
        db.savedTorneopalTeamIdDao()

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
    abstract fun bindReplayStoragePort(impl: MediaMuxerReplayStorage): ReplayStoragePort

    @Binds @Singleton
    abstract fun bindAssetStoragePort(impl: RoomAssetAdapter): AssetStoragePort

    @Binds @Singleton
    abstract fun bindConfigurationPort(impl: DataStoreConfigAdapter): ConfigurationPort

    @Binds @Singleton
    abstract fun bindYouTubeApiPort(impl: YouTubeApiAdapter): YouTubeApiPort
}
