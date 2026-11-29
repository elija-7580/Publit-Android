// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.wear

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import io.github.elija7580.publit.watchlink.WatchProtocol
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The trip under way straight from Publit on the phone over Bluetooth LE, without Google services on the phone
 * (Publit#242). The system watches for the phone's Publit advertisement (a scan with a pending intent, light on the
 * battery and kept while the app sleeps); when the phone starts a trip, [PhoneLinkService] connects and follows it.
 */
@SuppressLint("MissingPermission") // Every Bluetooth call is behind hasPermissions().
object PhoneLink {
    private const val TAG = "PhoneLink"
    const val ACTION_FOUND = "io.github.elija7580.publit.wear.PHONE_FOUND"

    private val lost = MutableStateFlow<Long?>(null)
    /** Since when the phone is out of reach during a trip (null while connected or never connected). */
    val lostSince: StateFlow<Long?> get() = lost
    internal fun setLostSince(value: Long?) { lost.value = value }

    /** Until when scan results are ignored (the phone still advertises for a moment after a trip ends). */
    @Volatile private var quietUntil = 0L
    internal fun quietFor(ms: Long) { quietUntil = System.currentTimeMillis() + ms }
    internal fun quiet() = System.currentTimeMillis() < quietUntil

    /** Only the phone this watch is paired with; anything else advertising Publit is ignored. */
    fun bonded(d: BluetoothDevice) = runCatching { d.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)

    /** "Nearby devices" from Wear OS 4 (Android 12+) on; before that location covers Bluetooth scans. */
    fun permissions(sdk: Int = Build.VERSION.SDK_INT): List<String> =
        if (sdk >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else listOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasPermissions(ctx: Context): Boolean =
        permissions().all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun scanner(ctx: Context): BluetoothLeScanner? =
        ctx.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner

    private fun scanIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 0, Intent(ctx, PhoneScanReceiver::class.java).setAction(ACTION_FOUND),
        // Mutable: the system adds the scan results to it.
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))

    /** Lets the system wake Publit when the phone starts a trip. Safe to call often (replaces the last scan). */
    fun listen(ctx: Context) {
        if (!hasPermissions(ctx) || PhoneLinkService.running != null) return
        val scanner = scanner(ctx) ?: return
        val filters = listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(WatchProtocol.SERVICE)).build())
        fun settings(callbackType: Int) = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .setCallbackType(callbackType)
            .build()
        runCatching {
            val pi = scanIntent(ctx)
            runCatching { scanner.stopScan(pi) }
            // First match: one wake-up when the phone appears. Not every chip filters in hardware; then every match.
            if (scanner.startScan(filters, settings(ScanSettings.CALLBACK_TYPE_FIRST_MATCH), pi) != 0) {
                scanner.startScan(filters, settings(ScanSettings.CALLBACK_TYPE_ALL_MATCHES), pi)
            }
        }.onFailure { Log.w(TAG, "no background scan", it) }
    }

    /** While connected the service follows the phone itself; no scan wakes the watch meanwhile. */
    fun pause(ctx: Context) {
        if (!hasPermissions(ctx)) return
        runCatching { scanner(ctx)?.stopScan(scanIntent(ctx)) }.onFailure { Log.w(TAG, "scan not stopped", it) }
    }
}

/** The system found the phone's Publit advertisement: follow the trip. */
class PhoneScanReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PhoneLink.ACTION_FOUND || PhoneLinkService.running != null || PhoneLink.quiet()) return
        val results: List<ScanResult> = if (Build.VERSION.SDK_INT >= 33)
            intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT, ScanResult::class.java).orEmpty()
        else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<ScanResult>(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT).orEmpty()
        // Someone else's phone with Publit nearby is not followed (and starts nothing).
        val device = results.map { it.device }.firstOrNull { PhoneLink.bonded(it) } ?: return
        PhoneLinkService.start(context, device)
    }
}

/**
 * Pending-intent scans end with a reboot, an update, Bluetooth turned off or the app's process stopped mid-way:
 * set it up again then, and whenever the paired phone connects to the watch.
 */
class PhoneLinkBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, BluetoothDevice.ACTION_ACL_CONNECTED -> PhoneLink.listen(context)
        }
    }
}

internal fun Intent.phoneDevice(): BluetoothDevice? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(PhoneLinkService.EXTRA_DEVICE, BluetoothDevice::class.java)
    else @Suppress("DEPRECATION") getParcelableExtra(PhoneLinkService.EXTRA_DEVICE)
