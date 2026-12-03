# 0015 — Récents, vignettes et reprise de lecture

- **Statut** : accepté, amendé (§5 et « Conséquences » : voir « Amendement du 2026-12-02 » en fin de document)
- **Date** : 2026-11-09
- **Décideurs** : cadrage par la session d'orchestration ; détails techniques par l'agent de
  codage
- **Références** : `SPEC.md` F11, F12, §2.4 (`documentId`), §4.1 (persistance), §4.3 (modules),
  §5 (`RecentDocument`, `ReadingPosition`, identification d'un document), §6 (« Fichier
  introuvable / permission révoquée ») ; `AGENTS.md` §3, §8, §9 ; `ROADMAP.md` M3, vue E1 ;
  ADR 0001 (moteur), 0008 (lecteur), 0009 (écarts avec les maquettes), 0012 (benchmarks),
  0014 (« Ouvrir avec », §5 et §7) ; maquette `docs/design/png/E1-Bibliotheque.png`

## Contexte

Le jalon M3 demande la liste des documents récents avec vignettes (F11) et la reprise de la
dernière page (F12). Jusqu'ici, la bibliothèque n'affichait que son état vide et aucune
permission n'était gardée : l'ADR 0014 (§7) avait reporté `takePersistableUriPermission` à
cette étape, pour ne pas accumuler des autorisations que l'utilisateur ne pourrait pas retirer
(Android en garde au plus 128 par application, 512 depuis Android 11).

Il faut décider où et comment stocker les récents, comment identifier un document
(`documentId`, utilisé par les assistants en v1.1, `SPEC.md` §2.4), combien en garder et quand
rendre les permissions, où dessiner et ranger les vignettes sans exposer MuPDF hors de
`core:pdf`, et quand enregistrer la page lue sans écrire à chaque image. Cette étape ne couvre
pas « Retirer des récents » ni « Vider les récents » (étape suivante de M3), ni le dialogue de
mot de passe (V4).

## Options envisagées

**Identifiant d'un document**
- **A — UUID aléatoire** attribué à la première ouverture : opaque, mais il faut injecter un
  générateur pour des tests déterministes, et un document qui sort de la liste puis revient
  change d'identifiant.
- **B — Empreinte du contenu** (premiers et derniers Ko + taille, `SPEC.md` §5) : retrouve la
  position même si l'URI change, mais demande de lire le fichier à chaque ouverture et de
  fusionner deux entrées de même contenu (laquelle garde sa permission ?).
- **C — Condensé de l'URI** (SHA-256 tronqué) : déterministe, stable, opaque ; ne reconnaît pas
  un même fichier ouvert par deux URI différentes.

**Emplacement des vignettes**
- `cacheDir` : le système peut le vider ; une vignette d'un document reçu par « Ouvrir avec »
  ne pourrait plus être redessinée (permission perdue).
- `filesDir` : sauvegardé si la sauvegarde est un jour activée (ADR 0004).
- `noBackupFilesDir` : privé, gardé, jamais sauvegardé.

**Moment où la vignette est dessinée**
- **À l'ouverture**, par le lecteur ou juste après lui : le document est ouvert une deuxième
  fois pendant que le lecteur rend ses premières pages (concurrence sur le CPU, mesure
  d'ouverture de l'ADR 0012 faussée), et les tests qui comptent les ouvertures deviennent
  dépendants de l'ordonnancement.
- **Quand la bibliothèque montre la ligne** et que sa vignette manque ou date d'avant la
  dernière ouverture : rien ne tourne pendant la lecture, seules les lignes visibles coûtent.

**Enregistrement de la page** : à chaque changement de page ; seulement à la fermeture du
lecteur ; ou après un temps calme, plus une dernière écriture à la fermeture.

## Décision

1. **Room 2.8.5 dans `core:data`** (Apache-2.0, `docs/dependencies.md`), base `lutrin.db`,
   **version 1**, table `recent_documents` :

   | Colonne | Type | Rôle |
   |---------|------|------|
   | `document_id` | texte, clé primaire | identifiant (point 2) |
   | `uri` | texte, unique | URI `content://` d'ouverture |
   | `display_name` | texte | nom affiché (point 6) |
   | `size_bytes` | entier, nul possible | taille donnée par le fournisseur |
   | `page_count` | entier | nombre de pages à la dernière ouverture |
   | `last_opened_at` | entier (ms), indexé | date de la dernière ouverture réussie |
   | `last_page` | entier | page lue, à partir de 0 (F12) |
   | `thumbnail_file` | texte, nul possible | nom du fichier de la vignette |
   | `thumbnail_drawn_at` | entier (ms), nul possible | date du dessin de la vignette |
   | `is_protected` | booléen, `0` par défaut | ajoutée en **version 2** par l'ADR 0017 : document ouvert avec un mot de passe |

   Le schéma est exporté dans `core/data/schemas/` et versionné ; toute nouvelle version vient
   avec sa migration et son test, jamais avec une migration destructive. Les requêtes tournent
   sur le dispatcher d'E/S injecté (`setQueryCoroutineContext`). Le dépôt
   (`RoomRecentDocumentsRepository`) implémente l'interface `RecentDocumentsRepository` de
   `core:domain` ; un faux est dans `core:testing`.
2. **`documentId` = option C** : les 128 premiers bits du SHA-256 de l'URI, en hexadécimal
   (`documentIdFor`, `core:domain`). La position est rattachée à l'URI. L'empreinte du contenu
   de `SPEC.md` §5 est **reportée** (nouveau point ouvert 16) : elle sera nécessaire quand un même
   fichier arrivera par deux URI (fichier créé par les outils, M6) ; l'identifiant pourra alors
   rester celui de l'entrée existante.
3. **Pas de table `ReadingPosition` séparée** : la page vit dans la ligne du récent. Elle est
   perdue quand le document sort de la liste. **Le zoom et le décalage ne sont pas enregistrés**
   (F12 partiel ; **amendement du 2026-11-25** : le zoom est abandonné, F12 ne mémorise que la
   page, voir `SPEC.md` F12 ; seul le décalage dans la page reste reporté) : le zoom est un état du composable, il n'a pas le même sens selon le mode
   (1 = « largeur » en défilement continu, « page entière » page par page, ADR 0011), et le
   rétablir sans la position dans la page n'aurait guère d'intérêt. Ils arriveront avec une
   colonne et une migration quand le lecteur exposera cet état (suivi dans `ROADMAP.md`).
4. **Au plus 50 récents** (`RecentDocument.MAX_COUNT`). Au-delà, les entrées les moins récemment
   ouvertes sortent de la liste : leur permission persistante est rendue
   (`releasePersistableUriPermission`) et leur vignette supprimée. 50 reste loin de la limite
   de 128 permissions d'Android 10. Les permissions orphelines (base effacée, plantage entre
   la prise et l'écriture) ne sont pas recherchées : un tel nettoyage rendrait aussi, en M6, la
   permission du dossier de sortie des outils.
5. **Permissions** : chaque ouverture réussie appelle `takePersistableUriPermission` en
   lecture, pendant que la permission du sélecteur ou de l'intent est encore valide. Celles du
   sélecteur système (`ACTION_OPEN_DOCUMENT`) sont persistables ; celles d'« Ouvrir avec » et de
   « Partager » ne le sont presque jamais : l'échec (`SecurityException`) est attendu, le
   document est **enregistré quand même**, et sa réouverture depuis la bibliothèque après la fin
   de la permission affiche l'écran d'erreur V8 « inaccessible » (« Retirer des récents » arrive
   à l'étape suivante). **Amendé le 2026-12-02** : une telle entrée est marquée « temporaire » et
   retirée automatiquement une fois son accès perdu (amendement en fin de document). Reprendre une permission déjà persistée rafraîchit sa date ; le système
   retire d'abord les plus anciennes.
6. **Nom affiché** : `OpenableColumns.DISPLAY_NAME` sans l'extension `.pdf` (comme la
   maquette), sinon le titre du PDF, sinon le dernier segment de l'URI ; la taille vient de
   `OpenableColumns.SIZE`. Le titre de la barre du lecteur ne change pas (titre du PDF d'abord).
7. **Vignettes** : dessinées par `PdfThumbnailRenderer` (`core:data`) **à travers `PdfEngine`**
   (`core:data` dépend désormais de `core:pdf` ; MuPDF reste caché derrière `PdfEngine`, et
   aucun module `feature:*` ne dépend de `core:data`). La première page tient dans
   176 × 232 px (44 × 58 dp de la maquette à la densité xxxhdpi), fond blanc, PNG de quelques
   dizaines de Ko, dans `noBackupFilesDir/thumbnails/<documentId>-<date>.png`. Le fichier est
   écrit dans un fichier temporaire puis déplacé : jamais de fichier partiel. Le nom change à
   chaque dessin, ce qui suffit à rafraîchir l'écran. Les vignettes sont dessinées **quand la
   bibliothèque montre une ligne** dont la vignette manque ou date d'avant la dernière ouverture
   (le fichier a pu changer), une à la fois (verrou du dépôt), une seule demande par ouverture ;
   l'ancienne image reste affichée jusqu'au nouveau dessin. Le moteur est injecté
   paresseusement : la bibliothèque ne charge pas la bibliothèque native de MuPDF au démarrage.
   **Amendé par l'ADR 0018** : la page tient désormais dans 416 × 552 px (carte « Reprendre la
   lecture », 104 × 138 dp en xxxhdpi), fichiers `<documentId>-<date>.v2.png` ; une vignette de
   l'ancien format est tenue pour périmée et redessinée quand la bibliothèque la montre.
   La bibliothèque décode seulement les fichiers des lignes visibles (`ThumbnailLoader`, sur le
   dispatcher d'E/S injecté).
8. **Page de départ** (`GetStartPageUseCase`) : la page demandée explicitement (argument de
   navigation, extra `page` d'« Ouvrir avec »), sinon la page enregistrée, sinon la première,
   **toujours ramenée au document** (qui peut avoir rétréci depuis). Ceci **amende l'ADR 0014
   §5** : un extra `page` absent, nul, négatif ou d'un autre type ne vaut plus « première page »
   mais « pas de page demandée » (`IncomingDocumentResult.Accepted.pageIndex` devient nullable,
   argument de navigation `NO_PAGE` = -1). L'activité des benchmarks demande toujours la page 1,
   pour que chaque itération parte du même endroit.
9. **Enregistrement de la page** (`ReadingHistory`, `feature:reader`) : une seconde après le
   dernier changement de page (jamais à chaque image ni à chaque page survolée), et une dernière
   fois à la fermeture du lecteur, dans une portée d'application injectée (`@ApplicationScope`) :
   le `viewModelScope` est déjà annulé quand `onCleared` s'exécute. Rien n'est écrit si la page
   n'a pas changé.
10. **Ce qui est enregistré** : seule une ouverture réussie ajoute ou remonte le document en tête
    de liste ; un document endommagé, non PDF, protégé ou inaccessible n'y entre pas. Une base
    pleine (`SQLiteException`) ne ferme pas le document : il n'est simplement pas enregistré.
    **Amendé par l'ADR 0017** : un document protégé **ouvert avec son mot de passe** entre dans la
    liste, avec le drapeau `is_protected` (schéma version 2), sans vignette ; le mot de passe n'est
    jamais enregistré et rouvrir le document depuis la liste le redemande.
11. **`LibraryViewModel` est rattaché à `MainActivity`** (et non à la destination de la
    bibliothèque) : `LutrinApp` reçoit son état sous forme de `StateFlow`, collecté seulement
    dans la destination, et reste un composable testable sans Hilt.
12. **Écarts avec la maquette E1** (complètent l'ADR 0009) :
    - pas de bouton « grille / liste » (miniatures, V10 en v1.x) ni « Outils » (M6) ;
    - pas de menu « ⋮ » par ligne : son action « Retirer des récents » arrive à l'étape suivante ;
      ajouté par l'[ADR 0016](0016-retirer-et-vider-les-recents.md) ;
    - pas de pastille de cadenas (documents protégés, avec V4) ; ajoutée par l'ADR 0017 ;
    - jamais « 4 pages · Hier » : seul un document ouvert avec succès entre dans la liste, la
      ligne dit donc toujours « Page x / n » ;
    - l'heure suit la langue (« 20:41 » en français, « 8:41 PM » en anglais), pas le réglage
      12 / 24 h de l'appareil ; une date d'une autre année porte l'année (« 19 oct. 2025 ») ;
    - état « chargement » sans indicateur (la lecture prend quelques millisecondes ; un libellé
      reste annoncé par les lecteurs d'écran) et état « erreur » (liste illisible), absents de la
      maquette ;
    - la barre de progression est décorative pour les lecteurs d'écran (la page est déjà dite) ;
      la miniature est décrite (« Première page de … »).

## Conséquences

- Positives :
  - parcours « ouvrir → lire → revenir → rouvrir à la même page », depuis le sélecteur, la liste
    ou « Ouvrir avec » ; testé de bout en bout sous Robolectric (`RecentDocumentsTest`) ;
  - aucune permission nouvelle ; le nombre de permissions persistées reste borné ;
  - MuPDF reste derrière `PdfEngine`, l'ouverture du lecteur ne partage pas le CPU avec une
    vignette, et le démarrage ne charge pas MuPDF.
- Négatives / dette acceptée :
  - un document reçu par « Ouvrir avec » sans permission persistable apparaît dans la liste,
    souvent sans vignette, et peut ne plus s'ouvrir après la fermeture de l'application
    appelante (écran V8) ; *amendé le 2026-12-02 : il est alors retiré tout seul de la liste* ;
  - un même fichier ouvert par deux URI donne deux entrées (point ouvert 16) ;
  - zoom (abandonné le 2026-11-25) et décalage non restaurés ;
  - une vignette est dessinée au premier affichage de la bibliothèque qui suit l'ouverture, donc
    avec un léger délai (l'image d'attente de la maquette s'affiche entre-temps).
- Actions de suivi :
  - ~~« Retirer des récents » (V8 et menu de ligne) et « Vider les récents » (E3)~~ : fait,
    ADR 0016 ;
  - essais sur appareil : permission persistée après redémarrage, liste de plus de 50
    documents, document supprimé ou permission retirée depuis « Fichiers » ;
  - empreinte du contenu (point ouvert 16), décalage dans la page (F12 ; le zoom est abandonné).


## Amendement du 2026-12-02 : les entrées à accès temporaire sont retirées d'elles-mêmes

### Contexte

Le point 5 gardait dans la liste un document reçu avec un accès temporaire (pièce jointe de
messagerie, la plupart des « Ouvrir avec ») : « enregistré quand même », avec l'écran V8 à la
réouverture. Après la fin de l'accès, la bibliothèque montrait donc des lignes mortes, qui ne
s'ouvraient plus et qu'il fallait retirer à la main. Le mainteneur a tranché : l'entrée est
toujours **ajoutée** et reste utilisable tant que l'accès dure, puis elle **disparaît toute seule**,
sans message. Un document dont la permission est persistante n'est jamais retiré par ce mécanisme.

### Constat : l'accès temporaire ne se perd pas avec le processus

La piste de départ était « l'accès temporaire est perdu quand le processus meurt ». Ce n'est pas ce
que dit l'ADR 0014 (§4) : l'autorisation d'un `ACTION_VIEW` / `ACTION_SEND` est **tenue par le
système pour la tâche qui l'a reçue** (l'enregistrement de l'activité), pas par le processus. Un
processus tué en arrière-plan, dont la tâche reste dans les applications récentes, retrouve son
accès quand l'utilisateur revient. Retirer toute entrée temporaire « au démarrage d'un nouveau
processus » ferait donc disparaître de la bibliothèque, et du dépôt, un document que l'utilisateur
est en train de lire.

Le critère est donc la question posée au système : **cette application peut-elle lire cette URI
maintenant ?** `Context.checkUriPermission(uri, myPid, myUid, FLAG_GRANT_READ_URI_PERMISSION)` y
répond depuis la table des autorisations, par un appel au système et **sans appeler le
fournisseur** : pas d'entrée-sortie sur le fichier, rien qui bloque sur un fournisseur lent ou une
carte SD absente. `ContentResolver.persistedUriPermissions` dit, sans E/S non plus, lesquelles sont
persistantes. *Ces deux réponses du vrai système n'ont été vérifiées que sous Robolectric ; l'essai
sur appareil est dans `docs/verification-appareil-m5.md` §2.10.*

### Décision

1. **Le genre d'accès est enregistré avec l'entrée** : colonne `access_grant` de `recent_documents`,
   **schéma Room 4** (migration automatique 3 → 4, test de migration) : `0` inconnu (entrées d'avant
   la version 4), `1` persistant (`takePersistableUriPermission` a réussi, ou la permission était déjà
   persistée), `2` temporaire. Chaque ouverture réussie la réécrit (un document choisi dans le
   sélecteur après avoir été reçu en temporaire devient persistant, et l'inverse ne le rend pas
   temporaire : si la permission persistante existe, elle compte). Le domaine l'expose par
   `RecentDocument.isTemporary`. `DocumentAccess.keep` rend `true` quand la permission est déjà
   persistée, même si l'accès de l'intent courant ne peut pas l'être (avant : `false`, ce qui aurait
   marqué temporaire un document choisi dans le sélecteur puis rouvert par « Ouvrir avec »).
2. **Nettoyage** : `PurgeInaccessibleRecentsUseCase` → `RecentDocumentsRepository.purgeInaccessible()`.
   `LibraryViewModel` l'appelle **avant la première émission de la liste**, à chaque fois que
   l'écran se remet à la montrer (le flux d'état est relancé après 5 s sans observateur) : la ligne
   morte n'apparaît jamais, et n'est pas affichée un instant puis retirée. Il n'y a rien à lancer au
   démarrage de l'application : la liste n'est lue que par la bibliothèque, et un démarrage par
   « Ouvrir avec » n'affiche pas la bibliothèque. Le coût est un appel au système par entrée non
   persistante (50 au plus).
3. **Une entrée est vivante** (donc gardée) si l'une de ces conditions est vraie, de la moins chère à la
   plus chère : son accès est `persistant` ; son URI figure dans `persistedUriPermissions` ; son URI a été
   **ouverte depuis le démarrage du processus** (ensemble en mémoire du dépôt, filet de sécurité :
   un « non » inattendu du système ne retire jamais le document que l'utilisateur lit, ni celui qu'il
   vient d'ouvrir) ; le système dit l'URI lisible (`checkUriPermission`). Sinon elle est **morte** et
   sort de la liste par le chemin unique `release` (ligne, page, rotation, vignette, permission),
   sous le verrou du dépôt, sans pouvoir être interrompue entre la ligne et la vignette.
4. **Entrées déjà présentes** (genre `0`) : mortes si leur URI n'est pas persistante et que le
   système ne la dit pas lisible, comme les autres. Celles qui restent reçoivent leur genre
   (`persistant` si l'URI est persistée, sinon `temporaire`) ; la mise à jour ne touche jamais un
   genre déjà connu (`WHERE access_grant = 0`).
5. **Documents persistants supprimés ou déplacés : comportement inchangé** (ADR 0016, V8 avec
   « Retirer des récents »). Aucun critère fiable n'a été trouvé qui ne passe pas par une ouverture
   du fichier : le système garde la permission persistante d'une URI dont le fichier a disparu,
   et interroger le fournisseur est une E/S qui peut échouer pour des raisons passagères (nuage
   hors ligne, carte SD retirée, fournisseur tué) et ferait perdre à tort la page et la rotation
   d'un document qui reviendra.
6. **Aucun message** : ni `SPEC.md` (F11, §6) ni les maquettes de E1 ne prévoient d'annonce pour
   un retrait automatique, et la ligne qui disparaît d'une liste que l'utilisateur ne regardait pas
   n'a rien à lui dire.
7. **Prêt pour la copie locale** (lot suivant, non implémenté) : le genre est stocké, pas recalculé.
   Une copie locale d'un document reçu en temporaire pourra remplacer l'URI de l'entrée par celle de
   la copie et lui donner un quatrième genre (code `3`, ajouté à `AccessGrant` sans migration : la
   colonne est un entier) que `isAccessible` traitera comme vivant ; `RecentDocument.isTemporary`
   dit déjà quelles entrées proposer à la copie. **Fait par l'ADR 0033** (2026-12-03), avec des
   colonnes dédiées plutôt que le remplacement de l'URI : l'entrée garde son URI, et la copie, en
   option désactivée par défaut, est lue tant que son fichier existe.

### Conséquences

- Positives : plus de ligne morte dans la bibliothèque ; les entrées d'avant la migration sont
  nettoyées dès la première ouverture de la bibliothèque ; aucune entrée lue en ce moment n'est
  retirée.
- Négatives / dette acceptée :
  - un document ouvert dans ce processus reste dans la liste jusqu'au processus suivant, même si
    son accès a pris fin entre-temps (la réouverture donne l'écran V8, comme avant) ;
  - un document persistant dont le fichier a disparu reste, avec son écran V8 (point 5) ;
  - la page et la rotation d'un document temporaire sont perdues avec l'entrée : rouvrir la même
    pièce jointe plus tard recommence à la première page ;
  - le comportement du système (accès tenu par la tâche, `checkUriPermission`) n'est vérifié sur
    appareil que par l'essai de `docs/verification-appareil-m5.md` §2.10.
- Tests : migration 3 → 4 (entrées, rotation et page conservées, genre inconnu), DAO
  (`resolveAccessGrant`, convertisseur), dépôt (persistant, temporaire, entrée d'avant la
  migration dans ses trois cas, entrée ouverte dans ce processus, accès encore accordé, liste
  mixte, liste vide, vignette et permission libérées, page et rotation oubliées),
  `ContentResolverDocumentAccess` (`persistedUris`, `isGranted`, `keep` d'une permission déjà
  persistée), cas d'usage, faux dépôt et `LibraryViewModel` (nettoyage avant la première liste, à
  chaque reprise de l'observation).
