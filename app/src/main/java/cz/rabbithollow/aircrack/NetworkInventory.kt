package cz.rabbithollow.aircrack

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class InventoryMetadata(
    val alias: String = "",
    val favorite: Boolean = false,
    val notes: String = ""
)

object NetworkInventory {
    private const val PREFS = "network_inventory"
    private const val KEY_ITEMS = "items"

    @Synchronized
    fun get(context: Context, address: String): InventoryMetadata {
        val json = read(context).optJSONObject(address) ?: return InventoryMetadata()
        return InventoryMetadata(
            alias = json.optString("alias"),
            favorite = json.optBoolean("favorite", false),
            notes = json.optString("notes")
        )
    }

    @Synchronized
    fun update(context: Context, address: String, metadata: InventoryMetadata) {
        require(address.isNotBlank())
        val items = read(context)
        if (metadata.alias.isBlank() && !metadata.favorite && metadata.notes.isBlank()) {
            items.remove(address)
        } else {
            items.put(address, JSONObject()
                .put("alias", metadata.alias.take(80))
                .put("favorite", metadata.favorite)
                .put("notes", metadata.notes.take(500)))
        }
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ITEMS, items.toString()).commit()) {
            "Nepodařilo se uložit inventář zařízení."
        }
    }

    @Synchronized
    fun all(context: Context): Map<String, InventoryMetadata> {
        val items = read(context)
        return buildMap {
            val keys = items.keys()
            while (keys.hasNext()) {
                val address = keys.next()
                val item = items.optJSONObject(address) ?: continue
                put(address, InventoryMetadata(
                    item.optString("alias"),
                    item.optBoolean("favorite", false),
                    item.optString("notes")
                ))
            }
        }
    }

    private fun read(context: Context): JSONObject = runCatching {
        JSONObject(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ITEMS, "{}") ?: "{}")
    }.getOrDefault(JSONObject())
}

object NetworkExport {
    fun json(context: Context, devices: List<DiscoveredDevice>, subnet: String): String {
        val root = JSONObject()
            .put("schema", "rabbithollow-network-inventory/v1")
            .put("exportedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT).format(Date()))
            .put("subnet", subnet)
        val array = JSONArray()
        devices.forEach { device ->
            array.put(JSONObject()
                .put("address", device.address)
                .put("hostname", device.hostname ?: JSONObject.NULL)
                .put("reverseDns", device.reverseHostname ?: JSONObject.NULL)
                .put("netbiosName", device.netbiosName ?: JSONObject.NULL)
                .put("advertisedName", device.advertisedName ?: JSONObject.NULL)
                .put("category", DeviceClassifier.classify(device.hostname ?: device.reverseHostname ?: device.advertisedName, device.openPorts, device.serviceTypes).category)
                .put("openTcpPorts", JSONArray(device.openPorts))
                .put("serviceHints", JSONArray(device.serviceHints))
                .put("serviceTypes", JSONArray(device.serviceTypes))
                .put("discoverySources", JSONArray(device.discoverySources))
                .put("connectLatencyMs", device.connectLatencyMs ?: JSONObject.NULL)
                .put("probeDurationMs", device.latencyMs ?: JSONObject.NULL)
                .put("tcpRejected", device.tcpRejected)
                .put("inventory", JSONObject()
                    .put("alias", NetworkInventory.get(context, device.address).alias)
                    .put("favorite", NetworkInventory.get(context, device.address).favorite)
                    .put("notes", NetworkInventory.get(context, device.address).notes)))
        }
        root.put("devices", array)
        return root.toString(2)
    }

    fun csv(context: Context, devices: List<DiscoveredDevice>): String = buildString {
        appendLine("ip,hostname,reverse_dns,netbios_name,advertised_name,category,open_tcp_ports,service_types,sources,connect_latency_ms,probe_duration_ms,tcp_rejected,alias,favorite,notes")
        devices.forEach { d ->
            val category = DeviceClassifier.classify(d.hostname ?: d.reverseHostname ?: d.advertisedName, d.openPorts, d.serviceTypes).category
            val values = listOf(
                d.address, d.hostname.orEmpty(), d.reverseHostname.orEmpty(), d.netbiosName.orEmpty(),
                d.advertisedName.orEmpty(), category, d.openPorts.joinToString(";"),
                d.serviceTypes.joinToString(";"), d.discoverySources.joinToString(";"),
                d.connectLatencyMs?.toString().orEmpty(), d.latencyMs?.toString().orEmpty(), d.tcpRejected.toString(),
                NetworkInventory.get(context, d.address).alias,
                NetworkInventory.get(context, d.address).favorite.toString(),
                NetworkInventory.get(context, d.address).notes
            )
            appendLine(values.joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" })
        }
    }
}
