package com.smartgallery.app.di

import android.content.Context
import com.smartgallery.app.core.database.SmartGalleryDatabase
import com.smartgallery.app.core.database.dao.MediaDao
import com.smartgallery.app.data.repository.MediaRepository
import com.smartgallery.app.data.repository.MediaRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): SmartGalleryDatabase {
        return SmartGalleryDatabase.build(context)
    }

    @Provides
    fun provideMediaDao(database: SmartGalleryDatabase): MediaDao = database.mediaDao()
}

@Module
@InstallIn(SingletonComponent::class)
object CoreModule {
    @Provides
    fun provideZoneId(): java.time.ZoneId = java.time.ZoneId.systemDefault()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindMediaRepository(impl: MediaRepositoryImpl): MediaRepository
}
