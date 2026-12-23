package com.habitlock.app.photo

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.habitlock.app.container
import java.util.concurrent.TimeUnit

/** Checks waiting photos once there is a connection. */
class ReviewWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val finished = applicationContext.container.photos.review()
        applicationContext.container.reminders.refresh() // A rejected photo can bring the block back.
        return if (finished) Result.success() else Result.retry()
    }

    companion object {
        fun soon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "review-photos", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ReviewWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setInitialDelay(5, TimeUnit.SECONDS)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                    .build(),
            )
        }
    }
}
