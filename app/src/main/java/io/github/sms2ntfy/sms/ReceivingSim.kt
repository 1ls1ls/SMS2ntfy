package io.github.sms2ntfy.sms

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import io.github.sms2ntfy.data.UNKNOWN_SLOT

data class ReceivingSim(val slot: Int, val carrier: String? = null)

@Suppress("DEPRECATION")
fun receivingSim(context: Context, intent: Intent, showCarrier: Boolean): ReceivingSim {
    val extras = intent.extras
    // Android and OEM broadcasts use both Int and Long extras.
    fun number(vararg keys: String) = keys.firstNotNullOfOrNull { key ->
        (extras?.get(key) as? Number)?.toLong()?.takeIf { it in 0 until Int.MAX_VALUE.toLong() }?.toInt()
    }

    val explicitSlot = number("android.telephony.extra.SLOT_INDEX", "slot", "slot_id")
    val subscription = number("android.telephony.extra.SUBSCRIPTION_INDEX", "subscription", "subId")
    val mappedSlot = if (explicitSlot == null && subscription != null && Build.VERSION.SDK_INT >= 29) {
        runCatching { SubscriptionManager.getSlotIndex(subscription) }.getOrNull()?.takeIf { it >= 0 }
    } else null

    var slot = explicitSlot ?: mappedSlot
    if (Build.VERSION.SDK_INT >= 22 && (showCarrier || slot == null) &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
        PackageManager.PERMISSION_GRANTED
    ) {
        val subscriptions = runCatching {
            ContextCompat.getSystemService(context, SubscriptionManager::class.java)
                ?.activeSubscriptionInfoList
        }.getOrNull().orEmpty()
        if (slot == null) {
            slot = subscriptions.find { it.subscriptionId == subscription }?.simSlotIndex
                ?.takeIf { it >= 0 }
        }
        slot = slot ?: number("phone")
        if (slot == null && subscription == null) {
            slot = subscriptions.singleOrNull()?.simSlotIndex?.takeIf { it >= 0 }
        }
        val carrier = subscriptions.find { it.simSlotIndex == slot }?.carrierName?.toString()
        if (slot != null && slot >= 0) return ReceivingSim(slot, carrier?.takeIf { showCarrier })
    }
    slot = slot ?: number("phone")
    if (slot == null && Build.VERSION.SDK_INT >= 23) {
        val phone = ContextCompat.getSystemService(context, TelephonyManager::class.java)
        if (runCatching { phone?.phoneCount }.getOrNull() == 1) slot = 0
    }
    return ReceivingSim(slot ?: UNKNOWN_SLOT)
}
