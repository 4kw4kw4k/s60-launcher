package fr.brice.s60launcher.prefs

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Export/import des réglages dans un fichier JSON choisi par
 * l'utilisateur (Storage Access Framework).
 *
 * But principal : survivre au changement de clé de signature entre
 * les builds de test et la version publique. Android refuse alors
 * l'installation par-dessus ; l'utilisateur exporte depuis l'ancien
 * build, désinstalle, installe le nouveau, puis importe.
 *
 * Le fichier contient les préférences connues (liste blanche typée),
 * le fond d'écran image et les icônes personnalisées en base64.
 * Les données transitoires (météo en cache, diagnostics, permission
 * déjà demandée) ne sont pas exportées. Aucun secret n'est stocké
 * dans les préférences du launcher.
 */
object SettingsBackup {

    const val FILE_NAME = "S60-Launcher-settings.json"

    private const val FORMAT = "s60-launcher-settings"
    private const val FORMAT_VERSION = 1
    private const val PREFS_NAME = "s60_launcher"

    private const val MAX_IMPORT_BYTES = 48L * 1024 * 1024
    private const val MAX_WALLPAPER_BYTES = 32L * 1024 * 1024
    private const val MAX_ICON_BYTES = 4L * 1024 * 1024
    private const val MAX_ICONS_TOTAL_BYTES = 16L * 1024 * 1024
    private const val MAX_ICON_COUNT = 200
    private const val MAX_STRING_CHARS = 1024 * 1024

    private val STRING_KEYS = setOf(
        "language", "mascotKind", "weatherCity", "leftAction",
        "rightAction", "wallpaperMode", "wallpaperFit", "iconPack",
        "customIcons", "packIconChoices", "folders", "folderMap",
        "favorites", "appOrder", "toggleShortcuts"
    )
    private val BOOLEAN_KEYS = setOf(
        "clock24", "clockAnalog", "showDate", "showMascot",
        "showMusic", "showGauges", "showToggles",
        "togglesAboveMusic", "showWeather", "numericShortcuts"
    )
    private val INT_KEYS = setOf(
        "clockStyle", "brightness", "themeStyle", "columns",
        "iconSize", "textSize", "textSizeManualPercent",
        "dayNightMode", "nightStartMinutes", "dayStartMinutes",
        "homeCalendar", "leftKeyCode", "leftScanCode",
        "rightKeyCode", "rightScanCode", "wallpaperColor"
    )
    private val FLOAT_KEYS = setOf("weatherLatitude", "weatherLongitude")

    /** Sauvegarde lue et validée, prête à appliquer après confirmation. */
    class Backup internal constructor(
        internal val preferences: JSONObject,
        internal val wallpaper: ByteArray?,
        internal val customIcons: Map<String, ByteArray>,
        val preferenceCount: Int,
        val fileCount: Int
    )

    fun export(context: Context, output: OutputStream) {
        val sp = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val all = sp.all
        val preferences = JSONObject()
        for ((key, value) in all) {
            val entry = when {
                key in STRING_KEYS && value is String ->
                    JSONObject().put("type", "string").put("value", value)
                key in BOOLEAN_KEYS && value is Boolean ->
                    JSONObject().put("type", "boolean").put("value", value)
                key in INT_KEYS && value is Int ->
                    JSONObject().put("type", "int").put("value", value)
                key in FLOAT_KEYS && value is Float && value.isFinite() ->
                    JSONObject().put("type", "float")
                        .put("value", value.toDouble())
                else -> null
            }
            if (entry != null) preferences.put(key, entry)
        }

        val versionName = try {
            @Suppress("DEPRECATION")
            context.packageManager
                .getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (_: Exception) {
            ""
        }
        val header = JSONObject()
            .put("format", FORMAT)
            .put("formatVersion", FORMAT_VERSION)
            .put("appVersion", versionName)
            .put("exportedAtMillis", System.currentTimeMillis())
            .put("preferences", preferences)

        // Écriture en flux : le fond d'écran peut peser plusieurs Mio,
        // on ne construit jamais le JSON complet en mémoire.
        val writer = output.bufferedWriter(Charsets.UTF_8)
        val headerText = header.toString()
        writer.write(headerText, 0, headerText.length - 1) // sans le } final
        writer.write(",\"files\":{")
        var first = true

        val wallpaper = File(context.filesDir, "wallpaper.img")
        if (wallpaper.isFile && wallpaper.length() in 1..MAX_WALLPAPER_BYTES) {
            writer.write("\"wallpaper\":{\"name\":\"wallpaper.img\",\"base64\":\"")
            writer.flush()
            writeBase64(wallpaper, output)
            writer.write("\"}")
            first = false
        }

        val iconsDir = File(context.filesDir, "custom_icons")
        val iconFiles = iconsDir.listFiles()
            ?.filter { it.isFile && it.length() in 1..MAX_ICON_BYTES }
            ?.sortedBy { it.name }
            ?.take(MAX_ICON_COUNT)
            .orEmpty()
        var iconsTotal = 0L
        val keptIcons = iconFiles.filter {
            iconsTotal += it.length()
            iconsTotal <= MAX_ICONS_TOTAL_BYTES
        }
        if (keptIcons.isNotEmpty()) {
            if (!first) writer.write(",")
            writer.write("\"customIcons\":{")
            keptIcons.forEachIndexed { index, file ->
                if (index > 0) writer.write(",")
                writer.write(JSONObject.quote(file.name))
                writer.write(":\"")
                writer.flush()
                writeBase64(file, output)
                writer.write("\"")
            }
            writer.write("}")
        }
        writer.write("}}")
        writer.flush()
    }

    private fun writeBase64(file: File, output: OutputStream) {
        // Blocs multiples de 3 octets : le base64 de chaque bloc se
        // concatène sans bourrage intermédiaire.
        val buffer = ByteArray(3 * 16384)
        file.inputStream().use { input ->
            while (true) {
                var filled = 0
                while (filled < buffer.size) {
                    val read = input.read(buffer, filled, buffer.size - filled)
                    if (read < 0) break
                    filled += read
                }
                if (filled == 0) break
                val encoded = Base64.encode(buffer, 0, filled, Base64.NO_WRAP)
                output.write(encoded)
                if (filled < buffer.size) break
            }
        }
        output.flush()
    }

    /** Lit et valide entièrement le fichier, sans rien appliquer. */
    fun read(input: InputStream): Backup {
        val bytes = readCapped(input, MAX_IMPORT_BYTES)
            ?: throw IOException("file too large")
        val root = JSONObject(String(bytes, Charsets.UTF_8))
        if (root.optString("format") != FORMAT) {
            throw IOException("unknown format")
        }
        val formatVersion = root.optInt("formatVersion", -1)
        if (formatVersion !in 1..FORMAT_VERSION) {
            throw IOException("unsupported format version")
        }
        val preferences = root.optJSONObject("preferences")
            ?: throw IOException("missing preferences")
        validatePreferences(preferences)

        val files = root.optJSONObject("files") ?: JSONObject()
        var wallpaper: ByteArray? = null
        files.optJSONObject("wallpaper")?.let { entry ->
            wallpaper = decodeImage(
                entry.optString("base64"), MAX_WALLPAPER_BYTES
            )
        }
        val customIcons = mutableMapOf<String, ByteArray>()
        files.optJSONObject("customIcons")?.let { icons ->
            if (icons.length() > MAX_ICON_COUNT) {
                throw IOException("too many icons")
            }
            var total = 0L
            val names = icons.keys()
            while (names.hasNext()) {
                val rawName = names.next()
                val name = safeFileName(rawName)
                    ?: throw IOException("invalid icon name")
                val data = decodeImage(
                    icons.optString(rawName), MAX_ICON_BYTES
                )
                total += data.size
                if (total > MAX_ICONS_TOTAL_BYTES) {
                    throw IOException("icons too large")
                }
                customIcons[name] = data
            }
        }
        return Backup(
            preferences = preferences,
            wallpaper = wallpaper,
            customIcons = customIcons,
            preferenceCount = preferences.length(),
            fileCount = (if (wallpaper != null) 1 else 0) + customIcons.size
        )
    }

    /**
     * Applique une sauvegarde validée. Les fichiers sont d'abord
     * préparés dans un dossier temporaire du même volume, puis les
     * préférences sont remplacées en une transaction commit(), puis
     * les fichiers sont mis en place par renommage.
     */
    fun apply(context: Context, backup: Backup) {
        val filesDir = context.filesDir
        val staging = File(filesDir, "backup_import_tmp")
        deleteRecursively(staging)
        if (!staging.mkdirs()) throw IOException("cannot stage import")
        try {
            backup.wallpaper?.let {
                File(staging, "wallpaper.img").writeBytes(it)
            }
            if (backup.customIcons.isNotEmpty()) {
                val iconsStaging = File(staging, "custom_icons")
                if (!iconsStaging.mkdirs()) {
                    throw IOException("cannot stage icons")
                }
                for ((name, data) in backup.customIcons) {
                    File(iconsStaging, name).writeBytes(data)
                }
            }

            val sp = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val editor = sp.edit().clear()
            val keys = backup.preferences.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val entry = backup.preferences.getJSONObject(key)
                when (entry.getString("type")) {
                    "string" -> editor.putString(key, entry.getString("value"))
                    "boolean" -> editor.putBoolean(key, entry.getBoolean("value"))
                    "int" -> editor.putInt(key, entry.getInt("value"))
                    "float" -> editor.putFloat(
                        key, entry.getDouble("value").toFloat()
                    )
                }
            }
            if (!editor.commit()) throw IOException("cannot write preferences")

            val wallpaperDest = File(filesDir, "wallpaper.img")
            val stagedWallpaper = File(staging, "wallpaper.img")
            if (stagedWallpaper.isFile) {
                replaceFile(stagedWallpaper, wallpaperDest)
            } else {
                wallpaperDest.delete()
            }

            val iconsDest = File(filesDir, "custom_icons")
            deleteRecursively(iconsDest)
            val stagedIcons = File(staging, "custom_icons")
            if (stagedIcons.isDirectory) {
                if (!stagedIcons.renameTo(iconsDest)) {
                    if (!iconsDest.mkdirs()) {
                        throw IOException("cannot restore icons")
                    }
                    stagedIcons.listFiles()?.forEach { file ->
                        file.copyTo(File(iconsDest, file.name), overwrite = true)
                    }
                }
            }
        } finally {
            deleteRecursively(staging)
        }
    }

    private fun validatePreferences(preferences: JSONObject) {
        if (preferences.length() > 100) {
            throw IOException("too many preferences")
        }
        val keys = preferences.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = preferences.optJSONObject(key)
                ?: throw IOException("invalid preference $key")
            val type = entry.optString("type")
            val valid = when (type) {
                "string" -> key in STRING_KEYS && entry.opt("value") is String
                "boolean" -> key in BOOLEAN_KEYS && entry.opt("value") is Boolean
                "int" -> key in INT_KEYS && entry.opt("value") is Number
                "float" -> key in FLOAT_KEYS && entry.opt("value") is Number
                else -> false
            }
            if (!valid) throw IOException("invalid preference $key")
            if (type == "string") {
                val value = entry.getString("value")
                if (value.length > MAX_STRING_CHARS) {
                    throw IOException("preference too large $key")
                }
                validateStringValue(key, value)
            }
            if (type == "float") {
                val value = entry.getDouble("value")
                if (!value.isFinite()) throw IOException("invalid number $key")
            }
        }
    }

    private fun validateStringValue(key: String, value: String) {
        when (key) {
            "language" -> if (value !in setOf("system", "fr", "en", "ja")) {
                throw IOException("invalid language")
            }
            "mascotKind" -> if (value !in Prefs.MASCOT_KINDS) {
                throw IOException("invalid mascot")
            }
            "wallpaperMode" -> if (
                value !in setOf("retro", "solid", "image", "system")
            ) throw IOException("invalid wallpaper mode")
            "wallpaperFit" -> if (value !in setOf("fill", "fit", "center")) {
                throw IOException("invalid wallpaper fit")
            }
            "favorites", "appOrder", "folders" -> JSONArray(value)
            "customIcons", "packIconChoices", "folderMap" -> JSONObject(value)
        }
    }

    private fun decodeImage(base64: String, maxBytes: Long): ByteArray {
        if (base64.isEmpty() || base64.length > (maxBytes * 4 / 3 + 8)) {
            throw IOException("invalid image size")
        }
        val data = try {
            Base64.decode(base64, Base64.DEFAULT)
        } catch (e: IllegalArgumentException) {
            throw IOException("invalid base64", e)
        }
        if (data.isEmpty() || data.size > maxBytes) {
            throw IOException("invalid image size")
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth !in 1..65535 || bounds.outHeight !in 1..65535) {
            throw IOException("unreadable image")
        }
        return data
    }

    private fun safeFileName(raw: String): String? {
        val name = File(raw).name
        if (name.isEmpty() || name == "." || name == "..") return null
        if (name.length > 128) return null
        if (name.any { it == '/' || it == '\\' || it.code < 32 }) return null
        return name
    }

    private fun readCapped(input: InputStream, maxBytes: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun replaceFile(source: File, dest: File) {
        if (dest.exists() && !dest.delete()) {
            throw IOException("cannot replace ${dest.name}")
        }
        if (!source.renameTo(dest)) {
            source.copyTo(dest, overwrite = true)
            source.delete()
        }
        dest.setLastModified(System.currentTimeMillis())
    }

    private fun deleteRecursively(file: File) {
        if (file.isDirectory) {
            file.listFiles()?.forEach { deleteRecursively(it) }
        }
        file.delete()
    }
}
