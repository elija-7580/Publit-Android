// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.wear

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import io.github.elija7580.publit.watchlink.ChunkFetch
import io.github.elija7580.publit.watchlink.LinkRules
import io.github.elija7580.publit.watchlink.WatchProtocol

/**
 * Follows the trip under way on the phone over Bluetooth LE (protocol in [WatchProtocol], Publit#242): connects to
 * the bonded phone, listens for changes and reads each new state into [LiveTripStore]. Out of reach, the watch
 * keeps the last state (countdowns go on) and Android reconnects by itself when the phone is back. Stops when
 * the phone says the trip ended, ten minutes after the arrival, or when no phone comes back without a trip.
 * All Bluetooth work runs on the main thread, one operation at a time.
 */
@SuppressLint("MissingPermission") // Started only with the Bluetooth permissions (PhoneLink.hasPermissions).
class PhoneLinkService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var device: BluetoothDevice? = null
    private var gatt: BluetoothGatt? = null
    private var fetch: ChunkFetch? = null
    /** The revision on the watch now; a change from the phone with another one is read. */
    private var shown: Int? = null
    /** Resets in a row without a trip read; after a few the service gives up until the phone shows up again. */
    private var failures = 0
    /** One GATT operation at a time: true while one waits for its answer. */
    private var busy = false
    private var discovered = false
    private var subscribed = false
    /** The phone may have changed while an operation was going on: read the revision once things are quiet. */
    private var recheck = false
    /** The watch's own refresh from Transitous while the phone is away: one at a time, and when it last ran. */
    private var following = false
    private var lastFollow: Long? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = this
        PhoneLink.pause(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!goForeground()) { stopSelf(); return START_NOT_STICKY }
        val found = intent?.phoneDevice() ?: device
        if (found == null || !PhoneLink.hasPermissions(this) || !PhoneLink.bonded(found)) { stopSelf(); return START_NOT_STICKY }
        if (gatt == null) { device = found; connect(found, auto = false) }
        scheduleCheck()
        return START_NOT_STICKY
    }

    private fun goForeground(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.live_trip), NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.live_trip))
            .setContentText(getString(R.string.phone_link))
            .setContentIntent(LiveTripStore.openIntent(this))
            .setOngoing(true).setSilent(true)
            .build()
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(LiveTripStore.NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(LiveTripStore.NOTIFICATION_ID, n)
        }.onFailure { Log.w(TAG, "not in the foreground", it) }.isSuccess
        // A trip already on the watch keeps its own ongoing activity on the same notification.
        if (ok) LiveTripStore.trip(this).value?.let { LiveTripStore.reshow(this) }
        return ok
    }

    private fun connect(d: BluetoothDevice, auto: Boolean) {
        gatt = runCatching { d.connectGatt(this, auto, callback, BluetoothDevice.TRANSPORT_LE) }
            .onFailure { Log.w(TAG, "no connection", it) }.getOrNull()
        if (gatt == null) stopSelf()
    }

    /** Every minute: stop when there is nothing left to follow, else ask the phone once (a missed change is caught). */
    private fun scheduleCheck() {
        main.removeCallbacks(check)
        main.postDelayed(check, CHECK_MS)
    }

    private val check = Runnable {
        val trip = LiveTripStore.trip(this).value
        val now = System.currentTimeMillis()
        if (!LinkRules.keepListening(now, trip?.end, PhoneLink.lostSince.value)) { stopSelf(); return@Runnable }
        // The phone away for a while: keep the times live from Transitous on the watch's own connection.
        if (trip != null && !following && LinkRules.shouldFollow(now, PhoneLink.lostSince.value, lastFollow)) {
            following = true
            lastFollow = now
            val ctx = applicationContext
            Thread {
                runCatching { TripFollower.refresh(ctx) }.onFailure { Log.w(TAG, "not followed", it) }
                main.post { following = false }
            }.start()
        }
        recheck = true
        whenQuiet()
        scheduleCheck()
    }

    // GATT operations, one after the other (Android runs only one at a time).

    private fun service() = gatt?.getService(WatchProtocol.SERVICE)

    /** Starts an operation; false when Android refused it (then the link is reset). */
    private fun begin(what: String, op: (BluetoothGatt) -> Boolean): Boolean {
        val g = gatt ?: return false
        if (!op(g)) { reset("$what refused"); return false }
        busy = true
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, OP_TIMEOUT_MS)
        return true
    }

    /** The answer came; true when it belongs to the current connection. */
    private fun answered(g: BluetoothGatt): Boolean {
        if (g !== gatt) return false
        busy = false
        main.removeCallbacks(timeout)
        return true
    }

    /** Nothing going on: read the revision if the phone may have changed. */
    private fun whenQuiet() {
        if (busy || fetch != null || !subscribed || !recheck) return
        recheck = false
        read(WatchProtocol.REVISION)
    }

    private fun read(uuid: java.util.UUID) {
        val c = service()?.getCharacteristic(uuid) ?: return reset("no characteristic")
        begin("read") { it.readCharacteristic(c) }
    }

    @Suppress("DEPRECATION") // value setters before Android 13
    private fun writeCursor(index: Int) {
        val c = service()?.getCharacteristic(WatchProtocol.CURSOR) ?: return reset("no cursor")
        val value = WatchProtocol.indexBytes(index)
        begin("write") { g ->
            if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothGatt.GATT_SUCCESS
            else {
                c.value = value
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION") g.writeCharacteristic(c)
            }
        }
    }

    @Suppress("DEPRECATION") // value setters before Android 13
    private fun subscribe() {
        val c = service()?.getCharacteristic(WatchProtocol.REVISION) ?: return reset("no revision")
        val d = c.getDescriptor(WatchProtocol.CCCD) ?: return reset("no descriptor")
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        begin("subscribe") { g ->
            g.setCharacteristicNotification(c, true)
            if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, value) == BluetoothGatt.GATT_SUCCESS
            else { d.value = value; @Suppress("DEPRECATION") g.writeDescriptor(d) }
        }
    }

    /** The phone's revision: read the trip unless it is on the watch already. */
    private fun onRevision(revision: Int?) {
        if (revision == null || revision == shown) return
        fetch = ChunkFetch()
        writeCursor(0)
    }

    private fun onChunk(value: ByteArray?) {
        val current = fetch ?: return
        val chunk = WatchProtocol.parseChunk(value)
        val next = if (chunk == null) current.copy(restarts = current.restarts + 1) else current.accept(chunk)
        val frame = next.frame
        when {
            next.failed -> reset("trip not read")
            frame != null -> {
                fetch = null
                // The phone may have changed while the last chunk was on its way: ask once more.
                recheck = true
                show(next.revision, frame)
            }
            else -> { fetch = next; writeCursor(next.next) }
        }
    }

    private fun show(revision: Int?, frame: ByteArray) {
        shown = revision
        failures = 0
        if (revision == WatchProtocol.NO_TRIP || frame.isEmpty()) {
            LiveTripStore.clear(this)
            // The phone still advertises for a moment; do not wake for it again right away.
            PhoneLink.quietFor(QUIET_AFTER_END_MS)
            stopSelf()
            return
        }
        val json = WatchProtocol.unframe(frame)
        if (json == null) { Log.w(TAG, "trip not readable"); return }
        // A trip just started on the phone opens on the watch, like a route in Maps (as with the Data Layer before).
        if (LiveTripStore.update(this, json)) runCatching { LiveTripStore.openIntent(this).send() }
    }

    /** Something went wrong mid-way: drop the connection; the disconnect reconnects, a few times at most. */
    private fun reset(why: String) {
        Log.w(TAG, why)
        main.removeCallbacks(timeout)
        busy = false
        fetch = null
        failures++
        if (failures > MAX_FAILURES) { stopSelf(); return }
        gatt?.disconnect()
    }

    /** No answer to an operation: the link hangs; start again. */
    private val timeout = Runnable { reset("no answer") }

    private fun onConnection(g: BluetoothGatt, connected: Boolean) {
        if (g !== gatt) { runCatching { g.close() }; return }
        if (connected) {
            PhoneLink.setLostSince(null)
            lastFollow = null
            discovered = false
            subscribed = false
            // Room for a whole chunk in one read; services are discovered once the size is agreed.
            begin("mtu") { it.requestMtu(WatchProtocol.MAX_ATTRIBUTE + 5) }
            return
        }
        main.removeCallbacks(timeout)
        busy = false
        fetch = null
        subscribed = false
        if (PhoneLink.lostSince.value == null) PhoneLink.setLostSince(System.currentTimeMillis())
        runCatching { g.close() }
        gatt = null
        // Back in reach later: Android connects again by itself (auto connect waits without draining the battery).
        device?.let { d -> main.postDelayed({ if (gatt == null && running === this) connect(d, auto = true) }, RECONNECT_MS) }
    }

    private fun discover(g: BluetoothGatt) {
        if (discovered) return
        discovered = true
        begin("discovery") { g.discoverServices() }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            main.post { onConnection(g, newState == BluetoothProfile.STATE_CONNECTED) }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            // Also called when the phone changes the size; services are discovered only once per connection.
            main.post { if (g === gatt && !discovered) { answered(g); discover(g) } }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            main.post {
                if (!answered(g)) return@post
                // The phone serves Publit only during a trip; without it there is nothing to follow until it
                // advertises again (the background scan wakes the watch then).
                when {
                    status != BluetoothGatt.GATT_SUCCESS -> reset("discovery failed: $status")
                    g.getService(WatchProtocol.SERVICE) == null -> stopSelf()
                    else -> subscribe()
                }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            main.post {
                if (!answered(g)) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) return@post reset("subscribe failed: $status")
                subscribed = true
                recheck = true
                whenQuiet()
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            main.post {
                if (!answered(g)) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) read(WatchProtocol.STATE) else reset("cursor failed: $status")
            }
        }

        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            main.post { onRead(g, characteristic, value, status) }
        }

        @Deprecated("Before Android 13")
        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT >= 33) return
            @Suppress("DEPRECATION") val value = characteristic.value ?: ByteArray(0)
            main.post { onRead(g, characteristic, value, status) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            main.post { onChanged(g, characteristic, value) }
        }

        @Deprecated("Before Android 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= 33) return
            @Suppress("DEPRECATION") val value = characteristic.value
            main.post { onChanged(g, characteristic, value) }
        }
    }

    /** The phone says its trip changed: read it now, or once the operation going on is done. */
    private fun onChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray?) {
        if (g !== gatt || characteristic.uuid != WatchProtocol.REVISION) return
        if (busy || fetch != null) { recheck = true; return }
        onRevision(WatchProtocol.parseRevision(value))
    }

    private fun onRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
        if (!answered(g)) return
        if (status != BluetoothGatt.GATT_SUCCESS) return reset("read failed: $status")
        when (characteristic.uuid) {
            WatchProtocol.REVISION -> onRevision(WatchProtocol.parseRevision(value))
            WatchProtocol.STATE -> onChunk(value)
        }
        whenQuiet()
    }

    override fun onDestroy() {
        if (running === this) running = null
        main.removeCallbacksAndMessages(null)
        runCatching { gatt?.close() }.onFailure { Log.w(TAG, "not closed", it) }
        gatt = null
        PhoneLink.setLostSince(null)
        // The trip's ongoing activity stays on the watch face as long as the trip is there.
        val keep = LiveTripStore.trip(this).value != null
        runCatching { stopForeground(if (keep) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE) }
        PhoneLink.listen(this)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "PhoneLink"
        private const val CHANNEL = "live"
        const val EXTRA_DEVICE = "device"
        private const val CHECK_MS = 60_000L
        private const val RECONNECT_MS = 2_000L
        private const val OP_TIMEOUT_MS = 15_000L
        private const val MAX_FAILURES = 3
        private const val QUIET_AFTER_END_MS = 30_000L
        @Volatile var running: PhoneLinkService? = null
            private set

        fun start(ctx: Context, device: BluetoothDevice) {
            val intent = Intent(ctx, PhoneLinkService::class.java).putExtra(EXTRA_DEVICE, device)
            // From a Bluetooth scan result Android lets the service start; if it ever does not, opening Publit does.
            runCatching { ctx.startForegroundService(intent) }.onFailure { Log.w(TAG, "not started", it) }
        }
    }
}
