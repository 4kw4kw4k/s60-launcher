package fr.brice.s60launcher.weather

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.math.roundToInt

data class WeatherNow(val temperatureC: Int, val code: Int)
data class CityResult(val name: String, val detail: String, val latitude: Double, val longitude: Double)

/**
 * Météo via Open-Meteo (https://open-meteo.com) : source libre, sans clé
 * d'API, données sous licence CC BY 4.0. Aucune donnée personnelle n'est
 * envoyée, seulement les coordonnées de la ville choisie.
 */
object Weather {

    fun fetch(context: Context, latitude: Double, longitude: Double): WeatherNow? {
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
        val json = getJson(context, url) ?: return null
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

    fun searchCity(context: Context, query: String): List<CityResult> {
        val cleaned = query.trim().take(80)
        if (cleaned.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(cleaned, "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search" +
            "?name=$encoded&count=5&language=" +
                (if (fr.brice.s60launcher.L.isEnglish()) "en" else "fr") + "&format=json"
        val json = getJson(context, url) ?: return emptyList()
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
        0 -> L.s(R.string.s_ensoleille)
        1 -> L.s(R.string.s_peu_nuageux)
        2 -> L.s(R.string.s_partiellement_nuageux)
        3 -> L.s(R.string.s_couvert)
        45, 48 -> L.s(R.string.s_brouillard)
        51, 53, 55 -> L.s(R.string.s_bruine)
        56, 57 -> L.s(R.string.s_bruine_verglacante)
        61 -> L.s(R.string.s_pluie_faible)
        63 -> L.s(R.string.s_pluie)
        65 -> L.s(R.string.s_forte_pluie)
        66, 67 -> L.s(R.string.s_pluie_verglacante)
        71 -> L.s(R.string.s_neige_faible)
        73 -> L.s(R.string.s_neige)
        75 -> L.s(R.string.s_forte_neige)
        77 -> L.s(R.string.s_grains_de_neige)
        80 -> L.s(R.string.s_averses_faibles)
        81 -> L.s(R.string.s_averses)
        82 -> L.s(R.string.s_fortes_averses)
        85, 86 -> L.s(R.string.s_averses_de_neige)
        95 -> L.s(R.string.s_orage)
        96, 99 -> L.s(R.string.s_orage_et_grele)
        else -> L.s(R.string.s_meteo)
    }

    /** Dernière erreur réseau, pour le diagnostic À propos. */
    @Volatile var lastError: String = ""
        private set

    private fun getJson(context: Context, url: String): JSONObject? {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            if (connection is HttpsURLConnection) {
                // Android 5.0/5.1 : TLS 1.2 présent mais pas toujours
                // activé par défaut, et réserve de certificats trop
                // ancienne pour la chaîne Let's Encrypt actuelle.
                // On force TLS 1.2+ et on ajoute la racine ISRG X1
                // embarquée, sans jamais désactiver la vérification
                // du certificat ni du nom d'hôte.
                tlsSocketFactory(context)?.let {
                    connection.sslSocketFactory = it
                }
            }
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.requestMethod = "GET"
            // Pas de redirection : l'URL Open-Meteo est fixe et en HTTPS.
            connection.instanceFollowRedirects = false
            if (connection.responseCode != 200) {
                lastError = "HTTP " + connection.responseCode
                return null
            }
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
            lastError = ""
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (e: Exception) {
            lastError = e.javaClass.simpleName +
                (e.message?.let { " : " + it.take(120) } ?: "")
            null
        } finally {
            connection?.disconnect()
        }
    }
    private var cachedFactory: SSLSocketFactory? = null

    private fun tlsSocketFactory(context: Context): SSLSocketFactory? {
        cachedFactory?.let { return it }
        return try {
            val trustManagers = mutableListOf<TrustManager>()
            // Gestionnaire par défaut du système.
            val defaultFactory = TrustManagerFactory.getInstance(
                TrustManagerFactory.getDefaultAlgorithm()
            )
            defaultFactory.init(null as KeyStore?)
            trustManagers.addAll(defaultFactory.trustManagers)
            // Racine ISRG X1 embarquée (assets/isrg_root_x1.pem),
            // absente des réserves Android 5 : la chaîne Open-Meteo
            // y aboutit, sans elle la météo échoue en silence.
            try {
                val certFactory = CertificateFactory.getInstance("X.509")
                val root = context.assets.open("isrg_root_x1.pem").use {
                    certFactory.generateCertificate(it)
                }
                val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
                keyStore.load(null, null)
                keyStore.setCertificateEntry("isrg-root-x1", root)
                val bundledFactory = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm()
                )
                bundledFactory.init(keyStore)
                trustManagers.addAll(bundledFactory.trustManagers)
            } catch (_: Exception) {
                // Sans la racine embarquée, le système seul décide.
            }
            val x509 = trustManagers.filterIsInstance<X509TrustManager>()
            val composite = object : X509TrustManager {
                override fun checkClientTrusted(
                    chain: Array<out X509Certificate>?, authType: String?
                ) {
                    var last: Exception? = null
                    for (manager in x509) {
                        try {
                            manager.checkClientTrusted(chain, authType)
                            return
                        } catch (e: Exception) {
                            last = e
                        }
                    }
                    throw last ?: java.security.cert.CertificateException(
                        L.s(R.string.s_aucun_gestionnaire_de_confiance)
                    )
                }

                override fun checkServerTrusted(
                    chain: Array<out X509Certificate>?, authType: String?
                ) {
                    var last: Exception? = null
                    for (manager in x509) {
                        try {
                            manager.checkServerTrusted(chain, authType)
                            return
                        } catch (e: Exception) {
                            last = e
                        }
                    }
                    throw last ?: java.security.cert.CertificateException(
                        L.s(R.string.s_aucun_gestionnaire_de_confiance)
                    )
                }

                override fun getAcceptedIssuers(): Array<X509Certificate> =
                    x509.flatMap { it.acceptedIssuers.toList() }
                        .distinct().toTypedArray()
            }
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, arrayOf<TrustManager>(composite), null)
            val factory = Tls12SocketFactory(sslContext.socketFactory)
            cachedFactory = factory
            factory
        } catch (_: Exception) {
            null
        }
    }

    /** Force TLS 1.2 (et 1.3 si présent) sur chaque socket créé. */
    private class Tls12SocketFactory(
        private val delegate: SSLSocketFactory
    ) : SSLSocketFactory() {

        private fun enable(socket: Socket): Socket {
            if (socket is SSLSocket) {
                val wanted = listOf("TLSv1.3", "TLSv1.2")
                    .filter { it in socket.supportedProtocols }
                if (wanted.isNotEmpty()) {
                    socket.enabledProtocols = wanted.toTypedArray()
                }
            }
            return socket
        }

        override fun getDefaultCipherSuites(): Array<String> =
            delegate.defaultCipherSuites

        override fun getSupportedCipherSuites(): Array<String> =
            delegate.supportedCipherSuites

        override fun createSocket(): Socket = enable(delegate.createSocket())

        override fun createSocket(
            host: String?, port: Int
        ): Socket = enable(delegate.createSocket(host, port))

        override fun createSocket(
            host: String?, port: Int, localHost: InetAddress?, localPort: Int
        ): Socket = enable(
            delegate.createSocket(host, port, localHost, localPort)
        )

        override fun createSocket(
            host: InetAddress?, port: Int
        ): Socket = enable(delegate.createSocket(host, port))

        override fun createSocket(
            address: InetAddress?, port: Int,
            localAddress: InetAddress?, localPort: Int
        ): Socket = enable(
            delegate.createSocket(address, port, localAddress, localPort)
        )

        override fun createSocket(
            socket: Socket?, host: String?, port: Int, autoClose: Boolean
        ): Socket = enable(delegate.createSocket(socket, host, port, autoClose))
    }
}
