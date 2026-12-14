# S60 Launcher

Launcher Android natif (Kotlin, sans WebView, sans AndroidX) inspiré des Nokia
N95/N70 sous Symbian S60, optimisé pour les Keitai Android 10 à clavier
physique et sans écran tactile.

- `minSdk 29` (Android 10), `targetSdk 34`
- Package : `fr.brice.s60launcher`

## Fonctionnalités (v1.7.11)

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
- Musique via MediaSession/MediaController : titre, artiste, album,
  pochette, progression, lecture/pause, piste précédente/suivante.
  Nécessite l'autorisation « Accès aux notifications » (demandée depuis
  l'écran d'accueil ou les réglages).
- Packs d'icônes Android (conventions ADW/Nova/GO, fichier appfilter.xml).
- Fonds d'écran : rétro Nokia généré, couleur unie, ou image de la galerie
  avec cadrage remplir/ajuster/centrer, conservé après redémarrage,
  applicable aussi comme fond système.
- Réglages complets au clavier : favoris (5 max), actions des touches
  programmables (dont application au choix), colonnes, taille des icônes et
  des textes, format d'heure, date, musique, raccourcis numériques,
  définition comme launcher par défaut (RoleManager).

## Installation

1. Copier `S60-Launcher-1.7.11.apk` sur le téléphone et l'installer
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
- L'indicateur réseau est approximatif (type de connexion, pas la force du
  signal cellulaire, pour éviter une permission supplémentaire).
- Pas de recherche T9 dans le menu pour l'instant.

## État actuel

Version 1.7.11, testée sur SHARP A207SH (Android 10, 1 Go de RAM, clavier
physique). Thèmes Frutiger Aero, Rétro Bureau, Flat Design et Aqua, météo
Open-Meteo, jauges système, pastilles de notifications par application,
écran de veille horloge, boutons Wi-Fi/Bluetooth/Avion/Data, optimisation
RAM et CPU. Voir `NOTICE.md` pour les attributions.

Note : la police pixel `app/src/main/assets/pixel.ttf` (binaire) n'est pas
incluse dans ce dépôt ; le thème Rétro Bureau retombe sur la police système
sans elle. Les scripts de compilation attendent une clé de débogage locale
(`KEYSTORE`), jamais incluse ici : générez la vôtre.

## Licence

MIT, Copyright (c) 2026 Brice. Voir `LICENSE`.
