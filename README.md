# S60 Launcher

Launcher Android natif (Kotlin, sans WebView, sans AndroidX) inspiré des Nokia
N95/N70 sous Symbian S60, optimisé pour les Keitai à clavier physique et sans écran tactile,
d'Android 5.0 aux versions récentes.

- `minSdk 21` (Android 5.0), `targetSdk 34`, aucun code natif :
  APK universel toutes ABI
- Package : `fr.brice.s60launcher`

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
  Options par appui long sur OK ou touche Menu, dont **Désinstaller…**
  avec confirmation Android (applications système protégées).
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
  définition comme launcher par défaut (RoleManager sur Android 10+,
  écran Accueil du système avant).

## Installation

1. Copier `S60-Launcher-1.7.38.apk` sur le téléphone et l'installer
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

## Nouveautés v1.7.32

- Compatibilité Android 5.0/5.1 (`minSdk 21`, cible de test API 22)
  sans régression Android 10 : permissions accordées à l'installation
  avant Android 6, launcher par défaut via l'écran Accueil du système
  avant Android 10, icônes de notifications par application avant
  Android 6, torche par ancienne Camera avant Android 6, bascule Wi-Fi
  directe avant Android 10, type réseau par `networkType` avant
  Android 7, fond système sans identifiant de fond avant Android 7,
  météo en TLS 1.2 forcé avec racine ISRG Root X1 embarquée pour les
  anciennes réserves de certificats, icônes PNG legacy toutes densités
  en plus de l'adaptive icon moderne.
- Réglages S60 > À propos affiche fabricant, modèle, version Android,
  API et ABI de l'appareil, plus la dernière erreur météo.
- Dégradations propres sur Android 5 : pas de panneau Wi-Fi système
  (bascule directe), pas de signe 4G/5G fin (type générique seulement),
  diagnostic réseau partiel, chaque fonction indisponible le dit au
  lieu de planter.


## Nouveautés v1.7.33

- Désinstallation directe depuis l'écran App : sélectionner une
  application, touche Menu ou appui long sur OK, puis
  **Désinstaller…**. Une première confirmation du launcher met
  **Annuler** en focus par défaut, puis Android affiche sa propre
  confirmation système. Aucune désinstallation sur une touche réflexe.
- Applications système et S60 Launcher lui-même protégés avec un
  message clair et accès aux informations système.
- Après désinstallation réussie, retour au menu App, sélection stable,
  favoris, dossier, ordre, icône personnalisée et touches
  programmables nettoyés. Annulation : retour sur la même application.
- Compatible Android 5.1 et Android 10, même signature, installation
  par-dessus la v1.7.32.

## Nouveautés v1.7.38

- Pack d'icônes : correspondance par package quand l'activité visée
  par l'appfilter diffère de l'activité de lancement (alias, splash),
  drawables adaptatifs et vectoriels chargés via le contexte du pack,
  fond/masque du pack appliqués aux icônes non mappées s'il en déclare
  un, diagnostic de couverture affiché au choix du pack.
- Menu App, OK maintenu ou Menu > « Changer l'icône (pack)… » :
  grille D-pad des icônes du pack, filtre en tapant des lettres,
  choix persisté par application, « Icône d'origine » pour revenir.
- Réglages S60 > Position jauges et raccourcis : le bloc complet
  jauges + raccourcis/interrupteurs descend au-dessus de la musique.
- Compatible Android 5.1 et Android 10, même signature, installation
  par-dessus la v1.7.37.

## Nouveautés v1.7.37

- Réglages S60 > Position des raccourcis : la rangée de boutons
  (Wi-Fi, Bluetooth, Avion, Data, Partage, Torche…) peut rester
  sous les jauges (défaut, inchangé) ou passer en bas de l'écran,
  juste au-dessus du panneau musical. Réglage persisté, navigation
  D-pad identique dans les deux positions, mascotte jamais sur le
  lecteur de musique.
- Compatible Android 5.1 et Android 10, même signature, installation
  par-dessus la v1.7.36.

## Nouveautés v1.7.36

- Écran Notifications : la ligne réseau ne chevauche plus l'opérateur
  (« Réseau » et « Bouygues » séparés, grande police comprise) et
  libellés courts intentionnels « Vol. » et « Lumi. », jamais
  tronqués sauvagement.
- Contraste des écrans internes : texte de la sélection D-pad, des
  panneaux et des barres choisi selon la luminance réelle de leur
  couleur dérivée du fond (noir sur surbrillance claire), surfaces
  ajustées jusqu'à 4,5:1 minimum. Vaut pour Notifications, App,
  Réglages S60, sélecteur d'applications, dialogues et accueil.
- Luminosité : sans autorisation d'écriture système, le curseur ne
  règle que la fenêtre du launcher et le dit (note dans l'écran,
  message au premier déplacement) ; OK ouvre l'autorisation si elle
  existe sur l'appareil.

## Nouveautés v1.7.35

- Texte d'accueil adapté au fond d'écran : la luminance du haut du
  fond (photo, couleur unie, fond système ou fond rétro du thème)
  est échantillonnée, l'heure, la date, la météo et les libellés des
  favoris passent en noir ou en blanc selon le contraste WCAG
  (4,5:1 sur au moins 90 % des pixels échantillonnés). Fond
  hétérogène ou moyen : plaque semi-opaque claire ou sombre derrière
  l'heure et les favoris, texte contrasté dessus. Panneaux Aero et
  voile du menu App renforcés sur fond clair. Les cinq thèmes
  conservent leur identité ; seuls le texte posé sur le fond et la
  densité des panneaux s'adaptent.
- Compatible Android 5.1 et Android 10, même signature, installation
  par-dessus la v1.7.34.

## Nouveautés v1.7.34

- Écran Notifications : ligne **Réseau** ajoutée sous le titre avec
  l'opérateur et le mode de connexion complet (« Wi-Fi · 4G » quand le
  Wi-Fi est actif et le mobile enregistré en 4G, « 4G » en data
  mobile, « Hors ligne » sinon). L'accueil conserve opérateur et type
  dans sa barre d'état, rien n'est déplacé. Opérateur tronquable, mode
  dans un slot fixe jamais tronqué, ligne non focusable pour ne pas
  gêner la navigation D-pad, lisible dans les cinq thèmes.
- Bouton **Partage** corrigé : il ouvrait les réglages généraux sur
  les Réglages constructeur qui acceptent l'action hotspot en
  affichant leur accueil. L'écran de partage est maintenant cherché
  par composants explicites vérifiés exportés, découverte des
  activités exportées des Réglages, actions résolues seulement si le
  composant est bien un écran tether/hotspot, puis SubSettings +
  fragment. Repli réglages réseau puis généraux seulement en dernier
  recours, avec diagnostic de la route dans Réglages S60 > À propos.
  Sans root : Android réserve l'activation du point d'accès aux
  applications système, le bouton ouvre l'écran et le statut ON/OFF
  affiché est inchangé.
- Compatible Android 5.1 et Android 10, même signature, installation
  par-dessus la v1.7.33.
