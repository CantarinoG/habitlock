package com.habitlock.app.block

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.accessibility.AccessibilityEvent

/**
 * Closes the notification shade and quick settings while the block is showing. They are drawn
 * above every overlay, so without this they would be a way around the block. It reads nothing
 * from the screen; it only reacts to system UI windows opening.
 */
class BlockGuardService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!BlockState.covering.value) return
        if (event.packageName != SYSTEM_UI) return
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
    }

    override fun onInterrupt() {}

    private companion object {
        const val SYSTEM_UI = "com.android.systemui"
    }
}
