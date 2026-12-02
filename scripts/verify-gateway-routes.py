#!/usr/bin/env python3
"""Verifie le routage de la Gateway, hors ligne, sans reseau.

POURQUOI CE SCRIPT EXISTE
=========================
La Gateway est en Spring Cloud Gateway **Server MVC**, et cette variante
**ignore la propriete `order`** des routes : la PREMIERE route declaree -- celle
dont l'index entre crochets est le plus petit -- dont un predicat `Path=`
correspond, gagne.

Consequence observee en production le 2 decembre 2026 : la route generale
`/api/v1/admin/**` vers admin-service etait declaree a l'index 4, donc avant
toutes les routes admin specifiques. Elle captait `/api/v1/admin/platform-users`
(auth-service), `/api/v1/admin/partners` (partner-service),
`/api/v1/admin/notifications/**` (notification-service) et dix autres familles,
qui repondaient 404 -- des routes qui existent pourtant dans le code.

Un fichier de 74 routes ne se relit pas a l'oeil. Ce script le relit pour vous.

CE QU'IL VERIFIE
================
1. La structure : index contigus de 0 a N-1, aucun index duplique, aucune
   propriete orpheline, chaque route avec son `id`, son `uri` et un `Path=`.
2. Le routage : pour chaque chemin de la liste de tests, la route gagnante sous la
   regle « premier index gagnant », comparee au service attendu.

Sortie 0 si tout concorde, 1 sinon.

    python3 scripts/verify-gateway-routes.py
    python3 scripts/verify-gateway-routes.py --verbose
    python3 scripts/verify-gateway-routes.py chemin/vers/api-gateway.properties

Bibliotheque standard uniquement. Aucun appel reseau, aucun conteneur.
"""
from __future__ import annotations

import collections
import os
import re
import sys

PREFIX = 'spring.cloud.gateway.server.webmvc.routes'
LINE = re.compile(re.escape(PREFIX) + r'\[(\d+)\]\.(.+?)=(.*)$')
DEFAULT = os.path.join('cloud-conf-yeyamo', 'api-gateway.properties')
FAKE = '00000000-0000-0000-0000-000000000000'


# --------------------------------------------------------------------- lecture

def load(path):
    """Renvoie (routes triees par index, erreurs de structure)."""
    props = collections.defaultdict(dict)
    dupes, orphans = [], []
    seen = set()
    with open(path, encoding='utf-8') as handle:
        for n, raw in enumerate(handle, 1):
            line = raw.strip()
            if not line or line.startswith('#'):
                continue
            if not line.startswith(PREFIX + '['):
                continue
            m = LINE.match(line)
            if not m:
                orphans.append((n, line))
                continue
            idx, key, value = int(m.group(1)), m.group(2), m.group(3)
            if (idx, key) in seen:
                dupes.append((n, idx, key))
            seen.add((idx, key))
            props[idx][key] = value

    errors = []
    for n, line in orphans:
        errors.append(f'ligne {n} : propriete de route non analysable -- {line[:70]}')
    for n, idx, key in dupes:
        errors.append(f'ligne {n} : routes[{idx}].{key} est declaree deux fois')

    indexes = sorted(props)
    if indexes:
        expected = list(range(len(indexes)))
        if indexes != expected:
            manquants = [i for i in expected if i not in props]
            hors = [i for i in indexes if i >= len(indexes)]
            if manquants:
                errors.append(f'index manquants : {manquants}')
            if hors:
                errors.append(f'index hors de 0..{len(indexes) - 1} : {hors}')

    routes = []
    for i in indexes:
        r = props[i]
        paths, methods = [], []
        for key in sorted(r):
            if not key.startswith('predicates['):
                continue
            value = r[key]
            if value.startswith('Path='):
                paths += [p for p in value[len('Path='):].split(',') if p]
            elif value.startswith('Method='):
                methods += [v.strip().upper() for v in value[len('Method='):].split(',') if v.strip()]
        for needed in ('id', 'uri'):
            if needed not in r:
                errors.append(f'routes[{i}] : propriete `{needed}` absente')
        if not paths:
            errors.append(f'routes[{i}] ({r.get("id", "?")}) : aucun predicat Path=')
        routes.append({'index': i, 'id': r.get('id', '?'), 'uri': r.get('uri', '?'),
                       'paths': paths, 'methods': methods, 'order': r.get('order')})
    return routes, errors


# ------------------------------------------------------------------- AntPath

_CACHE = {}


def to_regex(pattern):
    """`*` = dans un segment, `**` = zero ou plusieurs segments.

    `/foo/**` matche `/foo` : c'est ce comportement de Spring qui fait que
    `/api/v1/admin/**` capte aussi `/api/v1/admin` tout court.
    """
    body = ''
    for seg in (s for s in pattern.split('/') if s != ''):
        if seg == '**':
            body += '(?:/[^/]+)*'
        else:
            rx = ''
            for ch in seg:
                if ch == '*':
                    rx += '[^/]*'
                elif ch == '?':
                    rx += '[^/]'
                else:
                    rx += re.escape(ch)
            body += '/' + rx
    return re.compile('^' + (body or '/') + '/?$')


def matches(pattern, path):
    if pattern not in _CACHE:
        _CACHE[pattern] = to_regex(pattern)
    return _CACHE[pattern].match(path) is not None


def winner(routes, path, method='GET'):
    """La premiere route declaree dont un `Path=` correspond."""
    for r in routes:
        if r['methods'] and method.upper() not in r['methods']:
            continue
        for p in r['paths']:
            if matches(p, path):
                return r
    return None


def service_of(route):
    return route['uri'].replace('lb://', '') if route else None


# --------------------------------------------------------------------- tests
#
# Les quatorze premiers viennent de la mission : ce sont les 404 constates en
# production, plus les arbitrages a ne pas casser.
MANDATORY = [
    ('/api/v1/admin/platform-users', 'auth-service'),
    ('/api/v1/admin/partners', 'partner-service'),
    ('/api/v1/admin/notifications/unread-count', 'notification-service'),
    ('/api/v1/admin/validations/partners', 'admin-service'),
    ('/api/v1/admin/place-suggestions', 'place-service'),
    ('/api/v1/admin/artwork-materials', 'catalog-service'),
    ('/api/v1/admin/reviews', 'interaction-service'),
    ('/api/v1/admin/search', 'discovery-service'),
    ('/api/v1/admin/campaigns', 'campaign-service'),
    ('/api/v1/admin/support', 'support-service'),
    ('/api/v1/admin/culture/x', 'culture-service'),
    ('/api/v1/admin/countries', 'country-config-service'),
    (f'/api/v1/admin/events/{FAKE}/tickets', 'ticket-service'),
    (f'/api/v1/places/{FAKE}/events', 'event-service'),
]

# Les endpoints mal routes trouves par l'inventaire des controleurs, un par
# famille. Ils couvrent les quatre deplacements et les trois ajouts de chemin.
FROM_INVENTORY = [
    ('/api/v1/admin/newsletters', 'notification-service'),
    ('/api/v1/admin/comments', 'interaction-service'),
    ('/api/v1/admin/culture-graph/rebuild', 'graph-service'),
    ('/api/v1/admin/gamification/xp-ledger', 'gamification-service'),
    ('/api/v1/admin/artisans', 'partner-service'),
    ('/api/v1/admin/artwork-techniques', 'catalog-service'),
    (f'/api/v1/admin/place-suggestions/{FAKE}/approve', 'place-service'),
    (f'/api/v1/admin/events/{FAKE}/participants', 'ticket-service'),
    (f'/api/v1/admin/events/{FAKE}/ticketing-stats', 'ticket-service'),
    (f'/api/v1/partners/{FAKE}/tickets/staff', 'ticket-service'),
    (f'/api/v1/partners/{FAKE}/tickets/types/{FAKE}', 'ticket-service'),
    (f'/api/v1/cities/{FAKE}/localities', 'country-config-service'),
    (f'/api/v1/cities/{FAKE}/localities/paged', 'country-config-service'),
    ('/api/v1/public/search', 'discovery-service'),
    ('/api/v1/offers', 'booking-service'),
    (f'/api/v1/offers/{FAKE}', 'booking-service'),
    # Ce qui ne doit PAS bouger : la route generale reste le filet de securite
    # d'admin-service pour ses propres familles.
    ('/api/v1/admin/audit-logs', 'admin-service'),
    ('/api/v1/admin/moderation-actions', 'admin-service'),
    ('/api/v1/admin/reports', 'admin-service'),
    ('/api/v1/admin/validations/places', 'admin-service'),
    ('/api/v1/admin/users', 'admin-service'),
    ('/api/v1/admin/feature-flags', 'admin-service'),
    # Et les familles que l'index 4 ne masquait pas, a ne pas casser.
    ('/api/v1/admin/events', 'event-service'),
    ('/api/v1/admin/places', 'place-service'),
    ('/api/v1/catalog/regions', 'catalog-service'),
    (f'/api/v1/catalog/assets/{FAKE}', 'catalog-service'),
    ('/api/v1/auth/login', 'auth-service'),
    ('/api/v1/media', 'media-service'),
]

# Tous les chemins appeles par yeyamo-admin qui ont un controleur dans yeyamo-api
# (Partie 2 bis). Releves en lecture seule, segments dynamiques remplaces par un
# identifiant fictif. Genere, puis fige ici.
FROM_ADMIN_CONSOLE = [
    ('/api/v1/admin/audit-logs', 'admin-service'),
    ('/api/v1/admin/campaigns/00000000-0000-0000-0000-000000000000', 'campaign-service'),
    ('/api/v1/admin/campaigns/00000000-0000-0000-0000-000000000000/approve', 'campaign-service'),
    ('/api/v1/admin/campaigns/00000000-0000-0000-0000-000000000000/reject', 'campaign-service'),
    ('/api/v1/admin/events', 'event-service'),
    ('/api/v1/admin/events/00000000-0000-0000-0000-000000000000', 'event-service'),
    ('/api/v1/admin/events/00000000-0000-0000-0000-000000000000/participants', 'ticket-service'),
    ('/api/v1/admin/events/00000000-0000-0000-0000-000000000000/status', 'event-service'),
    ('/api/v1/admin/moderation-actions', 'admin-service'),
    ('/api/v1/admin/newsletters', 'notification-service'),
    ('/api/v1/admin/newsletters/00000000-0000-0000-0000-000000000000', 'notification-service'),
    ('/api/v1/admin/newsletters/00000000-0000-0000-0000-000000000000/cancel', 'notification-service'),
    ('/api/v1/admin/newsletters/00000000-0000-0000-0000-000000000000/pause', 'notification-service'),
    ('/api/v1/admin/newsletters/00000000-0000-0000-0000-000000000000/schedule', 'notification-service'),
    ('/api/v1/admin/newsletters/00000000-0000-0000-0000-000000000000/send', 'notification-service'),
    ('/api/v1/admin/newsletters/00000000-0000-0000-0000-000000000000/stats', 'notification-service'),
    ('/api/v1/admin/notifications', 'notification-service'),
    ('/api/v1/admin/notifications/00000000-0000-0000-0000-000000000000/read', 'notification-service'),
    ('/api/v1/admin/notifications/00000000-0000-0000-0000-000000000000/unread', 'notification-service'),
    ('/api/v1/admin/notifications/read-all', 'notification-service'),
    ('/api/v1/admin/notifications/unread-count', 'notification-service'),
    ('/api/v1/admin/partners', 'partner-service'),
    ('/api/v1/admin/partners/00000000-0000-0000-0000-000000000000', 'partner-service'),
    ('/api/v1/admin/partners/00000000-0000-0000-0000-000000000000/establishments', 'partner-service'),
    ('/api/v1/admin/partners/00000000-0000-0000-0000-000000000000/kyc', 'partner-service'),
    ('/api/v1/admin/partners/00000000-0000-0000-0000-000000000000/validation-history', 'partner-service'),
    ('/api/v1/admin/places', 'place-service'),
    ('/api/v1/admin/places/00000000-0000-0000-0000-000000000000', 'place-service'),
    ('/api/v1/admin/platform-users', 'auth-service'),
    ('/api/v1/admin/platform-users/00000000-0000-0000-0000-000000000000', 'auth-service'),
    ('/api/v1/admin/platform-users/00000000-0000-0000-0000-000000000000/roles', 'auth-service'),
    ('/api/v1/admin/platform-users/00000000-0000-0000-0000-000000000000/sessions', 'auth-service'),
    ('/api/v1/admin/platform-users/00000000-0000-0000-0000-000000000000/sessions/revoke', 'auth-service'),
    ('/api/v1/admin/platform-users/00000000-0000-0000-0000-000000000000/status', 'auth-service'),
    ('/api/v1/admin/platform-users/export', 'auth-service'),
    ('/api/v1/admin/reports', 'admin-service'),
    ('/api/v1/admin/reports/00000000-0000-0000-0000-000000000000', 'admin-service'),
    ('/api/v1/admin/users', 'admin-service'),
    ('/api/v1/admin/users/00000000-0000-0000-0000-000000000000', 'admin-service'),
    ('/api/v1/admin/validations/partners/00000000-0000-0000-0000-000000000000/review', 'admin-service'),
    ('/api/v1/admin/validations/places/00000000-0000-0000-0000-000000000000/review', 'admin-service'),
    ('/api/v1/analytics/admin/dashboard', 'analytics-service'),
    ('/api/v1/analytics/event-logs', 'analytics-service'),
    ('/api/v1/auth/login', 'auth-service'),
    ('/api/v1/auth/logout', 'auth-service'),
    ('/api/v1/auth/me', 'auth-service'),
    ('/api/v1/auth/refresh', 'auth-service'),
    ('/api/v1/bookings', 'booking-service'),
    ('/api/v1/bookings/me', 'booking-service'),
    ('/api/v1/catalog/assets', 'catalog-service'),
    ('/api/v1/catalog/assets/00000000-0000-0000-0000-000000000000', 'catalog-service'),
    ('/api/v1/commerce/admin/promotions', 'commerce-service'),
    ('/api/v1/messaging/conversations', 'messaging-service'),
    ('/api/v1/moderation/audit', 'moderation-trust-service'),
    ('/api/v1/notifications', 'notification-service'),
    ('/api/v1/payments/mine', 'payment-service'),
    ('/api/v1/tickets', 'ticket-service'),
    ('/api/v1/users/me', 'user-service'),
]

TESTS = MANDATORY + FROM_INVENTORY + FROM_ADMIN_CONSOLE


# ----------------------------------------------------------------------- main

def main(argv):
    verbose = '--verbose' in argv or '-v' in argv
    args = [a for a in argv if not a.startswith('-')]
    path = args[0] if args else DEFAULT
    if not os.path.isfile(path):
        print(f'fichier introuvable : {path}', file=sys.stderr)
        print('lancez le script depuis la racine du depot yeyamo-api.', file=sys.stderr)
        return 2

    routes, errors = load(path)
    print(f'fichier  : {path}')
    print(f'routes   : {len(routes)}')

    print('\n== Structure ==')
    if errors:
        for e in errors:
            print(f'  ECHEC  {e}')
    else:
        print(f'  OK     index contigus de 0 a {len(routes) - 1}, sans doublon ni orpheline')

    # La route generale d'admin-service doit etre la derniere : c'est l'invariant
    # qui empeche le defaut de revenir.
    general = [r for r in routes if '/api/v1/admin/**' in r['paths']]
    print('\n== La route generale /api/v1/admin/** ==')
    if not general:
        print('  ECHEC  aucune route ne porte /api/v1/admin/**')
        errors.append('route generale admin absente')
    else:
        g = general[0]
        if g['index'] == len(routes) - 1:
            print(f'  OK     {g["id"]} est en dernier (index {g["index"]})')
        else:
            print(f'  ECHEC  {g["id"]} est a l index {g["index"]}, '
                  f'il doit etre en dernier ({len(routes) - 1})')
            errors.append('route generale admin pas en dernier')

    print('\n== Routage ==')
    bad = []
    for want_path, want_svc in TESTS:
        w = winner(routes, want_path)
        got = service_of(w)
        if got == want_svc:
            if verbose:
                print(f'  OK     {want_path:<62} -> {got} [{w["index"]}]')
        else:
            where = f'{got} [{w["index"]}]' if w else 'AUCUNE ROUTE'
            print(f'  ECHEC  {want_path:<62} -> {where}, attendu {want_svc}')
            bad.append((want_path, want_svc, got))

    print(f'\n{len(TESTS) - len(bad)}/{len(TESTS)} chemins routes vers le bon service')
    if not verbose and not bad:
        print('(relancez avec --verbose pour voir chaque chemin)')

    if errors or bad:
        print('\nVERDICT : ECHEC')
        return 1
    print('\nVERDICT : OK')
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
