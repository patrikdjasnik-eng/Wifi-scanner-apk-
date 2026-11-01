package cz.rabbithollow.aircrack

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import java.util.UUID

data class GattCharacteristicInfo(
    val serviceUuid: String,
    val uuid: String,
    val properties: String,
    val readable: Boolean
)

/** Uživatelem vyžádaný BLE GATT prohlížeč. Automaticky nic nezapisuje. */
class BluetoothGattBrowser(
    private val context: Context,
    private val onState: (String) -> Unit,
    private val onCharacteristics: (List<GattCharacteristicInfo>) -> Unit,
    private val onValue: (String, String, String) -> Unit,
    private val onError: (String) -> Unit
) {
    @Volatile private var gatt: BluetoothGatt? = null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onError("BLE GATT chyba při připojení: $status")
                close()
                return
            }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    onState("Připojeno. Načítám GATT služby…")
                    if (!g.discoverServices()) onError("Android odmítl požadavek na načtení GATT služeb.")
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    onState("Odpojeno")
                    onCharacteristics(emptyList())
                    g.close()
                    if (gatt === g) gatt = null
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onError("Načtení GATT služeb selhalo: $status")
                return
            }
            val rows = g.services.flatMap { service ->
                service.characteristics.map { characteristic ->
                    val p = characteristic.properties
                    val properties = buildList {
                        if (p and BluetoothGattCharacteristic.PROPERTY_READ != 0) add("READ")
                        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) add("WRITE")
                        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) add("WRITE_NO_RESPONSE")
                        if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) add("NOTIFY")
                        if (p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) add("INDICATE")
                    }.joinToString().ifBlank { "bez běžných vlastností" }
                    GattCharacteristicInfo(service.uuid.toString(), characteristic.uuid.toString(),
                        properties, p and BluetoothGattCharacteristic.PROPERTY_READ != 0)
                }
            }
            onCharacteristics(rows)
            onState("GATT načteno: ${g.services.size} služeb, ${rows.size} charakteristik.")
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) publishValue(characteristic.service.uuid.toString(), characteristic.uuid.toString(), characteristic.value)
            else onError("Čtení charakteristiky selhalo: $status")
        }

        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) publishValue(characteristic.service.uuid.toString(), characteristic.uuid.toString(), value)
            else onError("Čtení charakteristiky selhalo: $status")
        }
    }

    private fun publishValue(service: String, characteristic: String, bytes: ByteArray?) {
        val data = bytes ?: byteArrayOf()
        val hex = data.joinToString(" ") { "%02X".format(it) }
        val text = data.toString(Charsets.UTF_8).filter { it.isLetterOrDigit() || it.isWhitespace() || it in ".,:;_-/" }
        onValue(service, characteristic, if (text.isNotBlank()) "$hex\nText: $text" else hex.ifBlank { "(prázdná hodnota)" })
    }

    fun connect(address: String) {
        close()
        try {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            val device = manager.adapter?.getRemoteDevice(address)
                ?: run { onError("Bluetooth adaptér není dostupný."); return }
            onState("Připojuji se k $address…")
            gatt = if (Build.VERSION.SDK_INT >= 23) device.connectGatt(context, false, callback, android.bluetooth.BluetoothDevice.TRANSPORT_LE)
                else device.connectGatt(context, false, callback)
            if (gatt == null) onError("Android nedokázal zahájit BLE GATT připojení.")
        } catch (_: SecurityException) {
            onError("Chybí oprávnění BLUETOOTH_CONNECT.")
        } catch (_: IllegalArgumentException) {
            onError("Adresa BLE zařízení není platná.")
        } catch (e: Exception) {
            onError("BLE připojení selhalo: ${e.message ?: "neznámá chyba"}")
        }
    }

    fun read(serviceUuid: String, characteristicUuid: String) {
        try {
            val connection = gatt ?: run { onError("Nejprve se připoj k zařízení."); return }
            val characteristic = connection.getService(UUID.fromString(serviceUuid))
                ?.getCharacteristic(UUID.fromString(characteristicUuid))
                ?: run { onError("Charakteristika už není dostupná."); return }
            if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_READ == 0) {
                onError("Tato charakteristika nepodporuje čtení.")
                return
            }
            if (!connection.readCharacteristic(characteristic)) onError("Android odmítl požadavek na čtení.")
        } catch (_: SecurityException) {
            onError("Android zamítl BLUETOOTH_CONNECT.")
        } catch (e: Exception) {
            onError("Čtení selhalo: ${e.message ?: "neznámá chyba"}")
        }
    }

    fun disconnect() {
        try { gatt?.disconnect() } catch (_: SecurityException) { }
        close()
        onState("Odpojeno")
    }

    fun close() {
        try { gatt?.close() } catch (_: SecurityException) { }
        gatt = null
    }
}
