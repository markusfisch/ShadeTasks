package de.markusfisch.android.shadetasks.notification

import android.content.Context

// Called when tasks changed. MainActivity may stay visible next to the
// notification or, in multi-window mode, the editor. It isn't resumed then
// and must be told to refresh.
internal val taskChangeListeners = mutableSetOf<() -> Unit>()

fun Context.notifyTaskChange() {
	postTaskNotification()
	taskChangeListeners.toList().forEach { it() }
}
