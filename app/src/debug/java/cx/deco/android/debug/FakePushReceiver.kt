package cx.deco.android.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cx.deco.android.deco
import cx.deco.android.features.notifications.ConversationNotifications
import cx.deco.android.features.notifications.PushMessage
import cx.deco.android.features.notifications.PushPolicy
import cx.deco.android.features.notifications.SystemNotifications

/**
 * Debug builds only: a push as FCM would deliver it (car.notifications), to look at the
 * conversation notifications on an emulator or the Desktop Head Unit without the server.
 * Every string extra is a data key of the push (decocms/chat src/fcm.ts):
 *
 *   adb shell am broadcast -n cx.deco.android/.debug.FakePushReceiver \
 *     --es title "Ana · Produto" --es body "pode **olhar**?" --es book r1 --es thread main --es msg 9
 *   # the newer payload adds: --es kind message --es room_title Produto --es author ana@x.com
 *   #   --es author_name Ana --es author_kind agent --es ts 1764800000000 --es speech "pode olhar?" --es dm 0
 *
 * It goes through DeviceAlerts.pushed (signed in, Notificações on, app in the background);
 * `--ez force true` posts it whatever the app's state (signed out, a reply then fails:
 * the "Não enviado" path).
 */
class FakePushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val extras = intent.extras ?: return
        val data = extras.keySet().mapNotNull { k -> extras.getString(k)?.let { k to it } }.toMap()
        val push = PushMessage.parse(data) ?: return
        val app = context.deco
        if (!intent.getBooleanExtra("force", false)) {
            app.alerts.pushed(push)
            return
        }
        val added = if (push.conversation) {
            app.conversations.add(push) { (conversation, fresh) ->
                ConversationNotifications.post(context, conversation, PushPolicy.alerts(fresh, push.silent), push.structured)
            }
        } else {
            null
        }
        if (added == null) SystemNotifications.post(context, push.title, push.body, push.tag, push.link)
    }
}
