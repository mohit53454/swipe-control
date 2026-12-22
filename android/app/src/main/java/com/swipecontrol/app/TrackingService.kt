package com.swipecontrol.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.hardware.camera2.CaptureRequest
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Display
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * Camera, face tracking and swipe detection. A foreground service, so it keeps running while a game
 * or any other app is in front; the screen only shows what this publishes in [state].
 */
class TrackingService : Service() {

    data class State(
        val running: Boolean = false,
        val face: Boolean = false,
        val offsetX: Float = 0f,
        val offsetY: Float = 0f,
        val fps: Int = 0,
        val processingMs: Int = 0,
        val swipes: Int = 0,
        val lastSwipe: Swipe? = null,
        val error: String? = null,
    )

    private val camera = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val owner = TrackingOwner()
    private val detector = FaceMotionSwipeDetector()
    private var lastFaceAt = 0L
    private lateinit var settings: Settings
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var tracker: Tracker? = null // camera thread only
    private var trackerIsFast = false // camera thread only
    private var gestures: Messenger? = null
    private var screenOn = true

    @Volatile private var lastFrameAt = 0L
    private var frames = 0
    private var fpsSince = 0L
    private var fps = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (state.running) return START_NOT_STICKY
        try {
            startForeground(NOTIFICATION_ID, notification())
        } catch (t: Throwable) {
            Log.e(TAG, "could not start in the foreground", t)
            state = State(error = "Could not start the camera service. Open the app and try again.")
            stopSelf()
            return START_NOT_STICKY
        }
        state = State(running = true)
        bindService(Intent(this, GestureBridge::class.java), connection, Context.BIND_AUTO_CREATE)
        ContextCompat.registerReceiver(
            this, screenReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        displayManager().registerDisplayListener(displayListener, main)
        startCamera()
        main.postDelayed(watchdog, WATCHDOG_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacks(watchdog)
        if (state.running) {
            unregisterReceiver(screenReceiver)
            displayManager().unregisterDisplayListener(displayListener)
            runCatching { unbindService(connection) }
        }
        analysis?.clearAnalyzer()
        provider?.unbindAll()
        owner.destroy()
        camera.execute {
            tracker?.close()
            tracker = null
        }
        camera.shutdown()
        state = State(error = state.error)
        super.onDestroy()
    }

    // ------------------------------------------------------------------ camera

    @OptIn(ExperimentalCamera2Interop::class)
    private fun startCamera() {
        lastFrameAt = SystemClock.elapsedRealtime()
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (!state.running || !screenOn) return@addListener
            try {
                val builder = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(480, 360),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                )
                            )
                            .build()
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setOutputImageRotationEnabled(true)
                    .setTargetRotation(displayRotation())
                // Keep 30 frames a second in dim light instead of long, laggy exposures.
                Camera2Interop.Extender(builder)
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(30, 30))
                val useCase = builder.build().also { it.setAnalyzer(camera, ::analyze) }
                val cameraProvider = future.get()
                cameraProvider.unbindAll()
                owner.resume()
                cameraProvider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, useCase)
                provider = cameraProvider
                analysis = useCase
            } catch (t: Throwable) {
                Log.e(TAG, "camera failed", t)
                state = state.copy(error = "Camera failed: ${t.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyze(image: ImageProxy) {
        // Ask the system to schedule this thread like screen drawing: late frames are late swipes.
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        image.use {
            try {
                val start = SystemClock.elapsedRealtime()
                lastFrameAt = start
                val face = tracker().detect(it, start)
                var swipe: Swipe? = null
                if (face != null) {
                    if (start - lastFaceAt > LOST_FACE_MS) detector.reset()
                    lastFaceAt = start
                    swipe = detect(face, start)
                    if (swipe != null) send(swipe)
                    // One line per frame, to replay and tune with real movements.
                    Log.d(
                        TRACE, "t=$start x=%.4f y=%.4f ms=%d f=%d %s".format(
                            face[0], face[1], SystemClock.elapsedRealtime() - start,
                            if (trackerIsFast) 1 else 0, swipe ?: ""
                        )
                    )
                }
                publish(face != null, swipe, start)
            } catch (t: Throwable) {
                Log.e(TAG, "frame failed", t)
                state = state.copy(error = "Tracking error: ${t.message}")
            }
        }
    }

    /** The tracker the user has chosen, rebuilt when the choice changes. */
    private fun tracker(): Tracker {
        val fast = settings.fastTracking
        tracker?.let { if (fast == trackerIsFast) return it else it.close() }
        tracker = null
        detector.reset()
        trackerIsFast = fast
        return (if (fast) FastTracker(applicationContext) else FaceTracker(applicationContext))
            .also { tracker = it }
    }

    /** Works in screen pixels, the units the detector was tuned in. */
    private fun detect(face: DoubleArray, now: Long): Swipe? {
        // Sensitivity 5 is exactly the tuned distances.
        val scale = 1.5 - (settings.sensitivity - 1) * 0.125
        detector.triggerPx = 115.0 * scale
        detector.earlyTriggerPx = 72.0 * scale
        detector.veryEarlyTriggerPx = 52.0 * scale
        detector.returnPx = 85.0 * scale
        detector.rearmPx = 42.0 * scale
        // The portrait size, also while a landscape game is in front.
        val screen = resources.displayMetrics
        var x = face[0] * minOf(screen.widthPixels, screen.heightPixels)
        var y = face[1] * maxOf(screen.widthPixels, screen.heightPixels)
        if (settings.reverseHorizontal) x = -x
        if (settings.reverseVertical) y = -y
        return detector.update(x, y, now.toDouble())
    }

    private fun publish(face: Boolean, swipe: Swipe?, start: Long) {
        frames++
        val now = SystemClock.elapsedRealtime()
        if (now - fpsSince >= 1000) {
            fps = (frames * 1000 / (now - fpsSince)).toInt()
            frames = 0
            fpsSince = now
        }
        val old = state
        if (!old.running) return
        state = State(
            running = true,
            face = face,
            offsetX = if (face) (detector.debugDx / detector.triggerPx).toFloat() else 0f,
            offsetY = if (face) (detector.debugDy / detector.triggerPx).toFloat() else 0f,
            fps = fps,
            processingMs = (now - start).toInt(),
            swipes = old.swipes + if (swipe != null) 1 else 0,
            lastSwipe = swipe ?: old.lastSwipe,
        )
    }

    /** Called straight from the camera thread: a hop through the main thread would only add delay. */
    private fun send(swipe: Swipe) {
        try {
            gestures?.send(Message.obtain(null, GestureBridge.MSG_SWIPE, swipe.ordinal, 0))
        } catch (t: Throwable) {
            Log.w(TAG, "gesture process not reachable", t)
        }
    }

    /** Restarts the camera if the system took it away without reporting an error. */
    private val watchdog = object : Runnable {
        override fun run() {
            if (screenOn && SystemClock.elapsedRealtime() - lastFrameAt > STALE_MS) {
                Log.w(TAG, "no camera frames, restarting")
                startCamera()
            }
            main.postDelayed(this, WATCHDOG_MS)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn = intent.action == Intent.ACTION_SCREEN_ON
            if (screenOn) startCamera() else provider?.unbindAll()
        }
    }

    // Keeps the picture upright when a game turns the screen to landscape.
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) {
            analysis?.targetRotation = displayRotation()
        }
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    private fun displayManager() = getSystemService(DisplayManager::class.java)

    private fun displayRotation(): Int =
        displayManager().getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            gestures = binder?.let { Messenger(it) }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            gestures = null
        }
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Head tracking", NotificationManager.IMPORTANCE_LOW)
        )
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Head swipes are on. The front camera is in use.")
            .setSmallIcon(R.drawable.ic_logo)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
            )
            .addAction(
                0, "Stop",
                PendingIntent.getService(
                    this, 1, Intent(this, TrackingService::class.java).setAction(ACTION_STOP), flags
                ),
            )
            .build()
    }

    companion object {
        private const val TAG = "SwipeTracking"
        private const val CHANNEL = "tracking"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "com.swipecontrol.app.STOP"
        private const val WATCHDOG_MS = 2000L
        private const val STALE_MS = 5000L
        private const val LOST_FACE_MS = 500L
        private const val TRACE = "SwipeTrace"

        @Volatile
        var state = State()
            private set

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, TrackingService::class.java))

        fun stop(context: Context) = context.stopService(Intent(context, TrackingService::class.java))
    }
}
