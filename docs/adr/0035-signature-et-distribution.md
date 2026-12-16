# 0035 — Signature et distribution

- **Statut** : accepté
- **Date** : 2026-12-15
- **Décideurs** : mainteneur (choix des canaux et de la clé, 2026-12-15), agent de codage (mise en œuvre, schéma des `versionCode`)
- **Références** : `SPEC.md` §3 (taille par ABI) et critères du MVP (« Build release signé et reproductible ») ; `ROADMAP.md`, « Jalon de publication v1.0 » ; `AGENTS.md` §1.7 (aucun secret dans le dépôt) ; point ouvert 13 (reproductibilité F-Droid) ; ADR 0006 (identifiant), ADR 0012 (Baseline Profile) ; guide du mainteneur [`docs/publication.md`](../publication.md)

## Contexte

La v1.0 doit être publiée. Le mainteneur a fixé l'ordre des canaux : **Google Play d'abord**
(compte personnel récent : un test fermé de 12 testeurs pendant 14 jours est obligatoire avant la
production), **APK signés sur GitHub Releases** en même temps, **F-Droid plus tard**.

Trois questions se posent :

1. **Quelle clé signe quoi.** Android refuse une mise à jour signée par une autre clé que celle de
   l'application installée. Si l'APK de GitHub et l'application de Play ne portent pas le même
   certificat, un utilisateur ne peut pas passer d'un canal à l'autre sans désinstaller (et perdre
   ses récents et ses réglages).
2. **Quels `versionCode`.** Play génère, à partir du bundle (AAB), des APK qui portent **tous le
   `versionCode` du bundle**. GitHub (et plus tard F-Droid) publie un APK par ABI (`SPEC.md` §3 :
   moins de 15 Mo par ABI), chacun avec un code distinct. L'ancien schéma
   (`versionCode * 10 + rang ABI` pour les APK, `versionCode` nu pour le bundle, avec `versionCode`
   = 1) donnait un bundle (1) **inférieur** aux APK de la même version (11 à 13) et même aux APK
   des versions précédentes : un utilisateur venu de GitHub n'aurait jamais reçu de mise à jour
   par Play avant la version 14.
3. **Comment signer sans secret dans le dépôt**, tout en gardant une build release non signée
   possible (CI de chaque PR, build reproductible pour F-Droid).

## Options envisagées

### Clé de signature

#### Option A — Clé générée par Google (Play App Signing par défaut)
- Avantages : rien à garder ; Google protège la clé.
- Inconvénients : la clé n'existe que chez Google ; les APK de GitHub et de F-Droid ne peuvent pas
  porter le même certificat ; pas de passage d'un canal à l'autre.

#### Option B — Clé du mainteneur confiée à Play App Signing, la même pour GitHub (retenue)
- Avantages : un seul certificat sur tous les canaux signés par le mainteneur ; mises à jour
  croisées Play ↔ GitHub ; F-Droid pourra publier la build reproductible signée par le mainteneur
  avec ce même certificat.
- Inconvénients : la clé doit être gardée et sauvegardée par le mainteneur ; **sa perte empêche
  toute mise à jour hors de Play** (Play continue, puisque Google en a une copie), sa fuite permet
  de publier une fausse mise à jour hors de Play.

#### Option C — Pas de Play App Signing (APK signés localement)
- Inconvénient rédhibitoire : Play exige le bundle et Play App Signing pour toute nouvelle
  application.

### Clé d'importation (upload key)

Play accepte une clé d'importation distincte de la clé d'application. Elle n'apporte de la sécurité
que si elle est gardée ailleurs que la clé d'application : une clé d'importation perdue ou volée se
remplace auprès de Google, pas la clé d'application. Or le workflow de publication doit de toute
façon détenir la clé d'application pour signer les APK de GitHub.

### `versionCode`

#### Option 1 — APK universel sur GitHub, même code que le bundle
- Avantages : un seul code partout.
- Inconvénients : un APK universel contient les trois bibliothèques natives de MuPDF et dépasse la
  limite de 15 Mo de `SPEC.md` §3 ; F-Droid publie de toute façon par ABI.

#### Option 2 — Bundle en `base × 10`, APK par ABI en `base × 10 + rang` (retenue)
`base = MAJEUR × 10 000 + MINEUR × 100 + CORRECTIF`, calculé depuis `versionName`.
- Avantages : chaque APK d'une version est au-dessus du bundle de la même version (installer l'APK
  de GitHub par-dessus la version de Play est une mise à jour) et sous le bundle de la version
  suivante (Play propose la mise à jour) ; le code ne peut pas être oublié lors d'un changement de
  version ; arm64-v8a passe au-dessus d'armeabi-v7a.
- Inconvénients : mineur et correctif limités à 99 ; chaque envoi à Play (y compris pendant le test
  fermé) demande un nouveau `versionName`.

#### Option 3 — Codes par ABI dans le bundle aussi
- Inconvénient : Play ne fait pas de multi-APK à partir d'un bundle ; il ne lit que le code du bundle.

## Décision

1. **Option B** : le mainteneur crée **sa propre clé d'application** (RSA 4096, PKCS12, validité
   ≥ 25 ans) et la confie à **Play App Signing** (« Exporter et importer une clé depuis un keystore
   Java », outil PEPK). La **même clé** signe les APK de GitHub. F-Droid viendra plus tard, avec la
   build reproductible signée par le mainteneur (point ouvert 13).
2. **Clé d'importation facultative** : le workflow signe le bundle avec la clé d'importation si ses
   secrets existent (`LUTRIN_UPLOAD_*`), sinon avec la clé d'application (qui sert alors de clé
   d'importation auprès de Play). Le guide recommande de créer une clé d'importation distincte
   pour pouvoir envoyer un bundle depuis un poste sans y copier la clé d'application.
3. **`versionCode`, option 2** : fonctions pures `baseVersionCode`, `bundleVersionCode` et
   `apkVersionCode` de `build-logic` (`lutrin.convention.release`), testées. `versionName` passe à
   **1.0.0** : bundle **100 000**, APK armeabi-v7a **100 001**, arm64-v8a **100 002**, x86_64
   **100 003**. Les versions doivent rester de la forme `MAJEUR.MINEUR.CORRECTIF` sans suffixe.
   AGP refuse de produire un bundle quand les splits par ABI sont actifs (avec la réduction des
   ressources, `buildReleasePreBundle` trouve un fichier de ressources par ABI, problème 402800800
   de Google) : les splits sont coupés quand une tâche `bundle…` est demandée
   (`abiSplitsEnabled`), et demander `assemble…` et `bundle…` dans la même exécution de Gradle est
   refusé (cela donnerait un APK universel au lieu des APK par ABI).
4. **Signature par l'environnement** : le plugin `lutrin.android.application` lit
   `LUTRIN_KEYSTORE_FILE`, `LUTRIN_KEYSTORE_PASSWORD`, `LUTRIN_KEY_ALIAS` et `LUTRIN_KEY_PASSWORD`,
   ou les clés `storeFile`, `storePassword`, `keyAlias` et `keyPassword` de `keystore.properties`
   (ignoré par git) ; la variable d'environnement l'emporte. **Rien** : la build release reste non
   signée (CI des PR, reproductibilité). **Une partie seulement** : la build échoue en nommant les
   réglages manquants, jamais leur valeur.
5. **Publication par tag** : le workflow `.github/workflows/release.yml` (tag `v*` ou lancement
   manuel) compile sans cache Gradle partagé, vérifie les permissions, les licences et l'absence de
   l'activité de benchmark, signe, contrôle les sorties (`scripts/prepare-release-artifacts.sh` :
   signature, version égale au tag, trois ABI, Baseline Profile, aucune permission interdite),
   calcule les SHA-256 et crée une **release GitHub en brouillon** avec les APK et leurs sommes.
   Le bundle reste un artefact du workflow (30 jours) que le mainteneur envoie à Play à la main.
   Le keystore, décodé dans `$RUNNER_TEMP`, est supprimé à la fin, même en cas d'échec.

## Conséquences

- Positives : passage d'un canal à l'autre dans les deux sens à chaque version ; aucune donnée de
  signature dans le dépôt ; la CI des PR et la build reproductible ne changent pas ; une release
  ne part jamais sans relecture (brouillon).
- Négatives / dette acceptée :
  - **perte de la clé d'application = plus aucune mise à jour hors de Play** (les utilisateurs de
    GitHub et de F-Droid devraient désinstaller) : sauvegardes chiffrées hors ligne, à deux
    endroits, mot de passe dans un gestionnaire de mots de passe (`docs/publication.md`) ;
  - la clé d'application est un secret GitHub : quiconque obtient les droits d'administration du
    dépôt peut signer une build ; l'environnement `release` du workflow permet d'exiger une
    approbation du mainteneur avant chaque exécution ;
  - les APK d'avant cet ADR (`versionCode` 1 à 13, builds de développement) ne posent pas de
    problème : aucune n'a été publiée ;
  - le bundle porte dans `BUNDLE-METADATA` le Baseline Profile que Play place lui-même dans
    `assets/dexopt/` des APK qu'il génère.
- Actions de suivi : le mainteneur crée les clés et les secrets (`docs/publication.md`) ; la
  vérification de reproductibilité (point ouvert 13) reste à faire avant la soumission à F-Droid,
  qui devra comparer la build de F-Droid à l'APK signé de GitHub.
