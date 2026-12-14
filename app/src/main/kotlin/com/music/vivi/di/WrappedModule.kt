package com.music.vivi.di

import android.content.Context
import com.music.vivi.db.DatabaseDao
import com.music.vivi.mimusic.MimusicSync
import com.music.vivi.repositories.PlaylistMembershipRepository
import com.music.vivi.ui.screens.wrapped.RoomRecapDataSource
import com.music.vivi.ui.screens.wrapped.SelectingRecapDataSource
import com.music.vivi.ui.screens.wrapped.WrappedManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object WrappedModule {
    @Provides
    @Singleton
    fun provideRoomRecapDataSource(databaseDao: DatabaseDao): RoomRecapDataSource =
        RoomRecapDataSource(databaseDao)

    @Provides
    @Singleton
    fun provideSelectingRecapDataSource(
        @ApplicationContext context: Context,
        room: RoomRecapDataSource,
    ): SelectingRecapDataSource = SelectingRecapDataSource(
        context = context,
        room = room,
        cloudProvider = { MimusicSync.cloud(context) },
    )

    @Provides
    @Singleton
    fun provideWrappedManager(
        databaseDao: DatabaseDao,
        @ApplicationContext context: Context,
        playlistMembershipRepository: PlaylistMembershipRepository,
        recapSelector: SelectingRecapDataSource,
    ): WrappedManager = WrappedManager(databaseDao, context, playlistMembershipRepository, recapSelector)
}
