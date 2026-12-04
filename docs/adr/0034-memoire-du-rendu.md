# 0034 — Mémoire et fil du rendu : rendu par bandes, cache natif borné

- **Statut** : accepté
- **Date** : 2026-12-04
- **Décideurs** : agent de codage, sur le plan de correction validé par le mainteneur (lot 2)
- **Références** : `SPEC.md` §3 (performance, mémoire), §6 ; `AGENTS.md` §3, §8 ; audit du
  2026-11-26, constats A2, A3, A4 et A5a ; plan de correction, lot 2 ; amende les ADR 0007 (copie
  `Pixmap` → `Bitmap`) et 0008 (budget mémoire du lecteur) ; ADR 0031 (`RenderResult`)

## Contexte

Quatre défauts du même chemin de rendu (`PdfDocument.renderPage`) :

- **A2.** `renderPage` allouait trois fois la cible : un `Pixmap` natif de `l × h × 4` octets,
  l'`IntArray` de même taille que la JNI crée sur le tas Java (`pixmap.pixels`), puis le `Bitmap`.
  Seule l'allocation du `Bitmap` était protégée. Une page de 595 × 6 000 pt affichée sur 1 440 px
  donne 1 440 × 14 521 px, soit 84 Mo : l'`IntArray` dépasse un tas Java de 192 à 256 Mo et
  l'`OutOfMemoryError` fait planter le lecteur.
- **A3.** Le cache de MuPDF (le *store* : images décodées, polices, glyphes), partagé par tous les
  documents, gardait sa taille par défaut de 256 Mio (`FZ_STORE_DEFAULT`), n'était jamais réduit
  et n'entrait pas dans le budget de l'ADR 0008 (un quart du tas, 128 Mo au plus, pour les bitmaps).
- **A4.** La copie des pixels (`Bitmap.setPixels`) se faisait sur le fil de l'appelant, le fil
  principal, contrairement à `AGENTS.md` §3.
- **A5a.** Aucun test ne prouvait qu'un rendu **en cours** est interrompu par l'annulation.

## Options envisagées

### Supprimer la copie pleine taille (A2)

- **(a) `AndroidDrawDevice`** du binding MuPDF 1.28.6 (`com.artifex.mupdf.fitz.android`, compilé
  avec les sources Java, JNI `androiddrawdevice.c`) : dessine directement dans le `Bitmap`, sans
  aucune copie. Mais il dépend de `libjnigraphics` : aucun test JVM possible, alors que tous les
  tests de rendu du moteur tournent sur la JVM (ADR 0013). Le mode nuit et le sépia (ADR 0028)
  passent par `Pixmap.invertLuminance` et `Pixmap.tint` : `AndroidDrawDevice` n'offre que
  `invertLuminance`, la teinte serait à refaire en Kotlin, pixel par pixel.
- **(b) Rendu par bandes** (retenu) : la page est dessinée par tranches horizontales d'au plus
  `BAND_PIXELS` pixels. Chaque bande est un petit `Pixmap` posé à sa ligne dans l'espace de rendu,
  recevant les couleurs de l'ADR 0028, puis copiée dans le `Bitmap` à sa ligne. Testable sur la JVM.
- **(c) Réduire la résolution** d'une page trop grande : ne supprime pas la copie, change ce que
  l'utilisateur voit, et le seuil dépendrait de l'appareil.

### Borner le cache natif (A3)

- Variable d'environnement `FZ_JAVA_STORE_SIZE` lue à l'initialisation de la JNI
  (`context.c`, `getenv`) : il faudrait la poser par `Os.setenv` avant tout chargement de MuPDF,
  depuis du code Android ; fragile, et invisible dans la build.
- **Drapeau de compilation `-DFZ_JAVA_STORE_SIZE`** (retenu) : documenté par l'`Android.mk`
  d'Artifex (`MUPDF_EXTRA_CFLAGS`, appliqué au module `mupdf_java`), sans toucher au sous-module.

## Décision

1. **Rendu par bandes** (`PageRendering.kt`, `Page.drawBands`).
   - `BAND_PIXELS` = 1 Mi pixels : au plus **4 Mio** dans le `Pixmap` natif de la bande et
     **4 Mio** dans sa copie Java, quelle que soit la cible. Une page de téléphone (1 440 × 2 036 px)
     tient en trois bandes de 728 lignes, la page de 84 Mo du scénario en vingt. Des bandes plus petites
     (1 Mio, comme le suggérait le plan) multiplieraient les passages pour un gain négligeable face
     à la taille du `Bitmap`.
   - Un rendu qui tient en une bande (aperçus, rendus de détail, vignettes, la plupart des pages)
     est dessiné directement depuis la page, comme avant. Au-delà, la page est d'abord enregistrée
     une fois dans une `DisplayList` ; chaque bande la rejoue avec un *scissor* limité à ses lignes,
     sans relire le contenu de la page.
   - Chaque bande part dans un `PixelSink` : pour le lecteur, `Bitmap.setPixels` à la ligne de la
     bande ; dans les tests JVM, un tableau.
   - Les bandes sont identiques, au pixel près, à un rendu en une passe (test
     `renders a page in bands identical to a single pass`, `mixed_page_sizes.pdf`, jour et nuit) :
     le rastériseur de MuPDF traite chaque ligne indépendamment, et l'inversion et la teinte de
     l'ADR 0028 agissent pixel par pixel.
2. **Filet.** `PageRenderer` intercepte aussi `OutOfMemoryError` autour de `document.renderPage`,
   comme autour de l'allocation : bitmap rendu (`recycle`), deux caches vidés,
   `RenderResult.OutOfMemory` (ADR 0031). La page n'est pas déclarée endommagée : un rendu suivant
   peut réussir.
3. **Fil (A4).** Les bandes sont dessinées **et copiées** sur le fil du document. La KDoc de
   `PdfDocument.renderPage` le dit : l'appelant ne lit, ne recycle ni ne réutilise la cible avant
   le retour. L'impression (`DocumentPrintAdapter`, bitmap réutilisé après le retour) et les
   vignettes (`Thumbnails`) respectent déjà ce contrat. Une page qui échoue après la première
   bande laisse la cible partiellement écrite (KDoc) ; en pratique les erreurs d'une page
   endommagée surviennent en lisant la page, donc avant la première bande, et `PageRenderer`
   recycle de toute façon le bitmap.
4. **Annulation (A5a).** `RenderAbort` réunit le `Cookie` de MuPDF (ADR 0007) et un drapeau.
   L'abandon est demandé par `invokeOnCancellation` d'une continuation suspendue : il part au moment
   même de l'annulation, sans attendre un passage par le dispatcher de l'appelant (remarque de
   l'audit A). Le fil du document s'arrête dans la bande en cours (cookie), et les bandes
   suivantes ne sont pas dessinées (drapeau).
5. **Cache natif (A3).**
   - Taille fixée à **64 Mio** (`mupdfStoreSizeBytes`, `third-party/mupdf/build.gradle.kts`),
     passée à `ndk-build` (`MUPDF_EXTRA_CFLAGS=… -DFZ_JAVA_STORE_SIZE=67108864`) et à la build de la
     bibliothèque des tests JVM (`build-host-jni.sh`, troisième argument). 64 Mio gardent l'image
     de la page numérisée affichée et celle d'une voisine (une image de numérisation décodée peut
     peser 26 Mo, audit A3), les polices et les glyphes ; au-delà, MuPDF évince les plus anciens
     et les recalcule si besoin.
     Avec les 128 Mo au plus du cache de bitmaps (ADR 0008), le budget du lecteur est d'environ
     **192 Mo** au pire, contre 384 Mo auparavant (256 + 128). 96 Mio, l'autre valeur du plan,
     laisseraient le total au-dessus de 220 Mo, beaucoup pour un appareil de 3 Go ; 32 Mio
     forceraient à redécoder les images d'un document numérisé à chaque changement de page. La
     valeur n'a pas été mesurée sur appareil : l'essai manuel compare l'empreinte avant et après.
   - `PdfEngine.trimMemory(MemoryPressure)` : `MODERATE` réduit le store de moitié
     (`Context.shrinkStore(50)`), `CRITICAL` le vide (`Context.emptyStore()`). Aucun type MuPDF ni
     niveau Android ne sort de `core:pdf` : `MemoryPressure` est une énumération de `core:pdf`.
     Le store est partagé par tous les contextes clonés et protégé par les verrous de MuPDF ; la
     JNI donne au fil appelant son propre contexte : l'appel est donc sûr depuis n'importe quel fil,
     même pendant un rendu (une ressource en cours d'utilisation n'est jamais évincée). Avant le
     premier document, rien n'est chargé et l'appel ne fait rien.
   - `MemoryTrimmer` (`:app`), enregistré par `LutrinApplication` (`registerComponentCallbacks`),
     traduit `onTrimMemory` : à partir de `TRIM_MEMORY_BACKGROUND`, `CRITICAL` ; en dessous
     (application qui tourne ou vient de quitter l'écran), `MODERATE` ; `onLowMemory`, `CRITICAL`.
     L'appel au moteur part sur la portée d'application (dispatcher par défaut), hors du fil
     principal.
   - Pour que l'enregistrement au démarrage ne coûte rien, `MuPdfEngine` ne charge plus la
     bibliothèque native dans son constructeur mais à la première ouverture (`Context.setLog`,
     paresseux).

## Conséquences

- Plus aucun `IntArray` ni `Pixmap` de la taille de la cible dans le code de production ; la
  mémoire temporaire d'un rendu est bornée à 8 Mio. Une page très haute ne fait plus planter le
  lecteur : au pire, le `Bitmap` lui-même ne s'alloue pas, et le lecteur affiche `OutOfMemory`.
- Le cache de MuPDF est borné et réduit sous la pression mémoire. ~~Les caches de bitmaps du
  lecteur ne réagissent pas encore à `onTrimMemory`~~ : point résolu par l'amendement ci-dessous.
- Une page de plusieurs bandes est rejouée depuis une `DisplayList` : un passage d'enregistrement
  en plus, puis un rejeu par bande, chaque rejeu ne dessinant que ce qui coupe la bande. Le surcoût
  n'a pas pu être mesuré sans appareil : à mesurer avec `ScrollBenchmark` (P90, P99) et noter ici.
  Un écart de plus de 10 % sur le P90 du défilement justifierait d'agrandir `BAND_PIXELS`.
- Le drapeau de taille du store ne se lit pas depuis Java : sa présence se vérifie dans les
  commandes de compilation de `ndk-build`
  (`third-party/mupdf/build/intermediates/cxx/Release/<hash>/logs/<abi>/configure_stdout.txt` :
  480 commandes portent `-DFZ_JAVA_STORE_SIZE=67108864`, dont celle de `mupdf_native.c`, vérifié
  sous Windows le 2026-12-04) et son effet par `adb shell dumpsys meminfo` (essai manuel,
  `docs/verification-appareil-m5.md`).
- Changer `mupdfStoreSizeBytes` recompile toute la bibliothèque native (≈ 8 min sous Windows).
- `MemoryTrimmer` crée le moteur au démarrage ; sans chargement natif, le coût est celui de
  quelques objets. Le benchmark de démarrage est à relancer sur appareil pour le confirmer.

## Amendement du 2026-12-04 : les caches de bitmaps du lecteur suivent la pression mémoire

Le point ouvert du lot 2 est résolu : quand Android signale une pression, les caches de bitmaps du
lecteur ouvert se réduisent aussi.

- **Signal.** `MemoryPressureSignal` (`core:domain`) expose `pressure: Flow<MemoryPressure>`, chaud
  et sans rejeu (une pression ancienne ne veut plus rien dire). `MemoryPressureRelay` (`core:data`,
  singleton Hilt) l'implémente avec un `SharedFlow` à tampon d'un, `DROP_OLDEST` : publier ne
  suspend ni n'échoue jamais, et sans lecteur ouvert la pression est perdue. Il est aussi lié à
  `MemoryPressurePublisher`, le côté qui publie. `MemoryTrimmer` publie **aussitôt**, sur le fil
  principal où le système l'appelle, puis lance le moteur sur la portée d'application comme avant.
  Faux de test : `FakeMemoryPressureSignal` (`core:testing`).
- **`MemoryPressure` passe de `core:pdf` à `core:domain`.** Le signal n'a rien de propre au PDF et
  `feature:reader` ne devait pas importer le moteur pour le suivre ; `core:pdf` dépend déjà de
  `core:domain`, donc ni dupliquer l'énumération ni inverser une dépendance. Les imports changent,
  rien d'autre.
- **Lecteur.** `ReaderViewModel` reçoit le signal (un `MemoryPressureSignal.None` par défaut, pour
  les tests et les aperçus) et l'écoute pendant toute sa vie ; il appelle
  `PageRenderer.trimMemory(pressure)` si le document est affiché, sinon ne fait rien. Il ne
  référence ni `Context` ni `ComponentCallbacks`.
- **Comportement.** `MODERATE` : chaque cache (pages, aperçus) évince ses entrées les moins
  récemment utilisées jusqu'à ne garder que la moitié de ses octets. `CRITICAL` : chaque cache est
  vidé.
- **Pourquoi vider aussi les pages visibles, sans écran blanc.** Une page affichée est tenue par le
  composable (`produceState` de `PdfPage`), pas par le cache : le cache ne sert qu'à éviter un
  nouveau rendu. Vider le cache laisse donc la page à l'écran ; seul le prochain affichage de cette
  page, après un défilement, la rend de nouveau. Épargner « les pages visibles » ne libérerait rien
  de plus qu'un défilement et obligerait le `ViewModel` à connaître la fenêtre visible. Le plus sûr
  contre l'écran blanc n'est donc pas de les épargner dans le cache mais de ne jamais *recycler* un
  bitmap affiché.
- **Recyclage.** Avant, les bitmaps évincés n'étaient jamais recyclés (le ramasse-miettes s'en
  chargeait) : un `Bitmap` recyclé encore dessiné lève une exception. Maintenant, une éviction
  causée par `trim` recycle aussitôt (la pression demande de la mémoire *maintenant*), mais seulement
  si l'écran ne tient pas le bitmap : `PageRenderer.renderPage` **prête** le bitmap à l'appelant
  (`BitmapCache.retain`), qui le rend avec `PageRenderer.release` quand il ne le dessine plus
  (`awaitDispose` du `produceState` de `PdfPage`, donc aussi quand la clé change ou que la page
  quitte la composition). Un bitmap évincé alors qu'il est prêté sort du cache sans être recyclé ;
  il l'est à son dernier `release`. Le prêt est pris dans le même segment sans suspension que la
  lecture du cache, avant de rendre la main à l'appelant : aucune fenêtre où un `trim` passerait
  entre les deux. Les évictions par capacité, `clear` et les changements d'options restent confiés
  au ramasse-miettes (comportement inchangé). Le cache des aperçus (`recycleOnTrim = false`) et les
  rendus de détail ne sont pas prêtés : ils sont laissés au ramasse-miettes, leur taille étant
  petite (8 Mio).
- **Fils.** Le signal est collecté sur le fil principal ; les rendus allouent hors de lui. `LruCache`
  est synchronisé, et la table des prêts l'est aussi (`retain`/`release` sont sûrs de tout fil).
- **Vignettes de la bibliothèque.** Elles ne sont pas dans un cache mémoire : ce sont des fichiers
  (ADR 0015) chargés à l'affichage. Rien à réduire ; noté.
- **Reste ouvert.** Les caches de MuPDF (`PageCache` de `core:pdf`, qui garde des pages natives, pas
  des bitmaps) suivent déjà `PdfEngine.trimMemory` via le store. L'effet sur appareil se mesure avec
  l'essai de §2.13 de `verification-appareil-m5.md`.
