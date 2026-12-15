#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Compares the MuPDF version pinned by the project with the latest release tag published by
# Artifex (open question 14). Used by .github/workflows/mupdf-version-watch.yml; the version
# logic is tested by scripts/test-mupdf-version-watch.sh.
#
# Sources of truth, nothing is duplicated here:
#   - pinned version: `mupdf = "x.y.z"` in gradle/libs.versions.toml (the value that
#     :third-party:mupdf verifyMupdfVersion checks against the submodule's FZ_VERSION);
#   - upstream repository: the URL of the submodule in .gitmodules.
#
# Usage:
#   mupdf-version-watch.sh pinned [libs.versions.toml]  print the pinned version
#   mupdf-version-watch.sh upstream-url [.gitmodules]   print the upstream repository URL
#   mupdf-version-watch.sh latest                       read tags on stdin (plain names or
#                                                       `git ls-remote --tags` output), print
#                                                       the highest release tag (exit 1: none)
#   mupdf-version-watch.sh is-newer CURRENT CANDIDATE   exit 0 if CANDIDATE > CURRENT
#   mupdf-version-watch.sh check [remote-url]           print pinned=, latest=, outdated=true|false
#                                                       (one per line, the GITHUB_OUTPUT format)
#   mupdf-version-watch.sh issue-body PINNED LATEST     print the Markdown body of the issue
set -eu

ROOT=$(cd "$(dirname "$0")/.." && pwd)
SUBMODULE_KEY='submodule.third-party/mupdf/libmupdf.url'
UPSTREAM_WEB='https://github.com/ArtifexSoftware/mupdf'

# A release is "MAJOR.MINOR.PATCH", all numeric. Pre-releases (1.28.0-rc1) and Artifex's other
# tags (android-release-60, gsview-0, ...) never match.
RELEASE_PATTERN='^[0-9]+\.[0-9]+\.[0-9]+$'

pinned_version() {
    toml=${1:-"$ROOT/gradle/libs.versions.toml"}
    version=$(sed -n 's/^mupdf[[:space:]]*=[[:space:]]*"\([^"]*\)".*/\1/p' "$toml" | head -n 1)
    if ! printf '%s\n' "$version" | grep -Eq "$RELEASE_PATTERN"; then
        echo "mupdf-version-watch: no release version for 'mupdf' in $toml (found '$version')" >&2
        return 1
    fi
    printf '%s\n' "$version"
}

upstream_url() {
    git config --file "${1:-$ROOT/.gitmodules}" --get "$SUBMODULE_KEY"
}

# Reads tag names (or ls-remote lines) on stdin. Peeled entries (refs/tags/x^{}) are the same
# tag as x. Sorted field by field and numerically, so that 1.28.10 is above 1.28.9.
latest_release() {
    latest=$(
        awk '{ print $NF }' |
            sed -e 's#^refs/tags/##' -e 's#\^{}$##' |
            grep -E "$RELEASE_PATTERN" |
            sort -t . -k 1,1n -k 2,2n -k 3,3n -u |
            tail -n 1
    ) || true
    if [ -z "$latest" ]; then
        echo "mupdf-version-watch: no release tag (MAJOR.MINOR.PATCH) in the list" >&2
        return 1
    fi
    printf '%s\n' "$latest"
}

# True when $2 is strictly above $1.
is_newer() {
    [ "$1" != "$2" ] || return 1
    highest=$(printf '%s\n%s\n' "$1" "$2" | sort -t . -k 1,1n -k 2,2n -k 3,3n | tail -n 1)
    [ "$highest" = "$2" ]
}

check() {
    pinned=$(pinned_version)
    remote=${1:-$(upstream_url)}
    # Read-only: lists the tags of the remote repository, nothing is fetched.
    tags=$(git ls-remote --tags "$remote")
    latest=$(printf '%s\n' "$tags" | latest_release)
    outdated=false
    if is_newer "$pinned" "$latest"; then
        outdated=true
    fi
    printf 'pinned=%s\nlatest=%s\noutdated=%s\n' "$pinned" "$latest" "$outdated"
}

issue_body() {
    pinned=$1
    latest=$2
    cat <<EOF
MuPDF ${latest} est publié ; Lutrin PDF est épinglé sur MuPDF ${pinned}.
Cette issue est créée et tenue à jour chaque semaine par le workflow
\`.github/workflows/mupdf-version-watch.yml\` (point ouvert 14) ; elle est fermée
automatiquement une fois le tag épinglé à jour.

| | Tag |
|---|---|
| Épinglé | \`${pinned}\` |
| Dernier publié | \`${latest}\` |

Liens :
- [Notes de version de ${latest}](${UPSTREAM_WEB}/releases/tag/${latest})
- [Fichier CHANGES](${UPSTREAM_WEB}/blob/${latest}/CHANGES)
- [Différences entre ${pinned} et ${latest}](${UPSTREAM_WEB}/compare/${pinned}...${latest})

## Avant de mettre à jour

- **Licence** : MuPDF et plusieurs de ses bibliothèques (jbig2dec, extract) sont sous AGPL v3.
  Vérifier que les licences n'ont pas changé, y compris celles des sous-modules de
  \`libmupdf/thirdparty\` (\`docs/dependencies.md\`). Le code source de la version livrée doit rester
  publié (SPEC §7).
- Relire les notes de version : correctifs de sécurité, changements d'API Java, de format ou de
  compilation.

## Étapes

1. Branche \`build/mupdf-${latest}\`.
2. Sous-module : \`git -C third-party/mupdf/libmupdf fetch --tags\`, puis
   \`git -C third-party/mupdf/libmupdf checkout ${latest}\` (jamais un commit hors tag), puis
   \`git add third-party/mupdf/libmupdf\`. Relancer \`./scripts/init-mupdf.sh\` pour les
   sous-modules de \`thirdparty\`.
3. Version : \`mupdf = "${latest}"\` dans \`gradle/libs.versions.toml\`. La tâche
   \`verifyMupdfVersion\` (\`third-party/mupdf/build.gradle.kts\`) échoue si cette valeur et
   \`FZ_VERSION\` du sous-module diffèrent.
4. Si \`libmupdf/thirdparty\` a changé : \`docs/dependencies.md\` (versions et licences) et
   \`python scripts/generate-licenses-config.py\` (écran « À propos et licences »).
5. Documentation : \`docs/dependencies.md\` (version et commit), ADR 0007 si la compilation
   change, \`CHANGELOG.md\`.
6. \`./gradlew check --no-daemon\` : les tests JVM de \`core:pdf\` compilent la bibliothèque du
   poste (Linux) ; sous Windows, la CI les exécute.
7. **Tests instrumentés de \`core:pdf\`** à relancer sur appareil ou émulateur :
   \`./gradlew :core:pdf:connectedDebugAndroidTest\` (ou \`ciGroupDebugAndroidTest\` sur
   émulateurs gérés), puis \`:app:connectedDebugAndroidTest\`. Ils ouvrent tout le jeu de PDF
   de test (SPEC §9) : rendu, texte, recherche, mots de passe, écriture.
8. Si le moteur a changé le rendu ou la mémoire : refaire les benchmarks et le Baseline Profile
   (ADR 0012).

Rappel : Dependabot ne suit pas ce sous-module (\`.github/dependabot.yml\`), c'est ce workflow
qui prévient.
EOF
}

command=${1:-}
[ $# -gt 0 ] && shift
case "$command" in
    pinned) pinned_version "$@" ;;
    upstream-url) upstream_url "$@" ;;
    latest) latest_release ;;
    is-newer)
        [ $# -eq 2 ] || { echo "usage: $0 is-newer CURRENT CANDIDATE" >&2; exit 2; }
        is_newer "$1" "$2"
        ;;
    check) check "$@" ;;
    issue-body)
        [ $# -eq 2 ] || { echo "usage: $0 issue-body PINNED LATEST" >&2; exit 2; }
        issue_body "$1" "$2"
        ;;
    *)
        echo "usage: $0 {pinned|upstream-url|latest|is-newer|check|issue-body} ..." >&2
        exit 2
        ;;
esac
