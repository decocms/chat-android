package cx.deco.android.features.car

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import cx.deco.android.core.auth.AuthModel
import cx.deco.android.core.chat.RouteSuggestion
import cx.deco.android.deco
import cx.deco.android.features.notifications.CarActions
import cx.deco.android.features.notifications.ReplyRetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * "Novo prompt…" (car.app): asks the ask router where the text goes (`POST /api/route`, the same call as
 * the home's "O que vamos resolver?"), then hands it to car.notifications' CarReplyWorker for that room
 * and thread, which posts it (sent_via "android-auto", `routed`), retries and keeps it as a draft if it never goes.
 * The route is asked once: a retried send never lands in a second room. No pick or no answer
 * ([PromptRoute]): the room with the newest activity, on its main thread.
 */
class CarPromptWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val text = inputData.getString(TEXT)?.takeIf { it.isNotBlank() } ?: return Result.failure()
        val clientId = inputData.getString(CLIENT_ID) ?: return Result.failure()
        val epoch = inputData.getLong(EPOCH, -1)
        val app = applicationContext.deco
        withTimeoutOrNull(10_000) { app.auth.state.first { it != AuthModel.State.Restoring } }
        if (!ReplyRetry.sameAccount(epoch, app.alerts.prefs.accountEpoch, app.auth.state.value == AuthModel.State.SignedIn)) return Result.failure()
        if (app.me.state.value.me == null) app.me.load()
        val suggestion: RouteSuggestion? = try {
            withTimeoutOrNull(ROUTE_TIMEOUT_MS) { app.api.route(text) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val target = PromptRoute.of(suggestion, app.me.state.value.me) ?: return Result.failure()
        CarActions.reply(applicationContext, target.key, text, structured = app.alerts.prefs.threadReads, routed = target.routed, clientId = clientId)
        return Result.success()
    }

    companion object {
        private const val TEXT = "text"
        private const val CLIENT_ID = "client_id"
        private const val EPOCH = "epoch"
        private const val ROUTE_TIMEOUT_MS = 20_000L

        fun enqueue(context: Context, text: String, epoch: Long) {
            val clientId = UUID.randomUUID().toString()
            val request = OneTimeWorkRequestBuilder<CarPromptWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag(cx.deco.android.features.notifications.CarReplyWorker.TAG)
                .setInputData(workDataOf(TEXT to text, CLIENT_ID to clientId, EPOCH to epoch))
                .build()
            runCatching { WorkManager.getInstance(context).enqueueUniqueWork("car-prompt-$clientId", ExistingWorkPolicy.KEEP, request) }
        }
    }
}
