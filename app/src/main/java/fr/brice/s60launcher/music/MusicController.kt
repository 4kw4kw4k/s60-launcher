package fr.brice.s60launcher.music

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings

data class MusicInfo(
    val title: String,
    val artist: String,
    val album: String,
    val art: Bitmap?,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val packageName: String
)

/** Lecture et contrôle de la session média active (Spotify, YouTube Music, VLC, lecteurs locaux…). */
class MusicController(private val context: Context) {

    private val manager: MediaSessionManager? =
        context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager

    private var controller: MediaController? = null
    private var cachedArtKey: String? = null
    private var cachedArt: Bitmap? = null
    private var accessGrantedCached = false

    fun hasNotificationAccess(): Boolean {
        // Relu à chaque sondage musique : un accès accordé ne se
        // révoque presque jamais, on le met en cache. Un accès refusé
        // est revérifié à chaque fois pour réagir dès l'autorisation.
        if (accessGrantedCached) return true
        val enabled = Settings.Secure.getString(
            context.contentResolver, "enabled_notification_listeners"
        ) ?: return false
        val granted = enabled.split(':').any {
            ComponentName.unflattenFromString(it)?.packageName == context.packageName
        }
        if (granted) accessGrantedCached = true
        return granted
    }

    /** Rafraîchit la session active et retourne les infos, ou null si rien ne joue / pas d'accès. */
    fun refresh(): MusicInfo? {
        if (!hasNotificationAccess()) {
            controller = null
            return null
        }
        val sessions = try {
            manager?.getActiveSessions(
                ComponentName(context, MediaNotificationListener::class.java)
            ) ?: emptyList()
        } catch (_: SecurityException) {
            // Accès révoqué entre-temps : oublier le cache positif
            // pour reproposer l'autorisation.
            accessGrantedCached = false
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        controller = sessions.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: sessions.firstOrNull()

        val c = controller ?: return null
        val md = c.metadata ?: return null
        val state = c.playbackState
        // Métadonnées d'une autre application : bornées avant affichage.
        val title = (md.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: return null).take(200)
        val artist = (md.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: "").take(200)
        val album = (md.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "").take(200)
        val artKey = title + "|" + artist + "|" + album
        val art = if (artKey == cachedArtKey) cachedArt else {
            val raw = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            val shrunk = raw?.let {
                val max = maxOf(it.width, it.height)
                // Affichée en 52 dp (~104 px) : 144 px suffit, moins
                // de RAM qu'en 192 sur 1 Go.
                if (max <= 144) it else {
                    val scale = 144f / max
                    Bitmap.createScaledBitmap(it,
                        (it.width * scale).toInt().coerceAtLeast(1),
                        (it.height * scale).toInt().coerceAtLeast(1), true)
                }
            }
            cachedArtKey = artKey
            cachedArt = shrunk
            shrunk
        }
        val playing = state?.state == PlaybackState.STATE_PLAYING
        var position = state?.position ?: 0L
        if (playing && state != null) {
            val elapsed = (android.os.SystemClock.elapsedRealtime() -
                state.lastPositionUpdateTime).coerceAtLeast(0)
            // Vitesse bornée : une session hostile ou buggée peut
            // annoncer NaN, l'infini ou une valeur démesurée.
            val speed = if (state.playbackSpeed.isFinite()) {
                state.playbackSpeed.coerceIn(0f, 16f)
            } else 0f
            position += (elapsed * speed).toLong()
        }
        val duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
            .coerceIn(0L, 7L * 24 * 3600 * 1000)
        position = position.coerceIn(
            0L, if (duration > 0) duration else 24L * 3600 * 1000
        )
        return MusicInfo(
            title, artist, album, art, playing,
            position, duration, c.packageName
        )
    }

    fun playPause() {
        val c = controller ?: run { refresh(); controller } ?: return
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        try {
            if (playing) c.transportControls.pause() else c.transportControls.play()
        } catch (_: Exception) {
        }
    }

    fun next() {
        val c = controller ?: run { refresh(); controller } ?: return
        try { c.transportControls.skipToNext() } catch (_: Exception) {}
    }

    fun previous() {
        val c = controller ?: run { refresh(); controller } ?: return
        try { c.transportControls.skipToPrevious() } catch (_: Exception) {}
    }

    /** Ouvre l'application du lecteur en cours, si elle expose une activité de session. */
    fun openPlayer(): Boolean {
        val c = controller ?: return false
        val pi = c.sessionActivity
        if (pi != null) {
            return try {
                pi.send()
                true
            } catch (_: Exception) {
                false
            }
        }
        val launch = context.packageManager.getLaunchIntentForPackage(c.packageName)
        return if (launch != null) {
            try {
                launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                true
            } catch (_: Exception) {
                false
            }
        } else false
    }
}
