#!/usr/bin/env bash
#
# C4 T4 - Controle de l'affichage des medias apres un deploiement.
#
# Pour chaque identifiant de media, teste /content et /thumbnail :
#   - le code HTTP de l'API et l'adresse vers laquelle elle redirige ;
#   - puis le code et le type de contenu de cette adresse finale.
#
# Pourquoi ce script existe : pendant plusieurs jours, l'API repondait 302 --
# donc "tout va bien" pour un controle naif -- vers une adresse R2 qui rendait
# 400 application/xml. Aucune image ne s'affichait, et rien ne le disait. Un
# controle qui ne suit pas la redirection ne voit pas ce defaut.
#
# GET uniquement. Aucun secret : les routes de lecture des medias sont publiques
# (permitAll a la Gateway et dans media-service), donc aucun jeton n'est requis.
# N'utilisez ce script QUE sur des medias publics : une piece d'identite est
# servie par adresse signee et n'a pas a passer ici.
#
# Usage :
#   scripts/check-media.sh <id> [<id> ...]
#   API_BASE_URL=https://yeyamo.com scripts/check-media.sh <id>
#
# Code de sortie : 0 si tout est OK, 1 des qu'une ligne est en ECHEC.

set -uo pipefail

API_BASE_URL="${API_BASE_URL:-https://yeyamo.com}"
API_BASE_URL="${API_BASE_URL%/}"

# L'hote de l'API S3 privee de R2. Une redirection vers lui est un ECHEC : c'est
# exactement la panne de decembre, et elle ne se voit pas autrement.
PRIVATE_S3_HOST="r2.cloudflarestorage.com"

CURL_COMMON=(--silent --show-error --max-time 20 --get)

failures=0

usage() {
  cat >&2 <<'USAGE'
Usage : scripts/check-media.sh <identifiant-media> [<identifiant-media> ...]

  API_BASE_URL   adresse de l'API (defaut : https://yeyamo.com)

Exemple :
  scripts/check-media.sh 3f1b... 9a2c...
USAGE
}

if [ "$#" -eq 0 ]; then
  usage
  exit 2
fi

if ! command -v curl >/dev/null 2>&1; then
  echo "curl est introuvable : ce script en a besoin." >&2
  exit 2
fi

# Rend "<code> <type-de-contenu> <adresse-de-redirection>" pour une adresse,
# SANS suivre la redirection : c'est elle qu'on veut inspecter.
probe() {
  local url="$1"
  curl "${CURL_COMMON[@]}" \
       --output /dev/null \
       --write-out '%{http_code} %{content_type} %{redirect_url}' \
       "$url" 2>/dev/null || echo "000 - -"
}

report() {
  local verdict="$1" label="$2" detail="$3"
  printf '%-7s %-46s %s\n' "$verdict" "$label" "$detail"
  [ "$verdict" = "ECHEC" ] && failures=$((failures + 1))
  return 0
}

# Un media et une de ses deux routes.
check_one() {
  local id="$1" route="$2"
  local label="${id:0:8}… /${route}"
  local url="${API_BASE_URL}/api/v1/media/${id}/${route}"

  local first code type redirect
  first="$(probe "$url")"
  code="$(printf '%s' "$first" | awk '{print $1}')"
  type="$(printf '%s' "$first" | awk '{print $2}')"
  redirect="$(printf '%s' "$first" | awk '{print $3}')"

  case "$code" in
    000)
      report "ECHEC" "$label" "injoignable (reseau, DNS ou delai depasse)"
      return
      ;;
    404)
      # Une miniature pas encore fabriquee est une reponse legitime : elle le dit.
      if [ "$route" = "thumbnail" ]; then
        report "OK" "$label" "404 : miniature pas encore prete (THUMBNAIL_NOT_READY)"
      else
        report "ECHEC" "$label" "404 : le media n'existe pas"
      fi
      return
      ;;
    200)
      report "OK" "$label" "200 ${type} (servi par l'API, sans redirection)"
      return
      ;;
    30[1237])
      : # on continue : c'est le cas normal, la redirection est inspectee plus bas
      ;;
    *)
      report "ECHEC" "$label" "${code} ${type} (attendu 200, 302 ou 404)"
      return
      ;;
  esac

  if [ -z "$redirect" ] || [ "$redirect" = "-" ]; then
    report "ECHEC" "$label" "${code} sans en-tete Location"
    return
  fi

  # Le defaut de decembre : une redirection vers l'API S3 privee.
  case "$redirect" in
    *"$PRIVATE_S3_HOST"*)
      report "ECHEC" "$label" "redirige vers l'API S3 PRIVEE (${PRIVATE_S3_HOST}) : aucune image ne s'affichera"
      return
      ;;
  esac

  local second final_code final_type
  second="$(probe "$redirect")"
  final_code="$(printf '%s' "$second" | awk '{print $1}')"
  final_type="$(printf '%s' "$second" | awk '{print $2}')"

  local host="${redirect#*://}"
  host="${host%%/*}"

  if [ "$final_code" != "200" ]; then
    report "ECHEC" "$label" "${code} -> ${host} rend ${final_code} ${final_type}"
    return
  fi

  case "$final_type" in
    image/*|video/*|audio/*)
      report "OK" "$label" "${code} -> ${host} 200 ${final_type}"
      ;;
    *)
      # 200 application/xml : c'est la forme exacte que prend une erreur R2.
      report "ECHEC" "$label" "${code} -> ${host} 200 mais ${final_type} n'est pas un media"
      ;;
  esac
}

echo "API : ${API_BASE_URL}"
printf '%-7s %-46s %s\n' "ETAT" "MEDIA / ROUTE" "DETAIL"

for id in "$@"; do
  check_one "$id" "content"
  check_one "$id" "thumbnail"
done

echo
if [ "$failures" -eq 0 ]; then
  echo "Tout est OK."
  exit 0
fi
echo "${failures} ligne(s) en ECHEC."
exit 1
