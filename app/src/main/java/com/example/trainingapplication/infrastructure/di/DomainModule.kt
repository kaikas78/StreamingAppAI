package com.example.trainingapplication.infrastructure.di

import com.example.trainingapplication.domain.port.inbound.ConfigureOverlayUseCase
import com.example.trainingapplication.domain.port.inbound.FetchLastGoalUseCase
import com.example.trainingapplication.domain.port.inbound.ManageAdvertisementsUseCase
import com.example.trainingapplication.domain.port.inbound.SelectGameUseCase
import com.example.trainingapplication.domain.port.inbound.StartStreamUseCase
import com.example.trainingapplication.domain.port.inbound.StopStreamUseCase
import com.example.trainingapplication.domain.port.inbound.SyncScoreUseCase
import com.example.trainingapplication.domain.port.inbound.UpdateScoreManuallyUseCase
import com.example.trainingapplication.domain.usecase.ConfigureOverlayUseCaseImpl
import com.example.trainingapplication.domain.usecase.FetchLastGoalUseCaseImpl
import com.example.trainingapplication.domain.usecase.ManageAdvertisementsUseCaseImpl
import com.example.trainingapplication.domain.usecase.SelectGameUseCaseImpl
import com.example.trainingapplication.domain.usecase.StartStreamUseCaseImpl
import com.example.trainingapplication.domain.usecase.StopStreamUseCaseImpl
import com.example.trainingapplication.domain.usecase.SyncScoreUseCaseImpl
import com.example.trainingapplication.domain.usecase.UpdateScoreManuallyUseCaseImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DomainModule {

    @Binds @Singleton
    abstract fun bindSelectGameUseCase(impl: SelectGameUseCaseImpl): SelectGameUseCase

    @Binds @Singleton
    abstract fun bindSyncScoreUseCase(impl: SyncScoreUseCaseImpl): SyncScoreUseCase

    @Binds @Singleton
    abstract fun bindStartStreamUseCase(impl: StartStreamUseCaseImpl): StartStreamUseCase

    @Binds @Singleton
    abstract fun bindStopStreamUseCase(impl: StopStreamUseCaseImpl): StopStreamUseCase

    @Binds @Singleton
    abstract fun bindUpdateScoreManuallyUseCase(impl: UpdateScoreManuallyUseCaseImpl): UpdateScoreManuallyUseCase

    @Binds @Singleton
    abstract fun bindConfigureOverlayUseCase(impl: ConfigureOverlayUseCaseImpl): ConfigureOverlayUseCase

    @Binds @Singleton
    abstract fun bindManageAdvertisementsUseCase(impl: ManageAdvertisementsUseCaseImpl): ManageAdvertisementsUseCase

    @Binds @Singleton
    abstract fun bindFetchLastGoalUseCase(impl: FetchLastGoalUseCaseImpl): FetchLastGoalUseCase
}
