package com.swipecontrol.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.PowerManager
import android.provider.Settings as SystemSettings
import android.widget.SeekBar
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.swipecontrol.app.databinding.ActivityMainBinding

/** Setup and live feedback. Tracking itself lives in [TrackingService]. */
class MainActivity : AppCompatActivity() {

    private lateinit var view: ActivityMainBinding
    private lateinit var settings: Settings
    private val main = Handler(Looper.getMainLooper())
    private var bridge: Messenger? = null
    private var gesturesReady = false

    private val replies = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            gesturesReady = msg.arg1 == 1
        }
    })

    private val permissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (hasCamera()) start()
        }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            bridge = binder?.let { Messenger(it) }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            bridge = null
            gesturesReady = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = ActivityMainBinding.inflate(layoutInflater)
        setContentView(view.root)
        settings = Settings(this)

        view.startButton.setOnClickListener {
            if (TrackingService.state.running) TrackingService.stop(this) else start()
        }
        view.accessibilityButton.setOnClickListener {
            startActivity(Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        view.sensitivity.progress = settings.sensitivity - 1
        view.sensitivityLabel.text = getString(R.string.sensitivity, settings.sensitivity)
        view.sensitivity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                settings.sensitivity = progress + 1
                view.sensitivityLabel.text = getString(R.string.sensitivity, progress + 1)
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        view.fastTracking.isChecked = settings.fastTracking
        view.fastTracking.setOnCheckedChangeListener { _, on -> settings.fastTracking = on }
        view.reverseHorizontal.isChecked = settings.reverseHorizontal
        view.reverseHorizontal.setOnCheckedChangeListener { _, on -> settings.reverseHorizontal = on }
        view.reverseVertical.isChecked = settings.reverseVertical
        view.reverseVertical.setOnCheckedChangeListener { _, on -> settings.reverseVertical = on }

        bindService(Intent(this, GestureBridge::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    override fun onDestroy() {
        unbindService(connection)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        main.post(refresh)
    }

    override fun onPause() {
        main.removeCallbacks(refresh)
        super.onPause()
    }

    private fun hasCamera() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

    private fun start() {
        if (!hasCamera()) {
            val wanted = mutableListOf(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
            permissions.launch(wanted.toTypedArray())
            return
        }
        TrackingService.start(this)
        askBatteryExemptionOnce()
    }

    /** Some phones freeze the camera of a background app unless it is exempt from battery saving. */
    private fun askBatteryExemptionOnce() {
        val power = getSystemService(PowerManager::class.java)
        if (settings.batteryAsked || power.isIgnoringBatteryOptimizations(packageName)) return
        settings.batteryAsked = true
        runCatching {
            startActivity(
                Intent(
                    SystemSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName"),
                )
            )
        }
    }

    private var ticks = 0

    private val refresh = object : Runnable {
        override fun run() {
            if (ticks++ % 20 == 0) {
                runCatching {
                    bridge?.send(
                        Message.obtain(null, GestureBridge.MSG_STATUS).apply { replyTo = replies }
                    )
                }
            }
            val state = TrackingService.state
            view.headPad.show(state.offsetX, state.offsetY, state.face)
            view.startButton.setText(if (state.running) R.string.stop else R.string.start)
            view.accessibilityButton.setText(
                if (gesturesReady) R.string.gestures_ready else R.string.gestures_enable
            )
            view.status.text = state.error ?: when {
                !state.running -> getString(R.string.status_off)
                !state.face -> getString(R.string.status_no_face)
                else -> getString(R.string.status_tracking, state.fps, state.processingMs)
            }
            view.lastSwipe.text = state.lastSwipe?.let {
                getString(R.string.last_swipe, it.name, state.swipes)
            } ?: ""
            main.postDelayed(this, 50)
        }
    }
}
