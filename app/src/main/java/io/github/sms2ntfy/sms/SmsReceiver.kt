package io.github.sms2ntfy.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import io.github.sms2ntfy.data.DeliveryWorker
import io.github.sms2ntfy.data.SmsDatabase
import io.github.sms2ntfy.data.simLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val app = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = SmsDatabase.dao(app)
                val settings = dao.settings()?.takeIf { it.enabled } ?: return@launch
                val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent).orEmpty()
                val first = messages.firstOrNull() ?: return@launch
                val sim = receivingSim(app, intent, settings.showCarrier)
                val body = buildString {
                    appendLine("From: ${first.displayOriginatingAddress ?: "Unknown"}")
                    append(simLabel(sim.slot))
                    sim.carrier?.let { append(" • $it") }
                    appendLine(" • ${DateFormat.getDateTimeInstance().format(Date())}")
                    appendLine()
                    messages.joinTo(this, separator = "") { it.displayMessageBody.orEmpty() }
                }
                if (dao.enqueue(sim.slot, body)) DeliveryWorker.schedule(app, sim.slot)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
