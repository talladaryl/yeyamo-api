#!/usr/bin/env bash
#
# Verification de l'environnement de production — YeYamo
#
# A lancer sur le VPS, AVANT `docker compose up -d`. Sort en 1 des qu'un
# probleme est trouve, et nomme chaque probleme.
#
# Ce script ne LIT jamais une valeur a voix haute : il dit si une variable est
# posee, pas ce qu'elle contient. Les seules valeurs affichees sont celles qui
# ne sont pas des secrets (PAYMENTS_ENABLED, COMPOSE_PROFILES, une URL).
#
#   Usage :  ./scripts/check-production-env.sh [chemin-du-.env]
#   Defaut : le .env a la racine du depot.
#
set -uo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
env_file="${1:-$root/.env}"
required_file="$root/deploy/required-env.txt"
example_file="$root/.env.example"

red=''; green=''; yellow=''; bold=''; off=''
if [ -t 1 ]; then
  red=$'\033[31m'; green=$'\033[32m'; yellow=$'\033[33m'; bold=$'\033[1m'; off=$'\033[0m'
fi

errors=0
warnings=0

fail()  { printf '%s[MANQUE]%s %s\n' "$red" "$off" "$1"; errors=$((errors + 1)); }
warn()  { printf '%s[ALERTE]%s %s\n' "$yellow" "$off" "$1"; warnings=$((warnings + 1)); }
ok()    { printf '%s[OK]%s     %s\n' "$green" "$off" "$1"; }
title() { printf '\n%s== %s ==%s\n' "$bold" "$1" "$off"; }

# ---------------------------------------------------------------------------
# 0. Les fichiers dont ce script depend
# ---------------------------------------------------------------------------
for f in "$required_file" "$example_file"; do
  if [ ! -f "$f" ]; then
    printf '%s[ARRET]%s fichier introuvable : %s\n' "$red" "$off" "$f"
    exit 1
  fi
done

if [ ! -f "$env_file" ]; then
  printf '%s[ARRET]%s aucun fichier %s.\n' "$red" "$off" "$env_file"
  printf '        Copiez .env.example vers .env, puis renseignez les valeurs.\n'
  exit 1
fi

# ---------------------------------------------------------------------------
# 1. Lecture du .env, sans l'executer
#
# Pas de `source` : un .env est un fichier de donnees, pas un script. Le lire
# avec `source` executerait tout ce qu'il contient.
# ---------------------------------------------------------------------------
declare -A value_of=()
while IFS= read -r line || [ -n "$line" ]; do
  line="${line%$'\r'}"                       # fichier edite sous Windows
  case "$line" in ''|'#'*) continue ;; esac
  [[ "$line" != *=* ]] && continue
  name="${line%%=*}"
  name="${name#export }"
  name="$(printf '%s' "$name" | tr -d '[:space:]')"
  [[ ! "$name" =~ ^[A-Za-z_][A-Za-z_0-9]*$ ]] && continue
  raw="${line#*=}"
  raw="${raw#"${raw%%[![:space:]]*}"}"       # espaces en tete
  raw="${raw%"${raw##*[![:space:]]}"}"       # espaces en queue
  raw="${raw%\"}"; raw="${raw#\"}"
  raw="${raw%\'}"; raw="${raw#\'}"
  value_of["$name"]="$raw"
done < "$env_file"

printf '%sFichier verifie :%s %s (%d variables posees)\n' \
  "$bold" "$off" "$env_file" "${#value_of[@]}"

# ---------------------------------------------------------------------------
# 2. Chaque nom de deploy/required-env.txt est-il pose et non vide ?
# ---------------------------------------------------------------------------
title "Variables obligatoires (deploy/required-env.txt)"

required_names=()
while IFS= read -r line || [ -n "$line" ]; do
  line="${line%$'\r'}"
  case "$line" in ''|'#'*) continue ;; esac
  name="${line%%|*}"
  name="$(printf '%s' "$name" | tr -d '[:space:]')"
  [ -z "$name" ] && continue
  required_names+=("$name")
done < "$required_file"

missing_count=0
for name in "${required_names[@]}"; do
  if [ -z "${value_of[$name]-}" ]; then
    reason="$(grep -E "^[[:space:]]*$name[[:space:]]*\|" "$required_file" | head -1 | sed 's/^[^|]*|[[:space:]]*//')"
    if [ -n "$reason" ]; then fail "$name — $reason"; else fail "$name"; fi
    missing_count=$((missing_count + 1))
  fi
done
[ "$missing_count" -eq 0 ] && ok "les ${#required_names[@]} variables obligatoires sont posees"

# ---------------------------------------------------------------------------
# 3. Chaque nom obligatoire figure-t-il dans .env.example ?
#
# Une variable absente du modele est une variable qu'on ne peut pas penser a
# renseigner. Ce controle garde le modele honnete.
# ---------------------------------------------------------------------------
title "Le modele .env.example nomme-t-il tout ce qui est obligatoire ?"

absent_from_example=0
for name in "${required_names[@]}"; do
  if ! grep -qE "^[[:space:]]*#?[[:space:]]*$name=" "$example_file"; then
    fail "$name est obligatoire mais absent de .env.example"
    absent_from_example=$((absent_from_example + 1))
  fi
done
[ "$absent_from_example" -eq 0 ] && ok "les ${#required_names[@]} noms obligatoires figurent dans .env.example"

# ---------------------------------------------------------------------------
# 4. Les valeurs qui doivent valoir quelque chose de precis
# ---------------------------------------------------------------------------
title "Valeurs attendues"

# 4.1 Les paiements restent fermes en V1.
payments="${value_of[PAYMENTS_ENABLED]-}"
if [ "$payments" = "false" ]; then
  ok "PAYMENTS_ENABLED=false — la V1 ne prend aucun paiement"
elif [ -z "$payments" ]; then
  warn "PAYMENTS_ENABLED n'est pas posee ; le defaut du code est false, mais mieux vaut l'ecrire"
else
  fail "PAYMENTS_ENABLED=$payments — la V1 doit valoir false : l'agregateur n'est pas utilisable"
fi

# 4.2 Sans profils, aucun conteneur ne demarre en production.
profiles="${value_of[COMPOSE_PROFILES]-}"
if [ -z "$profiles" ]; then
  fail "COMPOSE_PROFILES est vide — docker-compose.production.yml donne un profil aux 41 services, donc AUCUN ne demarrerait. Jeu V1 : core,discovery,social,experience"
else
  ok "COMPOSE_PROFILES=$profiles"
  case ",$profiles," in
    *,experience,*) ;;
    *) fail "le profil 'experience' manque : il porte partner, event, ticket, booking, commerce ET admin-service. Sans lui, aucun partenaire ne peut etre approuve" ;;
  esac
  case ",$profiles," in
    *,core,*) ;;
    *) fail "le profil 'core' manque : il porte la passerelle, auth, postgres, redis et kafka" ;;
  esac
  case ",$profiles," in
    *,advanced,*) warn "le profil 'advanced' ajoute 12 services facultatifs et neo4j : +6 400 Mio, total 21,1 Gio sur 24 Go" ;;
  esac
fi

# 4.3 Le courrier electronique.
if [ "${value_of[MAIL_DELIVERY_ENABLED]-}" = "true" ]; then
  ok "MAIL_DELIVERY_ENABLED=true"
  for name in MAIL_HOST MAIL_USERNAME MAIL_PASSWORD EMAIL_FROM_ADDRESS; do
    [ -z "${value_of[$name]-}" ] && fail "$name est obligatoire quand MAIL_DELIVERY_ENABLED=true : auth-service refusera de demarrer"
  done
else
  fail "MAIL_DELIVERY_ENABLED n'est pas 'true' — aucun courriel ne part. La verification d'adresse et la reinitialisation de mot de passe ne fonctionneraient pas"
fi

# 4.4 L'amorcage de l'administrateur.
if [ "${value_of[YEYAMO_BOOTSTRAP_ADMIN_ENABLED]-}" = "true" ]; then
  warn "YEYAMO_BOOTSTRAP_ADMIN_ENABLED=true — a remettre a false et redeployer juste apres la creation du compte. Tant qu'il vaut true, CHAQUE demarrage ecrase le mot de passe du compte"
  [ -z "${value_of[YEYAMO_BOOTSTRAP_ADMIN_EMAIL]-}" ] && fail "YEYAMO_BOOTSTRAP_ADMIN_EMAIL est vide : auth-service refusera de demarrer"
  pw="${value_of[YEYAMO_BOOTSTRAP_ADMIN_PASSWORD]-}"
  if [ "${#pw}" -lt 12 ]; then
    fail "YEYAMO_BOOTSTRAP_ADMIN_PASSWORD fait moins de 12 caracteres : auth-service refusera de demarrer"
  else
    ok "YEYAMO_BOOTSTRAP_ADMIN_PASSWORD : longueur suffisante (valeur non affichee)"
  fi
else
  ok "YEYAMO_BOOTSTRAP_ADMIN_ENABLED n'est pas 'true' — normal, sauf au tout premier demarrage (voir deploy/ADMIN_BOOTSTRAP.md)"
fi

# 4.5 Les longueurs minimales des secrets.
check_length() {
  local name="$1" min="$2" what="$3"
  local v="${value_of[$name]-}"
  [ -z "$v" ] && return 0            # l'absence est deja signalee plus haut
  if [ "${#v}" -lt "$min" ]; then
    fail "$name fait ${#v} caracteres, il en faut au moins $min ($what)"
  else
    ok "$name : longueur suffisante (valeur non affichee)"
  fi
}
check_length JWT_SECRET 32 "signature des jetons"
check_length BOOKING_QR_SECRET 32 "HMAC-SHA256 des QR de reservation"
# R3 : culture-service et media-service refusent tous deux de demarrer en dessous
# de 32 octets. Mieux vaut le dire ici que de le decouvrir au demarrage.
check_length CULTURE_MEDIA_SERVICE_JWT_SECRET 32 "jeton de service culture <-> media"
check_length ADS_TOKEN_SECRET 32 "signature des jetons publicitaires"
check_length INTERNAL_SERVICE_TOKEN 24 "appels entre services"
check_length POSTGRES_PASSWORD 16 "acces aux 25 bases"
check_length CONFIG_SERVER_PASSWORD 16 "acces au Config Server"
check_length EUREKA_PASSWORD 16 "acces au registre"

# 4.6 Rien ne doit pointer vers la machine locale ni vers http://.
title "Adresses"
for name in CORS_ALLOWED_ORIGINS CONFIG_GIT_URI R2_PUBLIC_BASE_URL; do
  v="${value_of[$name]-}"
  [ -z "$v" ] && continue
  case "$v" in
    *localhost*|*127.0.0.1*|*0.0.0.0*)
      fail "$name contient une adresse locale ($v) : depuis un conteneur, elle ne mene a rien" ;;
    *) ok "$name=$v" ;;
  esac
done

cors="${value_of[CORS_ALLOWED_ORIGINS]-}"
if [ -n "$cors" ]; then
  case "$cors" in
    *'*'*) fail "CORS_ALLOWED_ORIGINS contient '*' : n'importe quel site pourrait appeler l'API avec les temoins de session de vos utilisateurs" ;;
    http://*) warn "CORS_ALLOWED_ORIGINS est en http:// et non https://" ;;
  esac
fi

# 4.7 Les deux seaux R2 ne doivent pas etre le meme.
pub="${value_of[R2_PUBLIC_BUCKET_NAME]-}"
prv="${value_of[R2_PRIVATE_BUCKET_NAME]-}"
if [ -n "$pub" ] && [ "$pub" = "$prv" ]; then
  fail "R2_PUBLIC_BUCKET_NAME et R2_PRIVATE_BUCKET_NAME sont le MEME seau : les pieces d'identite des partenaires seraient servies publiquement"
elif [ -n "$pub" ] && [ -n "$prv" ]; then
  ok "les deux seaux R2 sont distincts"
fi

# 4.8 Les valeurs laissees a CHANGE_ME.
title "Valeurs de remplissage oubliees"
placeholders=0
for name in "${!value_of[@]}"; do
  case "${value_of[$name]}" in
    CHANGE_ME*|changeme*|TODO*|xxx|XXX|secret|password|motdepasse)
      fail "$name porte encore une valeur de remplissage"
      placeholders=$((placeholders + 1)) ;;
  esac
done
[ "$placeholders" -eq 0 ] && ok "aucune valeur de remplissage detectee"

# ---------------------------------------------------------------------------
# 5. Verdict
# ---------------------------------------------------------------------------
printf '\n%s== Verdict ==%s\n' "$bold" "$off"
if [ "$errors" -gt 0 ]; then
  printf '%s%d probleme(s) bloquant(s)%s' "$red" "$errors" "$off"
  [ "$warnings" -gt 0 ] && printf ', %d alerte(s)' "$warnings"
  printf '.\nNe lancez pas le deploiement avant de les avoir corriges.\n'
  exit 1
fi
if [ "$warnings" -gt 0 ]; then
  printf '%sAucun probleme bloquant, %d alerte(s) a lire.%s\n' "$yellow" "$warnings" "$off"
else
  printf '%sEnvironnement complet.%s\n' "$green" "$off"
fi
exit 0
