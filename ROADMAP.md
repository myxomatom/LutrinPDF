# Plan de réalisation et jalons

> À lire avec `SPEC.md` (le quoi) et `AGENTS.md` (le comment).
> Chaque jalon doit respecter la définition de « terminé » d'`AGENTS.md` avant de passer au suivant.

---

## 0. État d'avancement

> Mis à jour à chaque jalon. Dernière mise à jour : **2026-11-26**. Pour reprendre le travail
> dans une nouvelle session : [`docs/reprise.md`](docs/reprise.md). Détail des constats :
> [`docs/audits/2026-11-04-audit-m1.md`](docs/audits/2026-11-04-audit-m1.md).

| Jalon | État | Reste à faire |
|-------|------|---------------|
| M0 Fondations | ✅ Terminé | Vérification de reproductibilité F-Droid, reportée (point ouvert 13) ; module `:benchmark` livré en M2 |
| M1 Moteur PDF | ✅ Terminé ; correctifs de l'audit le 2026-11-04 | — |
| M2 Lecteur de base | ✅ Terminé (mesuré le 2026-11-08 sur un Xiaomi 23013PC75G, Android 15 / HyperOS, build `benchmarkRelease`) | Défilement continu (PDF de 600 pages) : `frameDurationCpuMs` P50 2,9 / P90 4,0 / P99 8,7 ms, objectif P90 < 16 ms atteint ; page par page : P90 6,6 ms ; ouverture à froid du gros PDF : `timeToFullDisplayMs` médiane 1050 ms ; aucun plantage. Baseline Profile committé ; gain au démarrage à froid d'environ 2,5 % (357,8 contre 367,1 ms), voir ADR 0012 |
| M3 Fichiers et récents | ✅ Terminé (validé le 2026-11-10 sur un Xiaomi 23013PC75G, Android 15 / HyperOS) | Tests instrumentés de `core:pdf` (9, dont les PDF chiffrés) et de `app` (6) verts sur l'appareil ; essais manuels du mainteneur réussis, dont un vrai PDF chiffré. F01 « Ouvrir avec » et partage entrant faits (ADR 0014) ; permissions persistantes, récents avec vignettes (Room) et reprise de la dernière page faits (ADR 0015), testés sous Robolectric. « Retirer des récents » (menu de ligne avec annulation, V8) et « Vider les récents » (E3) faits (ADR 0016). Dialogue de mot de passe (V4) fait, documents protégés dans les récents avec cadenas (schéma Room 2, ADR 0017). La migration Room 1→2 d'une base existante a été essayée et validée sur appareil (liste de M4). Reportés : copie dans `cacheDir` des URI non seekables (point ouvert 11, avant la publication v1.0) ; décalage dans la page de F12 et empreinte des documents (point ouvert 16). Le zoom de F12 est abandonné (décision du 2026-11-25, PR #48 : seule la page est mémorisée) |
| M4 Navigation, recherche, sélection | ✅ Terminé (validé le 2026-11-21 sur un Xiaomi 23013PC75G, Android 15 / HyperOS) | Lots 1 à 6 faits (API texte et destinations, ADR 0020 ; aller à la page, V3 ; table des matières, V2, ADR 0021 ; liens, V7, ADR 0022 ; recherche, V1, ADR 0023 ; sélection et copie, F08, ADR 0024 amendé par la PR #39, avec le réglage « Ignorer l'interdiction de copie » ; polices CJK du système, ADR 0025). Tests instrumentés de `core:pdf` (21) et de `app` (12) verts sur appareil le 2026-11-21 (Xiaomi 23013PC75G, Android 15). Benchmarks M4 et Baseline Profile régénéré le 2026-11-21 (PR #41, ADR 0012 « Mesures M4 ») ; liste [`docs/verification-appareil-m4.md`](docs/verification-appareil-m4.md) entièrement validée par le mainteneur. Points à suivre : démarrage à froid +20 % depuis M2, P99 de 27 ms à l'ouverture de la table des matières |
| M5 Finitions MVP | ✅ Terminé le 2026-12-15 (essais sur appareil faits) | Lot 1 **impression** (F15, ADR 0026) : fusionné dans `main` (PR #50), essayé sur appareil le 2026-12-15 ; bouton « Imprimer » de la barre flottante à la place de « pleine largeur », fichier d'origine ou images des pages d'un document protégé, `canPrint` et réglage « Ignorer les restrictions du document ». **L'ajustement à la largeur (F04) est temporairement sans bouton depuis l'ADR 0026** (le double toucher et le pincement restent) ; il reviendra dans la feuille « Affichage » au lot 4. **L'audit du 2026-11-26 ajoute des corrections à faire avant les lots suivants** (A1, plantage sur une page illisible, corrigé par la PR #52), décrites dans [`docs/audits/2026-11-26-plan-de-correction.md`](docs/audits/2026-11-26-plan-de-correction.md) (constats : [`audit-complet`](docs/audits/2026-11-26-audit-complet.md)). E4 « À propos et licences » fusionnée (ADR 0030, PR #49), motifs de césure retirés. Lot 2 **partage et propriétés** (F15, F16, V5, ADR 0027) : fusionné (PR #53), essayé sur appareil le 2026-12-15 ; menu « Plus d'options » du lecteur (« Affichage », « Partager », « Propriétés »), partage du fichier tel quel sans copie ni fournisseur, feuille « Propriétés » avec « Partager » et « Imprimer ». Lot 3 **thèmes et couleurs du document** (F13, ADR 0028) : fusionné (PR #54), essayé sur appareil le 2026-12-15 ; thème Clair / Sombre / Système dans E3, couleurs Normal / Nuit / Sépia dans V6 (Normal par défaut, même en thème sombre), « Suivre le thème sombre » facultatif, `RenderOptions` jusqu'au moteur. Lot 4 **options de lecture et langue** (F04, F14, F17, F19, ADR 0029) : fusionné (PR #55), essayé sur appareil le 2026-12-15 ; V6 « Ajustement » (largeur ou page entière, qui revient après l'ADR 0026), « Plein écran », « Verrouiller l'orientation » ; E3 « Garder l'écran allumé » et « Langue de l'application » (langue par application du système, Android 13 et plus) ; boutons segmentés en boutons radio en grande police. Lot 5 **rotation de l'affichage** (F27, ADR 0032) : fusionné (PR #56), essayé sur appareil le 2026-12-15 ; icône « Tourner » dans la barre du haut du lecteur (repli dans ⋮ quand la place manque), +90° par toucher, rotation par document (schéma Room 3), `RenderOptions.rotation` jusqu'à la matrice de MuPDF, conversion écran ↔ document dans `PageFrames` ; impression, partage et vignettes droits. **Lot de clôture** (sans appareil, `chore/m5-closing`) : audit d'accessibilité (F18) de tous les écrans en JVM et en instrumenté, contraste AA des thèmes, test des traductions FR/EN et corrections de typographie (F19), captures Roborazzi complétées (E1 à E4, V1 à V8 : clair, sombre, 200 %, français), assertions explicites des tests instrumentés (audit T1, T2) ; bilan des critères du MVP dans [`docs/verification-appareil-m5.md`](docs/verification-appareil-m5.md). **Essais sur appareil faits** les 2026-12-13 et 15 (tests instrumentés, liste complète, benchmarks et Baseline Profile régénéré, ADR 0012 « Mesures M5 »). **Reste** : « build release signé et reproductible », reporté au jalon de publication. |
| M6 à M9 | ⏳ À faire | M9 (autres formats : CBZ et XPS, puis EPUB) ajouté le 2026-12-20, après la v1.0 |

### Vues

| Vue | État | Remarques |
|-----|------|-----------|
| E1 Bibliothèque | 🟡 Partielle | Liste des récents de la maquette (vignette, nom, page, date, progression ; ADR 0015), état vide, chargement et erreur, « Ouvrir un fichier » (sélecteur système, bouton flottant au-dessus de la liste), accès aux paramètres, message quand un document reçu d'une autre application est refusé (ADR 0014), menu « ⋮ » avec « Retirer des récents » et « Annuler » (ADR 0016), pastille de cadenas des documents protégés (ADR 0017) ; nouveau design (ADR 0018) : carte « Reprendre la lecture » du dernier document, « N autres documents », barre seulement pour une lecture en cours ; grille (V10) en v1.x, outils en M6 |
| E2 Lecteur | 🟡 Partielle (M4 terminé ; finitions en M5) | Défilement continu ou page par page, zoom 25–800 % net, plein écran, curseur et indicateur de page, « Plus d'options » ; table des matières (V2, tiroir, ADR 0021) ; liens (V7, ADR 0022) ; recherche (V1, ADR 0023) ; sélection et copie (ADR 0024) ; impression depuis la barre flottante, à la place du bouton « pleine largeur » (ADR 0026 ; fusionnée, PR #50, essayée sur appareil le 2026-12-15) ; rotation de l'affichage, icône « Tourner » (F27, ADR 0032) |
| V3 Aller à la page | ✅ Faite | Dialogue ouvert par un appui sur l'indicateur de page de la barre flottante ; saisie numérique validée, erreurs annoncées, survit à la rotation |
| V2 Table des matières | ✅ Faite | Tiroir latéral ouvert par une icône de la barre (cachée sans sommaire), section courante dépliée et surlignée, liste paresseuse, aller à la page (et à la position en défilement continu), titre de la section dans l'aperçu du curseur, TalkBack et droite à gauche (ADR 0021) ; les entrées externes appellent `onExternalOutlineEntry`, passent par V7 depuis le lot 4 |
| V6 Options d'affichage | 🟡 Partielle | Sections « Défilement » (ADR 0011), « Ajustement » (Largeur, Page entière ; ADR 0029), « Couleurs du document » (Normal, Nuit, Sépia ; ADR 0028), interrupteurs « Plein écran » et « Verrouiller l'orientation » (ADR 0029) ; complète pour M5 ; la rotation des pages (F27, ADR 0032) est une icône de la barre du haut, pas une section de V6 |
| V8 Erreur / état vide | 🟡 Partielle | Document endommagé, non PDF, inaccessible ; « Retirer des récents » pour un document de la liste (ADR 0016) ; un document protégé ouvre V4 (ADR 0017) |
| V4 Mot de passe | ✅ Faite | Dialogue au-dessus du lecteur, champ masqué avec œil, erreur annoncée, essais illimités, mot de passe jamais gardé (ADR 0017) |
| E3 Paramètres | 🟡 Partielle | Section « Apparence » : couleurs dynamiques (ADR 0010) ; « Lecture » : aperçu de la page (ADR 0018), « Ignorer les restrictions du document » (copie et impression, ADR 0024 et 0026) ; « Données et confidentialité » : « Vider les récents » avec confirmation (ADR 0016) ; « Thème de l'application » et « Suivre le thème sombre » (ADR 0028) ; « Garder l'écran allumé » et « Langue de l'application » (Android 13 et plus ; ADR 0029, en PR) ; le verrouillage d'orientation est dans V6, pas dans E3 (ADR 0029) |
| V7 Lien externe | ✅ Faite | Confirmation d'un lien `http`, `https` ou `mailto` (lien complet, copier, annuler, ouvrir par `ACTION_VIEW`) ; autres schémas refusés ; liens internes avec « Revenir » ; actions TalkBack (ADR 0022) |
| V1 Recherche | ✅ Faite | Icône « Rechercher » de la barre du haut ; barre de recherche, options « Respecter la casse » et « Respecter les accents » (session), recherche 400 ms après la frappe ou à la validation, depuis la page courante avec bouclage, résultats au fil de l'eau avec progression, « 1 000+ », suivant et précédent avec bouclage, résultat centré, surlignage dans les deux modes, carte d'extrait, annonces TalkBack (ADR 0023) |
| E4 À propos et licences | ✅ Faite | Module `feature:about`, ligne « À propos et licences » en bas de E3 : version, « Aucune donnée collectée », licence (GPL v3 ou ultérieure, distribuée sous AGPL v3 à cause de MuPDF), code source confirmé avant ouverture, politique de confidentialité locale, liste des licences tierces générée par AboutLibraries avec MuPDF, ses bibliothèques natives, les polices URW et Fraunces ajoutées à la main ; fiche avec le texte de chaque licence ; pas de bouton de don (ADR 0030) |
| V5 Propriétés | ✅ Faite (M5 lot 2, PR #53) | Feuille ouverte par le menu « Plus d'options » du lecteur : fichier, titre, auteur, pages, taille, version PDF, dates (« Non renseigné » si absent), boutons « Partager » (fichier tel quel, ADR 0027) et « Imprimer » ; essayée sur appareil le 2026-12-15 |
| Autres (E5–E10, V9, V10) | ⏳ | Maquettes dans `docs/design/` |

**Pourquoi l'APK ne ressemblait pas aux maquettes** : les écrans n'étaient pas encore codés
(écran d'accueil provisoire), et sur Android 12+ les couleurs dynamiques remplacent la palette
des maquettes (ADR 0009) ; un interrupteur permet maintenant de les désactiver (ADR 0010).

---

## 1. Inventaire des vues

### 1.1 Écrans complets (destinations de navigation)

| # | Écran | Version | Contenu principal |
|---|-------|---------|-------------------|
| E1 | Bibliothèque (accueil) | MVP | Récents en liste / grille, bouton « Ouvrir », état vide, accès aux outils et paramètres |
| E2 | Lecteur | MVP | Rendu du document, barres masquables, curseur de pages |
| E3 | Paramètres | MVP | Thème, mode nuit, défilement, orientation, écran allumé, récents |
| E4 | À propos et licences | MVP | Version, licence, lien source, licences tierces |
| E5 | Outils (accueil) | v1.1 | Accès à Fusion, Extraction, Conversion |
| E6 | Fusion | v1.1 | Ajout de fichiers, réordonnancement, plages de pages |
| E7 | Extraction de pages | v1.1 | Grille de miniatures, sélection de pages |
| E8 | Conversion en PDF | v1.1 | Sélection des fichiers, options de page, aperçu |
| E9 | Progression / résultat | v1.1 | Avancement, annulation, ouvrir / partager le résultat (partagé par E6–E8) |
| E10 | Paramètres « Assistants IA » | v1.1 | Interrupteurs d'autorisation, dossier de sortie, historique des actions |

### 1.2 Vues secondaires (panneaux, feuilles, dialogues)

| # | Vue | Version | Attachée à |
|---|-----|---------|-----------|
| V1 | Barre de recherche + résultats | MVP | Lecteur |
| V2 | Table des matières (panneau latéral / feuille) | MVP | Lecteur |
| V3 | Aller à la page (dialogue) | MVP | Lecteur |
| V4 | Mot de passe (dialogue) | MVP | Lecteur |
| V5 | Propriétés du document (feuille) | MVP | Lecteur |
| V6 | Menu d'options d'affichage (feuille) | MVP | Lecteur |
| V7 | Confirmation lien externe (dialogue) | MVP | Lecteur |
| V8 | Écrans d'erreur / d'état vide | MVP | Tous |
| V9 | Signets (panneau) | v1.x | Lecteur |
| V10 | Grille des miniatures | v1.x | Lecteur (réutilisée par E7) |

**Total : 4 écrans + 8 vues secondaires pour le MVP ; 10 écrans + 10 vues secondaires en v1.1.**
Les composants réutilisables (miniature de page, carte de document, sélecteur de fichiers, barre de progression) vont dans `core:ui`.

---

## 2. Jalons

Les durées sont **indicatives**, pour une personne seule assistée d'un agent de codage, et dépendent fortement du temps disponible.

### M0 — Fondations (≈ 1 semaine)
**Objectif :** un projet vide mais propre, où toute la qualité est automatisée.
- Structure des modules (`SPEC.md` §4.3), catalogue de versions, Hilt, Compose, thème Material 3.
- ktlint, detekt, Lint, Kover, Dokka configurés ; `allWarningsAsErrors`.
- CI : build, tests, couverture, **vérification de l'absence de permission réseau**, licences des dépendances.
- Fichiers `README`, `LICENSE`, `CONTRIBUTING`, `CHANGELOG`, `PRIVACY`, `docs/architecture.md`.
- Jeu de PDF de test dans `core:testing`.

**Sortie :** la CI est verte sur une application « Hello world », un test de chaque type tourne.

### M1 — Moteur PDF (≈ 1 à 2 semaines)
**Objectif :** pouvoir ouvrir et rendre n'importe quel PDF du jeu de test, sans interface.
- ~~ADR 0001 (MuPDF) relu et accepté~~ (fait le 2026-11-03) ; licence GPL-3.0-or-later + distribution AGPL v3 en place.
- Compilation de MuPDF depuis les sources (sous-module Git, NDK, version épinglée), intégrée à la CI.
- Interface `PdfEngine` + implémentation MuPDF : ouverture, mot de passe, rendu de région, métadonnées, table des matières, liens, texte, recherche.
- Vérification précoce des capacités d'écriture (fusion de 2 PDF, image vers PDF) pour valider la v1.1.
- Gestion des erreurs et libération des ressources natives.

**Sortie :** tests d'intégration verts sur tout le jeu de PDF, y compris corrompus.

### M2 — Lecteur de base (≈ 2 semaines) — vues E2, V8
**Objectif :** lire confortablement un document.
- Rendu en tuiles, cache LRU, défilement continu et page par page, zoom (pincer, double tap).
- Plein écran, curseur de pages, indicateur de page.
- Premiers benchmarks de défilement et d'ouverture.

**Sortie :** 60 fps sur un document de 500 pages, aucun crash mémoire sur le gros PDF de test.

### M3 — Ouverture de fichiers et bibliothèque (≈ 1 semaine) — vues E1, V4
**Objectif :** parcours complet « ouvrir un fichier → lire → revenir ».
- SAF, « Ouvrir avec », partage entrant ; permissions persistées.
- Récents avec vignettes, reprise de la dernière page, dialogue de mot de passe.

**Sortie :** test de bout en bout du parcours principal vert.

### M4 — Navigation et texte (≈ 2 semaines) — vues V1, V2, V3, V7
**Objectif :** trouver l'information dans un document.
- Table des matières, aller à la page, liens internes et externes.
- Recherche avec surlignage et navigation ; sélection et copie de texte.

**Sortie :** F05 à F09 validés sur le jeu de test (dont textes non latins).

### M5 — Finitions MVP (≈ 1 à 2 semaines) — vues E3, E4, V5, V6
**Objectif :** une application publiable.
- Thèmes, mode nuit du document, sépia, orientation, paramètres.
- Rotation de l'affichage des pages par quarts de tour (F27, sans modifier le fichier).
- Propriétés, partage, impression, À propos et licences.
- Accessibilité (TalkBack, contrastes, grandes polices), traductions FR/EN.
- Baseline Profile, tests de captures d'écran de tous les écrans.

**Sortie :** tous les critères d'acceptation MVP (`SPEC.md` §8) cochés.

### 🚀 Jalon de publication v1.0 (≈ 1 semaine)
- Build release signé et reproductible, métadonnées Fastlane FR/EN, captures d'écran.
  Lot P1 (signature, `versionCode`, workflow de publication par tag) : ADR 0035,
  [`docs/publication.md`](docs/publication.md).
- Soumission à **Google Play** d'abord (test fermé de 12 testeurs pendant 14 jours, puis
  production) avec les APK signés sur **GitHub Releases** ; **F-Droid** ensuite (décision du
  2026-12-15).
- Tag `v1.0.0`, CHANGELOG, annonce.

### M6 — Outils PDF (≈ 2 à 3 semaines) — vues E5 à E9
**Objectif :** fusionner, extraire et convertir sans quitter l'application.
- Interface `PdfWriter`, implémentée avec MuPDF.
- Fusion et extraction (T01, T02), puis conversion images, texte, HTML local (T03 à T05).
- WorkManager, progression, annulation, dossier de sortie, aucun écrasement.

**Sortie :** tests spécifiques aux outils (`AGENTS.md` §10) verts.

### M7 — Assistants IA (≈ 2 semaines) — vue E10
**Objectif :** piloter l'application depuis Gemini.
- ADR : AppFunctions (statut, dépendances, compatibilité F-Droid).
- Repli d'abord : intents documentés et raccourcis d'application.
- Puis AppFunctions : les 10 fonctions de `SPEC.md` §2.4, erreurs structurées.
- Paramètres « Assistants IA », lecture du contenu désactivée par défaut, historique.

**Sortie :** critères d'acceptation v1.1 cochés ; tests instrumentés sur Android 16+.

### 🚀 Jalon de publication v1.1 (≈ 1 semaine)
- Mise à jour des fiches F-Droid / Play (mention des outils et de l'intégration assistants, déclaration de confidentialité).
- Tag `v1.1.0`.

### M8 — Évolutions v1.x (au fil de l'eau)
Signets, annotations, formulaires, grille des miniatures, lecture à voix haute avancée, mode tablette (F20 à F26), selon les retours des utilisateurs.

### M9 — Autres formats : CBZ et XPS, puis EPUB (≈ 3 à 4 semaines)
**Objectif :** ouvrir d'autres formats que le PDF avec le même moteur (`SPEC.md` §1, hors v1 ;
ADR 0001). Ajouté le 2026-12-20 à la demande du mainteneur, **après la v1.0** ; sa place par
rapport à M6, M7 et la v1.1 reste à décider. Les formats et le périmètre feront l'objet d'un ADR.

- **Lot 1 — formats à pages fixes (CBZ, XPS).** Ils se lisent comme un PDF : rendre `core:pdf`
  multi-format derrière `PdfEngine`, types MIME et filtres d'intents (aujourd'hui
  `application/pdf` seulement), format du document dans les récents, fonctions propres au PDF
  (impression, partage, propriétés, outils de M6, AppFunctions de M7) désactivées ou adaptées
  selon le format, fichiers de test et tests instrumentés.
- **Lot 2 — position stable pour les documents recomposables.** Le nombre de pages d'un EPUB
  dépend de l'écran, de l'orientation et de la taille du texte : la reprise de lecture, les
  récents, l'aller à la page, les liens et l'extra `page` des intents ne peuvent plus reposer
  sur un numéro de page. Position par chapitre et emplacement (API « bookmark » de MuPDF),
  migration Room. C'est le cœur du jalon.
- **Lot 3 — ouverture et mise en page de l'EPUB.** Mise en page chapitre par chapitre et hors du
  fil principal (MuPDF ne connaît le nombre de pages qu'après la mise en page), nouvelle mise en
  page à la rotation et au changement de taille du texte, annulation. Benchmark d'ouverture d'un
  gros livre.
- **Lot 4 — réglages de lecture de l'EPUB** (avec le mode « reflow » F23) : taille du texte,
  marges, interligne, éventuellement police ; maquette, traductions FR/EN, captures.
- **Lot 5 — fiches et vérification sur appareil.** Fiches Play / F-Droid, liste de vérification.

Limites connues : EPUB 3 partiellement pris en charge par MuPDF, pas de DRM ; pas de césure
tant que les motifs sous LPPL sont retirés (point ouvert 19).

**Sortie :** un CBZ, un XPS et un EPUB du jeu de test s'ouvrent, se lisent et reprennent à la
bonne position après rotation et changement de taille du texte.

---

## 3. Vue d'ensemble

```mermaid
gantt
    title Feuille de route indicative
    dateFormat  YYYY-MM-DD
    axisFormat  S%W
    section MVP
    M0 Fondations          :m0, 2026-11-09, 7d
    M1 Moteur PDF          :m1, after m0, 12d
    M2 Lecteur de base     :m2, after m1, 14d
    M3 Fichiers et récents :m3, after m2, 7d
    M4 Navigation et texte :m4, after m3, 14d
    M5 Finitions           :m5, after m4, 10d
    Publication v1.0       :milestone, p1, after m5, 7d
    section v1.1
    M6 Outils PDF          :m6, after p1, 18d
    M7 Assistants IA       :m7, after m6, 14d
    Publication v1.1       :milestone, p2, after m7, 7d
    section Après la v1.0
    M9 Autres formats      :m9, after p2, 25d
```

Total indicatif : **≈ 11 à 13 semaines pour la v1.0**, **≈ 6 semaines de plus pour la v1.1**.

---

## 4. Risques principaux

| Risque | Impact | Parade |
|--------|--------|--------|
| Compilation native de MuPDF (NDK, temps de build, reproductibilité F-Droid) | Élevé | La mettre en place dès M1, version épinglée, cache de build en CI |
| Objets MuPDF non thread-safe (crashs natifs) | Moyen | Un dispatcher mono-thread par document, tests de concurrence |
| Performances de rendu sur appareils modestes | Moyen | Benchmarks dès M2, rendu en tuiles, cache borné |
| AppFunctions encore expérimental (API changeante) | Moyen | Faire le repli par intents d'abord ; module isolé et désactivable |
| Acceptation F-Droid (build reproductible, dépendances) | Moyen | Vérifications en CI dès M0 |
| Pages variables des documents recomposables (EPUB, M9) : positions mémorisées fausses | Moyen | Position stable par chapitre et emplacement avant d'ouvrir l'EPUB (M9, lot 2) ; CBZ et XPS d'abord |
| Évolution de l'API ou de la licence de MuPDF | Faible | Version épinglée ; MuPDF isolé derrière `PdfEngine` / `PdfWriter`, PDFium comme plan B |

---

## 5. Comment utiliser ce plan avec l'agent

Donne-lui un jalon à la fois, par exemple :

> « Lis `SPEC.md`, `AGENTS.md` et `ROADMAP.md`. Réalise le jalon M0. Propose d'abord ton plan de tâches, puis implémente-le en respectant la définition de terminé. »

À la fin de chaque jalon, relis le résumé de l'agent, teste l'application toi-même, puis passe au suivant.
