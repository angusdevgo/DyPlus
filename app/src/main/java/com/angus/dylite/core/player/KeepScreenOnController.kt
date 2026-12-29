package com.angus.dylite.core.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager

/**
 * Token-based reference-counted manager for WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.
 * Prevents multi-page VerticalPager / overlay VideoPlayerItems from racing and clearing
 * keepScreenOn when an inactive page disposes while the active page is playing.
 */
object KeepScreenOnController {
    private val lock = Any()
    private val activeTokens = HashSet<String>()

    fun acquire(context: Context, token: String) {
        val window = context.findActivity()?.window ?: return
        synchronized(lock) {
            val wasEmpty = activeTokens.isEmpty()
            activeTokens.add(token)
            if (wasEmpty) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    fun release(context: Context, token: String) {
        val window = context.findActivity()?.window ?: return
        synchronized(lock) {
            activeTokens.remove(token)
            if (activeTokens.isEmpty()) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    fun releaseAll(activity: Activity) {
        synchronized(lock) {
            activeTokens.clear()
        }
        activity.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
