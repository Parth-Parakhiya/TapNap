package com.gestura.app.island

import android.Manifest
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.AirplanemodeInactive
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.ScreenLockRotation
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.UsbOff
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.VpnKeyOff
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.ui.graphics.vector.ImageVector
import com.gestura.app.GesturePrefs
import com.gestura.app.R

/**
 * The quieter system moments: airplane mode, Wi-Fi, VPN, auto-rotate, adaptive brightness,
 * dark theme, Bluetooth and USB devices. Same rules as [IslandEvents]: only while the screen is on and
 * the island is on, and nothing that merely reports the current state when listening starts.
 */
class SystemEvents(private val context: Context, private val sink: IslandController) {

    private val handler = Handler(Looper.getMainLooper())
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var running = false

    private val wifi = Edge<Boolean>(QUIET_MS)
    private val vpn = Edge<Boolean>(QUIET_MS)
    private val computer = Edge<Boolean>(QUIET_MS)
    private val rotate = Edge<Boolean>()
    private val adaptive = Edge<Boolean>()
    // Kept across restarts: the dark theme changes through a configuration change, which restarts events.
    private val dark = Edge<Boolean>()
    private val wifiNets = HashSet<Network>()
    private val vpnNets = HashSet<Network>()
    private val connectedAt = HashMap<String, Long>()

    private fun on(key: String) = GesturePrefs.on(context, key)

    /** True when Bluetooth devices are shown here, so the headphones event leaves them alone. */
    fun bluetoothActive(): Boolean = on(GesturePrefs.ISLAND_EV_BLUETOOTH) && bluetoothGranted(context)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> onAirplane(intent.getBooleanExtra("state", false))
                BluetoothDevice.ACTION_ACL_CONNECTED -> onBluetooth(intent, connected = true)
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> onBluetooth(intent, connected = false)
                ACTION_BATTERY_LEVEL -> onBluetoothBattery(intent)
                ACTION_USB_STATE -> onComputer(intent.getBooleanExtra("connected", false) && intent.getBooleanExtra("configured", false))
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> onUsbDevice(intent, attached = true)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> onUsbDevice(intent, attached = false)
            }
        }
    }

    private fun netCallback(nets: HashSet<Network>, changed: () -> Unit) = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            nets += network
            changed()
        }

        override fun onLost(network: Network) {
            nets -= network
            changed()
        }
    }

    private val wifiCallback = netCallback(wifiNets) { onWifi() }
    private val vpnCallback = netCallback(vpnNets) { onVpn() }

    private val settings = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            readRotate(post = true)
            readAdaptive(post = true)
        }
    }

    fun start() {
        if (running) return
        running = true
        val now = SystemClock.uptimeMillis()
        wifi.start(now)
        vpn.start(now)
        computer.start(now)
        rotate.start(now)
        adaptive.start(now)
        wifiNets.clear()
        vpnNets.clear()
        connectedAt.clear()
        readRotate(post = false)
        readAdaptive(post = false)
        checkDark()

        val filter = IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED)
        if (bluetoothActive()) {
            filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            filter.addAction(ACTION_BATTERY_LEVEL)
        }
        if (on(GesturePrefs.ISLAND_EV_USB)) {
            // USB_STATE is sticky: its first delivery is the current state, which the quiet start skips.
            filter.addAction(ACTION_USB_STATE)
            filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
        }
        runCatching {
            connectivity.registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifiCallback, handler,
            )
        }
        runCatching {
            connectivity.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build(),
                vpnCallback, handler,
            )
        }
        runCatching {
            val r = context.contentResolver
            r.registerContentObserver(Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, settings)
            r.registerContentObserver(Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE), false, settings)
        }
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { context.unregisterReceiver(receiver) }
        runCatching { connectivity.unregisterNetworkCallback(wifiCallback) }
        runCatching { connectivity.unregisterNetworkCallback(vpnCallback) }
        runCatching { context.contentResolver.unregisterContentObserver(settings) }
    }

    private fun alert(key: String, icon: ImageVector, text: String, detail: String? = null, ms: Long = 2000) =
        IslandAlert(key, IslandContent(icon, text, detail), ms)

    private fun onAirplane(enabled: Boolean) {
        if (!on(GesturePrefs.ISLAND_EV_AIRPLANE)) return
        sink.post(
            alert(
                "airplane",
                if (enabled) Icons.Rounded.AirplanemodeActive else Icons.Rounded.AirplanemodeInactive,
                context.getString(if (enabled) R.string.island_airplane_on else R.string.island_airplane_off),
            ),
        )
    }

    private fun onWifi() {
        val connected = wifi.update(wifiNets.isNotEmpty(), SystemClock.uptimeMillis()) ?: return
        if (!on(GesturePrefs.ISLAND_EV_WIFI)) return
        sink.post(
            alert(
                "wifi",
                if (connected) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                context.getString(if (connected) R.string.island_wifi_connected else R.string.island_wifi_lost),
            ),
        )
    }

    private fun onVpn() {
        val connected = vpn.update(vpnNets.isNotEmpty(), SystemClock.uptimeMillis()) ?: return
        if (!on(GesturePrefs.ISLAND_EV_VPN)) return
        sink.post(
            alert(
                "vpn",
                if (connected) Icons.Rounded.VpnKey else Icons.Rounded.VpnKeyOff,
                context.getString(if (connected) R.string.island_vpn_on else R.string.island_vpn_off),
            ),
        )
    }

    private fun systemInt(name: String) = runCatching { Settings.System.getInt(context.contentResolver, name) }.getOrNull()

    private fun readRotate(post: Boolean) {
        val v = systemInt(Settings.System.ACCELEROMETER_ROTATION)?.let { it == 1 } ?: return
        val changed = rotate.update(v, SystemClock.uptimeMillis()) ?: return
        if (!post || !on(GesturePrefs.ISLAND_EV_ROTATE)) return
        // Gestura's own rotate action already shows this (same key).
        sink.postUnlessShowing(
            alert(
                "rotate",
                if (changed) Icons.Rounded.ScreenRotation else Icons.Rounded.ScreenLockRotation,
                context.getString(if (changed) R.string.hud_rotate_on else R.string.hud_rotate_off),
            ),
        )
    }

    private fun readAdaptive(post: Boolean) {
        val v = systemInt(Settings.System.SCREEN_BRIGHTNESS_MODE)?.let { it == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC } ?: return
        val changed = adaptive.update(v, SystemClock.uptimeMillis()) ?: return
        if (!post || !on(GesturePrefs.ISLAND_EV_BRIGHTNESS)) return
        // The brightness slide shows its own message under the same key.
        sink.postUnlessShowing(
            alert(
                "brightness",
                if (changed) Icons.Rounded.BrightnessAuto else Icons.Rounded.BrightnessMedium,
                context.getString(if (changed) R.string.hud_adaptive_on else R.string.hud_adaptive_off),
            ),
        )
    }

    private fun checkDark() {
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val changed = dark.update(night, SystemClock.uptimeMillis()) ?: return
        if (!on(GesturePrefs.ISLAND_EV_DARK)) return
        sink.post(
            alert(
                "dark",
                if (changed) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                context.getString(if (changed) R.string.island_dark_on else R.string.island_dark_off),
            ),
        )
    }

    @Suppress("MissingPermission") // only registered when BLUETOOTH_CONNECT is granted
    private fun device(intent: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)

    @Suppress("MissingPermission")
    private fun deviceAlert(d: BluetoothDevice, connected: Boolean, battery: Int?): IslandAlert {
        val name = runCatching { d.alias ?: d.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.island_bluetooth_device)
        val major = runCatching { d.bluetoothClass?.majorDeviceClass }.getOrNull()
        val icon = when {
            !connected -> Icons.Rounded.BluetoothDisabled
            major == BluetoothClass.Device.Major.AUDIO_VIDEO -> Icons.Rounded.Headphones
            major == BluetoothClass.Device.Major.WEARABLE -> Icons.Rounded.Watch
            major == BluetoothClass.Device.Major.PERIPHERAL -> Icons.Rounded.Keyboard
            else -> Icons.Rounded.Bluetooth
        }
        val state = context.getString(if (connected) R.string.island_connected else R.string.island_disconnected)
        val detail = if (battery != null) "$state · $battery%" else state
        // Same key as the headphones event, so one device never shows twice.
        return IslandAlert("headphones", IslandContent(icon, name, detail, progress = battery?.let { it / 100f }), 3000)
    }

    private fun onBluetooth(intent: Intent, connected: Boolean) {
        val d = device(intent) ?: return
        if (connected) connectedAt[d.address] = SystemClock.uptimeMillis() else connectedAt.remove(d.address)
        sink.post(deviceAlert(d, connected, null))
    }

    /** Devices report their battery a moment after connecting; that updates the alert still showing. */
    private fun onBluetoothBattery(intent: Intent) {
        val d = device(intent) ?: return
        val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1).takeIf { it in 0..100 } ?: return
        val since = connectedAt[d.address] ?: return
        if (SystemClock.uptimeMillis() - since > 15_000) return
        sink.replaceIfShowing(deviceAlert(d, true, level))
    }

    private fun usbAlert(name: String, attached: Boolean) = IslandAlert(
        "usb",
        IslandContent(
            if (attached) Icons.Rounded.Usb else Icons.Rounded.UsbOff,
            name,
            context.getString(if (attached) R.string.island_connected else R.string.island_disconnected),
        ),
        2500,
    )

    /** A computer took the phone as a USB device (data, not just a charger). */
    private fun onComputer(connected: Boolean) {
        val changed = computer.update(connected, SystemClock.uptimeMillis()) ?: return
        sink.post(usbAlert(context.getString(R.string.island_usb_computer), changed))
    }

    /** A keyboard, drive, DAC or similar plugged into the phone. */
    private fun onUsbDevice(intent: Intent, attached: Boolean) {
        val d: UsbDevice? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
        val name = usbName(runCatching { d?.productName }.getOrNull(), runCatching { d?.manufacturerName }.getOrNull())
            ?: context.getString(R.string.island_usb_device)
        sink.post(usbAlert(name, attached))
    }

    companion object {
        private const val QUIET_MS = 1500L
        // Hidden UsbManager.ACTION_USB_STATE; sticky, sent by the system.
        private const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"
        // Public broadcast with a hidden constant; sent with BLUETOOTH_CONNECT.
        private const val ACTION_BATTERY_LEVEL = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        private const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

        fun bluetoothGranted(context: Context) =
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }
}
