// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.watch

import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import io.github.elija7580.publit.PublitApplication
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.notify.TripNotifications
import io.github.elija7580.publit.watchlink.WatchProtocol
import java.util.concurrent.ConcurrentHashMap

/**
 * Serves the trip under way to Publit on a Wear OS watch (protocol in [WatchProtocol]) while a trip is under way.
 * A foreground service (type connected device) on the live trip notification, so Android keeps the link open
 * during the ride; it stops when the trip ends, the setting goes off or Bluetooth is off.
 */
@SuppressLint("MissingPermission") // Started only with the Nearby devices permission (WatchLink.hasPermissions).
class WatchLinkService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var server: BluetoothGattServer? = null
    private var advertising = false
    /** Frame and revision together, so a read never mixes a new frame with an old revision. */
    private class Snapshot(val frame: ByteArray?, val revision: Int)
    @Volatile private var snapshot = Snapshot(null, WatchProtocol.NO_TRIP)
    /** The trip ended: the live notification goes with the service. */
    private var ending = false
    private val stop = Runnable { stopSelf() }
    /** The chunk each watch asked for next, and the watches that want to hear of changes. */
    private val cursors = ConcurrentHashMap<String, Int>()
    private val subscribers = ConcurrentHashMap<String, BluetoothDevice>()
    private var revisionChar: BluetoothGattCharacteristic? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Started with startForegroundService: always go to the foreground first, then decide.
        if (!goForeground()) { stopSelf(); return START_NOT_STICKY }
        val current = WatchLink.currentFrame(this)
        // Restarted after the process died: the trip may have ended meanwhile (then nothing is served).
        val tripOn = (applicationContext as? PublitApplication)?.trips?.activeTrip != null
        if (!tripOn) WatchLink.clear(this)
        if (!tripOn || !WatchLink.enabled(this) || !WatchLink.hasPermissions(this) || current == null || !open()) {
            stopSelf(); return START_NOT_STICKY
        }
        running = this
        if (!receiverOn) {
            val filter = android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(bluetoothState, filter, RECEIVER_NOT_EXPORTED) else registerReceiver(bluetoothState, filter)
            receiverOn = true
        }
        publish(current)
        return START_STICKY
    }

    private fun goForeground(): Boolean {
        val trip = (applicationContext as? PublitApplication)?.trips?.activeTrip
        val n = TripNotifications.lastLive ?: TripNotifications.builder(this, "live", L10n.t("Live trip"), trip?.toName ?: "Publit", trip?.id)
            .setOngoing(true).build()
        return runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(TripNotifications.LIVE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(TripNotifications.LIVE_ID, n)
        }.onFailure { Log.w(TAG, "not in the foreground", it) }.isSuccess
    }

    /** Opens the GATT server; advertising starts once Android has added the service. */
    private fun open(): Boolean {
        if (server != null) return true
        val manager = getSystemService(BluetoothManager::class.java) ?: return false
        if (manager.adapter?.isEnabled != true) return false
        val gatt = runCatching { manager.openGattServer(this, callback) }.onFailure { Log.w(TAG, "no GATT server", it) }.getOrNull() ?: return false
        val service = BluetoothGattService(WatchProtocol.SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val rev = BluetoothGattCharacteristic(WatchProtocol.REVISION,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED)
        rev.addDescriptor(BluetoothGattDescriptor(WatchProtocol.CCCD,
            BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED))
        service.addCharacteristic(rev)
        service.addCharacteristic(BluetoothGattCharacteristic(WatchProtocol.CURSOR,
            BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED))
        service.addCharacteristic(BluetoothGattCharacteristic(WatchProtocol.STATE,
            BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED))
        if (!gatt.addService(service)) { gatt.close(); return false }
        server = gatt
        revisionChar = rev
        return true
    }

    private fun advertise() {
        if (advertising) return
        val advertiser = getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeAdvertiser ?: return
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .build()
        // Only the service: no device name, nothing about the trip.
        val data = AdvertiseData.Builder().addServiceUuid(ParcelUuid(WatchProtocol.SERVICE)).setIncludeDeviceName(false).build()
        runCatching { advertiser.startAdvertising(settings, data, advertiseCallback); advertising = true }
            .onFailure { Log.w(TAG, "not advertising", it) }
    }

    /** Bluetooth turned off: server and advertising are gone; the next trip update starts them again. */
    private var receiverOn = false
    private val bluetoothState = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            val state = intent.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, -1)
            if (state == android.bluetooth.BluetoothAdapter.STATE_TURNING_OFF || state == android.bluetooth.BluetoothAdapter.STATE_OFF) stopSelf()
        }
    }

    /** Connectable advertising stops when a watch connects; it comes back when the watch goes, for its reconnect. */
    private fun readvertise() {
        runCatching { getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback) }
            .onFailure { Log.w(TAG, "advertising not stopped", it) }
        advertising = false
        advertise()
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            advertising = false
            Log.w(TAG, "advertising failed: $errorCode")
        }
    }

    /** The new state; watches that listen hear of it when it really changed. */
    fun publish(newFrame: ByteArray?) {
        if (newFrame != null) { main.removeCallbacks(stop); ending = false }
        val newRevision = WatchProtocol.revision(newFrame)
        val changed = newRevision != snapshot.revision
        snapshot = Snapshot(newFrame, newRevision)
        if (changed) main.post { notifySubscribers(WatchProtocol.revisionBytes(newRevision)) }
    }

    /** No trip any more: tell the watches, then stop (a new trip in between keeps the service). */
    fun finish() {
        publish(null)
        ending = true
        main.removeCallbacks(stop)
        main.postDelayed(stop, STOP_DELAY_MS)
    }

    @Suppress("DEPRECATION") // value setters before Android 13
    private fun notifySubscribers(value: ByteArray) {
        val gatt = server ?: return
        val char = revisionChar ?: return
        for (device in subscribers.values) runCatching {
            if (Build.VERSION.SDK_INT >= 33) gatt.notifyCharacteristicChanged(device, char, false, value)
            else {
                char.value = value
                @Suppress("DEPRECATION") gatt.notifyCharacteristicChanged(device, char, false)
            }
        }.onFailure { Log.w(TAG, "notify failed", it) }
    }

    /** Only the bonded watch gets an answer (the encrypted link already keeps strangers out; this is the second lock). */
    private fun trusted(device: BluetoothDevice) = runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)

    private fun respond(device: BluetoothDevice, requestId: Int, status: Int, offset: Int, value: ByteArray?) {
        runCatching { server?.sendResponse(device, requestId, status, offset, value) }.onFailure { Log.w(TAG, "no response", it) }
    }

    private val callback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            if (status == BluetoothGatt.GATT_SUCCESS) main.post { advertise() } else Log.w(TAG, "service not added: $status")
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                cursors.remove(device.address)
                subscribers.remove(device.address)
                main.post { if (server != null) readvertise() }
            }
        }

        override fun onCharacteristicReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, characteristic: BluetoothGattCharacteristic) {
            if (!trusted(device)) { respond(device, requestId, BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION, offset, null); return }
            val now = snapshot
            val value = when (characteristic.uuid) {
                WatchProtocol.REVISION -> WatchProtocol.revisionBytes(now.revision)
                WatchProtocol.STATE -> WatchProtocol.chunk(now.frame, now.revision, cursors[device.address] ?: 0)
                    ?: WatchProtocol.chunk(now.frame, now.revision, 0)
                else -> null
            }
            when {
                value == null -> respond(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null)
                offset > value.size -> respond(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
                else -> respond(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value.copyOfRange(offset, value.size))
            }
        }

        override fun onCharacteristicWriteRequest(device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
                                                  preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?) {
            val index = WatchProtocol.parseIndex(value)
            val status = when {
                !trusted(device) -> BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION
                characteristic.uuid != WatchProtocol.CURSOR || preparedWrite || offset != 0 -> BluetoothGatt.GATT_WRITE_NOT_PERMITTED
                index == null -> BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH
                else -> { cursors[device.address] = index; BluetoothGatt.GATT_SUCCESS }
            }
            if (responseNeeded) respond(device, requestId, status, offset, null)
        }

        override fun onDescriptorWriteRequest(device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
                                              preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?) {
            val status = when {
                !trusted(device) -> BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION
                descriptor.uuid != WatchProtocol.CCCD -> BluetoothGatt.GATT_WRITE_NOT_PERMITTED
                value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) -> { subscribers[device.address] = device; BluetoothGatt.GATT_SUCCESS }
                value.contentEquals(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE) -> { subscribers.remove(device.address); BluetoothGatt.GATT_SUCCESS }
                else -> BluetoothGatt.GATT_WRITE_NOT_PERMITTED
            }
            if (responseNeeded) respond(device, requestId, status, offset, null)
        }

        override fun onDescriptorReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) {
            if (!trusted(device)) { respond(device, requestId, BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION, offset, null); return }
            val on = subscribers.containsKey(device.address)
            respond(device, requestId, BluetoothGatt.GATT_SUCCESS, 0,
                if (on) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
        }
    }

    override fun onDestroy() {
        if (running === this) running = null
        main.removeCallbacksAndMessages(null)
        if (receiverOn) runCatching { unregisterReceiver(bluetoothState) }
        receiverOn = false
        runCatching {
            if (advertising) getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback)
        }.onFailure { Log.w(TAG, "advertising not stopped", it) }
        advertising = false
        runCatching { server?.close() }.onFailure { Log.w(TAG, "GATT server not closed", it) }
        server = null
        // The live notification stays while the trip goes on; without a trip it goes.
        val keep = !ending && (applicationContext as? PublitApplication)?.trips?.activeTrip != null
        runCatching { stopForeground(if (keep) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE) }
        // endLive's cancel does not reach a notification a foreground service holds: cancel it now.
        if (ending) runCatching { getSystemService(android.app.NotificationManager::class.java).cancel(TripNotifications.LIVE_ID) }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "WatchLink"
        /** Time for the watch to hear "no trip" before the server goes. */
        private const val STOP_DELAY_MS = 3_000L
        /** The service while it runs, so updates go straight to it (no new start from the background). */
        @Volatile var running: WatchLinkService? = null
            private set
    }
}
