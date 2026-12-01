#!/usr/bin/env bash
#
# Test de fumee — YeYamo, apres deploiement
#
# A lancer SUR LE VPS, juste apres `docker compose up -d`, avant d'annoncer que le
# deploiement est fait.
#
# Ce script est en LECTURE SEULE, sans exception :
#   - HTTP : `GET` uniquement ;
#   - SQL  : `SELECT` uniquement ;
#   - Kafka : `rpk group describe`, qui ne consomme rien et ne deplace aucun decalage.
# Il ne cree aucun compte, n'envoie aucun courriel, n'appelle aucun agregateur de
# paiement, et ne redemarre rien.
#
#   Usage :
#     ./scripts/smoke-test.sh                       # via la pile locale (docker compose)
#     ./scripts/smoke-test.sh https://api.yeyamo.com https://yeyamo.com
#
#   Arguments :
#     $1  URL publique de l'API       (defaut : http://localhost:8083)
#     $2  URL publique du site        (defaut : vide -> les pages web sont sautees)
#
set -uo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
api="${1:-http://localhost:8083}"
api="${api%/}"
site="${2:-}"
site="${site%/}"

red=''; green=''; yellow=''; bold=''; off=''
if [ -t 1 ]; then
  red=$'\033[31m'; green=$'\033[32m'; yellow=$'\033[33m'; bold=$'\033[1m'; off=$'\033[0m'
fi

failures=0
warnings=0
checks=0

ok()    { printf '%s  OK  %s %s\n' "$green" "$off" "$1"; checks=$((checks + 1)); }
bad()   { printf '%sECHEC %s %s\n' "$red" "$off" "$1"; failures=$((failures + 1)); checks=$((checks + 1)); }
warn()  { printf '%sALERTE%s %s\n' "$yellow" "$off" "$1"; warnings=$((warnings + 1)); checks=$((checks + 1)); }
title() { printf '\n%s== %s ==%s\n' "$bold" "$1" "$off"; }

compose() {
  docker compose -f "$root/docker-compose.yml" -f "$root/docker-compose.production.yml" "$@"
}

# `curl -o /dev/null -w %{http_code}`, en GET, sans suivre les redirections : un 302
# vers /admin/login est une information, pas quelque chose a avaler.
status_of() {
  curl -sS -o /dev/null -w '%{http_code}' --max-time 15 --get "$1" 2>/dev/null || echo "000"
}

# Un code attendu parmi plusieurs, separes par des espaces.
expect_status() {
  local url="$1" label="$2"; shift 2
  local wanted=("$@")
  local got; got="$(status_of "$url")"
  for w in "${wanted[@]}"; do
    if [ "$got" = "$w" ]; then ok "$label — $got"; return 0; fi
  done
  if [ "$got" = "000" ]; then
    bad "$label — aucune reponse (delai depasse, ou service injoignable)"
  else
    bad "$label — recu $got, attendu ${wanted[*]}"
  fi
  return 1
}

printf '%sAPI  :%s %s\n' "$bold" "$off" "$api"
if [ -n "$site" ]; then printf '%sSite :%s %s\n' "$bold" "$off" "$site"; fi

# ---------------------------------------------------------------------------
# 1. Les conteneurs
# ---------------------------------------------------------------------------
title "1. Conteneurs"

if ! docker info >/dev/null 2>&1; then
  bad "le moteur Docker ne repond pas : rien d'autre ne peut etre verifie"
  printf '\n%sECHEC immediat.%s\n' "$red" "$off"
  exit 1
fi

running="$(compose ps --status running --format '{{.Service}}' 2>/dev/null | sort -u)"
running_count="$(printf '%s\n' "$running" | grep -c . || true)"
if [ "$running_count" -eq 0 ]; then
  bad "aucun conteneur ne tourne. COMPOSE_PROFILES est-elle posee ? En production, les 41 services ont un profil : sans elle, aucun ne demarre"
else
  ok "$running_count conteneurs en marche"
fi

# Les services dont l'absence arrete tout le reste.
for svc in postgres redis kafka config-server registry-service api-gateway auth-service; do
  if printf '%s\n' "$running" | grep -qx "$svc"; then
    ok "$svc est en marche"
  else
    bad "$svc n'est PAS en marche"
  fi
done

# admin-service : sans lui, aucun partenaire ne peut etre approuve. C'est la raison
# pour laquelle il a rejoint le profil `experience`.
if printf '%s\n' "$running" | grep -qx "admin-service"; then
  ok "admin-service est en marche (la validation des partenaires est possible)"
else
  bad "admin-service n'est pas en marche : AUCUN partenaire ne pourra etre approuve. Le profil 'experience' est-il actif ?"
fi

unhealthy="$(compose ps --format '{{.Service}} {{.Health}}' 2>/dev/null | awk '$2 == "unhealthy" { print $1 }')"
if [ -n "$unhealthy" ]; then
  while IFS= read -r svc; do
    [ -z "$svc" ] && continue
    bad "$svc est declare unhealthy — journaux : docker compose logs --tail=80 $svc"
  done <<< "$unhealthy"
else
  ok "aucun conteneur declare unhealthy"
fi

# ---------------------------------------------------------------------------
# 2. La passerelle
# ---------------------------------------------------------------------------
title "2. Passerelle"

expect_status "$api/actuator/health" "sonde de vivacite publique" 200

# R2 lot A : la breche fermee. Un anonyme ne doit plus lire Actuator au-dela de health.
for path in /actuator/metrics /actuator/prometheus /actuator/env; do
  got="$(status_of "$api$path")"
  case "$got" in
    401|403|404) ok "$path ferme a l'anonyme — $got" ;;
    200)         bad "$path repond 200 a un ANONYME : la correction de securite du lot A n'est pas deployee" ;;
    *)           warn "$path repond $got (ni 200 ni un refus clair)" ;;
  esac
done

# La documentation de l'API ne doit pas etre publique.
for path in /v3/api-docs /swagger-ui.html /docs/auth/v3/api-docs; do
  got="$(status_of "$api$path")"
  case "$got" in
    200) bad "$path est PUBLIC : toute la surface de l'API est exposee" ;;
    *)   ok "$path non public — $got" ;;
  esac
done

# Les routes internes ne doivent jamais aboutir par la passerelle.
got="$(status_of "$api/internal/partners/by-owner/owner-inexistant")"
if [ "$got" = "200" ]; then
  bad "/internal/** repond 200 par la passerelle : double barriere percee"
else
  ok "/internal/** n'aboutit pas — $got"
fi

# ---------------------------------------------------------------------------
# 3. Le routage vers chaque service du parcours V1
#
# Un 401 ou un 403 est un SUCCES : il prouve que la passerelle a trouve le service en
# aval et que celui-ci a repondu. Un 503 ou un 504 signifie que le service manque au
# registre, ce qui est exactement ce qu'on cherche.
# ---------------------------------------------------------------------------
title "3. Routage"

route_check() {
  local path="$1" label="$2"
  local got; got="$(status_of "$api$path")"
  case "$got" in
    200|204|400|401|403|404|405|422) ok "$label — $got (le service a repondu)" ;;
    502|503|504) bad "$label — $got : la passerelle ne trouve pas le service en aval (registre Eureka ?)" ;;
    000) bad "$label — aucune reponse" ;;
    *) warn "$label — $got" ;;
  esac
}

route_check /api/v1/auth/me                      "auth-service"
route_check /api/v1/users/me                     "user-service"
route_check /api/v1/partners/me                  "partner-service"
route_check /api/v1/admin/validations/partners   "admin-service (validation des partenaires)"
route_check /api/v1/events                       "event-service"
route_check /api/v1/places                       "place-service"
route_check /api/v1/bookings                     "booking-service"
route_check /api/v1/tickets                      "ticket-service"
route_check /api/v1/media/assets                 "media-service"
route_check /api/v1/notifications                "notification-service"
route_check /api/v1/countries                    "country-config-service"

# ---------------------------------------------------------------------------
# 4. Les migrations, base par base
#
# SELECT uniquement. La liste des bases est extraite de la configuration resolue :
# une liste figee se perimerait au premier service ajoute.
# ---------------------------------------------------------------------------
title "4. Migrations (flyway_schema_history)"

databases="$(compose config 2>/dev/null \
  | grep -oE 'jdbc:postgresql://postgres:5432/[a-z0-9_]+' \
  | sed 's#.*/##' | sort -u)"

if [ -z "$databases" ]; then
  warn "aucune base trouvee dans la configuration resolue — controle saute"
else
  pg_user="${POSTGRES_USER:-postgres}"
  while IFS= read -r db; do
    [ -z "$db" ] && continue
    out="$(compose exec -T postgres psql -U "$pg_user" -d "$db" -tAF'|' -c \
      "SELECT count(*), count(*) FILTER (WHERE success = false) FROM flyway_schema_history;" \
      2>/dev/null | tr -d '[:space:]')"
    if [ -z "$out" ]; then
      bad "$db — flyway_schema_history illisible (la base existe-t-elle ? les migrations ont-elles tourne ?)"
      continue
    fi
    total="${out%%|*}"; failed="${out##*|}"
    if [ "${failed:-1}" != "0" ]; then
      # Nommer la migration : « une migration a echoue » sans dire laquelle ne sert a rien.
      which="$(compose exec -T postgres psql -U "$pg_user" -d "$db" -tAF' ' -c \
        "SELECT version, description FROM flyway_schema_history WHERE success = false ORDER BY installed_rank;" \
        2>/dev/null | tr '\n' ';')"
      bad "$db — $failed migration(s) en echec : $which"
    else
      ok "$db — $total migrations, 0 echec"
    fi
  done <<< "$databases"
fi

# ---------------------------------------------------------------------------
# 5. Les huit groupes de consommateurs
#
# La decision d'approbation repond 200 des qu'admin-service a emis son evenement.
# L'application effective traverse ces huit consommateurs. Si l'un n'a aucun membre
# actif, la validation s'arrete EN SILENCE : la console a deja annonce le succes.
# C'est R2-023, et c'est le risque principal de ce parcours en production.
# ---------------------------------------------------------------------------
title "5. Groupes de consommateurs Kafka"

groups="partner-service auth-service event-service-partner-status ticket-service-partner-status booking-service-partner-status catalog-service-partner-status commerce-service-partner-status notification-service-admin"

for group in $groups; do
  described="$(compose exec -T kafka rpk group describe "$group" --brokers kafka:9092 2>/dev/null)"
  if [ -z "$described" ]; then
    bad "$group — groupe inconnu de Redpanda : le service consommateur n'a jamais demarre"
    continue
  fi
  # Un membre actif porte un identifiant de client ; un groupe vide n'en a aucun.
  members="$(printf '%s\n' "$described" | grep -cE '^[a-z0-9_.-]+[[:space:]]+[0-9]+[[:space:]]' || true)"
  state="$(printf '%s\n' "$described" | awk '/^STATE/ { print $2 }' | head -1)"
  if [ "${members:-0}" -eq 0 ]; then
    bad "$group — aucun membre actif (etat : ${state:-inconnu}). La validation d'un partenaire s'arreterait en silence"
  else
    ok "$group — ${members} partition(s) suivie(s), etat ${state:-?}"
  fi
done

# ---------------------------------------------------------------------------
# 6. Les sujets Kafka
# ---------------------------------------------------------------------------
title "6. Sujets Kafka"

topics="$(compose exec -T kafka rpk topic list --brokers kafka:9092 2>/dev/null | awk 'NR > 1 { print $1 }' | sort -u)"
topic_count="$(printf '%s\n' "$topics" | grep -c . || true)"
if [ "${topic_count:-0}" -lt 30 ]; then
  bad "seulement ${topic_count:-0} sujets : kafka-init a-t-il abouti ? (35 attendus)"
else
  ok "$topic_count sujets presents"
fi
for t in partner-events admin.events booking.events ticket.events user-events; do
  if printf '%s\n' "$topics" | grep -qx "$t"; then
    ok "sujet $t present"
  else
    bad "sujet $t ABSENT : la chaine qui en depend ne fonctionnera pas"
  fi
done

# ---------------------------------------------------------------------------
# 7. Les pages publiques (seulement si l'URL du site est donnee)
# ---------------------------------------------------------------------------
if [ -n "$site" ]; then
  title "7. Pages publiques"
  expect_status "$site/"                 "page d'accueil" 200
  # Les DEUX pages exigees par Google Play. L'absence de l'une ou de l'autre est un
  # motif de rejet : la politique de confidentialite depuis toujours, la page de
  # suppression de compte depuis 2023.
  expect_status "$site/confidentialite"  "politique de confidentialite (exigee par Google Play)" 200
  expect_status "$site/suppression-compte" "suppression de compte (exigee par Google Play)" 200
  # Version anglaise : les examinateurs de Google ne lisent pas forcement le francais.
  expect_status "$site/confidentialite?lang=en"   "politique de confidentialite, version anglaise" 200
  expect_status "$site/suppression-compte?lang=en" "suppression de compte, version anglaise" 200
  expect_status "$site/admin/login"      "page de connexion de la console" 200
else
  title "7. Pages publiques"
  warn "URL du site non fournie — controle saute. Relancez avec : $0 \"$api\" https://yeyamo.com"
fi

# ---------------------------------------------------------------------------
# 8. Verdict
# ---------------------------------------------------------------------------
printf '\n%s== Verdict ==%s\n' "$bold" "$off"
printf '%d controles.\n' "$checks"
if [ "$failures" -gt 0 ]; then
  printf '%s%d echec(s)%s' "$red" "$failures" "$off"
  [ "$warnings" -gt 0 ] && printf ', %d alerte(s)' "$warnings"
  printf '.\nN annoncez pas le deploiement comme reussi.\n'
  exit 1
fi
if [ "$warnings" -gt 0 ]; then
  printf '%sAucun echec, %d alerte(s) a lire.%s\n' "$yellow" "$warnings" "$off"
else
  printf '%sTout repond.%s\n' "$green" "$off"
fi
exit 0
