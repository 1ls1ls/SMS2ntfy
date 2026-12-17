package io.github.sms2ntfy

import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import io.github.sms2ntfy.data.DeliveryWorker
import io.github.sms2ntfy.data.PublishResult
import io.github.sms2ntfy.data.Settings
import io.github.sms2ntfy.data.SmsDatabase
import io.github.sms2ntfy.data.Topics
import io.github.sms2ntfy.data.UNKNOWN_SLOT
import io.github.sms2ntfy.sms.receivingSim
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QueueTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun open() = Room.databaseBuilder(context, SmsDatabase::class.java, "test.db").build()
    private var database = open()

    @After fun cleanup() {
        database.close()
        context.deleteDatabase("test.db")
    }

    @Test fun receivesModernAndLegacySlotExtras() {
        val modern = Intent().putExtra("android.telephony.extra.SLOT_INDEX", 1).putExtra("phone", 0)
        assertEquals(1, receivingSim(context, modern, false).slot)
        assertEquals(0, receivingSim(context, Intent().putExtra("slot", 0L), false).slot)
        assertEquals(1, receivingSim(context, Intent().putExtra("phone", 1), false).slot)
    }

    @Test fun retainsIndependentQueuesAcrossReopen() = runBlocking {
        val dao = database.dao()
        val topics = Topics("first", "second")
        assertTrue(dao.saveTopics(topics))
        assertFalse(dao.enqueue(0, "disabled"))
        dao.setEnabled(true)
        assertFalse(dao.enqueue(UNKNOWN_SLOT, "ambiguous"))
        assertTrue(dao.enqueue(1, "A"))
        assertTrue(dao.enqueue(0, "B"))
        assertTrue(dao.enqueue(1, "C"))
        database.close()
        database = open()
        val reopened = database.dao()
        assertEquals(topics, reopened.settings()?.topics)
        assertTrue(reopened.settings()!!.enabled)
        assertEquals("first", reopened.oldest(0)?.topic)
        assertEquals("second", reopened.oldest(1)?.topic)
        assertEquals("A", reopened.oldest(1)?.body)
        reopened.delivered(reopened.oldest(1)!!.id)
        assertEquals("C", reopened.oldest(1)?.body)
        assertEquals("B", reopened.oldest(0)?.body)
    }

    @Test fun editsRequireConfirmationAndNeverRedirectExistingMessages() = runBlocking {
        val dao = database.dao()
        dao.saveTopics(Topics("first", "second"))
        dao.setEnabled(true)
        dao.enqueue(0, "private A")
        dao.enqueue(1, "private B")
        val updated = Topics("new", "second")
        assertFalse(dao.saveTopics(updated))
        assertEquals("first", dao.settings()?.topics?.sim1)
        assertEquals("first", dao.oldest(0)?.topic)
        assertTrue(dao.saveTopics(updated, discardChanged = true))
        assertNull(dao.oldest(0))
        assertEquals("private B", dao.oldest(1)?.body)
        dao.reset()
        assertEquals(Settings(), dao.settings())
        assertTrue(dao.preview().isEmpty())
    }

    @Test fun retryOnOneSimDoesNotBlockTheOther() = runBlocking {
        val dao = database.dao()
        dao.saveTopics(Topics("first", "second"))
        dao.setEnabled(true)
        dao.enqueue(0, "A")
        dao.enqueue(1, "B")
        dao.enqueue(0, "C")
        val deferred = DeliveryWorker.deliverQueued(dao, 0) { _, _, _ -> PublishResult(429) }
        assertEquals(ListenableWorker.Result.retry(), deferred)

        val sent = mutableListOf<String>()
        val publish: suspend (Int, String, String) -> PublishResult = { slot, topic, body ->
            sent.add("$slot/$topic/$body")
            PublishResult(200)
        }
        DeliveryWorker.deliverQueued(dao, 1, publish)
        assertNull(dao.oldest(1))
        assertEquals("A", dao.oldest(0)?.body)
        dao.setEnabled(false)
        DeliveryWorker.deliverQueued(dao, 0, publish)
        assertEquals(listOf("1/second/B"), sent)
        dao.setEnabled(true)
        DeliveryWorker.deliverQueued(dao, 0, publish)
        assertEquals(listOf("1/second/B", "0/first/A", "0/first/C"), sent)
        assertTrue(dao.preview().isEmpty())
    }
}
