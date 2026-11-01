package cz.rabbithollow.aircrack

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class NetworkChangeSummary(
    val firstSeen: List<String>,
    val returned: List<String>,
    val currentlyMissing: List<String>,
    val totalTracked: Int
)

/**
 * Lokální paměť pozorovaných LAN hostů.
 * Klíčem je IP adresa; DHCP může adresu mezi zařízeními znovu přiřadit,
 * proto jde o historii pozorování, nikoli o garantovanou identitu zařízení.
 */
object NetworkHistory {
    private const val PREFS = "network_history"
    private const val KEY_HOSTS = "lan_hosts"
    private const val MAX_HOSTS = 512

    @Synchronized
    fun observe(context: Context, devices: List<DiscoveredDevice>): NetworkChangeSummary {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val stored = runCatching { JSONArray(prefs.getString(KEY_HOSTS, "[]")) }.getOrDefault(JSONArray())
        val records = linkedMapOf<String, JSONObject>()
        for (i in 0 until stored.length()) {
            val item = stored.optJSONObject(i) ?: continue
            val address = item.optString("address")
            if (address.isNotBlank()) records[address] = item
        }

        // Prázdný výsledek není dostatečný důkaz, že všichni dříve známí hosté zmizeli.
        // Může jít o omezení Androidu, firewall nebo dočasnou nedostupnost odpovědí.
        if (devices.isEmpty()) {
            return NetworkChangeSummary(
                firstSeen = emptyList(),
                returned = emptyList(),
                currentlyMissing = records.values
                    .filter { it.optBoolean("missing", false) }
                    .map { it.optString("address") },
                totalTracked = records.size
            )
        }

        val seenBefore = records.keys.toSet()
        val firstSeen = mutableListOf<String>()
        val returned = mutableListOf<String>()
        val currentlySeen = devices.map { it.address }.toSet()

        devices.forEach { device ->
            val previous = records[device.address]
            if (previous == null) {
                firstSeen += device.address
            } else if (previous.optBoolean("missing", false)) {
                returned += device.address
            }
            val first = previous?.optLong("firstSeen", now) ?: now
            records[device.address] = JSONObject()
                .put("address", device.address)
                .put("firstSeen", first)
                .put("lastSeen", now)
                .put("lastPorts", JSONArray(device.openPorts))
                .put("observations", (previous?.optInt("observations", 0) ?: 0) + 1)
                .put("consecutiveMisses", 0)
                .put("missing", false)
        }

        // Jeden neúplný sken není důkaz odpojení. Vyžadujeme dvě po sobě jdoucí pozorování.
        seenBefore.filterNot { it in currentlySeen }.forEach { address ->
            val record = records[address] ?: return@forEach
            val misses = record.optInt("consecutiveMisses", 0) + 1
            record.put("consecutiveMisses", misses)
            record.put("missing", misses >= 2)
            record.put("lastNotObserved", now)
        }

        val ordered = records.values.sortedByDescending { it.optLong("lastSeen", 0L) }.take(MAX_HOSTS)
        val output = JSONArray()
        ordered.forEach(output::put)
        check(prefs.edit().putString(KEY_HOSTS, output.toString()).commit()) {
            "Nepodařilo se uložit lokální historii sítě."
        }

        val missing = ordered.filter { it.optBoolean("missing", false) }.map { it.optString("address") }
        return NetworkChangeSummary(firstSeen, returned, missing, ordered.size)
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_HOSTS).apply()
    }
}
