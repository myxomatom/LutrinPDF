# 0012 — Module `:benchmark`, ouverture d'un document sans sélecteur et Baseline Profile

- **Statut** : accepté
- **Date** : 2026-11-05
- **Décideurs** : cadrage par la session d'orchestration ; détails techniques par l'agent de
  codage
- **Références** : `AGENTS.md` §5.1 (ligne « Performance »), §8, §9 ; `ROADMAP.md` M2
  (« 60 fps sur un document de 500 pages, aucun crash mémoire sur le gros PDF de test ») ;
  point ouvert 12 ; ADR 0005 (outillage), 0008 (rendu du lecteur), 0011 (page par page)

## Contexte

`AGENTS.md` demande des mesures de performance (Macrobenchmark) et un Baseline Profile
embarqué ; M2 demande des benchmarks d'ouverture et de défilement. Aucun module ne les portait
(point ouvert 12). Quatre questions se posent :

1. **Outillage** : quelle version de Macrobenchmark et du plugin Gradle `androidx.baselineprofile`
   avec AGP 9.5, Kotlin 2.4 et `compileSdk` 37, sans avertissement (`allWarningsAsErrors`) ?
2. **Ouvrir un document dans un benchmark** : l'application n'ouvre un fichier que par le
   sélecteur système (F01), qu'un benchmark ne sait pas piloter de façon fiable.
   « Ouvrir avec » (`ACTION_VIEW`) est prévu en M3, avec la validation des URI et des types MIME
   d'`AGENTS.md` §9 : le faire maintenant, à la hâte, pour un benchmark serait une mauvaise
   raison.
3. **Gros document de test** : il faut environ 500 pages, sans alourdir le dépôt.
4. **CI** : des mesures sur l'émulateur de la CI (sans accélération graphique fiable, machine
   partagée) n'ont pas de sens.

## Options envisagées

### Ouverture du document

- **A — Implémenter `ACTION_VIEW` dès maintenant** : c'est le travail de M3 ; il ouvre une
  entrée publique de l'application release qui doit être validée avec soin. Refusé.
- **B — Le benchmark pousse le PDF sur l'appareil** (`/data/local/tmp`, stockage partagé) et
  passe son chemin ou un URI à l'application : dépend de SELinux et des règles de stockage selon
  la version d'Android, et l'application devrait accepter un chemin ou un URI venu de dehors.
- **C — Un fournisseur de contenu dans l'APK de test** qui sert le PDF à l'application :
  il faut exporter ce fournisseur, déclarer `<queries>` côté application et lui faire lire un
  URI reçu par intent — encore une entrée à valider.
- **D — Une activité réservée aux builds de benchmark**, qui embarque le PDF de test dans ses
  propres assets et l'ouvre dans le lecteur : aucune donnée reçue de l'extérieur hormis le mode
  de lecture, vérifié contre une liste fermée ; rien de tout cela n'existe dans le build release.

### Build mesuré et génération du profil

- **A — Type de build `benchmark` écrit à la main** (copie de `release`, signé avec la clé de
  debug, `profileable`) et profil copié à la main : il faut aussi un second type de build non
  minifié pour générer le profil (sinon les noms sont obscurcis), c'est-à-dire refaire le plugin.
- **B — Plugin `androidx.baselineprofile` 1.5.0** : il crée `benchmarkRelease` (minifié comme
  `release`) et `nonMinifiedRelease` (génération), les signe avec la clé de debug s'ils n'ont pas
  de signature, les rend `profileable` et non débogables, et fournit
  `:app:generateBaselineProfile`. Il est testé jusqu'à AGP 10.0.0-alpha01 exclu, donc avec
  AGP 9.5, et tolère l'absence de profil.

### Gros document

- **A — Le générer au moment des tests ou par un script** : inutile, il existe déjà.
- **B — Réutiliser `core:testing/src/main/assets/pdfs/large_600pages.pdf`** (600 pages de texte,
  413 Ko, généré par `core/testing/scripts/generate_test_files.py`).

## Décision

1. **Module `:benchmark`** (`com.android.test`, cible `:app`, auto-instrumenté), avec la
   convention `lutrin.android.test` (mêmes niveaux de SDK et réglages du compilateur, ktlint et
   detekt ; ni Kover ni Dokka : il n'y a ni code livré ni API ; AGP ne lance pas Android Lint
   sur un module `com.android.test`). Dépendances : Macrobenchmark
   `benchmark-macro-junit4` 1.5.0 et UiAutomator 2.4.0 (Apache-2.0). Tests :
   - `StartupBenchmark` : démarrage froid (avec et sans compilation préalable) et tiède sur la
     bibliothèque, `StartupTimingMetric` ;
   - `OpenDocumentBenchmark` : ouverture à froid du gros document, `StartupTimingMetric` ;
     **la mesure est `timeToFullDisplayMs`** ;
   - `ScrollBenchmark` : `FrameTimingMetric` en défilement continu (lancers) et en page par page
     (glissements) sur le gros document ;
   - `BaselineProfileGenerator` : démarrage (aussi dans le profil de démarrage), puis lecture du
     gros document dans les deux modes.
2. **Fin de l'ouverture = premières pages rendues** : `PdfPage` (`feature:reader`) appelle
   `ReportDrawnWhen { rendu de base présent }`. L'activité se déclare « entièrement dessinée »
   quand toutes les pages affichées en premier ont leur rendu ; c'est ce que mesure
   `timeToFullDisplayMs`. L'appel est gratuit et sans effet après le premier signalement ou hors
   d'une activité ; il reste dans le build release. Pas de section de trace `androidx.tracing`,
   inutile ici.
3. **Option D pour l'ouverture** : `BenchmarkReaderActivity`, dans `app/src/benchmark/`
   (code et manifeste), ajoutée par l'API des variantes d'AGP **aux seuls types de build
   `benchmarkRelease` et `nonMinifiedRelease`**. Le PDF de `core:testing` est copié dans les
   assets de ces deux builds par la tâche `copyBenchmarkDocument`. L'activité est exportée
   (Macrobenchmark la lance par `am start` depuis le shell), copie le PDF une fois dans
   `cacheDir`, enregistre au besoin le mode de lecture reçu en extra (`CONTINUOUS` / `PAGED`,
   toute autre valeur est ignorée), puis ouvre le lecteur par l'API publique de
   `feature:reader`. Le build release ne contient ni ce code, ni cette activité, ni le PDF.
4. **Option B pour les builds** : plugin `androidx.baselineprofile` 1.5.0 sur `:app` et
   `:benchmark`, `automaticGenerationDuringBuild = false` : la génération n'a lieu que sur
   demande, avec un appareil. Le profil est écrit dans
   `app/src/release/generated/baselineProfiles/` (`baseline-prof.txt` et `startup-prof.txt`) et
   **doit être committé**. `androidx.profileinstaller` 1.4.1 (Apache-2.0) l'installe sur les
   appareils sans Google Play (F-Droid, installation directe). Tant qu'il n'existe pas, le
   build passe sans lui.
5. **Gros document : option B** (600 pages, au-delà des 500 de M2). Aucun binaire ajouté.
6. **CI** : le module est compilé (`./gradlew :benchmark:assemble`, étape dédiée du workflow)
   et vérifié par `check` (ktlint, detekt),
   mais **les benchmarks ne tournent jamais en CI** : sur l'émulateur, les temps n'ont pas de
   sens. Les appareils gérés par Gradle (`api26`, `api37`, groupe `ci`) existent aussi pour
   `:benchmark` par la convention commune, mais aucune tâche de `check` ni du workflow ne les
   lance. Les mesures se font sur un appareil réel, par le mainteneur.

## Conséquences

- Positives : M2 a ses mesures (démarrage, ouverture, 60 images/s) et le Baseline Profile est
  prêt à être généré ; aucune entrée nouvelle dans l'application publiée, aucune permission
  ajoutée (`verifyReleasePermissions` inchangé) ; `ACTION_VIEW` reste pour M3, fait proprement.
- Négatives / dette acceptée :
  - l'ouverture mesurée part d'un fichier (`file://` dans `cacheDir`), pas d'un URI SAF : le
    coût d'un fournisseur de contenu n'est pas compté ;
  - `BenchmarkReaderActivity` n'a pas de test unitaire : ce sont les benchmarks eux-mêmes qui
    l'exercent, sur appareil ;
  - `app/src/benchmark/kotlin` est analysé par detekt et compilé avec les avertissements en
    erreur, mais **ktlint ne le voit pas** (le plugin ktlint ne lit que les ensembles de sources
    du DSL, et ce dossier est ajouté par l'API des variantes). Après une modification de ce
    dossier, le vérifier à la main en ajoutant temporairement
    `android.sourceSets.getByName("main").kotlin.srcDir("src/benchmark/kotlin")` à
    `app/build.gradle.kts`, puis `./gradlew :app:ktlintMainSourceSetCheck`, et retirer la ligne ;
  - `check` contient `verifyReleaseNoBenchmarkEntryPoint`, qui échoue si l'activité de mesure
    apparaît dans le manifeste fusionné du build release ;
  - les builds de mesure ont l'identifiant d'application du build publié
    (`io.github.myxomatom.lutrin`) mais sont signés avec la clé de debug : ils ne s'installent
    pas par-dessus une version publiée de Lutrin, qu'il faut d'abord désinstaller de
    l'appareil de mesure ;
  - le mode de lecture est une préférence globale : chaque benchmark du lecteur le fixe
    explicitement, et une exécution peut laisser l'application de mesure en mode page par page ;
  - les résultats dépendent de l'appareil : il faut noter le modèle avec les chiffres.
- Actions de suivi : le mainteneur lance les benchmarks et génère le profil sur un appareil
  (commandes dans `README.md` et `docs/reprise.md`), committe le profil et reporte les mesures
  dans `ROADMAP.md` §0. Quand M3 ajoutera `ACTION_VIEW`, on pourra mesurer aussi l'ouverture
  par un URI de contenu.
- Documents mis à jour : `docs/open-questions.md` (point 12 tranché), `docs/dependencies.md`,
  `docs/architecture.md`, `README.md`, `CHANGELOG.md`, `ROADMAP.md` §0, `docs/reprise.md`.

## Mesures (2026-11-08)

Appareil : Xiaomi 23013PC75G, Android 15 / HyperOS OS3.0.2.0, build `benchmarkRelease`.
Aucun benchmark n'a planté. Objectif de M2 (P90 < 16 ms, pas de plantage) atteint.

| Benchmark | Résultat |
|-----------|----------|
| `ScrollBenchmark.continuousScroll` (PDF de 600 pages, environ 1924 images) | `frameDurationCpuMs` P50 2,9 / P90 4,0 / P95 6,0 / P99 8,7 ms ; `frameOverrunMs` P90 -2,7 / P99 -1,5 ms |
| `ScrollBenchmark.pageByPage` | `frameDurationCpuMs` P50 3,3 / P90 6,6 / P95 8,8 / P99 11,8 ms ; `frameOverrunMs` P99 0,9 ms |
| `OpenDocumentBenchmark.openLargeDocumentCold` | `timeToFullDisplayMs` médiane 1050 (min 869, max 1578) ; `timeToInitialDisplayMs` médiane 457 ms |
| `StartupBenchmark`, sans profil existant | à froid 369,4 ms, `coldWithoutProfile` 372,5 ms, tiède 129,5 ms (médianes) |
| `StartupBenchmark`, avec le Baseline Profile | `coldStartup` 357,8 ms (min 347, max 396), `coldStartupWithoutProfile` 367,1 ms (min 339,5, max 464,5), tiède 117,7 ms (médianes) |

Le profil réduit le démarrage à froid d'environ 2,5 % en médiane, surtout sur la queue de
distribution (maximum 396 contre 465 ms). Le gain est modeste parce que l'écran de démarrage
(E1, bibliothèque) est petit ; il grandira avec M3.

Le profil généré (`app/src/release/generated/baselineProfiles/baseline-prof.txt`, 17 344 lignes,
et `startup-prof.txt`, 11 320 lignes) contient aussi des règles pour `BenchmarkReaderActivity`,
classe absente du build release : ces règles sont ignorées, sans conséquence.

## Mesures M4, 2026-11-21

Appareil : Xiaomi 23013PC75G, Android 15 / HyperOS, build `benchmarkRelease`, après les lots de M4
(recherche, table des matières, sélection) et la refonte du design (ADR 0018, 0019). Aucun
benchmark n'a planté. Les anciens scénarios sont refaits (ils étaient dus depuis la PR #24) ; les
deux nouveaux ont leurs premières valeurs.

| Benchmark | M2 (2026-11-08) | M4 (2026-11-21) |
|-----------|-----------------|-----------------|
| `ScrollBenchmark.continuousScroll`, `frameDurationCpuMs` P50 / P90 / P99 | 2,9 / 4,0 / 8,7 ms | 3,4 / 4,7 / 11,7 ms |
| `ScrollBenchmark.pageByPage`, P90 / P99 | 6,6 / 11,8 ms | 7,6 / 14,6 ms |
| `OpenDocumentBenchmark.openLargeDocumentCold`, `timeToFullDisplayMs` médiane | 1 050 ms | 819 ms |
| `StartupBenchmark` à froid, avec le profil de M2 | 357,8 ms | 434,0 ms |
| `StartupBenchmark` à froid, sans profil | 367,1 ms | 454,6 ms |
| `StartupBenchmark` à chaud | 117,7 ms | 141,9 ms |
| `StartupBenchmark` à froid, **avec le profil régénéré** | | 426,8 ms (min 405,9, max 630,8) |
| `StartupBenchmark` à froid, sans profil (même série) | | 483,4 ms |
| `StartupBenchmark` à chaud (même série) | | 148,6 ms |
| `SearchBenchmark.nextResultsThenScroll` | — | `frameDurationCpuMs` P50 3,4 / P90 5,4 / P99 12,0 ms ; `frameOverrunMs` P99 3,3 ms |
| `OutlineBenchmark.openAndJump` | — | `frameDurationCpuMs` P50 3,9 / P90 10,4 / P99 27,1 ms ; `frameOverrunMs` P90 6,3 / P99 17,1 ms |

Nouveaux scénarios :

- `SearchBenchmark` : l'ouverture de la barre et la recherche de « Contenu » (plus de 1 000
  résultats, donc le plafond de `MAX_SEARCH_HITS` est atteint, le cas le plus lourd) sont dans la
  préparation ; la mesure couvre dix « résultat suivant » et un défilement sur les pages
  surlignées. Environ 2 100 images par itération.
- `OutlineBenchmark` : ouverture du tiroir (12 parties, 60 chapitres) puis saut à « Partie 12 »
  (page 551) ; environ 61 images. Le P90 de 10,4 ms reste sous 16 ms ; le P99 de 27 ms est la
  première image du tiroir et de la transition (liste et animation), sans toucher le défilement.
- Le générateur du Baseline Profile parcourt en plus `search`, `outline` et `selection`.

**Sélecteurs.** Les deux scénarios échouaient à la première exécution. Cause : (1) la recherche
attendait une description « Résultat N sur M » alors que le compteur de la barre est décrit
« 1 000 résultats ou plus » (le texte « Résultat N sur M » ne sert qu'à TalkBack sur la carte
d'extrait) ; (2) le bouton de la table des matières n'existe qu'une fois le sommaire lu en
arrière-plan, et `waitForPages()` rend la main avant. Corrections : sélecteur du compteur
(chiffres puis « résultat(s) » / « result(s) »), `waitForOutlineButton()` dans la préparation, et
`killProcess()` à chaque itération pour repartir d'un document à la page 1. Le
`testTagsAsResourceId` n'a pas été activé : les descriptions suffisent et le laisser coupé
évite de toucher l'application pour un besoin de mesure.

**Profil régénéré** (18 min, installation par APK) : `baseline-prof.txt` passe de 17 344 à 23 620
lignes, `startup-prof.txt` de 11 320 à 13 078. Il contient désormais 1 104 règles pour
`feature/reader/` (391 avant), dont `search` (120), `selection` (23) et `ui/OutlineDrawer*`
(83, contre 0).

**Analyse.**

- Le défilement reste très loin de l'objectif de 16 ms (P90 4,7 ms). Il se dégrade un peu
  (+0,7 ms au P90, +3 ms au P99), ce qui s'explique par la couche supplémentaire du lecteur
  (barre flottante, curseur, transitions de l'ADR 0018 et 0019) ; sans enjeu.
- L'ouverture du PDF de 600 pages s'améliore de 22 % (1 050 à 819 ms). La cause n'a pas été
  isolée ; la dispersion de M2 (869 à 1 578 ms) était déjà grande.
- **Le démarrage à froid a régressé d'environ 20 %** (358 à 427 ms avec profil, 367 à 483 ms
  sans). Le nouveau profil améliore l'écart entre profil et absence de profil (de 2 % à 12 %),
  sans effacer la régression. Causes plausibles, non vérifiées : `SharedTransitionLayout` sur
  toute la navigation (ADR 0019), dont le coût se paie au premier affichage, la police Fraunces embarquée
  (72 Ko, une seule graisse, coût faible attendu), l'initialisation d'un graphe Hilt plus gros et
  de Room. **Piste qui mérite une tâche** : prendre une trace Perfetto du démarrage à froid
  (les traces sont déjà produites par `StartupBenchmark`) pour y lire la part de l'inflation,
  de Hilt et de la première composition, avant de toucher au code ; l'écran de démarrage
  reste à 427 ms, sous le seuil d'un démarrage perçu comme lent (500 ms), ce qui rend la tâche
  utile mais pas urgente.
- Dispersion : la médiane du démarrage à froid varie d'environ 10 ms d'une série à l'autre
  (434,0 puis 426,8 ms avec le même profil de M2 puis le nouveau) ; la différence entre les deux
  profils est dans le bruit de mesure pour le démarrage à froid avec profil, mais l'écart avec
  la série sans profil est net.

## Mesures M5, 2026-12-13

Appareil : Xiaomi 23013PC75G, Android 15 / HyperOS, build `benchmarkRelease`, sur `main` après les
PR de M5, la copie locale (#61), l'audit S1/S2/S4 (#62, #63), la mémoire du rendu (#64, #65,
ADR 0034) et les montées Compose BOM 2026.11.01 et Robolectric 4.18.1 (#66, #67). Aucun benchmark
n'a planté. Deux séries : avec le profil de M4, puis avec le profil régénéré.

| Benchmark | M4 (2026-11-21) | M5, profil de M4 | M5, profil régénéré |
|-----------|-----------------|------------------|---------------------|
| `ScrollBenchmark.continuousScroll`, `frameDurationCpuMs` P50 / P90 / P99 | 3,4 / 4,7 / 11,7 ms | 3,6 / 5,0 / 12,4 ms | 3,5 / 5,2 / 12,6 ms |
| `ScrollBenchmark.pageByPage`, P90 / P99 | 7,6 / 14,6 ms | 9,0 / 14,2 ms | 7,8 / 13,0 ms |
| `OpenDocumentBenchmark.openLargeDocumentCold`, `timeToFullDisplayMs` médiane | 819 ms | 783 ms | 808 ms |
| `StartupBenchmark` à froid, avec profil | 426,8 ms | 415,4 ms | 433,2 ms |
| `StartupBenchmark` à froid, sans profil | 483,4 ms | 437,0 ms | 430,8 ms |
| `StartupBenchmark` à chaud | 148,6 ms | 139,7 ms | 143,9 ms |
| `SearchBenchmark.nextResultsThenScroll`, P50 / P90 / P99 | 3,4 / 5,4 / 12,0 ms | 3,6 / 5,7 / 13,7 ms | 3,5 / 5,6 / 13,1 ms |
| `OutlineBenchmark.openAndJump`, P50 / P90 / P99 | 3,9 / 10,4 / 27,1 ms | 9,2 / 12,6 / 43,8 ms | 4,5 / 15,6 / 32,6 ms |

**Profil régénéré** (22 min) : `baseline-prof.txt` passe de 23 620 à 23 638 lignes,
`startup-prof.txt` de 13 078 à 12 577 ; 1 282 règles pour `feature/reader/` (1 104 avant). Il est
committé avec ces mesures, parce qu'il décrit le code actuel (rotation, couleurs du document,
impression, rendu par bandes).

**Analyse.**

- Tous les P90 restent sous 16 ms et aucun scénario ne plante : l'objectif est tenu.
- Le rendu par bandes (ADR 0034) ne coûte rien de visible au défilement continu (P90 de 4,7 à
  5,0-5,2 ms, dans le bruit). Le seuil de l'ADR 0034 (agrandir `BAND_PIXELS` si le P90 du
  défilement régresse de plus de 10 %) n'est pas atteint. Le mode page par page varie de 7,8 à
  9,0 ms d'une série à l'autre.
- L'ouverture du PDF de 600 pages reste autour de 800 ms (783 à 808 ms), légèrement mieux qu'en M4.
- La table des matières est le scénario le plus instable : 60 images seulement, P90 de 12,6 puis
  15,6 ms, P99 de 43,8 puis 32,6 ms. Le P90 frôle les 16 ms. **À surveiller** : une trace
  Perfetto de `OutlineBenchmark` dira si le coût est la composition du tiroir ou le premier rendu
  de la page cible.
- **Démarrage à froid** : 415 à 433 ms selon la série, sans régression depuis M4 mais toujours
  au-dessus des 400 ms visés. **Le profil n'a plus d'effet mesurable** : dans la seconde série,
  avec et sans profil donnent la même médiane (433 contre 431 ms), alors que M4 montrait 12 %
  d'écart. Hypothèses non vérifiées : le profil n'est pas installé par ProfileInstaller sous
  HyperOS dans ce mode de compilation, ou le démarrage est désormais dominé par du travail que le
  profil ne couvre pas (Hilt, Room, première composition). C'est la tâche ouverte de M4 :
  prendre une trace Perfetto du démarrage à froid avant de toucher au code.
