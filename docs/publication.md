# Publier une version

> Guide du mainteneur, pas à pas. Décisions : [ADR 0035](adr/0035-signature-et-distribution.md).
> Canaux : **Google Play** (bundle AAB), **GitHub Releases** (APK par ABI), F-Droid plus tard.
> Aucune clé ni aucun mot de passe ne va dans le dépôt (`AGENTS.md` §1.7).

## 1. Les deux clés

| Clé | Rôle | Qui la garde |
|-----|------|--------------|
| **Clé d'application** (`lutrin-app-signing.jks`, alias `lutrin`) | Signe les APK de GitHub (et plus tard de F-Droid). Confiée une fois à Play App Signing, qui signe avec elle les APK qu'il distribue. **Même certificat sur tous les canaux** : un utilisateur peut passer de GitHub à Play et inversement. | Le mainteneur (sauvegardes), Google (copie chiffrée), les secrets GitHub |
| **Clé d'importation** (`lutrin-upload.jks`, alias `upload`), facultative | Signe seulement le bundle envoyé à Play. Si elle est perdue ou volée, Google la remplace (sur demande dans la Play Console). | Le mainteneur, les secrets GitHub |

**Perdre la clé d'application, c'est ne plus jamais pouvoir publier de mise à jour hors de
Play** : les utilisateurs de GitHub (et de F-Droid) devraient désinstaller l'application. La
sauvegarde (§3) n'est pas facultative.

Sans clé d'importation distincte, la clé d'application sert aussi de clé d'importation : le
workflow signe alors le bundle avec elle.

## 2. Créer les clés (PowerShell)

`keytool` est fourni avec le JDK (par exemple
`C:\Program Files\Eclipse Adoptium\jdk-21.0.13.9-hotspot\bin\keytool.exe`). Les commandes ne
contiennent pas de mot de passe : `keytool` les demande, ils n'entrent donc pas dans l'historique
de PowerShell. Choisir des mots de passe longs (gestionnaire de mots de passe).

```powershell
# Dossier hors du dépôt, réservé aux clés
New-Item -ItemType Directory -Force "$HOME\lutrin-keys"
Set-Location "$HOME\lutrin-keys"

# Clé d'application : RSA 4096, valable environ 27 ans (Play demande au moins jusqu'en 2033)
keytool -genkeypair -v -keystore lutrin-app-signing.jks -storetype PKCS12 `
  -alias lutrin -keyalg RSA -keysize 4096 -validity 10000 `
  -dname "CN=Lutrin PDF, O=myxomatom"

# Clé d'importation (facultative mais recommandée)
keytool -genkeypair -v -keystore lutrin-upload.jks -storetype PKCS12 `
  -alias upload -keyalg RSA -keysize 4096 -validity 10000 `
  -dname "CN=Lutrin PDF upload, O=myxomatom"

# Certificat public de la clé d'importation, demandé par la Play Console
keytool -export -rfc -keystore lutrin-upload.jks -alias upload -file upload_certificate.pem

# Empreinte SHA-256 de la clé d'application (à noter, elle n'est pas secrète)
keytool -list -v -keystore lutrin-app-signing.jks -alias lutrin
```

Avec un keystore PKCS12, le mot de passe de la clé est celui du keystore : `keytool` ne demande
qu'un mot de passe, et `LUTRIN_KEY_PASSWORD` a la même valeur que `LUTRIN_KEYSTORE_PASSWORD`.

## 3. Ranger et sauvegarder

- Garder les fichiers `.jks` **hors du dépôt** (`*.jks`, `*.keystore` et `keystore.properties` sont
  de toute façon ignorés par git).
- Mots de passe et alias dans le gestionnaire de mots de passe.
- **Deux sauvegardes hors ligne** de `lutrin-app-signing.jks`, dans deux lieux différents (par
  exemple une clé USB chez soi et une autre ailleurs), dans une archive chiffrée (VeraCrypt ou
  7-Zip AES-256) dont le mot de passe est aussi dans le gestionnaire. Vérifier une fois par an
  qu'une sauvegarde s'ouvre (`keytool -list -keystore …`).
- Ne jamais envoyer la clé d'application par courriel ni la déposer dans un stockage en ligne non
  chiffré.

## 4. Confier la clé d'application à Play App Signing

À faire une fois, à la création de l'application dans la Play Console (« Tester et publier » ›
« Intégrité de l'application » › « Signature d'application », ou au premier envoi d'un bundle) :

1. Choisir **« Utiliser une autre clé de signature d'application »** puis **« Exporter et importer
   une clé depuis un keystore Java »** (ne pas laisser Google générer la clé : les APK de GitHub ne
   pourraient plus porter le même certificat).
2. Télécharger l'outil **PEPK** (`pepk.jar`) et la clé publique de chiffrement proposés par la
   page, puis lancer la commande affichée par la page, de la forme :

   ```powershell
   java -jar pepk.jar --keystore=lutrin-app-signing.jks --alias=lutrin `
     --output=lutrin-app-signing-encrypted.zip --include-cert --rsa-aes-encryption `
     --encryption-key-path=encryption_public_key.pem
   ```

   PEPK demande les mots de passe. Importer le fichier `.zip` produit, puis le supprimer.
3. Si une clé d'importation distincte a été créée, l'enregistrer au même endroit en important
   `upload_certificate.pem`.
4. Vérifier que l'empreinte SHA-256 du « Certificat de la clé de signature d'application » affichée
   par la Play Console est celle relevée au §2.

## 5. Secrets GitHub

Dans le dépôt : « Settings » › « Secrets and variables » › « Actions » (secrets du dépôt, ou de
l'environnement `release` créé par le premier lancement du workflow ; un environnement permet
d'exiger l'approbation du mainteneur avant chaque publication).

| Secret | Valeur | Obligatoire |
|--------|--------|-------------|
| `LUTRIN_KEYSTORE_BASE64` | `lutrin-app-signing.jks` encodé en base64 | oui |
| `LUTRIN_KEYSTORE_PASSWORD` | mot de passe du keystore d'application | oui |
| `LUTRIN_KEY_ALIAS` | `lutrin` | oui |
| `LUTRIN_KEY_PASSWORD` | mot de passe de la clé (le même en PKCS12) | oui |
| `LUTRIN_UPLOAD_KEYSTORE_BASE64` | `lutrin-upload.jks` encodé en base64 | les quatre ou aucun |
| `LUTRIN_UPLOAD_KEYSTORE_PASSWORD` | mot de passe du keystore d'importation | les quatre ou aucun |
| `LUTRIN_UPLOAD_KEY_ALIAS` | `upload` | les quatre ou aucun |
| `LUTRIN_UPLOAD_KEY_PASSWORD` | mot de passe de la clé d'importation | les quatre ou aucun |

Avec le client `gh` (la valeur du fichier passe par un tube ; `gh` demande les mots de passe sans
les afficher) :

```powershell
Set-Location "$HOME\lutrin-keys"
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\lutrin-app-signing.jks")) |
  gh secret set LUTRIN_KEYSTORE_BASE64 --repo myxomatom/LutrinPDF
gh secret set LUTRIN_KEYSTORE_PASSWORD --repo myxomatom/LutrinPDF
gh secret set LUTRIN_KEY_ALIAS --repo myxomatom/LutrinPDF --body lutrin
gh secret set LUTRIN_KEY_PASSWORD --repo myxomatom/LutrinPDF

[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\lutrin-upload.jks")) |
  gh secret set LUTRIN_UPLOAD_KEYSTORE_BASE64 --repo myxomatom/LutrinPDF
gh secret set LUTRIN_UPLOAD_KEYSTORE_PASSWORD --repo myxomatom/LutrinPDF
gh secret set LUTRIN_UPLOAD_KEY_ALIAS --repo myxomatom/LutrinPDF --body upload
gh secret set LUTRIN_UPLOAD_KEY_PASSWORD --repo myxomatom/LutrinPDF
```

Il manque un secret obligatoire, ou une partie seulement des secrets `LUTRIN_UPLOAD_*` : le workflow
échoue dès sa première étape en nommant les secrets manquants.

## 6. Publier une version

1. Sur une branche, passer `appVersionName` (`app/build.gradle.kts`) à la nouvelle version, de la
   forme `MAJEUR.MINEUR.CORRECTIF` sans suffixe ; les `versionCode` en découlent (ADR 0035 :
   bundle `base × 10`, APK `base × 10 + rang de l'ABI`). Déplacer la section « Non publié » du
   `CHANGELOG.md` sous `## [1.0.0] - AAAA-MM-JJ` : son contenu devient le texte de la release.
   Fusionner la PR quand la CI est verte.
2. Sur `main` à jour, créer et pousser le tag :

   ```powershell
   git switch main; git pull
   git tag -a v1.0.0 -m "Lutrin PDF 1.0.0"
   git push origin v1.0.0
   ```

   Le workflow **Release** (onglet « Actions ») peut aussi être lancé à la main
   (« Run workflow ») sur une branche : il produit alors les fichiers sans créer de release.
3. Le workflow compile sans cache, vérifie permissions, licences et absence de l'activité de
   benchmark, signe les APK avec la clé d'application et le bundle avec la clé d'importation,
   contrôle les sorties (`scripts/prepare-release-artifacts.sh` : signature, même certificat,
   version égale au tag, une ABI par APK, trois ABI et le Baseline Profile dans le bundle, aucune
   permission interdite), calcule les SHA-256 et crée une **release en brouillon** avec les trois
   APK et `SHA256SUMS.txt`.
4. Télécharger l'artefact **`lutrin-play-bundle`** du workflow (le bundle `lutrin-1.0.0.aab` et sa
   somme ; gardé 30 jours) et l'envoyer dans la Play Console (piste de test fermé, puis
   production).
5. Relire le brouillon (texte, fichiers, empreinte du certificat), vérifier un APK (§7), puis
   « Publish release ».

**Chaque envoi à Play demande un nouveau `versionCode`**, donc une nouvelle version : une
correction pendant le test fermé devient 1.0.1, etc.

### Signer sur son poste

Pour produire une build signée sans GitHub, définir les quatre variables dans la session
PowerShell (elles l'emportent sur `keystore.properties`) :

```powershell
$env:LUTRIN_KEYSTORE_FILE = "$HOME\lutrin-keys\lutrin-app-signing.jks"
$env:LUTRIN_KEY_ALIAS = "lutrin"
$env:LUTRIN_KEYSTORE_PASSWORD = Read-Host "Mot de passe"
$env:LUTRIN_KEY_PASSWORD = $env:LUTRIN_KEYSTORE_PASSWORD
.\gradlew --no-configuration-cache :app:assembleRelease
.\gradlew --no-configuration-cache :app:bundleRelease
```

ou créer à la racine du dépôt un `keystore.properties` (ignoré par git ; contient le mot de passe
en clair, à supprimer après usage) avec les clés `storeFile`, `storePassword`, `keyAlias` et
`keyPassword`. Sans aucun de ces réglages, la build release est simplement non signée ; avec une
partie seulement, elle échoue en nommant ceux qui manquent.

`assemble…` et `bundle…` se lancent dans **deux exécutions séparées** de Gradle : les APK par ABI
et le bundle ne peuvent pas être produits ensemble (le build le refuse). `--no-configuration-cache`
évite que les réglages de signature soient enregistrés dans le cache de configuration.

## 7. Vérifier la signature d'un APK

```powershell
$bt = (Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools" | Sort-Object Name | Select-Object -Last 1).FullName
& "$bt\apksigner.bat" verify --print-certs lutrin-1.0.0-arm64-v8a.apk
Get-FileHash lutrin-1.0.0-arm64-v8a.apk -Algorithm SHA256
```

(adapter le chemin du SDK). La ligne `Signer #1 certificate SHA-256 digest` doit être l'empreinte
de la clé d'application (§2), la même que celle de la Play Console et du texte de la release ; le
hachage du fichier doit être dans `SHA256SUMS.txt`.

## 8. Liste de contrôle Google Play

Compte personnel récent : **test fermé obligatoire avant la production**.

- [ ] Application créée (nom « Lutrin PDF », gratuite, application et non jeu), identifiant
      `io.github.myxomatom.lutrin` (ADR 0006).
- [ ] Play App Signing avec la clé d'application du mainteneur (§4), empreinte vérifiée.
- [ ] **Fiche Play** FR et EN : description courte et complète, icône 512 × 512, image de
      présentation 1024 × 500, au moins deux captures téléphone (fiche et captures : lot suivant,
      métadonnées Fastlane).
- [ ] **Politique de confidentialité** : URL publique obligatoire même sans collecte, par exemple
      `https://github.com/myxomatom/LutrinPDF/blob/main/PRIVACY.md`.
- [ ] **Sécurité des données** : aucune donnée collectée ni partagée ; pas de chiffrement en transit
      à déclarer (aucun accès réseau) ; suppression des données : désinstaller l'application.
- [ ] **Classification du contenu** : questionnaire IARC (catégorie « Utilitaire, productivité… »),
      aucune violence, aucun contenu généré par les utilisateurs partagé.
- [ ] **Public cible et contenu** : public adulte ou général, pas d'application destinée aux
      enfants (évite les exigences du programme Familles) ; pas de publicités ; pas d'accès à des
      identifiants publicitaires.
- [ ] Autres déclarations : pas d'application d'actualités, pas d'application gouvernementale,
      pas d'ID publicitaire, pas de fonctionnalités financières ou de santé.
- [ ] **Test fermé** : piste « Test fermé », liste d'au moins **12 testeurs** (adresses Google ou
      groupe Google), bundle de la version envoyé et publié sur la piste, testeurs inscrits par le
      lien d'inscription et **restés inscrits 14 jours d'affilée**.
- [ ] Recueillir et traiter les retours des testeurs (nouvelles versions 1.0.x si besoin).
- [ ] Après 14 jours : **« Demander l'accès à la production »** (questionnaire sur le test fermé),
      attendre l'accord de Google, puis promouvoir la version en production.
- [ ] Publier le brouillon GitHub de la même version au même moment.
