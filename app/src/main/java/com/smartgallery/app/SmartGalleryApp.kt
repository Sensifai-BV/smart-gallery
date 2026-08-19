package com.smartgallery.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.smartgallery.app.core.worker.IndexingScheduler
import com.smartgallery.app.image.SmartGalleryImageLoader
import com.smartgallery.app.ui.onboarding.hasMediaAccess
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class SmartGalleryApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var indexingScheduler: IndexingScheduler

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()

    override fun newImageLoader(context: android.content.Context): ImageLoader {
        return SmartGalleryImageLoader.create(context)
    }

    override fun onCreate() {
        super.onCreate()
        if (hasMediaAccess(this)) {
            indexingScheduler.enqueue(force = false)
        }
    }
}
