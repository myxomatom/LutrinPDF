# Journal des modifications

Toutes les modifications notables de ce projet sont consignées ici.

Le format suit [Keep a Changelog](https://keepachangelog.com/fr/1.1.0/) et le projet
adhère au [versionnage sémantique](https://semver.org/lang/fr/). Les signatures des
fonctions exposées aux assistants (AppFunctions) sont une API publique : tout
changement y est signalé.

## [Non publié]

### Ajouté
- **Signature et publication** (jalon de publication v1.0, ADR 0035) : la build release se signe
  avec les variables d'environnement `LUTRIN_KEYSTORE_FILE`, `LUTRIN_KEYSTORE_PASSWORD`,
  `LUTRIN_KEY_ALIAS` et `LUTRIN_KEY_PASSWORD` ou un fichier `keystore.properties` ignoré par git ;
  sans eux, elle reste non signée, et avec une partie seulement elle échoue en nommant les
  réglages manquants. Nouveau workflow **Release** (tag `v*` ou lancement manuel) : APK par ABI
  signés avec la clé d'application, bundle signé avec la clé d'importation, contrôles des sorties
  (`scripts/prepare-release-artifacts.sh`), sommes SHA-256, **release GitHub en brouillon** ; le
  bundle pour Google Play reste un artefact du workflow. Guide du mainteneur :
  [`docs/publication.md`](docs/publication.md).
- **Documents protégés masqués dans les applications récentes** (F10, audit S4, ADR 0017
  amendé) : nouveau réglage de « Données et confidentialité », « Masquer les documents protégés
  dans les applications récentes », **activé par défaut**. Tant qu'un document ouvert avec son mot
  de passe est lu, la fenêtre porte `FLAG_SECURE` : l'aperçu des applications récentes est vierge et
  les captures d'écran sont bloquées ; le drapeau est retiré en quittant le lecteur. Un document non
  protégé n'est jamais concerné ; désactivé, rien n'est posé. Aucune permission nouvelle.
- **Copie locale des documents reçus** (F11, ADR 0033) : nouvelle option de « Données et
  confidentialité », **désactivée par défaut**. Activée, un document ouvert avec un accès
  temporaire (« Ouvrir avec », pièce jointe, « Partager ») est copié octet par octet après son
  ouverture, sans ralentir la lecture (un PDF protégé reste chiffré), et reste dans les récents avec
  sa page, sa rotation et sa vignette tant que sa copie existe. Un document choisi dans le sélecteur
  n'est jamais copié. Le contenu est identifié par son SHA-256, calculé pendant la copie : le même
  fichier reçu deux fois n'est copié qu'une fois, et la copie est supprimée avec la dernière entrée
  qui l'utilise. Emplacement : stockage privé de l'application (par défaut, jamais sauvegardé) ou
  dossier choisi ; si ce dossier disparaît, retour au stockage privé avec un message. Les Paramètres
  montrent la place occupée et proposent « Supprimer les copies » (avec confirmation : les entrées
  dont l'accès d'origine a pris fin quittent alors les récents). 512 Mio au plus par document,
  64 Mio toujours laissés libres. Schéma Room 5 (migration automatique), `FileProvider` non exporté
  pour les copies privées, aucune permission nouvelle. La politique de confidentialité le mentionne.
- **Accessibilité vérifiée sur tous les écrans** (F18, clôture de M5, audit T1) : un audit JVM
  (`AccessibilityAudit`, `core:testing`) vérifie, à chaque `check`, que chaque contrôle de la
  bibliothèque, du lecteur, de la recherche, de la table des matières, des feuilles « Affichage » et
  « Propriétés », des paramètres, de « À propos » et des dialogues (aller à la page, mot de passe,
  lien externe, erreurs) a un nom pour TalkBack et une cible tactile de 48 dp, aussi à 200 % de
  police ; `ThemeContrastTest` vérifie le contraste AA des couleurs des deux thèmes ;
  `AccessibilityInstrumentedTest` lance les contrôles de l'*Accessibility Test Framework* sur douze
  écrans et dialogues. L'audit JVM n'a trouvé aucun défaut ; les contrôles de
  l'*Accessibility Test Framework* (CI, émulateurs API 26 et 37) ont trouvé la poignée de 32 dp des
  feuilles « Affichage » et « Propriétés », portée à une cible de 48 dp (`SheetDragHandle`). Ils n'ont
  pas encore été lancés sur un téléphone.
- **Test des textes** (F19) : `StringResourcesTest` lit tous les `strings.xml` (mêmes clés en français
  et en anglais dans chaque module, mêmes variables, typographie française, aucun texte visible écrit
  dans le code) et Lint garde `MissingTranslation` et `ExtraTranslation` au niveau fatal.
- **Captures d'écran** : état d'erreur de la bibliothèque, lecteur en grande police et en français,
  écran d'erreur en thème sombre et en grande police, recherche sans résultat, et les variantes
  manquantes de « À propos » et de la confirmation du code source.
- **Liste de vérification de M5** : [`docs/verification-appareil-m5.md`](docs/verification-appareil-m5.md)
  (essais sur téléphone, benchmarks à relancer, état des critères d'acceptation du MVP).
- **Rotation de l'affichage** (F27, M5 lot 5, ADR 0032) : icône « Tourner » dans la barre du haut du
  lecteur (dans le menu ⋮ quand la barre manque de place, par exemple à 200 % de police) ; chaque
  toucher tourne toutes les pages d'un quart de tour dans le sens horaire (0°, 90°, 180°, 270°).
  Affichage seulement : le fichier n'est jamais modifié, l'impression, le partage et les vignettes
  restent droits. La rotation est retenue par document, comme la dernière page (schéma Room 3,
  migration automatique, 0° pour les documents déjà dans les récents). Rendu, détails nets, aperçu du
  curseur, ajustement Largeur / Page entière, zoom, liens, surlignages de recherche et sélection
  suivent la rotation ; la page affichée reste à l'écran.
- **Options de lecture, feuille « Affichage » et langue** (F04, F14, F17, F19, M5 lot 4, ADR 0029) :
  la feuille « Affichage » (V6) gagne « Ajustement » (**Largeur** ou **Page entière**, appliqué
  aussitôt au zoom, point de départ à l'ouverture et cible du double toucher, en défilement continu
  comme en page par page ; sans choix, l'ajustement reste celui d'avant : largeur en continu, page
  entière page par page), un interrupteur « Plein écran » qui reflète et pilote le mode immersif, et
  « Verrouiller l'orientation » (désactivé par défaut, mémorisé, applique l'orientation du moment
  tant que le lecteur est affiché). Paramètres : « Garder l'écran allumé » (désactivé par défaut,
  pendant la lecture seulement) et, dès Android 13, « Langue de l'application » (Système, Français,
  English) par la langue par application du système ; l'application déclare ses langues
  (`locales_config.xml`), sans dépendance ni permission. Avant Android 13 elle suit la langue du
  système. Les boutons segmentés de « Affichage » deviennent des boutons radio à partir d'une
  police à 150 %, ce qui corrige les libellés coupés (« Continuou s ») à 200 %.
- **Thème de l'application et couleurs du document** (F13, M5 lot 3, ADR 0028) : réglage « Thème de
  l'application » (Clair, Sombre, Système ; **Système** par défaut) en tête de Paramètres ›
  Apparence ; l'interface et les icônes des barres système suivent le thème choisi, même quand il
  diffère de celui du système. Section « Couleurs du document » dans la feuille « Affichage » (V6) :
  **Normal** (couleurs d'origine du PDF, par défaut, y compris en thème sombre), **Nuit**
  (luminosité inversée en gardant les teintes, puis texte clair `#E1E2E8` sur papier `#16181C`, fond
  de lecture `#0B0D10`) et **Sépia** (filtre de couleur, texte `#3D2E14` sur papier `#F4ECD8`). Un
  seul choix pour tous les documents, mémorisé. Réglage facultatif « Suivre le thème sombre »
  (désactivé par défaut) : un document sans couleurs choisies passe en nuit quand l'application est
  sombre ; un choix fait dans « Affichage » l'emporte. Les pages, les détails zoomés et l'aperçu du
  curseur sont dessinés dans ces couleurs ; l'impression, le partage et les vignettes de la
  bibliothèque gardent les couleurs d'origine. Grande police : les choix passent en liste.
- **Impression** (F15, M5 lot 1, ADR 0026) : bouton « Imprimer » de la barre flottante, boîte
  d'impression du système, travail nommé d'après le document. Un document ouvert sans mot de passe
  est envoyé tel quel (fichier d'origine, le service d'impression garde les pages choisies) ; un
  document ouvert avec son mot de passe est imprimé en images de ses pages (150 ppp, une page en
  mémoire à la fois, `ImagePdfWriter`), sans jamais écrire le PDF déchiffré. L'interdiction
  d'impression du document (`PdfDocument.canPrint`, `core:pdf`) est respectée par défaut : bouton
  atténué, lu « Désactivé, interdit par l'auteur », qui explique pourquoi. La rotation de
  l'affichage (F27) ne s'applique jamais à l'impression. Test instrumenté de la boîte
  d'impression (UiAutomator).
- **Partage et propriétés du document** (F15 et F16, M5 lot 2, ADR 0027) : le bouton « Plus
  d'options » du lecteur ouvre désormais un menu (« Affichage », « Partager », « Propriétés »)
  au lieu d'ouvrir directement la feuille « Affichage ». « Partager » envoie le fichier tel quel
  (`ACTION_SEND`, `application/pdf`, URI `content://` d'origine, lecture seule, sélecteur du système
  sans Lutrin lui-même) : ni copie, ni fournisseur de contenu, un document protégé reste chiffré ;
  un message dit quand aucune application ne peut le recevoir ou quand le fournisseur refuse. La
  feuille « Propriétés » (V5) montre le fichier, le titre, l'auteur, le nombre de pages, la taille,
  la version PDF et les dates de création et de modification (« Non renseigné » quand une valeur
  manque), avec les boutons « Partager » et « Imprimer » (atténué si l'auteur l'interdit). La taille
  et le nom du fichier viennent de `DocumentInfoResolver` (`core:domain`, `core:data`) ; le moteur
  n'a pas changé (`PdfMetadata` donnait déjà tout). Tests instrumentés de l'intent
  (Espresso-Intents) et des propriétés lues par MuPDF.
- **Écran « À propos et licences »** (E4, M5, ADR 0030) : nouveau module `feature:about`, atteint par
  la dernière ligne de Paramètres. Il affiche le nom, la version, « Aucune donnée collectée », la
  licence (GNU GPL v3 ou ultérieure, **distribuée sous GNU AGPL v3 à cause de MuPDF**, ce que la
  maquette ne disait pas : elle citait PDFium), le lien vers le code source
  (`https://github.com/myxomatom/LutrinPDF`, ouvert par `ACTION_VIEW` seulement après confirmation,
  sur le principe de V7 : Lutrin n'accède toujours pas au réseau), la politique de confidentialité
  en texte local (reprise de `PRIVACY.md`) et la liste des licences tierces. Une fiche par composant
  donne sa version, ses auteurs et le texte complet de ses licences. La liste est générée à la
  compilation par le plugin AboutLibraries (15.3.0, hors ligne, sortie identique à chaque génération)
  et complétée à la main (`scripts/generate-licenses-config.py`) pour MuPDF, ses bibliothèques
  natives (FreeType, HarfBuzz, jbig2dec, Little CMS 2, libjpeg, OpenJPEG, Brotli, cmark-gfm, Gumbo,
  extract, MuJS), les motifs de césure, les polices URW++ et Fraunces. Pas de bouton de don. Chaînes
  FR et EN, TalkBack, grande police, thème sombre. Nouvelles dépendances : `aboutlibraries-core`
  15.3.0 et son plugin Gradle (Apache-2.0), aucune permission.
- **Motifs de césure de MuPDF retirés** (point ouvert 19 tranché, ADR 0030) : `hyph-all.zip` n'est
  plus embarqué et MuPDF est compilé avec `-DFZ_ENABLE_HYPHEN=0` (Android et tests JVM). Sept de ses
  langues n'étaient publiées que sous LPPL, et les motifs ne servent qu'à la mise en page HTML/EPUB,
  que Lutrin ne fait pas ; la lecture, la recherche et la sélection ne changent pas.
- **Point ouvert 6 tranché** : la licence affichée dans E4 est « GNU GPL v3 ou ultérieure, distribuée
  sous GNU AGPL v3 ».

- **Scénarios de benchmark de M4** (`:benchmark`, ADR 0012) : `SearchBenchmark` (recherche d'un mot
  fréquent dans le PDF de 600 pages, dix « résultat suivant », défilement pendant le surlignage) et
  `OutlineBenchmark` (tiroir de la table des matières, saut vers « Partie 12 ») ; le générateur de
  Baseline Profile parcourt aussi la recherche, la table des matières et un appui long de
  sélection. À exécuter sur appareil ; sélecteurs par description de contenu (français et anglais).
- **Sélection et copie du texte** (F08, M4 lot 6, ADR 0024) : un appui long sur un mot le
  sélectionne et affiche deux poignées qui étendent la sélection caractère par caractère (texte
  de droite à gauche compris) ; une barre au-dessus propose « Copier » et « Tout sélectionner »
  (toute la page). Une page à la fois ; un toucher ailleurs, le retour, un changement de page ou
  l'ouverture de la recherche ferment la sélection. Un appui long hors du texte, ou sur une page
  numérisée, ne sélectionne rien. Le texte d'un document protégé par mot de passe est marqué
  sensible dans le presse-papiers (Android 13+) ; « Texte copié » n'est affiché qu'avant
  Android 13, le système confirmant lui-même ensuite. Si l'auteur interdit la copie, « Copier »
  l'explique au lieu de copier. TalkBack : action « Copier le texte de la page » sur le
  document, poignées nommées, cibles de 48 dp. Jetons `color.reader.selection` et
  `selectionHandle`.
- **Réglage « Ignorer les restrictions du document »** (E3, section « Lecture », ADR 0024, étendu à
  l'impression par l'ADR 0026) : désactivé par défaut ; activé, le lecteur copie le texte et imprime
  aussi les documents dont l'auteur l'interdit. Enregistré avec DataStore, suivi en direct par le
  lecteur.
- **Recherche dans le document** (F07, V1, M4 lot 5, ADR 0023) : l'icône « Rechercher » de la
  barre du lecteur fait place à une barre de recherche ; la recherche part 400 ms après la
  dernière frappe ou à la validation du clavier, depuis la page affichée, avec bouclage, et
  annule la précédente. Les résultats arrivent au fil de l'eau (compteur « 2 / 5… » et barre de
  progression), le lecteur va au premier dès qu'il est trouvé ; « 1 000+ » au plafond.
  « Résultat suivant » et « Résultat précédent » bouclent et centrent le résultat (page par
  page, changent de page). Options « Respecter la casse » et « Respecter les accents »,
  désactivées par défaut, gardées le temps de la session ; en changer relance la recherche. Les
  occurrences des pages visibles sont surlignées dans les deux modes, la courante d'une couleur
  plus soutenue avec un contour (jetons `color.reader`, `LutrinReaderColors`). Une carte en bas
  montre la page, la section et l'extrait du résultat courant, ou « Aucun résultat » avec une
  phrase sur les documents numérisés sans texte. Retour ferme la recherche et efface les
  surlignages. TalkBack annonce le début et le résultat de la recherche, puis le résultat atteint,
  sans répétition pendant le parcours ; cibles de 48 dp. Recherche et fusion des résultats hors
  du fil principal.
- **Liens du document** (F09, V7, M4 lot 4, ADR 0022) : un toucher sur un lien interne montre
  sa destination, à sa position en défilement continu, puis « Vous étiez à la page N. » propose
  « Revenir » ; un lien externe `http`, `https` ou `mailto` ouvre la confirmation V7 (lien
  complet, « Copier le lien », « Annuler », « Ouvrir »), et « Ouvrir » le confie à une autre
  application par `ACTION_VIEW` (`CATEGORY_BROWSABLE`) : Lutrin n'accède toujours pas au réseau.
  Tout autre schéma (`javascript:`, `file:`, `content:`, `intent:`…), les liens relatifs ou mal
  formés sont refusés avec un message bref (`CheckExternalLinkUseCase`, `core:domain`). Les liens
  fonctionnent au zoom et dans les deux modes ; un toucher ailleurs bascule toujours le plein
  écran. TalkBack : une action par lien de la page courante (« Lien : page 3 »). Liens lus à la
  demande, gardés pour 64 pages. Les entrées externes de la table des matières passent par le
  même filtre et la même confirmation.
- **Table des matières** (M4, lot 3, F06, V2, ADR 0021) : une icône « Table des matières » dans
  la barre du lecteur (cachée pour un document sans sommaire) ouvre un **tiroir latéral**, de
  droite pour une écriture de droite à gauche. Il s'ouvre sur la **section courante**, dépliée et
  surlignée ; chaque entrée donne sa page, un chevron déplie ses sous-sections, un tap mène à la
  page (à la position visée en défilement continu) et ferme le tiroir. La liste est paresseuse
  (grands sommaires). Le titre de la section visée s'affiche sous « Page N » dans l'aperçu du
  curseur. TalkBack annonce le niveau, l'état déplié et la page cible ; cibles de 48 dp. Les
  entrées qui mènent hors du document portent une icône « lien externe » et appellent
  `ReaderViewModel.onExternalOutlineEntry(uri)`, branchée par le lot 4 sur la confirmation V7 ;
  le lecteur n'ouvre jamais d'URI seul.
- **Texte CJK dont la police n'est pas incorporée** (ADR 0025) : dessiné avec les polices CJK du
  système, que MuPDF cherche dans `/system/fonts` ; aucune police CJK n'est embarquée (APK
  inchangés, limite de `SPEC.md` §3 gardée à 15 Mo ; DroidSansFallback, essayée, ajoutait 3,4 Mio
  par ABI). Sur un appareil sans police CJK, ce texte s'affiche en carrés. Nouveau fichier de test
  `cjk_not_embedded.pdf`, vérifié sur appareil (`CjkFallbackFontInstrumentedTest`) et, pour la
  limite sans police CJK, sur la JVM. `generateMupdfResources` n'écrit plus que les ressources
  compilées (≈ 200 Mo de sources C en moins) ; la bibliothèque des tests JVM a les mêmes polices
  que l'application.
- **API texte et destinations du moteur PDF** (M4, lot 1, ADR 0020), sans écran pour l'instant :
  les liens internes et les entrées du sommaire donnent la **position** visée dans la page
  (`PdfDestination(pageIndex, x, y)`, destinations nommées comprises) ; **sélection de texte**
  entre deux points (`selectText`, modes caractères, mot pour l'appui long, ligne), avec une
  zone par ligne et le texte en ordre de lecture, juste en arabe ; **recherche page par page**
  (`SearchPageResult`, une émission par page, même sans résultat, pour suivre la progression),
  insensible à la casse et aux accents par défaut, arrêtée à **1 000 résultats**, chaque
  résultat avec un **extrait** (« …la bibliothèque municipale… ») et un mot coupé en fin de ligne
  trouvé ; **permission de copie** du PDF exposée (`canCopyText`, rapportée sans être
  appliquée). Les liens externes gardent leur URI brute : le lecteur filtrera les schémas.
  Après relecture : recherche à partir d'une page donnée, avec bouclage (`startPage`) ;
  zones des résultats en `PdfQuad` ; poignées de sélection dans l'ordre de lecture
  (`TextSelection.start` / `end`) ; `isOnText` pour ignorer un appui long hors du texte ;
  taille de la zone des destinations `FitR` ; destinations à une coordonnée vers une page
  tournée d'un quart de tour ramenées au haut de la page (MuPDF perd la valeur) ; la recherche
  n'évince plus les pages affichées du cache de rendu et ne calcule plus d'extrait pour les
  résultats au-delà du plafond. `FakePdfDocument` (`core:testing`) se règle : sommaire, liens,
  résultats, sélections, zones de texte, permission de copie, délai entre les pages d'une
  recherche ; il lève `PageOutOfRange` et `Closed` comme le moteur. Jeu de test enrichi :
  `text_selection.pdf` (mot coupé, phrase arabe), `rotated_destinations.pdf`,
  `search_many_hits.pdf`, liens vers le milieu d'une page, destination nommée, liens `mailto:`,
  `javascript:`, `file:` et relatif, entrée de sommaire externe, sommaire du PDF de 600 pages.
- **Aller à la page** (F05, V3) : un appui sur l'indicateur « 5 / 8 » de la barre flottante (une
  cible de 48 dp au moins, lue par TalkBack « Page 5 sur 8, bouton » avec l'action « Aller à une
  page ») ouvre un dialogue avec un champ numérique rempli de la page affichée, sélectionnée,
  clavier ouvert. « Aller » et l'action du clavier ne s'activent que pour une page du document ;
  sinon le champ explique pourquoi (« Saisissez un numéro de page », « Entre 1 et 8 » pour 0 ou
  une page trop grande), message annoncé par les lecteurs d'écran. Seuls les chiffres sont
  acceptés ; la saisie survit à la rotation. Fonctionne en défilement continu et en page par
  page. Le curseur fin reste la « barre de défilement rapide » de F05. Pas d'entrée de menu en
  plus. Pas encore essayé sur appareil.
- `PageNavigator.goTo(page, yOffset)` : en défilement continu, amène un point de la page (distance
  depuis le haut, en points PDF) en haut de l'écran ; en page par page, montre la page entière.
  Servira à la table des matières et aux liens (F06, F09).
- **Transition lecteur → vignette** (ADR 0018 §7, ADR 0019 amendé) : en touchant la carte
  « Reprendre la lecture » ou une ligne des récents, le lecteur apparaît par un simple fondu (la
  vignette qui s'agrandissait, essayée d'abord, était buggée sur appareil ; le rond de
  chargement n'est plus recouvert). Une fois le lecteur posé, le document est lié à sa
  vignette : au retour (bouton, flèche ou geste de retour, qui pilote l'animation sous
  Android 14 et plus), la page se replie vers la vignette si elle est visible, en se penchant
  pour la carte, sinon simple fondu. Un document protégé,
  une page zoomée, le sélecteur de fichier, « Ouvrir avec » et le partage gardent un simple
  fondu ; avec « Supprimer les animations », l'écran change aussitôt. Les écrans passent de
  l'un à l'autre par un fondu de 300 ms (700 ms avant). Le manifeste active le retour
  prédictif pour Android 13 à 15.
- Lecteur (E2) au nouveau design (ADR 0018) : la barre du bas devient une **barre flottante** en
  pilule, au-dessus du document qui défile dessous jusqu'en bas de l'écran, à l'écart de la barre
  de navigation, de la zone des gestes et de l'encoche ; la dernière page peut toujours défiler
  au-dessus d'elle (et tient au-dessus d'elle en page par page). **Curseur fin** : piste de 4 dp,
  pouce rond, sans point d'arrêt, cible tactile de 48 dp ; TalkBack lit « Aller à la page » et
  « Page 3 sur 8 ». Titre de la barre du haut en Fraunces 20 sp. Elle disparaît en plein écran
  comme avant ; un document d'une page garde la barre, sans curseur.
- **Aperçu de la page pendant le glissement du curseur** (ADR 0018), activé par défaut : le
  document reste où il est, atténué, une carte au-dessus du pouce montre la page visée (rendue
  par le moteur, page blanche le temps du rendu) et « Page 6 », l'indicateur passe à « 6 / 8 » en
  couleur primaire ; le document y va au relâchement. Un appui sur la piste, le clavier (non essayé sur appareil) et
  TalkBack vont directement à la page ; un geste annulé reste sur la page de départ. Fonctionne
  en défilement continu comme en page par page. Interrupteur « Aperçu de la page » dans les
  **Paramètres, section « Lecture »**, à côté des couleurs dynamiques (d'abord placé dans la
  feuille « Affichage » du lecteur), enregistré avec DataStore ; désactivé, le document suit le
  curseur comme avant.
- Bibliothèque (E1) au nouveau design (ADR 0018) : titre « Lutrin » en grand (Fraunces, 32 sp) ;
  carte **« Reprendre la lecture »** pour le dernier document ouvert, avec sa première page en
  grand, légèrement inclinée, son titre, « Page 3 sur 8 · aujourd'hui, 20:41 », une barre de
  progression et « Continuer » ; toute la carte ouvre le document (une seule cible pour
  TalkBack, décrite « Reprendre la lecture : …, page 3 sur 8 »), et son bouton « ⋮ » propose
  « Retirer des récents » comme les lignes (le document suivant prend alors la carte, « Annuler »
  le remet). Sous la carte, « Récents » et « N autres documents » (absent s'il n'y a qu'un
  document), vignettes de 52 × 68 dp et titres en `titleMedium`. La barre de progression ne
  s'affiche plus que pour une lecture en cours : un document d'une page ou lu jusqu'au bout
  montre « 4 pages · hier » ou « 1 page · 19 oct. ». Bouton « Ouvrir un fichier » en couleur
  primaire. Les pages restent blanches en thème sombre. En grande police, le texte de la carte
  passe sous la page.
- Nouveau design visuel, fondations (ADR 0018) : les titres (barres, feuilles, dialogues, grands
  titres) passent en **Fraunces 600**, police embarquée dans `core:ui` (TTF statique de 71 Kio,
  latin et latin étendu, SIL OFL 1.1, aucun téléchargement) ; les textes courants restent sur la
  police du système. Nouveaux styles `headlineLarge` (32 sp), `displayLarge` (56 sp) et deux
  variantes `titleLargeCompact` (20 sp) et `titleMediumSerif` (18 sp) de `Typography`. Le schéma
  de repli (clair et sombre) a un **accent chaud** ambre pour les rôles `tertiary*` à la place du
  violet ; avec les couleurs dynamiques (activées par défaut), l'accent vient du fond d'écran
  comme avant. Les jetons de `docs/design/design-tokens.json` suivent (vignette de liste
  52 × 68 dp) et un test les compare au thème. Les maquettes de `docs/design/proposals/` sont la
  référence de E1, E2 et E9. Les captures d'écran de référence sont
  régénérées.
- Documents protégés par mot de passe (F10, ADR 0017) : un PDF chiffré (RC4, AES-128, AES-256)
  ouvre le dialogue « Document protégé » (V4) au lieu de l'écran d'erreur : champ masqué avec un
  bouton pour afficher le mot de passe, « Ouvrir » ou la touche du clavier, « Annuler » pour
  revenir. Un mauvais mot de passe affiche « Mot de passe incorrect. Réessayez. », annoncé par
  TalkBack, et garde le texte sélectionné ; les essais ne sont pas limités. Le mot de passe n'est
  jamais enregistré ni journalisé, ni gardé après l'essai ; il faut le retaper après une rotation
  pendant la saisie, à chaque réouverture et après l'arrêt de l'application. Le dialogue reste
  hors du remplissage automatique des gestionnaires de mots de passe. Un PDF restreint par son
  seul mot de passe propriétaire s'ouvre sans rien demander.
- Un document ouvert avec son mot de passe entre dans les récents avec la pastille de cadenas de
  la maquette E1, sans vignette, et reprend à sa page ; le rouvrir depuis la liste redemande le
  mot de passe. Base Room en **version 2** (colonne `is_protected`, migration automatique sans
  perte, testée).
- Jeu de test : PDF chiffrés en RC4 128 bits et AES-128, et PDF avec mot de passe propriétaire
  seul, générés par `generate_test_files.py encrypted_variants` ; tests : `room-testing`
  (`MigrationTestHelper`).
- Retirer un document des récents (F11, ADR 0016) : chaque ligne de la bibliothèque (E1) a un
  menu « ⋮ » avec « Retirer des récents » ; la ligne disparaît aussitôt et un message propose
  « Annuler » pendant 10 s ; le retrait n'a lieu qu'ensuite, et pas si le document a été rouvert
  entre-temps. L'écran d'erreur (V8) propose aussi « Retirer des récents » quand le document qui
  ne s'ouvre plus est dans la liste. Un retrait rend la permission persistante, supprime la
  vignette et oublie la page enregistrée ; le fichier n'est jamais touché.
- « Vider les récents » dans les paramètres (E3, section « Données et confidentialité »), avec
  un dialogue de confirmation ; désactivé quand la liste est vide.
- Documents récents (F11, ADR 0015) : la bibliothèque (E1) liste les 50 derniers documents
  ouverts, du plus récent au plus ancien, avec la vignette de la première page, le nom donné par
  le fournisseur, la page atteinte, la date de dernière ouverture et une barre de progression ;
  un toucher rouvre le document. Chaque ouverture réussie (sélecteur, « Ouvrir avec »,
  « Partager ») ajoute ou remonte le document et garde une permission de lecture persistante
  quand le système l'accorde ; un document qui sort de la liste rend sa permission et perd sa
  vignette. Base Room (`core:data`, schéma 1 exporté dans `core/data/schemas/`), vignettes PNG
  dessinées par `PdfEngine` dans `noBackupFilesDir`, quand la bibliothèque les montre. États
  chargement, vide, erreur et liste ; français et anglais ; captures d'écran clair, sombre,
  grande police et français.
- Reprise de lecture (F12, ADR 0015) : le lecteur rouvre un document à la page où l'utilisateur
  s'est arrêté, ramenée au document s'il a changé ; la page est enregistrée une seconde après
  le dernier changement et à la fermeture du lecteur. Le zoom n'est pas encore restauré.
- « Ouvrir avec » et partage entrant (F01, ADR 0014) : un PDF envoyé par une autre application
  (`ACTION_VIEW`, `ACTION_SEND` avec un seul document) s'ouvre directement dans le lecteur, et le
  retour ramène à cette application. L'extra `page` (`Int`, à partir de 1) d'`ACTION_VIEW` ouvre
  le document à cette page (`SPEC.md` §2.4), ramenée à la dernière page si elle la dépasse. Seules
  les URI `content://` sont acceptées ; `file://`, les liens web, les URI des fournisseurs de
  Lutrin et les types autres que PDF sont refusés avec un message sur la bibliothèque. Sans type
  ou avec un type générique, l'en-tête `%PDF-` décide. Une rotation ne rouvre pas le document, un
  nouvel intent remplace le document ouvert. Validation dans `ParseIncomingDocumentUseCase`
  (`core:domain`), type demandé au fournisseur par `ContentResolverDocumentTypeResolver`
  (`core:data`).
- Lecteur : argument de navigation `page` (page de départ, ramenée au document).
- Tests : `hilt-android-testing` pour remplacer le moteur MuPDF par un faux dans les tests
  Robolectric de l'application ; fournisseur de documents de test et test instrumenté
  d'« Ouvrir avec » et du partage.
- Build sous Windows (ADR 0013) : les sources C des ressources embarquées par MuPDF sont
  générées par une tâche Gradle en Kotlin (`generateMupdfResources`, plugin `lutrin.mupdf`)
  au lieu de `make generate`, avec une sortie identique octet pour octet à `hexdump.sh`
  (vérifié en CI) ; `make` n'est plus nécessaire pour l'APK. Hors Linux, la bibliothèque JNI
  de la machine et les tests JVM du moteur de `core:pdf` sont sautés avec un message. Section
  « Compiler sous Windows » dans le README.
- Baseline Profile généré et embarqué (`app/src/release/generated/baselineProfiles/`), et mesures
  de fin de M2 sur appareil réel (Xiaomi 23013PC75G, Android 15) : défilement continu P90 de
  4,0 ms par image, page par page 6,6 ms, ouverture à froid du PDF de 600 pages en 1050 ms
  (médiane), démarrage à froid 357,8 ms avec le profil contre 367,1 ms sans. Détail dans
  l'ADR 0012.
- Module `:benchmark` (ADR 0012, point ouvert 12) : Macrobenchmark 1.5.0 pour le démarrage à
  froid et tiède, l'ouverture du gros PDF de test (600 pages) jusqu'aux premières pages
  rendues, et la fluidité du défilement continu et page par page ; générateur du Baseline
  Profile (plugin `androidx.baselineprofile`). Lancés sur appareil réel par le mainteneur,
  jamais en CI. Les builds `benchmarkRelease` et `nonMinifiedRelease` ont une activité
  réservée qui ouvre le PDF de test sans sélecteur ; le build release ne la contient pas
  (vérifié par `verifyReleaseNoBenchmarkEntryPoint` dans `check`).
- `androidx.profileinstaller` : le Baseline Profile, une fois généré, est installé aussi hors
  de Google Play.
- Lecteur : l'activité se déclare « entièrement dessinée » quand les premières pages sont
  rendues (`ReportDrawnWhen`), ce qui donne le temps d'ouverture d'un document.
- Lecteur : mode **page par page** horizontal (F03, ADR 0011). Une page par écran, ajustée à
  l'écran, changée d'un glissement ; zoom au pincement et double tap dans la page (le
  glissement entre pages reprend une fois revenu à la page entière) ; curseur, indicateur,
  plein écran et rendu net de la partie visible dans les deux modes. Le changement de mode
  garde la page courante.
- Lecteur : bouton « Plus d'options » et feuille « Affichage » (V6), réduite pour l'instant à
  la section « Défilement » (Continu / Page par page). Le choix est enregistré pour tous les
  documents ; continu par défaut.
- Paramètres (E3), section « Apparence » : interrupteur « Couleurs dynamiques » (Material You,
  Android 12+), activé par défaut ; désactivé, l'application reprend la palette Lutrin des
  maquettes. Ouvert par l'icône engrenage de la bibliothèque (ADR 0010).
- Préférences enregistrées sur l'appareil avec DataStore (`core:data`).
- Jalon M2 (première partie) : lecteur (E2). Défilement vertical continu, zoom à deux doigts
  et double tap de 25 % à 800 %, rendu net de la partie visible au-delà de la largeur de
  l'écran, bouton « Ajuster à la largeur », curseur et indicateur de page, plein écran au tap
  (barres système masquées), écran d'erreur (V8) en français et en anglais (ADR 0008).
- Bibliothèque (E1) dans son état vide, comme la maquette : illustration, « Ouvrir un fichier »
  (sélecteur système, PDF seulement) et mention hors ligne. Elle remplace l'écran d'accueil
  provisoire (ADR 0009). Composant partagé `StatusMessage` et dimensions `LutrinDimens` (`core:ui`).
- Rapport d'audit `docs/audits/2026-11-04-audit-m1.md`, ADR 0009 (écarts avec les maquettes),
  points ouverts 9 à 13.
- CI : APK de debug par ABI téléchargeables dans les artefacts de chaque exécution.
- Jalon M1 : moteur PDF. MuPDF 1.28.6 compilé depuis son sous-module Git (NDK, 3 ABI) dans
  `:third-party:mupdf` (ADR 0007).
- `PdfEngine` / `PdfDocument` (`core:pdf`) : ouverture (fichier, URI de contenu, mémoire),
  mot de passe, métadonnées, tailles de page, rendu d'une région (mode nuit), table des
  matières, liens, recherche (casse et accents), extraction du texte d'une sélection.
- Modèles et erreurs du domaine (`core:domain`) : `PdfError`, `PdfRect`, `OutlineItem`,
  `SearchHit`… et analyse des dates PDF.
- Tests du moteur sur tout le jeu de fichiers de test, sur la JVM (bibliothèque MuPDF hôte)
  et instrumentés ; vérification précoce de la fusion et de la conversion d'image en PDF.
- APK de release par ABI (arm64-v8a, armeabi-v7a, x86_64), codes de version distincts.
- Jalon M0 : squelette des 11 modules (`SPEC.md` §4.3) et plugins de convention (`build-logic/`).
- Écran d'accueil provisoire (FR / EN) dans le thème Material 3 de Lutrin (`core:ui`),
  couleurs dynamiques sur Android 12+, schémas clair et sombre issus des jetons de design.
- Injection de dépendances Hilt (ADR 0002).
- Qualité : ktlint, detekt (+ règles Compose, KDoc obligatoire), Android Lint sans
  avertissement, `allWarningsAsErrors`, couverture Kover (70 % global, 80 % domain / data), Dokka.
- Vérifications automatiques : licences des dépendances (Licensee, ADR 0003) et absence de
  permission réseau dans le manifeste fusionné (`verifyReleasePermissions`).
- Tests : unitaires, Robolectric, captures d'écran (Roborazzi), instrumentés avec contrôles
  d'accessibilité sur émulateurs gérés API 26 et 37.
- Jeu de fichiers de test généré (`core:testing`, `SPEC.md` §9).
- CI GitHub Actions et Dependabot.
- ADR 0002 à 0006 (Hilt, licences, sauvegarde désactivée, outillage, identifiant d'application).
- Spécification (`SPEC.md`), règles de développement (`AGENTS.md`) et feuille de route (`ROADMAP.md`).
- Maquettes des écrans et jetons de design (`docs/design/`).
- ADR 0001 (moteur PDF MuPDF), accepté, et modèle d'ADR.
- Documents du projet : `README.md`, `CONTRIBUTING.md`, `PRIVACY.md`, `SECURITY.md`,
  `docs/architecture.md`, `docs/dependencies.md`, `docs/open-questions.md`.
- Textes des licences GPL v3 et AGPL v3 (`LICENSES/`).
- Modèles d'issues et de pull request GitHub, `.editorconfig`, `.gitattributes`.
- Métadonnées F-Droid initiales (`fastlane/metadata/android/fr-FR`, `en-US`).
- **Suivi des versions de MuPDF** (point ouvert 14) : le workflow planifié
  `.github/workflows/mupdf-version-watch.yml` (chaque lundi, et à la demande) compare le tag
  épinglé (`gradle/libs.versions.toml`) au dernier tag `X.Y.Z` d'Artifex (les `rc` sont ignorés ;
  `1.28.10` passe après `1.28.9`) et tient à jour **une seule** issue « MuPDF update available » tant
  que l'épingle est en retard, avec le lien vers les notes de version, la vérification de la licence
  (AGPL), les étapes de mise à jour du sous-module et de `verifyMupdfVersion` et les tests
  instrumentés de `core:pdf` à relancer ; elle la ferme une fois l'épingle à jour. La logique est
  dans `scripts/mupdf-version-watch.sh`, testée par `scripts/test-mupdf-version-watch.sh` (30 cas,
  lancés par la CI). Permissions du workflow : `contents: read` et `issues: write`. Aucune
  permission ni dépendance de l'application.

### Modifié
- Dépendances : Kotlin 2.4.21 → **2.5.0**, KSP 2.3.14 → 2.3.15. Les valeurs de retour ignorées, que
  Kotlin 2.5 signale, le sont maintenant explicitement (`val _ = …`), sans changement de
  comportement. Hilt 2.61 ne lit les métadonnées Kotlin que jusqu'à la 2.4 : son processeur
  d'annotations reçoit `kotlin-metadata-jvm` 2.5.0 (build seulement, absent de l'APK).
- **Version 1.0.0 et nouveaux `versionCode`** (ADR 0035) : calculés depuis `versionName`
  (`(MAJEUR × 10 000 + MINEUR × 100 + CORRECTIF) × 10`), plus le rang de l'ABI pour les APK
  (1 armeabi-v7a, 2 arm64-v8a, 3 x86_64) : 100 000 pour le bundle de Google Play, 100 001 à 100 003
  pour les APK de GitHub. Passer d'un canal à l'autre est possible à chaque version. Les splits par
  ABI sont coupés pour `bundle…`, qu'AGP ne sait pas produire avec eux ; APK et bundle se
  construisent dans deux exécutions séparées de Gradle.
- **MuPDF 1.28.7** (version corrective d'Artifex, remplace 1.28.6 ; sous-module et `libs.versions.toml`
  alignés, `verifyMupdfVersion` vert). Licence inchangée (AGPL v3), sous-modules tiers inchangés
  (donc pas de nouvelle dépendance ni de nouvelle licence), aucun changement de la liste des
  sources compilées ni des options natives. Correctifs amont qui concernent l'application :
  boucle de récursion infinie et débordement de tableau de pages au chargement linéarisé
  (bogues 709754, 709702, 709789), lectures hors limites (709822, 709805), double libération
  (709768), espace colorimétrique LAB (709812), traits en pointillés sous écrêtage (709814),
  transparence PNG des types de couleur 4 et 6 (710039), texte masqué (`ActualText`) jamais
  retiré d'une page caviardée (709973), résultats de recherche (709693), et l'appel
  `StructuredText.search` du binding Java, qui ne plante plus (le lecteur garde `Page.search`,
  essayé sur appareil).
- **Les documents devenus inaccessibles quittent les récents d'eux-mêmes** (F11, ADR 0015 amendé) :
  un document reçu avec un accès temporaire (pièce jointe de messagerie, la plupart des « Ouvrir
  avec ») est toujours ajouté à la liste et s'ouvre tant que le système accorde l'accès ; dès qu'il
  ne l'accorde plus, la bibliothèque le retire, sans message, avec sa dernière page, sa rotation et
  sa vignette. Le nettoyage a lieu avant l'affichage de la liste, y compris pour les entrées mortes
  déjà présentes. Un document choisi dans le sélecteur (permission persistante) n'est jamais retiré
  ainsi ; supprimé ou déplacé, il garde l'écran d'erreur V8 (ADR 0016). **Schéma Room 4** (migration
  automatique 3 → 4) : colonne `access_grant` qui retient si l'accès est persistant ou temporaire,
  pour le futur lot de copie locale des documents reçus. `RecentDocumentsRepository` gagne
  `purgeInaccessible()` et `RecentDocument` gagne `isTemporary` (API interne, pas d'AppFunction).
- **`PdfDocument.renderPage`** (`core:pdf`, ADR 0028) : le booléen `nightMode` devient
  `options: RenderOptions` (`core:domain`), qui porte les couleurs du document et accueillera la
  rotation de l'affichage (F27) ; `PageRenderer` et ses caches s'en servent de clé et se vident au
  premier rendu avec d'autres options. Jeton de design ajouté : `color.reader.textNight`.
- `settingsScreen` et `SettingsRoute` (`feature:settings`) prennent un rappel `onOpenAbout` : E3 a une
  ligne « À propos et licences » qui ouvre E4, la navigation restant dans `app`.
- **Réglage « Ignorer l'interdiction de copie »** renommé « Ignorer les restrictions du document »
  (ADR 0026) : même clé DataStore, la valeur choisie est gardée. API interne renommée
  (`ignoreDocumentRestrictions`, `SetIgnoreDocumentRestrictionsUseCase`).
- **Barre flottante du lecteur** (E2, ADR 0026) : le bouton « pleine largeur » laisse la place au
  bouton « Imprimer » ; l'ajustement à la largeur rejoindra la feuille « Affichage » (M5, lot 4).
  Le double toucher zoome et revient au zoom d'origine comme avant.
- **Benchmarks de M4 exécutés sur le Xiaomi 23013PC75G** (ADR 0012, « Mesures M4, 2026-11-21 ») :
  sélecteurs de `SearchBenchmark` et `OutlineBenchmark` corrigés (compteur de recherche décrit
  « 1 000 résultats ou plus », attente du bouton de la table des matières, processus tué entre
  deux itérations) ; Baseline Profile régénéré (recherche, tiroir de la table des matières,
  sélection) ; défilement P90 4,7 ms, ouverture du PDF de 600 pages 819 ms, démarrage à froid
  427 ms.
- Moteur PDF (ADR 0020) : `OutlineItem.pageIndex` et `PdfLink.Internal.pageIndex` deviennent
  `destination: PdfDestination` ; `PdfDocument.search` émet des `SearchPageResult` (une par page)
  au lieu de `SearchHit` ; `textAt(index, PdfRect)`, qui lisait en fait le texte entre deux
  points et non celui d'un rectangle, est remplacé par `selectText`. Le PDF de 600 pages du jeu
  de test (aussi utilisé par `:benchmark`) a désormais un sommaire.
- **Build** : `:app` tolère les avertissements Dokka (`failOnWarning` reste actif ailleurs), car
  Dokka 2.3 signale un lien KDoc non résolu dans `androidx` (`MenuHost`, hérité de
  `MainActivity`). Prépare la montée à Dokka 2.3.
- `:benchmark` : les gestes de défilement laissent libre le quart bas de l'écran, où se trouve
  désormais la barre flottante du lecteur (ADR 0018) ; les mesures de l'ADR 0012 sont à refaire.
- L'écran d'erreur (V8) ne traite plus les documents protégés : le lecteur demande leur mot de
  passe (ADR 0017).
- « Ouvrir avec » (ADR 0014, amendé par l'ADR 0015) : sans extra `page` valide, le document
  s'ouvre à la page enregistrée, sinon à la première ; l'extra `page` reste prioritaire.
  L'argument de navigation `page` du lecteur vaut `NO_PAGE` (-1) par défaut.
- CI : les actions GitHub sont épinglées par SHA de commit (et non plus par tag mutable), la version restant en commentaire ; Dependabot mettra ces épinglages à jour.
- APK sans bloc de métadonnées de dépendances chiffré par Google (gênant pour F-Droid).
- `ContentOpener` et `DocumentDispatcherFactory` (core:pdf) passent en `internal` : le moteur PDF n'expose plus ces détails d'implémentation.
- Android Gradle Plugin 9.5.0 → 9.5.1 ; synchronisation Gradle en parallèle dans Android Studio (`org.gradle.tooling.parallel`).
- Dépendances : AGP 9.5.1 → 9.5.2, Gradle 9.8.2 → 9.9.1, KSP 2.3.13 → 2.3.14, Dokka 2.2.0 → 2.3.0,
  Roborazzi 1.77.0 → 1.79.0, DataStore 1.2.1 → 1.3.0, UiAutomator 2.4.0 → 2.4.1, compose-rules
  0.4.27 → 0.4.28, actions GitHub `setup-java` 6.3.0.
- Compose BOM 2026.09.00 → 2026.11.01 (Compose 1.13, Material 3 1.5). Ces bibliothèques
  exigent de compiler contre `android-37.1` : `compileSdk` passe à 37 avec le niveau mineur 1
  (`compileSdkMinor` dans le catalogue) ; `targetSdk` reste 37. Migration des API dépréciées ou
  retirées : `ListItem` prend le titre en dernier lambda (`content`), le curseur de pages du lecteur
  utilise la variante à `SliderState` (seule à garder `thumb` et `track`), les feuilles du lecteur
  passent de `rememberModalBottomSheetState` à `rememberBottomSheetState`.
- Robolectric 4.17 → 4.18.1, avec le jar Android 16 qu'il attend désormais
  (`android-all-instrumented` `16-robolectric-13921718-2-i7`) : les tests tournent hors ligne avec
  des jars résolus par Gradle, et l'ancien jar faisait échouer tous les tests Robolectric.
- **Audit complet du 2026-11-26** (`docs/audits/2026-11-26-audit-complet.md`) : corrections de la
  documentation (`docs/dependencies.md` aligné sur le catalogue de versions).

### Corrigé
- **Les caches de bitmaps du lecteur suivent la pression mémoire** (suite de l'ADR 0034, point
  ouvert résolu) : à `onTrimMemory`, le lecteur ouvert réduit de moitié ses caches de pages et
  d'aperçus (pression modérée, entrées les moins récentes évincées d'abord) ou les vide (pression
  critique), et recycle aussitôt les bitmaps évincés, sauf ceux que l'écran dessine, recyclés
  quand il les rend : une page affichée reste affichée. Nouveau signal `MemoryPressureSignal`
  (`core:domain`, alimenté par `MemoryTrimmer`) ; `MemoryPressure` passe de `core:pdf` à
  `core:domain`. Aucune permission ni dépendance nouvelle.
- **Mémoire et fil du rendu** (audit du 2026-11-26, constats A2 à A5a, ADR 0034) :
  - une page très haute ou très zoomée ne fait plus planter le lecteur : le moteur dessine la page
    par bandes d'au plus 1 Mi pixels (4 Mio natifs et 4 Mio Java), au lieu d'allouer deux copies de
    la taille du bitmap ; un manque de mémoire pendant le dessin vide les caches et donne
    `RenderResult.OutOfMemory`, comme pour l'allocation du bitmap ;
  - les pixels sont dessinés et copiés dans le bitmap sur le fil du document, plus jamais sur le
    fil principal (KDoc de `PdfDocument.renderPage`) ;
  - le cache natif de MuPDF est borné à 64 Mio (256 Mio auparavant) et réduit quand le système
    manque de mémoire : nouvelle fonction `PdfEngine.trimMemory(MemoryPressure)`, appelée par
    `MemoryTrimmer` sur `onTrimMemory` ; la bibliothèque native n'est plus chargée à la création
    du moteur, mais à l'ouverture du premier document ;
  - l'annulation d'un rendu en cours l'interrompt aussitôt, sans attendre le dispatcher de
    l'appelant, et un test le prouve.
- **Textes** (F19) : typographie française de « À propos » (espaces insécables avant « : ; ? ! » et
  dans les guillemets) ; orthographe anglaise unifiée (« licences », date « 3 November 2026 »).
- **Tests instrumentés** : `SearchInstrumentedTest`, `SelectionInstrumentedTest` et
  `LinksInstrumentedTest` affirment explicitement ce qu'ils attendent (audit T2) ; la copie interdite
  vérifie que le presse-papiers n'a pas changé.
- Lecteur : un PDF qui s'ouvre mais dont une page ne se charge pas (par exemple un arbre de pages
  dont `/Count` annonce plus de pages qu'il n'en contient) ne fait plus planter l'application
  (audit du 2026-11-26, constat A1, ADR 0031). La page illisible garde la taille de la page
  précédente (A4 pour la première) et affiche « Page endommagée » avec une explication : le
  fichier PDF est en cause, les autres pages restent lisibles. Le message suit la taille de la page
  affichée (zoom, petite page, police à 200 %). L'aperçu du curseur montre une page vierge. Un
  document dont aucune page ne se lit affiche l'erreur « Impossible d'ouvrir ce document ».
  `PageRenderer` renvoie un type scellé `RenderResult` (`Rendered`, `Unreadable`, `OutOfMemory`) ;
  la KDoc de `PdfDocument` signale `PdfError.Unreadable` sur toute fonction qui prend un index de
  page. Nouveau fichier de test `page_tree_count_mismatch.pdf` et
  `FakePdfDocument.unreadablePages`.
- Lecteur, mode page par page : un appui long sélectionne un mot sur toutes les pages (il ne
  marchait que sur la première, et basculait le plein écran ailleurs), et un toucher sur un lien
  est suivi hors de la première page. Cause : le test de position cherchait la taille de la page
  par son index dans une liste d'une seule page (`pageHit`). Un appui long légèrement à côté du
  texte (16 dp) sélectionne le mot le plus proche, et un appui long loin du texte ne fait plus
  rien (ni plein écran, ni lien) ; `PdfEngine.isOnText` prend une tolérance en points
  (ADR 0024 amendé).
- Les tests unitaires ne remplissent plus le dossier temporaire du système : Robolectric y
  laissait à chaque exécution son runtime natif (~200 Mo par JVM de test sous Windows). Le
  `java.io.tmpdir` des tâches `Test` est désormais `<module>/build/tmp/robolectric`.
- Les 3 tests de `DataStoreSettingsRepositoryTest` passent sous Windows : ils tournent sous
  Robolectric, car DataStore remplace son fichier avec `File.renameTo` (qui n'écrase pas sous
  Windows) quand `Build.VERSION.SDK_INT` vaut 0, comme sur une JVM nue.
- detekt : `jvmTarget` fixé à la version Java du projet (17) ; il échouait quand Gradle
  tourne sous JDK 25 (`Invalid value (25) passed to --jvm-target`). detekt 1.23.8 reste
  incompatible avec JDK 25 pour une autre raison : utiliser JDK 21.
- Build : sous Windows, la compilation native de MuPDF n'échoue plus avec `make (e=87)` à
  l'archivage de `libmupdf_core.a` (ndk-build en commandes courtes, `APP_SHORT_COMMANDS`).
- Lecteur : après un saut de page avec le curseur, l'indicateur et la description TalkBack
  affichaient parfois la page précédente.
- Moteur PDF : un échec natif pendant la fermeture d'un document ne fait plus planter
  l'application ; il est intercepté et signalé (type d'exception seul dans le journal).
- Lecteur : le zoom au pincement hésitait entre zoomer et déplacer la page. Le geste gardait
  le zoom de son premier affichage et relançait la mise en page à chaque mouvement ; les pages
  sont désormais agrandies visuellement pendant le geste et le zoom est appliqué une seule fois,
  au lâcher, en gardant sous les doigts le point pincé. Le doigt restant après un pincement ne
  fait plus défiler la page.
- Moteur PDF : plus de fuite du document natif ni du descripteur de fichier quand l'ouverture
  est annulée ou échoue de façon inattendue ; `PdfError.Closed` au lieu d'une annulation
  silencieuse quand un appel croise `close()` ; fermeture robuste des ressources ; l'enveloppe
  `PDFDocument` de MuPDF est détruite à l'ouverture (elle gardait le fichier ouvert jusqu'au GC).
- Dates PDF : forme `Z00'00'` reconnue, décalages horaires invalides refusés.

### Sécurité
- **Intents entrants durcis** (audit S1, S2) : une autorité `content://` qui contient `%` ou plusieurs
  `@` est refusée (elle pouvait masquer un fournisseur de Lutrin, dont `.localcopies`, au contrôle
  « URI de Lutrin ») ; des extras illisibles d'un intent hostile ne font plus planter l'activité
  exportée (ADR 0014).
- **Liens `mailto:` avec pièce jointe refusés** (audit S4, partie 2) : `?attach=` et `?attachment=`,
  même encodés ou en majuscules (ADR 0022).
- JavaScript PDF désactivé à l'ouverture ; messages de MuPDF jamais journalisés.
- Sauvegarde Android et transfert entre appareils désactivés (ADR 0004).
