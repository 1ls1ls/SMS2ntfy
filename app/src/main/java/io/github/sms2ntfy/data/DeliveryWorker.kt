package io.github.sms2ntfy.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import java.util.concurrent.TimeUnit

class DeliveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.RECEIVE_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) return Result.success()

        val dao = SmsDatabase.dao(applicationContext)
        val slot = inputData.getInt(SLOT, UNKNOWN_SLOT)
        return deliverQueued(dao, slot, Ntfy()::publish)
    }

    companion object {
        private const val SLOT = "slot"
        private const val TAG = "ntfy-delivery"

        internal suspend fun deliverQueued(
            dao: SmsDao,
            slot: Int,
            publish: suspend (Int, String, String) -> PublishResult
        ): Result {
            val label = simLabel(slot)
            while (currentCoroutineContext().isActive) {
                val pending = dao.oldest(slot) ?: break
                val settings = dao.settings() ?: break
                if (!settings.enabled || settings.topics.forSlot(slot) != pending.topic) break

                val result = publish(slot, pending.topic, pending.body)
                when {
                    result.delivered -> {
                        if (dao.delivered(pending.id) > 0) dao.report("$label • Delivered")
                    }
                    result.retryable -> {
                        dao.report("$label • ${result.error}. Retrying automatically.")
                        return Result.retry()
                    }
                    else -> {
                        dao.report("$label • ${result.error}. Check the topic and retry.")
                        break
                    }
                }
            }
            return Result.success()
        }

        // Each SIM drains independently. Appending also covers an SMS arriving as a worker exits.
        suspend fun schedule(
            context: Context,
            slot: Int,
            policy: ExistingWorkPolicy = ExistingWorkPolicy.APPEND_OR_REPLACE
        ) {
            val request = OneTimeWorkRequestBuilder<DeliveryWorker>()
                .addTag(TAG)
                .setInputData(workDataOf(SLOT to slot))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("$TAG-$slot", policy, request).await()
        }

        suspend fun resume(context: Context, retryNow: Boolean = false) {
            val dao = SmsDatabase.dao(context)
            if (dao.settings()?.enabled != true) return
            val work = WorkManager.getInstance(context)
            for (slot in dao.pendingSlots()) {
                // A manual retry may bypass backoff, but shouldn't interrupt a publish in flight.
                val replace = retryNow && work.getWorkInfosForUniqueWorkFlow("$TAG-$slot")
                    .first().none { it.state == WorkInfo.State.RUNNING }
                schedule(context, slot, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)
            }
        }

        suspend fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelAllWorkByTag(TAG).await()
        }
    }
}
