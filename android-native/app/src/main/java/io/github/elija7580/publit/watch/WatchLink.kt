// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.watch

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import io.github.elija7580.publit.watchlink.WatchProtocol

/**
 * The trip under way on a paired Wear OS watch, straight over Bluetooth LE (Publit#242): no Google services, no
 * server. While a trip is under way and the setting is on, [WatchLinkService] keeps a small GATT server open and
 * advertises it; Publit on the watch connects, reads the same state the live notification shows and is told when
 * it changes. Nothing else is shared, and only with bonded devices over an encrypted link.
 */
object WatchLink {
    const val KEY = "watchLink"
    private const val PREFS = "publit"
    private const val STATE = "publit.watch"
    private const val TAG = "WatchLink"

    /** The runtime permissions the link needs on this Android version ("Nearby devices" from Android 12 on). */
    fun permissions(sdk: Int = Build.VERSION.SDK_INT): List<String> =
        if (sdk >= 31) listOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT) else emptyList()

    fun hasPermissions(ctx: Context): Boolean =
        permissions().all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun enabled(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        if (!on) clear(ctx)
    }

    /** The frame of the trip under way, kept so a restarted service serves it again. */
    internal fun currentFrame(ctx: Context): ByteArray? =
        ctx.getSharedPreferences(STATE, Context.MODE_PRIVATE).getString("json", null)?.let(WatchProtocol::frame)

    /** The live state as the notification shows it (TripNotifications.showLive); passed on only when it changed. */
    fun send(ctx: Context, json: String) {
        if (!enabled(ctx) || !hasPermissions(ctx)) return
        ctx.getSharedPreferences(STATE, Context.MODE_PRIVATE).edit().putString("json", json).apply()
        val frame = WatchProtocol.frame(json)
        val running = WatchLinkService.running
        if (running != null) { running.publish(frame); return }
        val started = runCatching {
            val intent = Intent(ctx, WatchLinkService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent) else ctx.startService(intent)
        }
        // Android may refuse a start from the background; the next update while Publit is in front starts it.
        started.exceptionOrNull()?.let { Log.w(TAG, "watch link not started", it) }
    }

    /** The trip ended: the watch is told (no trip) and the service stops shortly after. */
    fun clear(ctx: Context) {
        ctx.getSharedPreferences(STATE, Context.MODE_PRIVATE).edit().remove("json").apply()
        WatchLinkService.running?.finish()
    }
}
