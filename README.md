# S60 Launcher

Launcher Android natif (Kotlin, sans WebView, sans AndroidX) inspiré des Nokia
N95/N70 sous Symbian S60, optimisé pour les Keitai Android 10 à clavier
physique et sans écran tactile.

- `minSdk 29` (Android 10), `targetSdk 34`
- Package : `fr.brice.s60launcher`

## Version actuelle : v1.7.31

Signe 4G/3G à côté de l'opérateur corrigé et optimisations
RAM/CPU/batterie (voir « Nouveautés v1.7.31 » ci-dessous). Mascotte
petit chat sprite (sprites fournis par Brice, atlas
`app/src/main/assets/cat_atlas.png.b64` à décoder en `cat_atlas.png`
avec `base64 -d cat_atlas.png.b64 > cat_atlas.png`) qui se promène
en 8 directions sans passer sur le lecteur de musique et saute à la
navigation. Police pixel fournie en `pixel.ttf.b64`, à décoder de même.

## Fonctionnalités v1.0.3

- Écran d'accueil Symbian : barre d'état (réseau, notifications, batterie),
  heure 12/24 h, date, rangée de favoris façon Active Standby, panneau
  musical, touches programmables gauche/droite configurables.
- Navigation 100 % clavier : flèches, OK, Retour, Menu, touches
  programmables (et F1/F2), touches d'appel et multimédia, raccourcis
  numériques 1-9.
- Écran App en grille (3 à 5 colonnes), tri alphabétique, ordre
  personnalisable (déplacer avant/après), dossiers (créer, renommer,
  supprimer), favoris, icône personnalisée par application, infos système.
  Options par appui long sur OK ou touche Menu.
- Musique via MediaSession/MediaController : titre, artiste, album,
  pochette, progression, lecture/pause, piste précédente/suivante.
  Nécessite l'autorisation « Accès aux notifications » (demandée depuis
  l'écran d'accueil ou les réglages).
- Packs d'icônes Android (conventions ADW/Nova/GO, fichier appfilter.xml).
- Fonds d'écran : rétro du thème généré, couleur unie, image de la
  galerie (JPG/PNG/WebP, rotation EXIF respectée) ou fond du système,
  avec cadrage remplir/ajuster/centrer, conservé après redémarrage et
  prioritaire sur le fond généré de chaque thème.
- Thèmes : Frutiger Aero, Rétro Bureau, Flat Design, Aqua et Android natif.
- Réglages complets au clavier : favoris (5 max), actions des touches
  programmables (dont application au choix), colonnes, taille des icônes et
  des textes, format d'heure, date, musique, raccourcis numériques,
  définition comme launcher par défaut (RoleManager).

## Installation

1. Copier `S60-Launcher-1.0.3.apk` sur le téléphone et l'installer
   (autoriser l'installation depuis cette source si Android le demande).
2. Appuyer sur la touche Accueil et choisir **S60 Launcher**, ou passer par
   Réglages Android > Applications > Applications par défaut > Accueil.
   Le réglage « Launcher par défaut » dans l'application fait la même chose.
3. Pour la musique : sur l'écran d'accueil, descendre sur le panneau
   musical et valider avec OK pour autoriser l'accès aux notifications.

## Compilation

Avec Gradle (Android Studio ou ligne de commande) :

```bash
gradle assembleDebug
```

Sans Gradle, avec JDK 17 + Android SDK 34 + kotlinc :

```bash
./build-apk.sh
```

Le script produit un APK signé avec une clé de débogage. Pour une diffusion
publique, signer avec une clé de release personnelle.

## Limites connues v1

- Non testé sur matériel Keitai réel : les codes des touches
  programmables varient selon les modèles. KEYCODE_SOFT_LEFT/RIGHT et F1/F2
  sont gérés par défaut, et Réglages S60 > Codes des touches
  programmables > Apprendre les touches… capture les codes réels de
  l'appareil (keyCode, ou scanCode si le code est inconnu). Retour
  d'expérience bienvenu avec le modèle exact et les codes affichés.
- Les barres de signal sont approximatives (type de connexion, pas la
  force du signal cellulaire). Le type de réseau (4G, 3G, EDGE…) à côté
  de l'opérateur demande la permission `READ_PHONE_STATE` : sans elle,
  Android renvoie un type inconnu. Réglages S60 > Type de réseau (4G/3G)
  pour l'autoriser, et Réglages S60 > À propos affiche le diagnostic
  réseau complet (source et valeurs brutes).
- Pas de recherche T9 dans le menu pour l'instant.

## Nouveautés v1.7.31

- Signe 4G/3G à côté de l'opérateur corrigé : slot fixe réservé au type
  réseau dans la barre d'état (seul le nom d'opérateur peut être tronqué),
  replis dataNetworkType → voiceNetworkType → networkType → abonnement
  actif → ServiceState (Android 11+) → PhoneStateListener, permission
  `READ_PHONE_STATE` redemandée proprement une fois (l'ancien drapeau
  était posé avant la réponse et bloquait le signe définitivement),
  entrée Réglages S60 > Type de réseau (4G/3G) et diagnostic réseau
  dans Réglages S60 > À propos.
- Optimisations RAM/CPU/batterie sans changement visuel : source CPU
  mémorisée et fichiers cpuidle/fréquences découverts une fois, favoris
  et fond d'écran non reconstruits sans changement, drawables de
  sélection recréés seulement pour les vues modifiées, notifications
  non reconstruites sans changement (icônes/libellés en cache borné),
  liste d'applications invalidée par broadcast d'installation au lieu
  d'un sondage, météo en attente 10 min après un échec réseau, sondage
  musique au repos toutes les 20 s, fond image décodé plus petit.
  Aucun wake lock, aucun service permanent ajouté.
