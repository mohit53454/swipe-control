package com.swipecontrol.app

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger

/** Carries commands from the app process to the accessibility service in `:gestures`. */
class GestureBridge : Service() {

    private val messenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                MSG_SWIPE -> Swipe.entries.getOrNull(msg.arg1)?.let {
                    SwipeAccessibilityService.instance?.swipe(it)
                }
                MSG_STATUS -> runCatching {
                    msg.replyTo?.send(
                        Message.obtain(
                            null, MSG_STATUS, if (SwipeAccessibilityService.instance != null) 1 else 0, 0
                        )
                    )
                }
            }
        }
    })

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    companion object {
        const val MSG_SWIPE = 1
        const val MSG_STATUS = 2
    }
}
