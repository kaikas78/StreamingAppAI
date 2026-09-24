package com.example.salibandystreamingapp.infrastructure.di

import com.example.salibandystreamingapp.domain.port.inbound.ConfigureOverlayUseCase
import com.example.salibandystreamingapp.domain.port.inbound.FetchLastGoalUseCase
import com.example.salibandystreamingapp.domain.port.inbound.FetchLastPenaltyUseCase
import com.example.salibandystreamingapp.domain.port.inbound.FetchPeriodLengthUseCase
import com.example.salibandystreamingapp.domain.port.inbound.FetchTeamRosterUseCase
import com.example.salibandystreamingapp.domain.port.inbound.ManageAdvertisementsUseCase
import com.example.salibandystreamingapp.domain.port.inbound.SelectGameUseCase
import com.example.salibandystreamingapp.domain.port.inbound.StartStreamUseCase
import com.example.salibandystreamingapp.domain.port.inbound.StopStreamUseCase
import com.example.salibandystreamingapp.domain.port.inbound.SyncScoreUseCase
import com.example.salibandystreamingapp.domain.port.inbound.UpdateScoreManuallyUseCase
import com.example.salibandystreamingapp.domain.port.outbound.AssetStoragePort
import com.example.salibandystreamingapp.domain.port.outbound.ConfigurationPort
import com.example.salibandystreamingapp.domain.port.outbound.GameDataPort
import com.example.salibandystreamingapp.domain.port.outbound.OverlayRendererPort
import com.example.salibandystreamingapp.domain.port.outbound.StreamPublisherPort
import com.example.salibandystreamingapp.domain.port.outbound.VideoEncoderPort
import com.example.salibandystreamingapp.domain.port.outbound.YouTubeApiPort
import com.example.salibandystreamingapp.domain.usecase.ConfigureOverlayUseCaseImpl
import com.example.salibandystreamingapp.domain.usecase.FetchLastGoalUseCaseImpl
import com.example.salibandystreamingapp.domain.usecase.FetchLastPenaltyUseCaseImpl
import com.example.salibandystreamingapp.domain.usecase.FetchPeriodLengthUseCaseImpl
import com.example.salibandystreamingapp.domain.usecase.FetchTeamRosterUseCaseImpl
import com.example.salibandystreamingapp.domain.usecase.ManageAdvertisementsUseCaseImpl
import com.example.salibandystreamingapp.domain.usecase.SelectGameUseCaseImpl
import com.example.salibandystreamingapp.domain.usecase.StartStreamUseCaseImpl
import com.example.salibandystreamingapp.domain.usecase.StopStreamUseCaseImpl
import com.example.salibandystreamingapp.domain.usecase.SyncScoreUseCaseImpl
import com.example.salibandystreamingapp.domain.usecase.UpdateScoreManuallyUseCaseImpl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Wires the (now KMP-shared, `:shared` module) domain use cases into Hilt.
 *
 * These use cases live in `commonMain` and intentionally have plain
 * constructors with no DI-framework annotations — `javax.inject.Inject`
 * doesn't exist outside the JVM, so a class meant to be reused from an iOS
 * target one day can't carry that annotation. Hilt wiring happens here,
 * explicitly, instead of via `@Inject constructor` + `@Binds` like the rest
 * of the app. See specs/features/ios-support.md.
 */
@Module
@InstallIn(SingletonComponent::class)
object DomainModule {

    @Provides @Singleton
    fun provideSelectGameUseCase(gameDataPort: GameDataPort): SelectGameUseCase =
        SelectGameUseCaseImpl(gameDataPort)

    @Provides @Singleton
    fun provideSyncScoreUseCase(gameDataPort: GameDataPort): SyncScoreUseCase =
        SyncScoreUseCaseImpl(gameDataPort)

    @Provides @Singleton
    fun provideStartStreamUseCase(
        videoEncoderPort: VideoEncoderPort,
        streamPublisherPort: StreamPublisherPort
    ): StartStreamUseCase =
        StartStreamUseCaseImpl(videoEncoderPort, streamPublisherPort)

    @Provides @Singleton
    fun provideStopStreamUseCase(
        streamPublisherPort: StreamPublisherPort,
        videoEncoderPort: VideoEncoderPort,
        youTubeApiPort: YouTubeApiPort,
        configurationPort: ConfigurationPort
    ): StopStreamUseCase =
        StopStreamUseCaseImpl(streamPublisherPort, videoEncoderPort, youTubeApiPort, configurationPort)

    @Provides @Singleton
    fun provideUpdateScoreManuallyUseCase(overlayRendererPort: OverlayRendererPort): UpdateScoreManuallyUseCase =
        UpdateScoreManuallyUseCaseImpl(overlayRendererPort)

    @Provides @Singleton
    fun provideConfigureOverlayUseCase(configurationPort: ConfigurationPort): ConfigureOverlayUseCase =
        ConfigureOverlayUseCaseImpl(configurationPort)

    @Provides @Singleton
    fun provideManageAdvertisementsUseCase(assetStoragePort: AssetStoragePort): ManageAdvertisementsUseCase =
        ManageAdvertisementsUseCaseImpl(assetStoragePort)

    @Provides @Singleton
    fun provideFetchLastGoalUseCase(gameDataPort: GameDataPort): FetchLastGoalUseCase =
        FetchLastGoalUseCaseImpl(gameDataPort)

    @Provides @Singleton
    fun provideFetchLastPenaltyUseCase(gameDataPort: GameDataPort): FetchLastPenaltyUseCase =
        FetchLastPenaltyUseCaseImpl(gameDataPort)

    @Provides @Singleton
    fun provideFetchTeamRosterUseCase(gameDataPort: GameDataPort): FetchTeamRosterUseCase =
        FetchTeamRosterUseCaseImpl(gameDataPort)

    @Provides @Singleton
    fun provideFetchPeriodLengthUseCase(gameDataPort: GameDataPort): FetchPeriodLengthUseCase =
        FetchPeriodLengthUseCaseImpl(gameDataPort)
}
