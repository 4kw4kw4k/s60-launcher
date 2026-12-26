package fr.brice.s60launcher.ui

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.app.Activity
import android.content.Intent

/**
 * Choix d'une image dans la galerie du téléphone.
 *
 * Sur les Keitai, l'application « Fichiers » (DocumentsUI) plante quand on
 * lui demande de choisir une image : on privilégie donc Datafolder
 * (l'explorateur des Keitai japonais), puis toute autre galerie, et on
 * n'ouvre Fichiers qu'en tout dernier recours.
 */
object ImagePicker {

    const val PERMISSION_REQUEST = 77

    fun permissionName(): String =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            android.Manifest.permission.READ_MEDIA_IMAGES
        } else {
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun hasPermission(activity: Activity): Boolean =
        // Avant Android 6, permission accordée à l'installation.
        Compat.hasPermission(activity, permissionName())

    fun requestPermission(activity: Activity) {
        Compat.requestPermission(activity, permissionName(), PERMISSION_REQUEST)
    }

    @Suppress("DEPRECATION")
    fun launch(activity: Activity, requestCode: Int): Boolean {
        val packages = candidatePackages(activity)
        for (pkg in packages) {
            for (intent in pickIntents()) {
                try {
                    activity.startActivityForResult(intent.setPackage(pkg), requestCode)
                    return true
                } catch (_: Exception) {
                    // Combinaison suivante.
                }
            }
        }
        // Dernier recours : intention générique, le système choisira.
        for (intent in pickIntents()) {
            try {
                activity.startActivityForResult(intent, requestCode)
                return true
            } catch (_: Exception) {
                // Voie suivante.
            }
        }
        return false
    }

    private fun pickIntents(): List<Intent> = listOf(
        Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        },
        Intent(
            Intent.ACTION_PICK,
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        ).apply { type = "image/*" },
        Intent(Intent.ACTION_PICK).apply { type = "image/*" },
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
    ).onEach { intent ->
        // Le sélecteur est demandé par l'utilisateur : il ne doit pas
        // être traité comme un départ vers Home par onUserLeaveHint().
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NO_USER_ACTION or
                Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
    }

    private fun candidatePackages(activity: Activity): List<String> {
        val pm = activity.packageManager
        val result = mutableListOf<String>()

        // 1. Datafolder, repéré par son nom d'application.
        try {
            val launcherIntent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
            for (ri in pm.queryIntentActivities(launcherIntent, 0)) {
                val label = ri.loadLabel(pm).toString()
                    .lowercase().replace(" ", "").replace("_", "").replace("-", "")
                if (label.contains("datafolder") || label.contains("データフォルダ")) {
                    result.add(ri.activityInfo.packageName)
                }
            }
        } catch (_: Exception) {
        }

        // 2. Galeries capables de choisir une image, hors Fichiers.
        for (intent in pickIntents()) {
            try {
                for (ri in pm.queryIntentActivities(intent, 0)) {
                    val pkg = ri.activityInfo.packageName
                    if (!isFilesApp(pkg) && pkg != activity.packageName &&
                        pkg !in result
                    ) {
                        result.add(pkg)
                    }
                }
            } catch (_: Exception) {
            }
        }
        return result
    }

    private fun isFilesApp(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        return pkg.contains("documentsui") ||
            pkg == "com.android.files" ||
            pkg.endsWith(".files") ||
            pkg.contains("filemanager") && pkg.startsWith("com.android")
    }
}

/**
 * Import de l'image choisie, tolérant aux bizarreries des galeries Keitai :
 * URI sans permission accordée, chemin de fichier brut, URI MediaStore…
 * Retourne null en cas de succès, sinon un motif d'échec affichable.
 */
object ImageImport {

    fun extractUri(data: Intent?): android.net.Uri? {
        if (data == null) return null
        data.data?.let { return it }
        try {
            val clip = data.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    val item = clip.getItemAt(i) ?: continue
                    item.uri?.let { return it }
                    item.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { return android.net.Uri.parse(it) }
                }
            }
        } catch (_: Exception) {
        }
        // Variantes rencontrées chez les galeries constructeur : URI ou
        // chemin brut dans les extras, sous des clés non standard.
        try {
            val extras = data.extras
            if (extras != null) {
                for (key in extras.keySet()) {
                    @Suppress("DEPRECATION")
                    when (val value = extras.get(key)) {
                        is android.net.Uri -> return value
                        is String -> {
                            val text = value.trim()
                            if (text.startsWith("content://") ||
                                text.startsWith("file://") ||
                                text.startsWith("/")
                            ) return android.net.Uri.parse(text)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        data.dataString?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { return android.net.Uri.parse(it) }
        return null
    }

    fun copyToFile(
        context: android.content.Context,
        uri: android.net.Uri,
        dest: java.io.File,
        maxBytes: Long
    ): String? {
        // Copie vers un temporaire : un import raté ne doit pas détruire
        // le fond ou l'icône précédent.
        val tmp = java.io.File(dest.parentFile, dest.name + ".tmp")
        var lastError: Exception? = null
        for (open in openStrategies(context, uri)) {
            try {
                val input = open() ?: continue
                val ok = input.use { stream ->
                    tmp.outputStream().use { output ->
                        copyCapped(stream, output, maxBytes)
                    }
                }
                if (!ok) {
                    tmp.delete()
                    return L.s(R.string.s_image_trop_volumineuse_32_mio_maximum)
                }
                if (tmp.length() == 0L) {
                    lastError = java.io.IOException(L.s(R.string.s_fichier_vide))
                    continue
                }
                val bounds = android.graphics.BitmapFactory.Options()
                    .apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(tmp.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    // La première voie a pu livrer autre chose que
                    // l'image (vignette, page d'erreur…) : essayer les
                    // autres voies avant d'abandonner.
                    lastError = java.io.IOException(L.s(R.string.s_format_d_image_non_reconnu))
                    tmp.delete()
                    continue
                }
                if (bounds.outWidth > 65535 || bounds.outHeight > 65535) {
                    tmp.delete()
                    return L.s(R.string.s_image_trop_grande)
                }
                // Décodage réel en miniature : un en-tête valide mais
                // des données tronquées ne doivent pas remplacer le
                // fond précédent par un fond illisible.
                var sample = 1
                while (bounds.outWidth / sample > 256 ||
                    bounds.outHeight / sample > 256
                ) sample *= 2
                val probe = android.graphics.BitmapFactory.decodeFile(
                    tmp.absolutePath,
                    android.graphics.BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig =
                            android.graphics.Bitmap.Config.RGB_565
                    }
                )
                if (probe == null) {
                    lastError = java.io.IOException(L.s(R.string.s_image_illisible_ou_tronquee))
                    tmp.delete()
                    continue
                }
                probe.recycle()
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
                // Horodatage explicite : la clé de cache du fond change
                // à coup sûr, même à taille identique.
                dest.setLastModified(System.currentTimeMillis())
                return null
            } catch (e: Exception) {
                lastError = e
            }
        }
        tmp.delete()
        return lastError?.message ?: lastError?.javaClass?.simpleName
            ?: L.s(R.string.s_lecture_impossible)
    }

    private fun openStrategies(
        context: android.content.Context,
        uri: android.net.Uri
    ): List<() -> java.io.InputStream?> {
        val resolver = context.contentResolver
        return listOf(
            {
                try {
                    resolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }
                resolver.openInputStream(uri)
            },
            {
                resolver.openFileDescriptor(uri, "r")?.let { pfd ->
                    java.io.FileInputStream(pfd.fileDescriptor)
                }
            },
            {
                // URI file:// ou chemin brut renvoyé par la galerie,
                // limité au stockage externe : une galerie malveillante
                // ne doit pas faire lire les fichiers privés du launcher
                // (ou du système) en renvoyant un chemin arbitraire.
                val path = if (uri.scheme == "file") uri.path else uri.toString()
                externalFile(context, path)?.let { java.io.FileInputStream(it) }
            },
            {
                // Colonne DATA (chemin réel) via le fournisseur de contenu
                var path: String? = null
                try {
                    resolver.query(
                        uri, arrayOf(android.provider.MediaStore.MediaColumns.DATA),
                        null, null, null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val index = cursor.getColumnIndex(
                                android.provider.MediaStore.MediaColumns.DATA
                            )
                            if (index >= 0) path = cursor.getString(index)
                        }
                    }
                } catch (_: Exception) {
                }
                externalFile(context, path)?.let { java.io.FileInputStream(it) }
            }
        )
    }

    /** Fichier du stockage externe (interne ou carte SD), ou null si le
     *  chemin canonique sort de ces racines. */
    private fun externalFile(
        context: android.content.Context,
        path: String?
    ): java.io.File? {
        if (path.isNullOrEmpty()) return null
        return try {
            val file = java.io.File(path).canonicalFile
            if (!file.isFile) return null
            val roots = mutableListOf<java.io.File>()
            android.os.Environment.getExternalStorageDirectory()
                ?.canonicalFile?.let { roots.add(it) }
            context.getExternalFilesDirs(null).filterNotNull().forEach { dir ->
                val root = dir.absolutePath.substringBefore("/Android/")
                if (root.isNotEmpty()) roots.add(java.io.File(root).canonicalFile)
            }
            val allowed = roots.any { root ->
                file.path == root.path ||
                    file.path.startsWith(root.path + java.io.File.separator)
            }
            if (allowed) file else null
        } catch (_: Exception) {
            null
        }
    }

    private fun copyCapped(
        input: java.io.InputStream,
        output: java.io.OutputStream,
        maxBytes: Long
    ): Boolean {
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return true
            total += read
            if (total > maxBytes) return false
            output.write(buffer, 0, read)
        }
    }
}
