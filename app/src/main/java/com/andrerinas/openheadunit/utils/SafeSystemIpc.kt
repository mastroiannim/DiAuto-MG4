package com.andrerinas.openheadunit.utils

import android.content.Context
import android.content.Intent
import android.os.DeadObjectException

/**
 * Returns `true` when [this] or any cause in its chain is a dead Binder
 * (`DeadObjectException` or its subclass `DeadSystemException`, which Android's
 * `RemoteException.rethrowFromSystemServer()` wraps in `RuntimeException`).
 */
fun Throwable.isDeadBinder(): Boolean {
    var current: Throwable? = this
    val visited = HashSet<Throwable>()
    while (current != null && visited.add(current)) {
        if (current is DeadObjectException) return true
        current = current.cause
    }
    return false
}

/**
 * Executes [block] and suppresses dead-Binder failures (`DeadObjectException` /
 * `DeadSystemException`), rethrowing all other exceptions so unrelated bugs are
 * never hidden.
 */
inline fun ignoreDeadBinder(operation: String, block: () -> Unit): Boolean =
    try {
        block()
        true
    } catch (e: Exception) {
        if (!e.isDeadBinder()) throw e
        runCatching { AppLog.w("SafeSystemIpc: $operation skipped — system binder dead") }
        false
    }

/**
 * Sends a broadcast while tolerating a dead system server (`DeadSystemException`),
 * returning `true` when delivered or `false` if the system Binder died.
 */
fun Context.safeSendBroadcast(intent: Intent, receiverPermission: String? = null): Boolean =
    ignoreDeadBinder("sendBroadcast(${intent.action})") {
        if (receiverPermission != null) {
            sendBroadcast(intent, receiverPermission)
        } else {
            sendBroadcast(intent)
        }
    }
