# S60 Launcher

Launcher Android natif (Kotlin, sans WebView, sans AndroidX) inspiré des Nokia
N95/N70 sous Symbian S60, optimisé pour les Keitai Android 10 à clavier
physique et sans écran tactile.

- `minSdk 29` (Android 10), `targetSdk 34`
- Package : `fr.brice.s60launcher`
- Version actuelle : **1.7.18**

## Fonctionnalités (v1.7.18)

- Écran d'accueil Symbian : barre d'état (réseau, notifications, batterie),
  heure 12/24 h, date, rangée de favoris façon Active Standby, panneau
  musical, touches programmables gauche/droite configurables.
- Navigation 100 % clavier : flèches, OK, Retour, Menu, touches
  programmables (et F1/F2), touches d'appel et multimédia, raccourcis
  numériques 1-9.
- Menu d'applications en grille (3 à 5 colonnes), tri alphabétique, ordre
  personnalisable (déplacer avant/après), dossiers (créer, renommer,
  supprimer), favoris, icône personnalisée par application, infos système.
  Options par appui long sur OK ou touche Menu.
- Thèmes nommés par leur design : **Frutiger Aero**, **Rétro Bureau**,
  **Flat Design**, **Aqua** et **Android natif** (nouveau), avec palette
  dérivée du fond d'écran selon le thème.
- Mascotte chat punk désactivable (Réglages S60 > Mascotte chat) : chat
  anthropomorphe original en t-shirt punk qui se déplace librement sur
  **8 axes** (horizontales, verticales et diagonales) sur l'accueil, avec
  orientation cohérente (trois quarts en latéral/diagonale, de face en
  descendant, de dos en remontant), puis enchaîne arrêt de face,
  clignements, position assise, léchage de patte, étirement et sommeil.
  Elle ne capte ni le focus ni les touches.
- Boutons de raccourcis configurables (jusqu'à 5) parmi Wi-Fi, Bluetooth,
  Avion, Data, **Partage de connexion**, Torche, GPS, Silence, Rotation et
  Lumière.
- Jauges système RAM / CPU / stockage : occupation CPU réelle mesurée
  (source affichée dans À propos, avec replis selon ce qu'Android laisse
  lire), pastilles de notifications rouges par application, météo
  Open-Meteo, écran de veille horloge façon DVD, sliders Volume/Luminosité
  dans les notifications.
- Musique via MediaSession/MediaController : titre, artiste, album,
  pochette, progression, lecture/pause, piste précédente/suivante.
  Nécessite l'autorisation « Accès aux notifications » (demandée depuis
  l'écran d'accueil ou les réglages).
- Packs d'icônes Android (conventions ADW/Nova/GO, fichier appfilter.xml).
- Fonds d'écran : rétro Nokia généré, couleur unie, ou image de la galerie
  avec cadrage remplir/ajuster/centrer, conservé après redémarrage,
  applicable aussi comme fond système.
- Réglages complets au clavier : fond et cadrage, pack d'icônes, touches
  programmables apprises sur l'appareil, favoris (5 max), actions des
  touches programmables (dont application au choix), colonnes, taille des
  icônes et des textes, format d'heure, date, musique, raccourcis
  numériques, notifications, définition comme launcher par défaut
  (RoleManager).
- Dialogue système au retour Home corrigé : la séquence Réglages → accueil
  → menu → Home ne déclenche plus le message « Another App is running ».

Voir `CHANGELOG.md` pour l'historique des versions.

## Installation

1. Copier `S60-Launcher-1.7.18.apk` sur le téléphone et l'installer
   (autoriser l'installation depuis cette source si Android le demande).
   Les versions s'installent par-dessus la précédente sans perdre les
   réglages.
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

## État actuel

Version 1.7.18, testée sur SHARP A207SH (Android 10, 1 Go de RAM, clavier
physique). Optimisation RAM et CPU pour petit écran. Voir `NOTICE.md` pour
les attributions.

Note : la police pixel `app/src/main/assets/pixel.ttf` (binaire) n'est pas
incluse dans ce dépôt ; le thème Rétro Bureau retombe sur la police système
sans elle. Les scripts de compilation attendent une clé de débogage locale
(`KEYSTORE`), jamais incluse ici : générez la vôtre.

## Licence

MIT, Copyright (c) 2026 Brice. Voir `LICENSE`.
