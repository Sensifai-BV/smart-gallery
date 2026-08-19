package com.smartgallery.app.core.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IndexingScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun enqueue(force: Boolean = false, reclassify: Boolean = false) {
        val constraints = Constraints.Builder()
            .setRequiresStorageNotLow(true)
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()
        val request = OneTimeWorkRequestBuilder<MediaIndexingWorker>()
            .setConstraints(constraints)
            .addTag(MediaIndexingWorker.TAG)
            .setInputData(androidx.work.Data.Builder().putBoolean(MediaIndexingWorker.KEY_RECLASSIFY, reclassify).build())
            .build()
        val policy = if (force || reclassify) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context).enqueueUniqueWork(
            MediaIndexingWorker.UNIQUE_NAME,
            policy,
            request
        )
    }

    fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(MediaIndexingWorker.UNIQUE_NAME)
    }
}
