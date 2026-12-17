package io.github.sms2ntfy.ui

import android.Manifest.permission.READ_PHONE_STATE
import android.Manifest.permission.RECEIVE_SMS
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.sms2ntfy.R
import io.github.sms2ntfy.data.Dashboard
import io.github.sms2ntfy.data.DeliveryWorker
import io.github.sms2ntfy.data.Ntfy
import io.github.sms2ntfy.data.Settings
import io.github.sms2ntfy.data.SmsDatabase
import io.github.sms2ntfy.data.Topics
import io.github.sms2ntfy.data.simLabel
import io.github.sms2ntfy.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val dao by lazy { SmsDatabase.dao(this) }
    private var dashboard = Dashboard(Settings(), 0)
    private var loaded = false
    private var rendering = false

    private val smsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) setForwarding(true) else permissionDenied()
    }
    private val phonePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) lifecycleScope.launch { dao.setShowCarrier(true) } else permissionDenied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        bindActions()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                dao.observe().collect {
                    dashboard = it ?: Dashboard(Settings(), 0)
                    if (!loaded && (savedInstanceState == null || !inputs().configured)) {
                        fillTopics(dashboard.settings.topics)
                    }
                    loaded = true
                    render()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        render()
        if (granted(RECEIVE_SMS)) {
            lifecycleScope.launch { DeliveryWorker.resume(applicationContext) }
        }
    }

    private fun bindActions() = with(binding) {
        topicSim1.doAfterTextChanged {
            layoutSim1.error = null
            testSim1.isEnabled = !it.isNullOrBlank()
            render()
        }
        topicSim2.doAfterTextChanged {
            layoutSim2.error = null
            testSim2.isEnabled = !it.isNullOrBlank()
            render()
        }
        testSim1.setOnClickListener { test(0) }
        testSim2.setOnClickListener { test(1) }
        save.setOnClickListener { saveTopics(inputs()) }
        forwarding.setOnCheckedChangeListener { _, enabled ->
            if (rendering) return@setOnCheckedChangeListener
            if (enabled && !granted(RECEIVE_SMS)) {
                render()
                explain(R.string.forward, R.string.sms_disclosure) { smsPermission.launch(RECEIVE_SMS) }
            } else setForwarding(enabled)
        }
        showCarrier.setOnCheckedChangeListener { _, show ->
            if (rendering) return@setOnCheckedChangeListener
            if (show && !granted(READ_PHONE_STATE)) {
                render()
                explain(R.string.show_carrier, R.string.phone_disclosure) {
                    phonePermission.launch(READ_PHONE_STATE)
                }
            } else lifecycleScope.launch { dao.setShowCarrier(show) }
        }
        pending.setOnClickListener {
            lifecycleScope.launch {
                val queue = dao.preview().joinToString("\n\n") { it.body }
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(R.string.pending_preview)
                    .setMessage(queue.ifBlank { getString(R.string.no_pending) })
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
        retry.setOnClickListener {
            lifecycleScope.launch {
                DeliveryWorker.resume(applicationContext, retryNow = true)
                toast(getString(R.string.retry_scheduled))
            }
        }
    }

    private fun render() = with(binding) {
        val settings = dashboard.settings
        val configured = settings.topics.configured
        rendering = true
        save.isEnabled = loaded && inputs() != settings.topics
        forwarding.isChecked = settings.enabled && granted(RECEIVE_SMS)
        forwarding.isEnabled = configured && (!save.isEnabled || forwarding.isChecked)
        forwardingStatus.setText(when {
            !configured -> R.string.forward_setup
            save.isEnabled -> R.string.unsaved_topics
            !settings.enabled -> R.string.forward_off
            !granted(RECEIVE_SMS) -> R.string.forward_denied
            else -> R.string.forward_on
        })
        showCarrier.isVisible = Build.VERSION.SDK_INT >= 22
        showCarrier.isEnabled = configured
        showCarrier.isChecked = settings.showCarrier && granted(READ_PHONE_STATE)
        status.text = settings.status.ifBlank { getString(R.string.no_status) }
        pending.text = getString(R.string.pending, dashboard.pendingCount)
        pending.isEnabled = dashboard.pendingCount > 0
        retry.isEnabled = pending.isEnabled && forwarding.isChecked
        rendering = false
    }

    private fun fillTopics(topics: Topics) {
        binding.topicSim1.setText(topics.sim1)
        binding.topicSim2.setText(topics.sim2)
    }

    private fun inputs() = Topics(
        binding.topicSim1.text.toString().trim(),
        binding.topicSim2.text.toString().trim()
    )

    private fun validate(slot: Int, topic: String): Boolean {
        val field = if (slot == 0) binding.layoutSim1 else binding.layoutSim2
        field.error = if (Topics.valid(topic)) null else getString(R.string.error_topic)
        return field.error == null
    }

    private fun saveTopics(topics: Topics, discardChanged: Boolean = false) {
        if (!topics.configured) {
            binding.layoutSim1.error = getString(R.string.error_empty)
            return
        }
        if (topics.sim1.isNotEmpty() && !validate(0, topics.sim1)) return
        if (topics.sim2.isNotEmpty() && !validate(1, topics.sim2)) return
        lifecycleScope.launch {
            if (dao.saveTopics(topics, discardChanged)) {
                fillTopics(topics)
                WindowCompat.getInsetsController(window, binding.root).hide(WindowInsetsCompat.Type.ime())
                currentFocus?.clearFocus()
                toast(getString(R.string.saved))
                DeliveryWorker.resume(applicationContext)
            } else {
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(R.string.discard_title)
                    .setMessage(R.string.discard_message)
                    .setPositiveButton(R.string.discard_confirm) { _, _ -> saveTopics(topics, true) }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun test(slot: Int) {
        val topic = inputs().forSlot(slot) ?: return
        if (!validate(slot, topic)) return
        val button = if (slot == 0) binding.testSim1 else binding.testSim2
        button.isEnabled = false
        lifecycleScope.launch {
            val label = simLabel(slot)
            val result = Ntfy().publish(slot, topic, getString(R.string.test_body, label))
            toast(if (result.delivered) getString(R.string.test_success, label)
                  else getString(R.string.test_failed, result.error))
            button.isEnabled = inputs().forSlot(slot) != null
        }
    }

    private fun setForwarding(enabled: Boolean) {
        lifecycleScope.launch {
            dao.setEnabled(enabled)
            if (enabled) DeliveryWorker.resume(applicationContext) else DeliveryWorker.cancel(applicationContext)
        }
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun explain(title: Int, message: Int, proceed: () -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.continue_button) { _, _ -> proceed() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun permissionDenied() {
        render()
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.permission_denied)
            .setPositiveButton(R.string.open_settings) { _, _ ->
                startActivity(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_how_to_use -> try {
                startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/1ls1ls/SMS2ntfy#setup".toUri()))
            } catch (_: ActivityNotFoundException) {
                toast(getString(R.string.no_browser))
            }
            R.id.action_reset_app -> explain(R.string.reset_app, R.string.reset_confirm) {
                lifecycleScope.launch {
                    dao.reset()
                    fillTopics(Topics())
                    DeliveryWorker.cancel(applicationContext)
                }
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
