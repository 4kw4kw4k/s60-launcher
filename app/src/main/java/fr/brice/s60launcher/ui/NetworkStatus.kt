package fr.brice.s60launcher.ui

import fr.brice.s60launcher.L
import fr.brice.s60launcher.R

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.ServiceState
import android.telephony.SubscriptionManager
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager

/**
 * Opérateur et type de réseau mobile (4G, 3G, EDGE…) pour la barre
 * d'état, avec replis en cascade et diagnostic pour l'écran À propos.
 *
 * Pourquoi une cascade : sur l'A207SH (Android 10), le nom de
 * l'opérateur s'affichait sans le signe 4G. Trois causes possibles,
 * toutes traitées ici :
 * 1. Sans READ_PHONE_STATE, getDataNetworkType() renvoie
 *    NETWORK_TYPE_UNKNOWN (0) sans lever d'exception, alors que le nom
 *    d'opérateur reste lisible : l'écran semblait « presque bon ».
 * 2. getDataNetworkType() ne décrit que la connexion de données : data
 *    mobile coupée ou Wi-Fi actif, il peut valoir UNKNOWN alors que le
 *    téléphone est bien enregistré en LTE. getVoiceNetworkType() et
 *    getNetworkType() donnent alors le type d'enregistrement.
 * 3. Le libellé unique « Opérateur · 4G » était tronqué par la fin
 *    (ellipsize END) dans son slot de 105 dp : c'est le type réseau,
 *    en fin de chaîne, qui disparaissait. L'accueil réserve désormais
 *    un slot fixe au type, seul le nom d'opérateur peut être tronqué.
 *
 * TelephonyDisplayInfo et NetworkRegistrationInfo n'existent qu'à
 * partir d'Android 11 (API 30) : sur Android 10 ils sont indisponibles
 * et le diagnostic le dit, les replis ci-dessus couvrent l'appareil.
 */
object NetworkStatus {

    data class Status(
        val bars: Int,
        val carrier: String,
        val typeLabel: String,
        val source: String,
        // Mode de connexion complet pour l'écran Notifications :
        // « Wi-Fi · 4G » quand le Wi-Fi est actif mais que le mobile
        // reste enregistré en 4G, « 4G » en data mobile, etc.
        // L'accueil garde typeLabel, inchangé.
        val connectionLabel: String = ""
    )

    // Dernier type vu via PhoneStateListener (accueil au premier plan).
    @Volatile private var listenerRawType: Int = TelephonyManager.NETWORK_TYPE_UNKNOWN
    @Volatile private var listenerDisplayLabel: String = ""
    @Volatile private var listenerDisplayRaw: String = ""

    fun noteListenerDataType(raw: Int) {
        if (raw != TelephonyManager.NETWORK_TYPE_UNKNOWN) listenerRawType = raw
    }

    fun noteDisplayInfo(label: String, raw: String) {
        listenerDisplayLabel = label
        listenerDisplayRaw = raw
    }

    fun hasPhonePermission(context: Context): Boolean =
        // Avant Android 6, accordée à l'installation.
        Compat.hasPermission(
            context, android.Manifest.permission.READ_PHONE_STATE
        )

    /** Lecture complète pour la barre d'état (appelée au plus 1 fois/30 s). */
    fun read(context: Context): Status {
        val tm = Compat.service<TelephonyManager>(
            context, Context.TELEPHONY_SERVICE
        )
        val carrier = carrierName(context, tm)
        val (typeLabel, source) = mobileType(context, tm)

        var bars = 0
        var transportLabel = ""
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
                as? ConnectivityManager
            // getActiveNetwork() date de l'API 23 ; avant,
            // activeNetworkInfo (déprécié mais présent partout).
            if (Build.VERSION.SDK_INT >= 23) {
                val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
                when {
                    caps == null -> transportLabel = ""
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                        bars = 4; transportLabel = "Wi-Fi"
                    }
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                        bars = 3; transportLabel = "Mobile"
                    }
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> {
                        bars = 4; transportLabel = "LAN"
                    }
                    else -> bars = 2
                }
            } else {
                @Suppress("DEPRECATION")
                val info = cm?.activeNetworkInfo
                when {
                    info == null || !info.isConnected -> transportLabel = ""
                    info.type == ConnectivityManager.TYPE_WIFI -> {
                        bars = 4; transportLabel = "Wi-Fi"
                    }
                    info.type == ConnectivityManager.TYPE_MOBILE -> {
                        bars = 3; transportLabel = "Mobile"
                    }
                    info.type == ConnectivityManager.TYPE_ETHERNET -> {
                        bars = 4; transportLabel = "LAN"
                    }
                    else -> bars = 2
                }
            }
        } catch (_: Exception) {
            bars = 3
        }
        // Aucune connexion de données active mais téléphone enregistré
        // (data coupée, Wi-Fi éteint) : afficher les barres plutôt que
        // le X rouge à côté d'un « 4G » bien réel.
        val registered = inService(tm)
        if (bars == 0 && typeLabel.isNotEmpty() && registered) bars = 3
        val label = when {
            typeLabel.isNotEmpty() -> typeLabel
            transportLabel.isNotEmpty() -> transportLabel
            carrier.isNotEmpty() -> ""
            else -> L.s(R.string.s_hors_ligne)
        }
        // Mode de connexion pour Notifications : le transport actif
        // d'abord (Wi-Fi/LAN), avec le type mobile en complément quand
        // il est connu ; en data mobile, le type seul suffit.
        val connectionLabel = when {
            transportLabel == "Wi-Fi" || transportLabel == "LAN" ->
                if (typeLabel.isNotEmpty()) "$transportLabel · $typeLabel"
                else transportLabel
            transportLabel == "Mobile" ->
                typeLabel.ifEmpty { "Mobile" }
            typeLabel.isNotEmpty() -> typeLabel
            registered -> "Mobile"
            else -> L.s(R.string.s_hors_ligne)
        }
        return Status(bars, carrier, label, source, connectionLabel)
    }

    private fun inService(tm: TelephonyManager?): Boolean = try {
        if (Build.VERSION.SDK_INT >= 26) {
            @Suppress("MissingPermission")
            tm?.serviceState?.state == ServiceState.STATE_IN_SERVICE
        } else {
            // getServiceState() date de l'API 26 : SIM prête suffit
            // comme indice d'enregistrement sur les anciens Keitai.
            tm?.simState == TelephonyManager.SIM_STATE_READY
        }
    } catch (_: Exception) {
        false
    }

    /**
     * Type mobile par ordre de fiabilité. Retourne le libellé court
     * (5G, 4G, 3G, EDGE, GPRS, 2G) et la source qui l'a fourni.
     */
    private fun mobileType(
        context: Context,
        tm: TelephonyManager?
    ): Pair<String, String> {
        if (tm == null) return "" to L.s(R.string.s_aucun_service_telephonie)
        // 1. Type de la connexion de données (le plus juste quand la
        //    data mobile est active). API 24+ seulement ; avant, le
        //    networkType générique ci-dessous donne le même signe.
        if (Build.VERSION.SDK_INT >= 24) {
            rawLabel(safeInt { @Suppress("MissingPermission") tm.dataNetworkType })
                .let { if (it.isNotEmpty()) return it to "dataNetworkType" }
            // 2. Type d'enregistrement voix : couvre data coupée / Wi-Fi.
            rawLabel(safeInt { @Suppress("MissingPermission") tm.voiceNetworkType })
                .let { if (it.isNotEmpty()) return it to "voiceNetworkType" }
        }
        // 3. Ancien accesseur générique (déprécié mais présent partout).
        @Suppress("DEPRECATION")
        rawLabel(safeInt { tm.networkType })
            .let { if (it.isNotEmpty()) return it to "networkType" }
        // 4. Abonnement data par défaut puis abonnements actifs : sur
        //    certains appareils, le TelephonyManager par défaut pointe
        //    sur un slot vide alors que la SIM est sur l'autre.
        for (subTm in subscriptionManagers(context, tm)) {
            rawLabel(safeInt { @Suppress("MissingPermission") subTm.dataNetworkType })
                .let { if (it.isNotEmpty()) return it to L.s(R.string.s_datanetworktype_abonnement) }
            rawLabel(safeInt { @Suppress("MissingPermission") subTm.voiceNetworkType })
                .let { if (it.isNotEmpty()) return it to L.s(R.string.s_voicenetworktype_abonnement) }
        }
        // 5. Android 11+ : technologie d'accès de l'enregistrement WWAN.
        if (Build.VERSION.SDK_INT >= 30) {
            rawLabel(registrationAccessTech(tm))
                .let { if (it.isNotEmpty()) return it to "ServiceState/NetworkRegistrationInfo" }
            // 6. Android 11+ : dernier TelephonyDisplayInfo reçu
            //    (couvre aussi 4G+/5G NSA affichés par le système).
            if (listenerDisplayLabel.isNotEmpty()) {
                return listenerDisplayLabel to "TelephonyDisplayInfo"
            }
        }
        // 7. Dernier type annoncé par PhoneStateListener.
        rawLabel(listenerRawType)
            .let { if (it.isNotEmpty()) return it to "PhoneStateListener" }
        return "" to L.s(R.string.s_aucune_source_permission_ou_enregistreme)
    }

    /** TelephonyManager par abonnement actif, data par défaut d'abord. */
    private fun subscriptionManagers(
        context: Context,
        tm: TelephonyManager
    ): List<TelephonyManager> {
        // SubscriptionManager : API 22+, createForSubscriptionId et
        // getDefaultDataSubscriptionId : API 24+. Avant, le
        // TelephonyManager par défaut et networkType suffisent.
        if (Build.VERSION.SDK_INT < 24) return emptyList()
        if (!hasPhonePermission(context)) return emptyList()
        return try {
            val sm = Compat.service<SubscriptionManager>(
                context, "telephony_subscription_service"
            ) ?: return emptyList()
            @Suppress("MissingPermission")
            val subs = sm.activeSubscriptionInfoList ?: return emptyList()
            val defaultData = SubscriptionManager.getDefaultDataSubscriptionId()
            subs.sortedByDescending { it.subscriptionId == defaultData }
                .mapNotNull { info ->
                    try {
                        tm.createForSubscriptionId(info.subscriptionId)
                    } catch (_: Exception) {
                        null
                    }
                }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Technologie d'accès WWAN via ServiceState (Android 11+ seulement,
     * classe absente sur Android 10 : ne jamais appeler avant le garde
     * SDK, et aucun type API 30 dans les signatures de cet objet).
     * Les valeurs ACCESS_NETWORK_TECHNOLOGY_* reprennent la numérotation
     * NETWORK_TYPE_*, le même libellé s'applique.
     */
    private fun registrationAccessTech(tm: TelephonyManager): Int {
        if (Build.VERSION.SDK_INT < 30) {
            return TelephonyManager.NETWORK_TYPE_UNKNOWN
        }
        return try {
        @Suppress("MissingPermission")
        val state = tm.serviceState
        var found = TelephonyManager.NETWORK_TYPE_UNKNOWN
        if (state != null) {
            for (info in state.networkRegistrationInfoList) {
                // TRANSPORT_TYPE_WWAN = 1 (constante API 30).
                if (info.transportType == 1 &&
                    info.accessNetworkTechnology !=
                    TelephonyManager.NETWORK_TYPE_UNKNOWN
                ) {
                    found = info.accessNetworkTechnology
                    break
                }
            }
        }
            found
        } catch (_: Exception) {
            TelephonyManager.NETWORK_TYPE_UNKNOWN
        }
    }

    /** Nom d'opérateur court, tronqué pour ne pas déplacer Notif. */
    private fun carrierName(context: Context, tm: TelephonyManager?): String {
        var raw = ""
        try {
            raw = tm?.networkOperatorName?.takeIf { it.isNotBlank() }
                ?: tm?.simOperatorName?.takeIf { it.isNotBlank() }
                ?: ""
        } catch (_: Exception) {
        }
        if (raw.isEmpty() && Build.VERSION.SDK_INT >= 26) {
            raw = try {
                @Suppress("MissingPermission")
                val state = tm?.serviceState
                state?.operatorAlphaLong?.takeIf { it.isNotBlank() }
                    ?: state?.operatorAlphaShort?.takeIf { it.isNotBlank() }
                    ?: ""
            } catch (_: Exception) {
                ""
            }
        }
        if (raw.isEmpty() && Build.VERSION.SDK_INT >= 22 &&
            hasPhonePermission(context)
        ) {
            raw = try {
                val sm = Compat.service<SubscriptionManager>(
                    context, "telephony_subscription_service"
                )
                @Suppress("MissingPermission")
                val subs = sm?.activeSubscriptionInfoList
                subs?.firstNotNullOfOrNull { info ->
                    info.carrierName?.toString()?.takeIf { it.isNotBlank() }
                        ?: info.displayName?.toString()?.takeIf { it.isNotBlank() }
                } ?: ""
            } catch (_: Exception) {
                ""
            }
        }
        // Noms courts des opérateurs français.
        val name = when {
            raw.contains("Bouygues", ignoreCase = true) -> "Bouygues"
            raw.contains("Orange", ignoreCase = true) -> "Orange"
            raw.contains("SFR", ignoreCase = true) -> "SFR"
            raw.contains("Free", ignoreCase = true) -> "Free"
            raw.contains("La Poste", ignoreCase = true) -> "La Poste"
            raw.contains("NRJ", ignoreCase = true) -> "NRJ"
            raw.contains("Coriolis", ignoreCase = true) -> "Coriolis"
            raw.contains("Prixtel", ignoreCase = true) -> "Prixtel"
            raw.contains("Lebara", ignoreCase = true) -> "Lebara"
            raw.contains("Lycamobile", ignoreCase = true) -> "Lyca"
            else -> raw.substringBefore(' ').substringBefore('-')
        }
        return if (name.length > 9) name.take(9).trimEnd() else name
    }

    /** Libellé court d'un type brut NETWORK_TYPE_*, "" si inconnu. */
    fun rawLabel(raw: Int): String = when (raw) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G"
        TelephonyManager.NETWORK_TYPE_LTE -> "4G"
        TelephonyManager.NETWORK_TYPE_HSPAP,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_UMTS,
        TelephonyManager.NETWORK_TYPE_EVDO_0,
        TelephonyManager.NETWORK_TYPE_EVDO_A,
        TelephonyManager.NETWORK_TYPE_EVDO_B,
        TelephonyManager.NETWORK_TYPE_EHRPD,
        TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "3G"
        TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
        TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
        TelephonyManager.NETWORK_TYPE_GSM,
        TelephonyManager.NETWORK_TYPE_CDMA,
        TelephonyManager.NETWORK_TYPE_1xRTT,
        TelephonyManager.NETWORK_TYPE_IDEN -> "2G"
        else -> ""
    }

    /** Nom de constante d'un type brut, pour le diagnostic. */
    fun rawName(raw: Int): String = when (raw) {
        TelephonyManager.NETWORK_TYPE_UNKNOWN -> "UNKNOWN"
        TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
        TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
        TelephonyManager.NETWORK_TYPE_UMTS -> "UMTS"
        TelephonyManager.NETWORK_TYPE_CDMA -> "CDMA"
        TelephonyManager.NETWORK_TYPE_EVDO_0 -> "EVDO_0"
        TelephonyManager.NETWORK_TYPE_EVDO_A -> "EVDO_A"
        TelephonyManager.NETWORK_TYPE_1xRTT -> "1xRTT"
        TelephonyManager.NETWORK_TYPE_HSDPA -> "HSDPA"
        TelephonyManager.NETWORK_TYPE_HSUPA -> "HSUPA"
        TelephonyManager.NETWORK_TYPE_HSPA -> "HSPA"
        TelephonyManager.NETWORK_TYPE_IDEN -> "IDEN"
        TelephonyManager.NETWORK_TYPE_EVDO_B -> "EVDO_B"
        TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
        TelephonyManager.NETWORK_TYPE_EHRPD -> "EHRPD"
        TelephonyManager.NETWORK_TYPE_HSPAP -> "HSPAP"
        TelephonyManager.NETWORK_TYPE_GSM -> "GSM"
        TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "TD_SCDMA"
        TelephonyManager.NETWORK_TYPE_IWLAN -> "IWLAN"
        TelephonyManager.NETWORK_TYPE_NR -> "NR"
        else -> "type $raw"
    }

    private inline fun safeInt(block: () -> Int): Int = try {
        block()
    } catch (_: Exception) {
        TelephonyManager.NETWORK_TYPE_UNKNOWN
    }

    /**
     * Diagnostic réseau pour Réglages > À propos : chaque source avec
     * sa valeur brute, pour trancher en un test sur l'appareil.
     * Aucune donnée personnelle (pas de numéro, pas d'IMSI/ICCID).
     */
    fun diagnostic(context: Context): String {
        val tm = Compat.service<TelephonyManager>(
            context, Context.TELEPHONY_SERVICE
        )
        fun raw(block: () -> Int): String = try {
            val v = block()
            "$v (${rawName(v)})" +
                rawLabel(v).let { if (it.isEmpty()) "" else " → $it" }
        } catch (e: Exception) {
            L.s(R.string.s_erreur, e.javaClass.simpleName)
        }
        val status = read(context)
        val serviceState = if (Build.VERSION.SDK_INT < 26) {
            L.s(R.string.s_indisponible_android) + Build.VERSION.RELEASE +
                ", API " + Build.VERSION.SDK_INT + " < 26)"
        } else try {
            @Suppress("MissingPermission")
            val state = tm?.serviceState
            if (state == null) "null" else {
                val name = when (state.state) {
                    ServiceState.STATE_IN_SERVICE -> "IN_SERVICE"
                    ServiceState.STATE_OUT_OF_SERVICE -> "OUT_OF_SERVICE"
                    ServiceState.STATE_EMERGENCY_ONLY -> "EMERGENCY_ONLY"
                    ServiceState.STATE_POWER_OFF -> "POWER_OFF"
                    else -> L.s(R.string.s_etat, state.state)
                }
                L.s(R.string.diag_operator, name, state.operatorAlphaLong ?: "") +
                    if (state.roaming) ", roaming" else ""
            }
        } catch (e: Exception) {
            L.s(R.string.s_erreur, e.javaClass.simpleName)
        }
        val subscriptions = if (Build.VERSION.SDK_INT < 22) {
            L.s(R.string.s_indisponible_api) + Build.VERSION.SDK_INT + " < 22)"
        } else try {
            val sm = Compat.service<SubscriptionManager>(
                context, "telephony_subscription_service"
            )
            @Suppress("MissingPermission")
            val count = sm?.activeSubscriptionInfoList?.size ?: 0
            if (Build.VERSION.SDK_INT >= 24) {
                L.s(R.string.s_actif_s_data_par_defaut, count) +
                    SubscriptionManager.getDefaultDataSubscriptionId()
            } else {
                L.s(R.string.s_actif_s, count)
            }
        } catch (e: Exception) {
            L.s(R.string.s_erreur, e.javaClass.simpleName)
        }
        val displayInfo = when {
            Build.VERSION.SDK_INT < 30 ->
                L.s(R.string.s_indisponible_android_api, Build.VERSION.RELEASE) +
                    "${Build.VERSION.SDK_INT} < 30)"
            listenerDisplayRaw.isNotEmpty() -> listenerDisplayRaw
            else -> L.s(R.string.s_aucun_evenement_recu_pour_l_instant)
        }
        return buildString {
            append(L.s(R.string.s_reseau_mobile_diagnostic_n))
            append(
                L.s(R.string.s_permission_read_phone_state) +
                    if (hasPhonePermission(context)) L.s(R.string.s_accordee) else L.s(R.string.s_non_accordee)
            )
            append(L.s(R.string.s_n_operateur_brut))
            append(
                try {
                    tm?.networkOperatorName ?: ""
                } catch (_: Exception) {
                    ""
                }
            )
            append(L.s(R.string.s_sim))
            append(
                try {
                    tm?.simOperatorName ?: ""
                } catch (_: Exception) {
                    ""
                }
            )
            append(" »")
            append(L.s(R.string.s_n_datanetworktype))
            append(
                if (Build.VERSION.SDK_INT >= 24) {
                    raw { @Suppress("MissingPermission") tm?.dataNetworkType ?: 0 }
                } else {
                    L.s(R.string.s_indisponible_api) + Build.VERSION.SDK_INT + " < 24)"
                }
            )
            append(L.s(R.string.s_n_voicenetworktype))
            append(
                if (Build.VERSION.SDK_INT >= 24) {
                    raw { @Suppress("MissingPermission") tm?.voiceNetworkType ?: 0 }
                } else {
                    L.s(R.string.s_indisponible_api) + Build.VERSION.SDK_INT + " < 24)"
                }
            )
            @Suppress("DEPRECATION")
            append(L.s(R.string.s_n_networktype))
            @Suppress("DEPRECATION")
            append(raw { tm?.networkType ?: 0 })
            append(L.s(R.string.s_n_servicestate))
            append(serviceState)
            append(L.s(R.string.s_n_abonnements))
            append(subscriptions)
            append(L.s(R.string.s_n_telephonydisplayinfo))
            append(displayInfo)
            append(L.s(R.string.s_n_phonestatelistener))
            append(
                if (listenerRawType == TelephonyManager.NETWORK_TYPE_UNKNOWN) {
                    L.s(R.string.s_aucun_type_recu)
                } else {
                    "$listenerRawType (${rawName(listenerRawType)})"
                }
            )
            append(L.s(R.string.s_n_affiche))
            append(
                listOf(status.carrier, status.typeLabel)
                    .filter { it.isNotEmpty() }.joinToString(" · ")
            )
            append(L.s(R.string.s_source))
            append(status.source)
            append(")")
        }
    }
}

/**
 * Écoute des changements réseau pendant que l'accueil est au premier
 * plan : invalide le cache au lieu de sonder. Enregistré seulement si
 * READ_PHONE_STATE est accordée, retiré à chaque onPause.
 */
open class NetworkPhoneListener(
    protected val onChanged: () -> Unit
) : PhoneStateListener() {

    @Deprecated("Deprecated in Java")
    override fun onDataConnectionStateChanged(state: Int, networkType: Int) {
        NetworkStatus.noteListenerDataType(networkType)
        onChanged()
    }

    @Deprecated("Deprecated in Java")
    override fun onServiceStateChanged(serviceState: ServiceState?) {
        onChanged()
    }
}

/**
 * Variante Android 11+ avec TelephonyDisplayInfo. Classe séparée,
 * instanciée uniquement si SDK >= 30 : sur Android 10 elle n'est
 * jamais chargée (le type du paramètre n'existe pas encore).
 */
class DisplayInfoPhoneListener(
    onChanged: () -> Unit
) : NetworkPhoneListener(onChanged) {

    override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
        val label = when (info.overrideNetworkType) {
            // OVERRIDE_NETWORK_TYPE_LTE_CA / NR_NSA / NR_ADVANCED.
            1 -> "4G+"
            2 -> "5G"
            3 -> "5G+"
            else -> NetworkStatus.rawLabel(info.networkType)
        }
        NetworkStatus.noteDisplayInfo(
            label,
            "networkType ${info.networkType} " +
                "(${NetworkStatus.rawName(info.networkType)}), " +
                "override ${info.overrideNetworkType} → $label"
        )
        NetworkStatus.noteListenerDataType(info.networkType)
        onChanged()
    }
}
