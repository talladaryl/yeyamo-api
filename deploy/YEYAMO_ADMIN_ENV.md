# Variables de l'application Dokploy `yeyamo-admin`

`yeyamo-admin` est un **dépôt Git séparé**, déployé sur Dokploy **en service Compose**,
indépendamment du backend. Il sert :

| Chemin | Rôle |
|---|---|
| `/` | la page d'accueil publique de `yeyamo.com` |
| `/confidentialite` | la politique de confidentialité (français et `?lang=en`) |
| `/suppression-compte` | la page exigée par Google Play (ajoutée au palier 4) |
| `/admin/**` | la console d'administration |
| `/partenaire` | la console partenaire, **plus tard** |

Le backend ne dépend pas de cette application pour se déployer, et elle ne se redéploie pas
avec lui : **Dokploy la redéploie séparément**, depuis son propre dépôt.

### Comment Dokploy la construit, et comment on le sait

Dokploy range ses services **Compose** sous `/etc/dokploy/compose/`, et ses applications de
type Dockerfile ou Nixpacks sous `/etc/dokploy/applications/`. Or :

```
ls /etc/dokploy/compose/ | grep -i admin
yeyamo-admin-zn0f2u
```

C'est donc un **service Compose**, exactement comme le backend
(`/etc/dokploy/compose/yeyamobackend-backend-niwaps/code`). La distinction n'est pas
cosmétique, et c'est elle qui décide d'où les variables de construction se posent :

| Type | `docker-compose.production.yml` | Où poser les variables de **build** |
|---|---|---|
| **Compose** — c'est notre cas | **lu**, et ses `build.args` sont honorés | dans l'**environnement du service Compose**, que Docker Compose interpole vers `build.args` |
| Application / Dockerfile | **ignoré** | dans les *Build Args* de l'application |

Le dépôt ne contient **pas** de `docker-compose.yml` : le seul fichier est
`docker-compose.production.yml`. Le *Compose Path* du service doit donc pointer dessus — et
il le fait déjà, sinon le déploiement échouerait d'emblée.

### Les sept variables lues à la CONSTRUCTION

Ces sept-là sont figées dans le paquet au moment du `build`. Posées trop tard, ou pas du
tout, elles valent la **chaîne vide** dans le code livré, et aucun redémarrage ne les
rattrape — l'image démarre, les journaux sont propres, seule la fonctionnalité est muette.

| Variable | Sans elle |
|---|---|
| `NEXT_PUBLIC_API_URL` | `API_BASE_URL` suffit |
| `NEXT_PUBLIC_API_BASE_URL` | `API_BASE_URL` suffit |
| `NEXT_PUBLIC_APP_URL` | les adresses canoniques et les partages pointent à côté |
| `NEXT_PUBLIC_TURNSTILE_SITE_KEY` | `/suppression-compte` affiche « La vérification anti-robot est indisponible, réessayez plus tard » et **refuse l'envoi** ; la connexion affiche son propre message |
| `NEXT_PUBLIC_MAPBOX_ACCESS_TOKEN` | les deux cartes affichent un message clair et restent utilisables |
| `NEXT_PUBLIC_APP_STORE_URL` | le badge App Store **n'est pas rendu** |
| `NEXT_PUBLIC_PLAY_STORE_URL` | le badge Google Play **n'est pas rendu** |

`NextPublicEnvIsDeclaredTest` (`yeyamo-admin/tests/next-public-env-is-declared.test.ts`)
part du CODE et non de ce tableau : il échoue si une variable `NEXT_PUBLIC_*` lue quelque
part manque au `Dockerfile` (`ARG` puis `ENV`) ou aux `build.args` du compose. C'est lui, et
non ce fichier, qui fait foi.

> **Aucune valeur n'apparaît dans ce fichier.** Seuls les noms, la forme attendue et la
> règle. Les valeurs se posent dans l'interface de Dokploy, dans l'application
> `yeyamo-admin`.

---

## Obligatoires

| Variable | Forme attendue | Rôle | Lue |
|---|---|---|---|
| `API_BASE_URL` | `https://api.yeyamo.com` — **HTTPS**, sans barre finale, sans `localhost` ni `127.0.0.1` | La Gateway du **nouveau** backend. C'est elle que le relais côté serveur Next.js appelle ; le navigateur ne la voit jamais. | au **démarrage** |
| `NEXT_PUBLIC_APP_URL` | `https://yeyamo.com` | L'adresse publique du site. **Pas** `admin.yeyamo.com` : la console vit sous `/admin` du même domaine. | au **build** et au démarrage |
| `NODE_ENV` | `production` | Commande l'attribut `Secure` des cookies de session (`lib/server/backend.ts:21`, `lib/user-auth/cookies.ts:8`). Sans lui, les cookies partent **sans `Secure`**. | au démarrage |

### `NEXT_PUBLIC_API_URL` reste facultative, et c'est verifie

J'avais ecrit que « les pages publiques peuvent appeler l'API depuis le navigateur ».
**C'est faux**, et la verification le dit :

- `NEXT_PUBLIC_API_URL` et `NEXT_PUBLIC_API_BASE_URL` ne sont lues qu'a **un seul endroit**,
  [lib/server/backend.ts:13-14](../yeyamo-admin/lib/server/backend.ts#L13), qui est un module
  **serveur** ;
- **aucun** fichier portant `'use client'` ne lit une variable d'URL d'API ;
- **tous** les appels `fetch` des composants client visent des chemins **relatifs** :
  `/api/auth/session`, `/api/auth/login`, `/api/public/posts/{id}`,
  `/api/public/users/{id}`, `/api/user/...`.

Le navigateur ne connait donc jamais l'adresse de l'API, et **aucun repli vers `localhost`
n'est atteignable depuis le navigateur**. La variable reste facultative, et le constat n'a
pas lieu d'etre classe AVANT DEPLOIEMENT.

Cela a une seconde consequence, plus utile : **`yeyamo-admin` n'a aucun besoin du CORS de la
Gateway**, puisque ses appels sont serveur a serveur. Voir la section correspondante,
corrigee.

### Pourquoi `API_BASE_URL` est obligatoire et non facultative

`backendBaseUrl()` essaie quatre noms puis retombe sur **`http://localhost:8083`**
([lib/server/backend.ts:9-16](../yeyamo-admin/lib/server/backend.ts#L9)). Si la variable
n'est pas posée, l'application **démarre sans erreur** et parle à elle-même : la page
d'accueil s'affiche, la connexion à `/admin` échoue sans explication utile. C'est un défaut
muet, et c'est la raison pour laquelle cette variable figure en tête de cette liste.

Les trois autres noms acceptés — `API_URL`, `NEXT_PUBLIC_API_URL`,
`NEXT_PUBLIC_API_BASE_URL` — existent pour la compatibilité. **Posez `API_BASE_URL`**, qui
est le premier essayé et le seul qui ne soit pas exposé au navigateur.

---

## Facultatives

| Variable | Forme attendue | Rôle | Si absente |
|---|---|---|---|
| `NEXT_PUBLIC_API_URL` | `https://api.yeyamo.com` | Reprise par le compose de production en `args` de build. | `API_BASE_URL` suffit |
| `PAYMENTS_ENABLED` | `false` en V1 | Masque tout bouton de paiement ou de commande payante, et les ecrans de revenus. **Faux si absente** : une variable oubliee laisse les paiements fermes. | les paiements restent **fermes** |
| `NEXT_PUBLIC_MAPBOX_ACCESS_TOKEN` | un jeton public Mapbox | La carte des pages explorateur et le sélecteur de position de l'administration. | les deux écrans affichent un message clair et restent utilisables (liste des résultats, saisie des coordonnées) — **aucune clé n'est codée en dur** |
| `NEXT_PUBLIC_TURNSTILE_SITE_KEY` | une clé de site Turnstile | La vérification anti-robot de la connexion, de l'inscription, de la récupération de compte et de `/suppression-compte`. **Lue au build.** | `/suppression-compte` affiche son message d'indisponibilité et **n'envoie rien** |
| `NEXT_PUBLIC_APP_STORE_URL` | `https://apps.apple.com/...` | Le badge de téléchargement iOS de la page d'accueil. **Lue au build.** | le badge **n'est pas rendu** — aucun lien qui mène nulle part |
| `NEXT_PUBLIC_PLAY_STORE_URL` | `https://play.google.com/store/apps/details?id=...` | Le badge de téléchargement Android. **Lue au build.** | le badge **n'est pas rendu** |
| `USER_REFRESH_COOKIE_MAX_AGE` | un nombre de **secondes** | Durée du cookie de rafraîchissement côté explorateur. | 30 jours (`60 * 60 * 24 * 30`) |
| `PORT` | `3000` | Déjà posé par le compose de production. | `3000` |
| `HOSTNAME` | `0.0.0.0` | Déjà posé par le compose de production. Nécessaire à la sortie `standalone` de Next.js pour écouter hors de la boucle locale. | `localhost`, et le conteneur devient injoignable |

#### Les deux cartes, et ce que voit un visiteur sans jeton

| Page | Composant | Sans jeton |
|---|---|---|
| `/explorer` (**publique**) | [features/explorer/components/map-view.tsx:9](../yeyamo-admin/features/explorer/components/map-view.tsx#L9) | « La configuration Mapbox est absente. Utilisez la liste des resultats. » — **la liste des resultats reste pleinement utilisable** |
| `/admin` — selecteur de position d'un lieu | [features/geography/components/admin-location-picker.tsx:2](../yeyamo-admin/features/geography/components/admin-location-picker.tsx#L2) | « Carte Mapbox non configuree. Definir NEXT_PUBLIC_MAPBOX_ACCESS_TOKEN. Aucune cle n'est codee en dur. » — la latitude et la longitude restent saisissables a la main |

Les deux cas sont traites proprement : aucun ecran blanc, aucune carte noire, et le texte
nomme la variable manquante. C'est pourquoi la variable reste **facultative** : son absence
degrade l'affichage sans bloquer aucun parcours.

Ou obtenir le jeton Mapbox : console Mapbox → *Access tokens* → jeton **public** (`pk.…`),
restreint au domaine `yeyamo.com`.

---

## Règles de contrôle

Avant de valider le déploiement, vérifiez que :

1. `API_BASE_URL` et `NEXT_PUBLIC_APP_URL` commencent par `https://` ;
2. aucune des deux ne contient `localhost`, `127.0.0.1` ni `http://` ;
3. `API_BASE_URL` ne finit pas par `/` — le code le retire, mais une valeur propre évite
   d'avoir à y penser ;
4. `NEXT_PUBLIC_APP_URL` vaut bien `https://yeyamo.com`, et non `https://admin.yeyamo.com` ;
5. `NODE_ENV=production` est présent.

Le script `scripts/check-production-env.sh` (palier 2) applique ces règles au `.env` du
**backend**. Les variables ci-dessus appartenant à une autre application Dokploy, elles ne
sont pas dans son périmètre : ce fichier est leur référence.

---

## Le CORS du backend : `yeyamo-admin` n'en a pas besoin

**Correction.** J'avais ecrit que les pages publiques appellent l'API depuis le navigateur.
La verification montre le contraire : **tout** passe par le relais serveur, et le navigateur
ne contacte que des chemins relatifs du meme domaine. Un appel serveur a serveur n'est pas
soumis au CORS.

`CORS_ALLOWED_ORIGINS` reste **obligatoire** sur l'application **backend** —
`docker-compose.production.yml:91` emploie la forme `${CORS_ALLOWED_ORIGINS:?…}`, qui
empeche la Gateway de demarrer si elle manque. Mais ce n'est **pas** `yeyamo-admin` qui
l'exige. Posez-y `https://yeyamo.com` pour tout autre client navigateur present ou futur,
et **jamais `*`**.

## `www.yeyamo.com`

**Le code ne gere aucune redirection de domaine** : `next.config.ts` ne declare ni
`redirects()` ni `async headers()` portant sur l'hote, et le `middleware` ne lit jamais
`request.headers.get('host')`. Servir le site sous `www.yeyamo.com` **et** `yeyamo.com`
creerait donc **deux origines distinctes**, donc **deux jeux de cookies** : une personne
connectee sur l'une serait deconnectee sur l'autre, sans comprendre pourquoi.

**A faire dans Dokploy, pas dans le code** : declarer `www.yeyamo.com` avec une
**redirection 301 permanente vers `https://yeyamo.com`**, de sorte qu'une seule origine
serve l'application. C'est le reglage du domaine, au niveau du proxy ; le resoudre dans
Next.js demanderait un `redirects()` conditionne a l'hote, moins fiable qu'une regle de
proxy et invisible dans la configuration du domaine.

Classe **AVANT DEPLOIEMENT** (constat R2-017).

---

## Redéploiement

```bash
# Dans le depot yeyamo-admin, separement du backend
git add -A
git commit -m "..."
git push
```

Dokploy détecte le push et reconstruit **cette application seule**. Le backend n'est pas
touché, et réciproquement : un redéploiement du backend ne met pas à jour le site.

**Consequence a garder en tete** : les **sept** variables `NEXT_PUBLIC_*` listees plus haut
sont lues **au build** (elles sont passees en `args` du `Dockerfile`, eux-memes alimentes par
les `build.args` du compose). Les changer dans Dokploy sans reconstruire l'image ne change
rien pour le code cote navigateur.

`API_BASE_URL`, `NODE_ENV`, `PAYMENTS_ENABLED`, `USER_REFRESH_COOKIE_MAX_AGE`, `PORT` et
`HOSTNAME` sont lues **au demarrage**, cote serveur : un redemarrage suffit.
`PAYMENTS_ENABLED` n'a **pas** de prefixe public, et c'est delibere
([lib/payments-flag.ts:13](../yeyamo-admin/lib/payments-flag.ts#L13)) : elle porte le meme nom
que celle du backend et ne doit jamais etre exposee au navigateur. Une version anterieure de
ce fichier l'appelait `NEXT_PUBLIC_PAYMENTS_ENABLED` et la classait parmi celles lues au
build : les deux etaient faux. Le defaut, lui, etait sauf dans les deux cas -- absente, elle
vaut faux, donc les paiements restent fermes.
