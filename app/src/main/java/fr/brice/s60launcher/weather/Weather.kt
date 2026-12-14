package fr.brice.s60launcher.weather

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

data class WeatherNow(val temperatureC: Int, val code: Int)
data class CityResult(val name: String, val detail: String, val latitude: Double, val longitude: Double)

/**
 * Météo via Open-Meteo (https://open-meteo.com) : source libre, sans clé
 * d'API, données sous licence CC BY 4.0. Aucune donnée personnelle n'est
 * envoyée, seulement les coordonnées de la ville choisie.
 */
object Weather {

    fun fetch(latitude: Double, longitude: Double): WeatherNow? {
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0
        ) return null
        // Coordonnées arrondies à ~1 km : suffisant pour la météo et
        // moins précis que la position exacte de l'utilisateur.
        val lat = String.format(java.util.Locale.US, "%.2f", latitude)
        val lon = String.format(java.util.Locale.US, "%.2f", longitude)
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code&timezone=auto"
        val json = getJson(url) ?: return null
        return try {
            val current = json.getJSONObject("current")
            val temperature = current.getDouble("temperature_2m")
            val code = current.getInt("weather_code")
            if (!temperature.isFinite() || temperature !in -100.0..70.0 ||
                code !in 0..99
            ) return null
            WeatherNow(temperature.roundToInt(), code)
        } catch (_: Exception) {
            null
        }
    }

    fun searchCity(query: String): List<CityResult> {
        val cleaned = query.trim().take(80)
        if (cleaned.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(cleaned, "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search" +
            "?name=$encoded&count=5&language=fr&format=json"
        val json = getJson(url) ?: return emptyList()
        return try {
            val results = json.optJSONArray("results") ?: return emptyList()
            (0 until results.length()).mapNotNull { i ->
                val item = results.optJSONObject(i) ?: return@mapNotNull null
                val name = item.optString("name").take(80)
                if (name.isEmpty()) return@mapNotNull null
                val detail = listOf(
                    item.optString("admin1"), item.optString("country")
                ).filter { it.isNotEmpty() }.joinToString(", ").take(120)
                val lat = item.getDouble("latitude")
                val lon = item.getDouble("longitude")
                if (!lat.isFinite() || !lon.isFinite() ||
                    lat !in -90.0..90.0 || lon !in -180.0..180.0
                ) return@mapNotNull null
                CityResult(name, detail, lat, lon)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Libellé français des codes météo WMO renvoyés par Open-Meteo. */
    fun label(code: Int): String = when (code) {
        0 -> "Ensoleillé"
        1 -> "Peu nuageux"
        2 -> "Partiellement nuageux"
        3 -> "Couvert"
        45, 48 -> "Brouillard"
        51, 53, 55 -> "Bruine"
        56, 57 -> "Bruine verglaçante"
        61 -> "Pluie faible"
        63 -> "Pluie"
        65 -> "Forte pluie"
        66, 67 -> "Pluie verglaçante"
        71 -> "Neige faible"
        73 -> "Neige"
        75 -> "Forte neige"
        77 -> "Grains de neige"
        80 -> "Averses faibles"
        81 -> "Averses"
        82 -> "Fortes averses"
        85, 86 -> "Averses de neige"
        95 -> "Orage"
        96, 99 -> "Orage et grêle"
        else -> "Météo"
    }

    private fun getJson(url: String): JSONObject? {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.requestMethod = "GET"
            // Pas de redirection : l'URL Open-Meteo est fixe et en HTTPS.
            connection.instanceFollowRedirects = false
            if (connection.responseCode != 200) return null
            // Réponse bornée : un serveur compromis ou un portail captif
            // ne doit pas pouvoir épuiser la RAM du Keitai.
            val bytes = connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > 262144) return null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
