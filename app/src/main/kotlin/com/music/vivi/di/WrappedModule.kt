package com.music.vivi.di

import android.content.Context
import com.music.vivi.db.DatabaseDao
import com.music.vivi.repositories.PlaylistMembershipRepository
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
    fun provideWrappedManager(
        databaseDao: DatabaseDao,
        @ApplicationContext context: Context,
        playlistMembershipRepository: PlaylistMembershipRepository,
    ): WrappedManager = WrappedManager(databaseDao, context, playlistMembershipRepository)
}
