package cz.rabbithollow.aircrack

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

data class BluetoothDeviceRecord(
    val name: String?,
    val address: String,
    val rssi: Int,
    val serviceUuids: List<String>,
    val manufacturerIds: List<Int>,
    val deviceType: String
)

/**
 * Pasivní BLE discovery. Nesnaží se párovat, připojovat ani číst obsah zařízení.
 */
object BluetoothDiscovery {
    fun hasPermissions(context: Context): Boolean {
        val required = if (Build.VERSION.SDK_INT >= 31) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return required.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun start(
        context: Context,
        onDevice: (BluetoothDeviceRecord) -> Unit,
        onError: (String) -> Unit
    ): ScanCallback? {
        if (!hasPermissions(context)) {
            onError("Chybí oprávnění pro Bluetooth skenování.")
            return null
        }
        return try {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            val adapter = manager.adapter
            if (adapter == null || !adapter.isEnabled) {
                onError("Bluetooth je vypnutý nebo není podporován.")
                return null
            }
            val scanner = adapter.bluetoothLeScanner
            if (scanner == null) {
                onError("BLE skener není na tomto zařízení dostupný.")
                return null
            }
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val record = result.scanRecord
                    val uuids = record?.serviceUuids.orEmpty().map { it.uuid.toString() }
                    val manufacturerIds = record?.manufacturerSpecificData?.let { data ->
                        (0 until data.size()).map { data.keyAt(it) }
                    }.orEmpty()
                    val name = record?.deviceName
                    val type = when {
                        uuids.any { it.startsWith("0000180d", true) } -> "Možné zdravotní / fitness zařízení"
                        uuids.any { it.startsWith("0000180f", true) } -> "Zařízení s informací o baterii"
                        uuids.any { it.startsWith("00001812", true) } -> "HID zařízení"
                        name != null -> "BLE zařízení s názvem"
                        else -> "Neidentifikované BLE zařízení"
                    }
                    onDevice(
                        BluetoothDeviceRecord(
                            name = name,
                            address = result.device.address,
                            rssi = result.rssi,
                            serviceUuids = uuids,
                            manufacturerIds = manufacturerIds,
                            deviceType = type
                        )
                    )
                }

                override fun onScanFailed(errorCode: Int) {
                    onError("Android BLE sken selhal (kód $errorCode).")
                }
            }
            scanner.startScan(callback)
            callback
        } catch (_: SecurityException) {
            onError("Android zamítl oprávnění pro Bluetooth skenování.")
            null
        } catch (e: Exception) {
            onError("Bluetooth sken nelze spustit: ${e.message ?: "neznámá chyba"}")
            null
        }
    }

    fun stop(context: Context, callback: ScanCallback?) {
        if (callback == null) return
        runCatching {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            manager.adapter?.bluetoothLeScanner?.stopScan(callback)
        }
    }
}
