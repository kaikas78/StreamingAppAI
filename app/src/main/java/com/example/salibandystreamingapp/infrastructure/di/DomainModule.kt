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

    @Binds @Singleton
    abstract fun bindFetchLastPenaltyUseCase(impl: FetchLastPenaltyUseCaseImpl): FetchLastPenaltyUseCase

    @Binds @Singleton
    abstract fun bindFetchTeamRosterUseCase(impl: FetchTeamRosterUseCaseImpl): FetchTeamRosterUseCase

    @Binds @Singleton
    abstract fun bindFetchPeriodLengthUseCase(impl: FetchPeriodLengthUseCaseImpl): FetchPeriodLengthUseCase
}
