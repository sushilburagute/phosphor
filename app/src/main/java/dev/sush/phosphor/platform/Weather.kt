package dev.sush.phosphor.platform

import androidx.core.content.edit

import android.content.Context
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

internal data class City(val name: String, val latitude: Double, val longitude: Double)

/** Only a manually selected city is used. Location is never read from the phone or a shared look. */
internal object Weather {
    private const val HOUR = 3600000L
    private fun prefs(context: Context) = context.getSharedPreferences("weather", Context.MODE_PRIVATE)

    private fun get(address: String): JSONObject {
        val connection = URL(address).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.instanceFollowRedirects = false
            require(connection.responseCode == 200)
            return connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally { connection.disconnect() }
    }

    fun search(name: String): List<City> {
        val query = URLEncoder.encode(name.trim(), "UTF-8")
        val items = get("https://geocoding-api.open-meteo.com/v1/search?count=5&name=$query")
            .optJSONArray("results") ?: return emptyList()
        return List(items.length()) { i ->
            val item = items.getJSONObject(i)
            City(listOf("name", "admin1", "country").map { item.optString(it) }.filter { it.isNotEmpty() }
                .distinct().joinToString(", "), item.getDouble("latitude"), item.getDouble("longitude"))
        }
    }

    fun coordinates(context: Context): Pair<Double, Double>? {
        val raw = prefs(context).getString("coords", null) ?: return null
        val lat = raw.substringAfter("latitude=").substringBefore('&').toDoubleOrNull() ?: return null
        val lon = raw.substringAfter("longitude=").toDoubleOrNull() ?: return null
        return (lat to lon).takeIf { lat in -90.0..90.0 && lon in -180.0..180.0 }
    }

    fun city(context: Context): String? = prefs(context).getString("city", null)
    fun select(context: Context, city: City?) {
        prefs(context).edit {
            clear()
            if (city != null) putString("city", city.name).putString("coords",
                "latitude=" + city.latitude + "&longitude=" + city.longitude)
        }
    }

    fun cached(context: Context): Int? {
        val p = prefs(context)
        return p.getInt("code", -1).takeIf { it >= 0 && System.currentTimeMillis() - p.getLong("at", 0) in 0..6 * HOUR }
    }

    @Synchronized fun refresh(context: Context): Int? {
        val p = prefs(context)
        val coords = p.getString("coords", null) ?: return null
        val now = System.currentTimeMillis()
        if (now - p.getLong("attempt", 0) in 0 until HOUR) return cached(context)
        p.edit { putLong("attempt", now) }
        try {
            val code = get("https://api.open-meteo.com/v1/forecast?$coords&current=weather_code")
                .getJSONObject("current").getInt("weather_code")
            if (p.getString("coords", null) == coords) p.edit { putInt("code", code).putLong("at", now) }
        } catch (_: Exception) { /* Keep a recent reading if the device is offline. */ }
        return cached(context)
    }
}
