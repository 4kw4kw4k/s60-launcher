# Mentions et licences — S60 Launcher

## Technologies utilisées

- **Kotlin** et sa bibliothèque standard — Copyright JetBrains s.r.o. et
  contributeurs Kotlin — licence **Apache 2.0**
  (https://www.apache.org/licenses/LICENSE-2.0)
- **Android SDK / API Android** — Copyright The Android Open Source Project —
  licence **Apache 2.0**, sauf mention contraire.
- **Données météo : Open-Meteo** (https://open-meteo.com) — données sous
  licence **Creative Commons Attribution 4.0 International (CC BY 4.0)**
  (https://creativecommons.org/licenses/by/4.0/).
- **Sprites des mascottes chat et chien**
  (`app/src/main/assets/cat_atlas.png` et `dog_atlas.png`, animations
  Walk/Run/Jump/Idle/Slide) : fournis par Brice pour ce projet ; publication
  autorisée par Brice le 28 décembre 2026.
- **Racine de certification ISRG Root X1**
  (`app/src/main/assets/isrg_root_x1.pem`) : certificat public de
  l'Internet Security Research Group, embarqué pour que la météo
  Open-Meteo reste vérifiable sur Android 5, dont la réserve de
  certificats est trop ancienne.
- **Police pixel embarquée** (`app/src/main/assets/pixel.ttf`) : création
  originale pour ce projet.
- **Aucune bibliothèque tierce** n'est embarquée : pas d'AndroidX, pas de
  WebView, uniquement les vues Android classiques.
- Les **packs d'icônes** installés par l'utilisateur restent la propriété de
  leurs auteurs et sous leurs propres licences.

## Marques

Les noms de marques éventuellement cités appartiennent à leurs propriétaires.
S60 Launcher est un projet indépendant, sans affiliation avec Nokia,
Microsoft, Apple ou Google. Les thèmes portent le nom de leur design
(Frutiger Aero, Rétro Bureau, Flat Design, Aqua, Android natif).

## Licence du code du projet

Le code de S60 Launcher est publié sous **licence MIT**
(Copyright © 2026 Brice) ; voir le fichier `LICENSE` à la racine du projet.
