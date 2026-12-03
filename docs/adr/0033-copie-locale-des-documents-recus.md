# 0033 — Copie locale des documents reçus avec un accès temporaire

- **Statut** : accepté
- **Date** : 2026-12-03
- **Décideurs** : mainteneur (décisions du 2026-12-02), agent de codage
- **Références** : `SPEC.md` F11, §4.4 (Paramètres), §5 ; ADR 0004 (sauvegarde désactivée), 0014,
  0015 (et son amendement du 2026-12-02), 0016, 0027 (partage) ; `AGENTS.md` §9 et §10

## Contexte

Depuis l'amendement de l'ADR 0015, un document reçu avec un accès temporaire (« Ouvrir avec », pièce
jointe, « Partager ») est retiré des récents dès que le système ne l'accorde plus : sa page, sa
rotation et sa vignette sont perdues. Le mainteneur a demandé, le 2026-12-02, de pouvoir garder ces
documents, **en option**, par une copie locale. Décisions imposées :

1. option dans les Paramètres, **désactivée par défaut** (vie privée), avec une phrase
   d'explication ; désactivée, le comportement de l'ADR 0015 amendé reste inchangé ;
2. seuls les documents reçus avec un accès temporaire sont copiés (ceux dont `keep` a échoué) ; un
   document choisi dans le sélecteur, donc persistant, ne l'est jamais ;
3. pas de doublons : le contenu est identifié par son empreinte ;
4. emplacement : le stockage privé de l'application par défaut, ou un dossier choisi par
   `ACTION_OPEN_DOCUMENT_TREE`, avec retour automatique au stockage privé et message si ce dossier
   disparaît ;
5. place occupée et bouton « Supprimer les copies », avec confirmation ;
6. retirer un document de l'historique supprime sa copie, sauf si une autre entrée l'utilise ;
7. copie octet par octet, fichier temporaire puis déplacement, jamais d'écrasement, pas de fichier
   partiel, dispatcher injecté, aucun nom ni chemin dans les journaux.

## Options envisagées

### Où l'entrée trouve sa copie

#### Option A — Remplacer l'URI de l'entrée par celui de la copie
- Avantages : aucune colonne nouvelle.
- Inconvénients : l'identifiant `documentId` est dérivé de l'URI (ADR 0015) ; le changer casse
  l'identifiant vu par les assistants et le nom des vignettes. Surtout, le lecteur ouvert sur l'URI
  d'origine continue d'enregistrer la page par cet URI : après le remplacement, plus aucune page ne
  serait gardée pendant la lecture en cours. Deux entrées de même contenu auraient le même URI, ce
  que l'index unique de la colonne `uri` refuse.

#### Option B — Des colonnes dédiées (retenue)
- Avantages : l'entrée garde son URI, son `documentId`, sa page, sa rotation et sa vignette sans
  rien recopier ; plusieurs entrées peuvent partager une copie ; le compteur de références est une
  requête.
- Inconvénients : une migration Room (4 → 5), automatique.

### Comment ouvrir une copie du stockage privé

#### Option A — Par chemin (`DocumentSource.FromFile` ou `file://`)
- Inconvénients : l'impression et le partage (ADR 0026, 0027) reçoivent un URI ; un `file://`
  partagé lève `FileUriExposedException`, et le lecteur devrait distinguer deux sortes de sources.

#### Option B — Par le `FileProvider` de l'application (retenue)
- Avantages : la copie est un `content://` comme les autres : `PdfEngine` l'ouvre par
  `ContentResolver.openFileDescriptor` (aucun changement de `core:pdf`), l'impression la lit, le
  partage l'accorde en lecture seule au destinataire. Le fournisseur n'est pas exporté.
- Inconvénients : un composant de plus dans le manifeste (aucune permission).

### Empreinte

MD5 avait été cité. **SHA-256** est retenu, au même coût : l'empreinte est calculée pendant la copie,
en un seul passage du flux, et le débit est limité par la lecture du fournisseur, pas par le
calcul. SHA-256 est sans collision connue (MD5 en a de fabriquées à volonté), déjà utilisé par
`documentIdFor`, et disponible partout par `MessageDigest`.

## Décision

1. **Réglage** : `LocalCopySettings` (domaine), stocké dans le même fichier DataStore que les autres
   préférences (`local_copy_enabled`, `local_copy_folder`, `local_copy_folder_lost`), désactivé par
   défaut. Désactiver l'option ne copie plus rien ; **les copies déjà faites restent** jusqu'à
   « Supprimer les copies » (elles sont à l'utilisateur, et les supprimer en silence retirerait des
   récents des documents qu'il voulait garder).
2. **Qui est copié** : `KeepLocalCopyUseCase` ne fait rien si l'option est désactivée, ni pour une
   entrée qui n'est pas `isTemporary` (persistante, inconnue, déjà copiée). Le lecteur
   (`ReadingHistory`) le lance **après l'enregistrement de l'ouverture**, dans l'`ApplicationScope` :
   la lecture n'attend jamais la copie, et quitter le lecteur ne l'interrompt pas. L'accès temporaire
   est encore valable à ce moment (il est tenu par la tâche, ADR 0015).
3. **Copie** (`ContentResolverLocalCopyStore`), en deux temps et une copie à la fois :
   - lecture du document par `ContentResolver.openInputStream`, **octet par octet**, vers un fichier
     temporaire de `cacheDir/local_copy_partial/`, avec le calcul de **SHA-256 dans le même
     passage** (`copyHashing`). Un PDF chiffré reste chiffré : rien n'est déchiffré ni réécrit ;
   - recherche d'une copie de même empreinte : si elle existe (et son fichier aussi), l'entrée la
     **réutilise** et le fichier temporaire est supprimé ;
   - sinon **déplacement** du fichier temporaire vers `filesDir/local_copies/<sha256>/<nom>.pdf`
     (`ATOMIC_MOVE`, sans jamais remplacer : un fichier déjà présent dans ce dossier a la même
     empreinte, il est réutilisé tel quel), ou copie vers un **nouveau document** du dossier choisi
     (`DocumentsContract.createDocument`, le fournisseur rend le nom unique) ;
   - en cas d'échec ou d'annulation, le fichier temporaire, et le document partiel du dossier choisi,
     sont supprimés (`finally`, `NonCancellable`) ; les restes d'un processus tué pendant une copie
     sont effacés au début de la copie suivante ;
   - toutes les E/S passent par le dispatcher d'E/S injecté ; rien n'est journalisé.
4. **Taille maximale : 512 Mio par document** (`MAX_LOCAL_COPY_BYTES`). C'est plus de deux fois le
   document de 200 Mo que le lecteur doit ouvrir (`SPEC.md` §3), et assez bas pour qu'une seule
   copie ne remplisse jamais un téléphone. Au-delà, rien n'est copié (`TooLarge`) et l'entrée suit
   la règle de l'ADR 0015 amendé.
5. **Espace disque** : une copie laisse toujours **64 Mio libres** (`SPACE_RESERVE_BYTES`). Si le
   fournisseur donne la taille, une copie qui ne tient pas est refusée avant toute lecture ; sinon
   l'espace libre est vérifié à chaque Mio écrit. L'espace libre est celui que
   `StorageManager.getAllocatableBytes` accorde à l'appli (il compte le cache que le système
   libérerait pour elle), et non `File.usableSpace`. Un manque de place arrête la copie
   (`NotEnoughSpace`) sans laisser de fichier.
6. **Base de données, schéma 5** : colonnes `local_copy_sha256`, `local_copy_uri`, `local_copy_size`
   (nulles sans copie) et un index sur l'empreinte ; migration automatique 4 → 5, testée. Le genre
   d'accès d'une entrée copiée devient **`LOCAL_COPY` (code 3)**, sans migration (colonne entière).
   `RecentDocument` gagne `hasLocalCopy` ; `isTemporary` est faux pour une entrée copiée.
7. **Lecture** : l'entrée garde son URI d'origine. `GetReadableUriUseCase` donne l'URI de la copie
   tant que son fichier existe, sinon l'URI d'origine ; le lecteur l'ouvre, et l'impression, le
   partage et les propriétés lisent la même source. La page et la rotation sont enregistrées par
   l'URI d'origine, comme avant. Le nom et la taille de l'entrée sont gardés quand le fournisseur
   d'origine ne répond plus. La vignette est dessinée depuis la copie.
8. **Vivant** : pour `PurgeInaccessibleRecentsUseCase`, une entrée dont la copie existe est vivante,
   quel que soit l'accès d'origine. Si le fichier de la copie a disparu (et que l'accès d'origine aussi),
   l'entrée est retirée comme une entrée temporaire morte.
9. **Compteur de références** : c'est le nombre de lignes de même empreinte (`COUNT(*)`), pas un
   compteur stocké qui pourrait dériver. Le chemin unique de sortie de la liste (`release` :
   retrait, vidage, éviction au-delà de 50, nettoyage) supprime la copie quand ce nombre tombe à 0.
   Une entrée copiée choisie plus tard dans le sélecteur devient persistante et rend sa copie (même
   règle).
10. **« Supprimer les copies »** : toutes les copies sont supprimées ; chaque entrée qui en
    dépendait **redevient temporaire**, puis le nettoyage de l'ADR 0015 amendé s'applique aussitôt :
    elle **reste** si son accès d'origine vaut encore (document ouvert dans ce processus, tâche encore
    vivante), elle est **retirée** sinon, avec sa page, sa rotation et sa vignette. C'est la
    solution la plus cohérente : marquer « inaccessible » une entrée que rien ne peut plus ouvrir
    recréerait les lignes mortes que l'amendement de l'ADR 0015 a supprimées. Le message de
    confirmation le dit.
11. **Dossier choisi** : la permission de lecture et d'écriture est persistée
    (`takePersistableUriPermission`), celle du dossier précédent rendue. Si le dossier est supprimé ou
    sa permission révoquée (constaté par `CheckLocalCopyFolderUseCase` à l'ouverture des Paramètres,
    ou au moment d'une copie), l'application **revient au stockage privé**, rend la permission, et
    **le dit dans les Paramètres** (message sous l'option, jusqu'au prochain choix d'emplacement) ;
    la copie en cours est refaite dans le stockage privé. **Sort des copies déjà dans ce dossier** :
    l'application ne peut plus les lire ni les supprimer ; les entrées qui en dépendaient sont
    retirées au prochain nettoyage (leur copie n'« existe » plus pour l'application), et les
    fichiers restent dans le dossier, à l'utilisateur. Rien n'est recopié : il n'y a plus de source.
12. **Copies voulues, pas des fichiers temporaires** : `AGENTS.md` §9 demande que les fichiers
    temporaires soient dans `cacheDir` et supprimés à la fermeture. Le fichier de travail d'une
    copie l'est. La copie terminée, elle, est une donnée que l'utilisateur a demandé de garder : elle
    va dans `filesDir` (que le système ne vide pas sous pression comme `cacheDir`) et ne disparaît
    que par « Supprimer les copies » ou le retrait de la dernière entrée qui l'utilise.
13. **Sauvegarde** : `allowBackup="false"`, et les règles `data_extraction_rules.xml` et
    `backup_rules.xml` excluent déjà tout le domaine `file` (ADR 0004) : `filesDir/local_copies`
    n'est ni sauvegardé ni transféré. Le `FileProvider` (`<application id>.localcopies`, non
    exporté) ne sert que `files/local_copies/`.

## Conséquences

- Positives : un document reçu en pièce jointe peut rester dans la bibliothèque, avec sa page, sa
  rotation et sa vignette ; deux réceptions du même fichier ne prennent la place qu'une fois ;
  l'option désactivée ne change rien à l'ADR 0015 amendé ; aucune permission nouvelle (le dossier
  passe par le SAF), aucune dépendance nouvelle (`FileProvider` est dans `androidx.core`).
- Négatives / dette acceptée :
  - la copie prend de la place sur le téléphone (bornée par 512 Mio par document et la réserve de
    64 Mio) ; l'utilisateur la voit et la libère dans les Paramètres ;
  - le SAF n'a pas de déplacement atomique entre le stockage privé et un dossier de l'utilisateur :
    le fichier temporaire complet est copié dans un nouveau document, supprimé en cas d'échec ;
  - si le document d'origine change sous le même URI après la copie, le lecteur continue d'ouvrir
    la copie (le contenu fait foi tant qu'elle existe) ;
  - un dossier perdu laisse ses copies hors de portée de l'application ;
  - le comportement réel du sélecteur de dossier, de `createDocument` et des permissions de dossier
    n'est vérifié que sur appareil (`docs/verification-appareil-m5.md` §2.11).
- Tests : empreinte et copie octet par octet (`HashingCopierTest`), store (copie, PDF chiffré
  identique, limites de taille et d'espace, source révoquée, lecture coupée, annulation sans
  fichier partiel, restes effacés, déplacement sans écrasement, réutilisation, dossier non accordé,
  noms de fichiers), dépôt (copie, dossier, document persistant jamais copié, dédoublonnage,
  compteur de références, vidage, nettoyage avec et sans fichier de copie, page, rotation et vignette
  conservées, vignette depuis la copie, retour au persistant, « Supprimer les copies », échecs),
  migration 4 → 5, DataStore, cas d'usage (option désactivée, persistant, dossier perdu, choix et
  contrôle du dossier), lecteur (copie demandée ou non, lecture et partage depuis la copie),
  ViewModel et écran des Paramètres, accessibilité, captures Roborazzi (clair, sombre, police
  200 %, français, dossier perdu).
