# Décisions d'architecture (ADR)

Une décision structurante = un fichier `NNNN-titre-court.md`, créé à partir de
[`0000-modele.md`](0000-modele.md) (contexte, options, décision, conséquences).
Un ADR accepté n'est pas réécrit : on le complète par un amendement daté, ou on le remplace
par un nouvel ADR. Dans les deux cas, l'ADR d'origine renvoie à ce qui le modifie.

| N° | Décision | Statut |
|----|----------|--------|
| [0001](0001-moteur-pdf-mupdf.md) | Moteur PDF : MuPDF | Accepté |
| [0002](0002-injection-dependances-hilt.md) | Injection de dépendances : Hilt | Accepté |
| [0003](0003-licences-tierces.md) | Licences : Licensee (CI) et AboutLibraries (écran, M5) | Accepté |
| [0004](0004-sauvegarde-desactivee.md) | Sauvegarde Android désactivée | Accepté |
| [0005](0005-outillage-build-qualite.md) | Outillage de build, de qualité et de test | Accepté |
| [0006](0006-identifiant-application.md) | Identifiant d'application `io.github.myxomatom.lutrin` | Accepté |
| [0007](0007-integration-mupdf.md) | Intégration de MuPDF : compilation et interface `PdfEngine` | Accepté |
| [0008](0008-rendu-du-lecteur.md) | Rendu des pages dans le lecteur (base + détail visible) | Accepté |
| [0009](0009-ecarts-maquettes-m2.md) | Écarts assumés entre les maquettes et l'application (M2) | Accepté |
| [0010](0010-couleurs-dynamiques-et-police.md) | Couleurs dynamiques désactivables et police du système | Accepté |
| [0011](0011-lecture-page-par-page.md) | Mode de lecture page par page et options d'affichage (V6) | Accepté |
| [0012](0012-benchmark-et-baseline-profile.md) | Module `:benchmark`, ouverture d'un document sans sélecteur, Baseline Profile | Accepté |
| [0013](0013-build-sous-windows.md) | Build sous Windows : ressources de MuPDF générées par Gradle, tests JVM du moteur sous Linux seulement | Accepté |
| [0014](0014-ouvrir-avec-et-partage-entrant.md) | « Ouvrir avec » et partage entrant : routage des intents, mode de lancement, validation des URI | Accepté |
| [0015](0015-recents-et-reprise-de-lecture.md) | Récents (Room), `documentId`, permissions persistées, vignettes, reprise de la dernière page ; amendé : une entrée reçue avec un accès temporaire est marquée (schéma Room 4) et retirée d'elle-même quand le système ne l'accorde plus, un document persistant jamais ; copie locale facultative : ADR 0033 | Accepté, amendé |
| [0016](0016-retirer-et-vider-les-recents.md) | Retirer un document des récents (menu de ligne avec annulation, V8) et vider les récents (E3) | Accepté |
| [0017](0017-mot-de-passe-des-documents-proteges.md) | Mot de passe des documents protégés (V4) : dialogue, mot de passe jamais gardé, récents protégés (schéma 2) | Accepté |
| [0018](0018-nouveau-design-visuel.md) | Nouveau design visuel (E1, E2, E9) : titres en Fraunces, accent chaud, carte de reprise, barre flottante, aperçu optionnel du curseur | Accepté |
| [0019](0019-transition-vignette-lecteur.md) | Transition animée vignette → lecteur : éléments partagés, retour prédictif, cas de repli ; amendé : l'aller est un simple fondu, seul le retour replie la page vers la vignette | Accepté, amendé |
| [0020](0020-api-texte-et-destinations.md) | API texte et destinations du moteur : position des liens et du sommaire, sélection entre deux points (mot, ligne, arabe), recherche page par page avec extraits et plafond, permission de copie | Accepté |
| [0021](0021-presentation-table-des-matieres.md) | Table des matières (V2) : tiroir latéral, sommaire aplati dans l'état, section courante dépliée, liste paresseuse, entrées externes reportées sur V7 | Accepté |
| [0022](0022-liens-externes.md) | Liens du document : schémas `http`, `https`, `mailto` seulement, confirmation V7, ouverture par `ACTION_VIEW` sans accès réseau, « Revenir » après un lien interne, toucher et TalkBack | Accepté |
| [0023](0023-recherche-dans-le-lecteur.md) | Recherche dans le lecteur : contrôleur dédié, 400 ms après la frappe, depuis la page courante, résultats en ordre du document, calque de surlignage dans chaque page, carte d'extrait, annonces TalkBack sans répétition | Accepté |
| [0024](0024-selection-et-copie.md) | Sélection et copie : appui long sur un mot, poignées, « Copier » / « Tout sélectionner », une page à la fois, permission de copie respectée sauf réglage « Ignorer l'interdiction de copie » (devenu « Ignorer les restrictions du document », ADR 0026), contenu sensible si protégé, action TalkBack « Copier le texte de la page » | Accepté |
| [0025](0025-police-de-secours-cjk.md) | Texte CJK non incorporé : polices CJK du système, pas de police embarquée (DroidSansFallback mesurée puis écartée) | Accepté |
| [0026](0026-impression.md) | Impression : bouton « Imprimer » à la place de « pleine largeur » dans la barre flottante, PDF d'origine ou images des pages d'un document protégé (écrivain de PDF d'images en flux, jamais le PDF déchiffré), interdiction d'impression respectée sauf réglage « Ignorer les restrictions du document » (amende l'ADR 0024) | Accepté |
| [0027](0027-partage-et-proprietes.md) | Partage du fichier tel quel (URI d'origine, lecture seule, chooser sans Lutrin, pas de copie ni de fournisseur, un PDF protégé reste chiffré) et feuille « Propriétés » (V5) ouverte par un menu « Plus d'options » : valeurs lues par le moteur existant, nom et taille par `DocumentInfoResolver`, « Non renseigné » | Accepté |
| [0028](0028-themes-et-couleurs-du-document.md) | Thème de l'application (clair, sombre, système) dans E3 ; couleurs du document (normal, nuit, sépia) choisies dans V6, normal par défaut même en thème sombre, réglage facultatif « Suivre le thème sombre » ; `RenderOptions` porté jusqu'au moteur, caches vidés au changement ; nuit par inversion de la luminosité puis papier et encre de nuit, sépia par filtre de couleur (`Pixmap.tint`) | Accepté |
| [0029](0029-options-de-lecture-et-langue.md) | Options de lecture : ajustement « Largeur » ou « Page entière » dans V6 (aucun choix tant que l'utilisateur n'en fait pas : largeur en continu, page entière page par page, comme avant ; zoom 1 reste l'ajustement), plein écran et verrouillage de l'orientation (`SCREEN_ORIENTATION_LOCKED` posé par le lecteur) dans V6, écran allumé (`keepScreenOn`) et langue de l'application dans E3, langue par application du système (`LocaleManager`, Android 13 et plus, rien de stocké, `locales_config.xml`), boutons segmentés remplacés par des boutons radio en grande police | Accepté |
| [0030](0030-ecran-a-propos-et-licences.md) | Écran « À propos et licences » (E4) : module `feature:about`, licence GPL distribuée sous AGPL, liste générée par AboutLibraries (hors ligne) complétée à la main pour MuPDF, ses bibliothèques natives et les polices, lien source confirmé, confidentialité locale | Accepté |
| [0031](0031-page-illisible.md) | Page illisible dans un document qui s'ouvre : taille de repli (page précédente ou A4), message « Page endommagée » mis à l'échelle de la page, aperçu vierge, rendu par type scellé `RenderResult`, erreur V8 si aucune page ne se lit | Accepté |
| [0032](0032-rotation-de-l-affichage.md) | Rotation de l'affichage (F27) : `PageRotation` et `RenderOptions.rotation`, matrice de MuPDF, conversion écran ↔ document dans `PageFrames`, icône « Tourner » avec repli dans ⋮, rotation par document (schéma Room 3), impression, partage et vignettes droits | Accepté |
| [0033](0033-copie-locale-des-documents-recus.md) | Copie locale, en option désactivée par défaut, des documents reçus avec un accès temporaire : copie octet par octet avec SHA-256 en un passage, dédoublonnage et compteur de références, stockage privé servi par un `FileProvider` ou dossier choisi (retour au privé s'il disparaît), colonnes dédiées (schéma Room 5) et genre d'accès 3, « Supprimer les copies » qui rend les entrées temporaires, 512 Mio au plus | Accepté |
| [0035](0035-signature-et-distribution.md) | Signature et distribution : clé d'application du mainteneur confiée à Play App Signing et réutilisée pour les APK de GitHub, clé d'importation facultative, `versionCode` = (MAJEUR × 10 000 + MINEUR × 100 + CORRECTIF) × 10 + rang de l'ABI (0 pour le bundle), signature par variables d'environnement ou `keystore.properties`, workflow de publication par tag avec release en brouillon | Accepté |
| [0034](0034-memoire-du-rendu.md) | Mémoire et fil du rendu (audit A2 à A5a) : rendu par bandes d'au plus 1 Mi pixels via une `DisplayList`, dessinées et copiées sur le fil du document, `OutOfMemory` aussi pendant le dessin, abandon immédiat à l'annulation, cache natif de MuPDF borné à 64 Mio et réduit par `PdfEngine.trimMemory` sur `onTrimMemory` ; amende les ADR 0007 et 0008 | Accepté |

ADR attendus (voir `SPEC.md`, `ROADMAP.md` et [`../open-questions.md`](../open-questions.md)) :

- AppFunctions : statut, dépendances, compatibilité F-Droid — M7.
- Emplacement du réglage « dossier de sortie » — M6.
