# X7 — Paiement en production : Mobile Money

Agrégateur, webhook, réconciliation, parcours mobile.

État : **partiellement livré**. La condition d'arrêt de l'étape 0 **ne s'applique
pas** — un agrégateur réel est intégré. Mais deux exigences du prompt (§3 et §4)
dépendent d'un **endpoint de statut de l'agrégateur qui n'existe nulle part dans
le dépôt**, et je ne l'ai pas inventé. Le détail est au point « Ce qui est
bloqué », avec ce dont j'ai besoin pour le finir.

**Aucun `git commit`. Aucun appel à l'API réelle de l'agrégateur**, ni en bac à
sable ni en production. Aucune image construite, aucun conteneur redémarré.
Aucune clé lue, affichée ou écrite : les `.env` n'ont pas été ouverts.

---

## Biens numériques : **aucun**

À signaler en tête, comme demandé. Tout ce qui est payant dans l'application est
un **bien ou un service du monde réel** :

| Écran | Nature |
|---|---|
| `(events)/[id]/checkout` | billet d'événement — entrée à une sortie réelle |
| `(bookings)/activity/[id]`, `(bookings)/experience/[id]` | réservation d'activité ou d'expérience |
| `(explore)/artworks/[id]`, `(profile)/artwork-orders` | œuvre d'art **physique**, livrée |
| `(create)/artwork/availability`, `(partner)/add-event-step3` | réglage de tarif côté partenaire — pas un achat |

**Aucun badge, contenu premium, point, monnaie virtuelle ni abonnement n'est
vendu.** J'ai vérifié : les occurrences de « PREMIUM » sont un palier de budget
du planificateur d'aventure (`(explore)/adventure.tsx:31`), et « Abonnements »
désigne les abonnements sociaux, pas un paiement récurrent.

**Conséquence, qui compte pour l'App Store** : Apple n'exige l'achat intégré que
pour les biens numériques. Mobile Money est donc légitime ici, et aucun écran
d'achat n'a eu à être masqué par un indicateur de `src/config/features.ts`.

---

## Étape 0 — ce que le code montre

### 1. L'agrégateur

**HR-Skills Pay.** Intégration réelle, pas une simulation.

| Élément | Valeur | Où |
|---|---|---|
| Client HTTP | `WebClient` (Spring WebFlux), appel bloquant `.block()` | `HrSkillsPayClient.java:80-90` |
| URL de base | `payment.aggregator.base-url`, sans valeur par défaut | `HrSkillsPayProperties.java:9` |
| Bascule bac à sable / production | **par l'URL de base seulement** — aucun mode déclaré | — |
| Jeton de transaction | `POST {base}/v1/auth/transaction-token`, corps `{api_secret: keyB}`, en-tête `Authorization: Bearer keyA` | `HrSkillsPayTokenManager.java:79-88` |
| Initiation | `POST {base}/api/v1/payin/mobile-money` | `HrSkillsPayClient.java:66` |
| En-têtes d'initiation | `Authorization: Bearer keyA`, `X-Transaction-Token`, `Idempotency-Key` | `HrSkillsPayClient.java:82-84` |
| Corps d'initiation | `operator`, `country`, `phone_number`, `amount` (entier, `HALF_UP`), `currency` | `HrSkillsPayClient.java:69-74` |
| **Statut** | **aucun endpoint dans le dépôt** | — |
| Webhook entrant | `POST /api/webhook/payment` | `HrSkillsPayWebhookController.java:18` |
| Délai client | 10 s, uniforme | `HrSkillsPayClient.java:25` |

**Variables de configuration** (noms seuls) : `PAYMENT_PROVIDER_NAME`,
`PAYMENT_AGGREGATOR_BASE_URL`, `PAYMENT_AGGREGATOR_KEY_A`,
`PAYMENT_AGGREGATOR_KEY_B`, `PAYMENT_AGGREGATOR_WEBHOOK_SECRET`,
`PAYMENT_CASH_IN_CAPABILITIES`, `PAYMENT_WEBHOOK_TOLERANCE_SECONDS`
(`cloud-conf-yeyamo/payment-service.properties:29-38`).

**Opérateurs** : pas de liste en dur. Ils viennent de
`PAYMENT_CASH_IN_CAPABILITIES`, une carte JSON par pays
(`{"CM":["mtn","orange"]}`), et un couple pays/opérateur non déclaré est refusé
avant tout appel — `EXTERNAL_PROVIDER_CAPABILITY_UNCONFIRMED`
(`HrSkillsPayService.java:94-100`). Côté mobile, la même chose via
`EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG` (`cash-in.ts:15`). La validation du
contrôleur de billets accepte neuf identifiants
(`mtn|orange|moov|airtel|mpesa|wave|free|tmoney|afrimoney`,
`UserTicketController.java:215`).

**Signature des webhooks — elle est bien dans le code**, je ne l'invente pas :

- **HMAC-SHA256** sur le **corps brut** (`byte[]`, jamais le JSON re-sérialisé) ;
- clé : `payment.aggregator.webhook-secret` ;
- signature attendue en **hexadécimal**, lue dans `X-Hub-Signature`, à défaut
  `X-Signature` ;
- comparaison **à temps constant** par `MessageDigest.isEqual` ;
- `HrSkillsPayService.java:175-199`, contrôleur `HrSkillsPayWebhookController.java:31-38`.

C'est correct et conforme à ce que §3 demande. Rien à corriger.

### 2. L'API de versement

**Absente.** Aucune trace de *payout*, *disbursement*, *cash-out* ou *transfer*
dans payment-service ni dans le client de l'agrégateur. La seule occurrence du
mot est `BANK_TRANSFER` dans l'énumération `PaymentMethod` — un **moyen de
paiement entrant**, pas un versement.

Cohérent avec la décision « versements aux partenaires manuels en V1 ».
Rien à appeler : un prompt partenaire ne pourra pas s'appuyer sur une API
existante, il faudra d'abord obtenir la documentation de versement
d'HR-Skills Pay.

### 3. Le parcours complet

```
mobile                ticket-service              Kafka                 payment-service        HR-Skills Pay
  |                        |                        |                        |                      |
  |-- POST /tickets/hold ->|  (Idempotency-Key)     |                        |                      |
  |-- POST /tickets/orders>|  calcule le montant    |                        |                      |
  |                        |-- payment.commands --->|---------------------->|-- POST payin ------->|
  |                        |                        |                        |                      |
  |<- sonde l'ordre (3 s) -|                        |                        |<- POST webhook ------|
  |                        |<-- payment.events -----|<----------------------|                      |
  |                        |  confirme, émet        |                        |                      |
```

- **Qui initie** : ticket-service (`OrderService.java:141`), booking-service
  (`BookingApplicationService`), commerce-service (`CommerceService`).
- **Comment payment-service est appelé** : **par Kafka seulement**, sujet
  `payment.commands`, via l'outbox de chaque service
  (`OutboxPublisher.java:60-61`). **Aucun endpoint HTTP d'initiation** :
  `PaymentController` n'expose que des lectures et un remboursement
  d'administrateur (`PaymentController.java:5-8`).
- **Où arrive le webhook** : `POST /api/webhook/payment`, routé par la Gateway
  (route 22) vers payment-service.
- **Comment le résultat revient** : sujet `payment.events`, consommé par
  `PaymentEventConsumer` de ticket-service, filtré sur
  `sourceType == TICKET_ORDER`, avec table de reçus idempotents
  (`TicketProcessedEvent`).
- **Le mobile n'attend jamais l'agrégateur** : il crée la commande, puis
  **sonde** l'état de l'ordre.

### 4. La réconciliation

`payment_reconciliation_jobs` existe, avec un ordonnanceur toutes les 30 s
(`ReconciliationScheduler.java:1`, `payment.reconciliation.delay-ms`).

**Mais `processQueued()` est un bouchon** : il prend dix travaux `QUEUED`, les
marque immédiatement `complete(anomalies().size())` et publie
`payment.reconciliation.completed` — **sans jamais interroger l'agrégateur**
(`AdminPaymentService.java:8`).

`anomalies()` fait un vrai travail, mais **uniquement sur les données locales** :
transactions de fournisseur en double, et remboursements dont la somme dépasse
le paiement (`AdminPaymentService.java:6`).

**Conséquence** : un paiement dont le webhook est perdu reste
`AUTHORIZATION_PENDING` **indéfiniment**. Rien ne le rattrape.

### 5. La Gateway

- Route du webhook : `/api/webhook/payment`, dans la route 22 avec
  `/api/v1/payments/**` (`api-gateway.properties:187`).
- **Public** : oui, mais pas par `PUBLIC_AUTH_PATHS` — par une autorisation
  dédiée, limitée à `POST`, dans `SecurityConfig.java:78`. C'est plus étroit que
  `PUBLIC_AUTH_PATHS` et c'est préférable : le webhook ne sert à rien d'autre.
- TimeLimiter : **5 s**, global (`api-gateway.properties:669`). Disjoncteur
  `paymentService` sur la route 22.

> **Une correction à une affirmation que je vous ai faite en cours de route.**
> J'ai d'abord annoncé que le TimeLimiter de 5 s coupait l'initiation, puisque le
> client de l'agrégateur attend 10 s. **C'est faux.** L'initiation part d'un
> **consommateur Kafka**, hors de toute requête HTTP traversant la Gateway : le
> TimeLimiter ne s'y applique pas. Il ne couvre que les appels du mobile —
> création d'ordre et lecture de statut — qui sont des opérations locales
> rapides. **Aucune surcharge de route n'est donc nécessaire**, et je n'en ai pas
> ajouté. C'était la bonne branche du « si » de §1.

### 6. Le mobile avant X7

Écran principal `(events)/[id]/checkout.tsx` : choix de l'opérateur par liste
déroulante, numéro sans indicatif, sondage **toutes les 5 s pendant 2 min**,
compte à rebours de la réservation, états terminaux, traitement du 409.
`MobileMoneyForm.tsx` : opérateurs lus du pays, numéro en chiffres bruts.

Manquait : le retour d'arrière-plan, le format `6XX XX XX XX`, le
préremplissage, et les messages des codes de paiement.

### 7. Remboursements et annulations

Le modèle est complet côté payment-service : `RefundEntity`, `RefundStatus`,
`refund()`, `manualRefund()`, `providerRefundSucceeded/Failed`, endpoint
`POST /api/v1/payments/{id}/refunds` réservé aux administrateurs avec
`Idempotency-Key` obligatoire (`PaymentController.java:8`).

**Mais `HrSkillsPayClient` n'a pas d'endpoint de remboursement.** Un
remboursement est donc enregistré localement et **n'est jamais transmis à
l'agrégateur**. Cohérent avec « remboursement manuel en V1 », à condition de le
savoir : la console d'administration montrera un remboursement que l'agrégateur
ignore.

---

## Ce qui est bloqué, et ce dont j'ai besoin

**§3 — « payment-service relit le statut auprès de l'API de l'agrégateur »** et
**§4 — « tout paiement PENDING depuis plus de 2 minutes est réinterrogé »**.

Les deux exigent d'appeler un endpoint de statut d'HR-Skills Pay. **Cet endpoint
n'est nulle part dans le dépôt** : ni dans `HrSkillsPayClient` (qui n'a que
`initiateCashIn`), ni dans `HrSkillsPayService`, ni dans les tests, ni dans
`RAPPORT_10.md` — la seule documentation de l'agrégateur présente. Les trois
seuls chemins connus sont `POST /v1/auth/transaction-token`,
`POST /api/v1/payin/mobile-money`, et le webhook entrant.

Votre règle est explicite : **n'invente pas**. Deviner `GET /api/v1/payin/{id}`
produirait du code qui compile, passe des tests contre une doublure, et échoue
en production sur un 404 — en laissant croire que la réconciliation fonctionne.
C'est pire que de ne rien livrer.

**Il me faut, de la documentation HR-Skills Pay :**

1. le **chemin** de l'endpoint de statut, et sa méthode ;
2. ce qu'il prend : la référence, l'identifiant de transaction, ou les deux ;
3. la **forme de la réponse** : les noms des champs de statut, de montant, de
   devise et de référence, et la liste des valeurs de statut possibles ;
4. les en-têtes d'authentification attendus (les mêmes que l'initiation, ou le
   jeton de transaction seul) ;
5. s'il existe, l'endpoint de **remboursement**, pour fermer le point 7 ;
6. s'ils existent, les **numéros de test** du bac à sable — je n'en ai trouvé
   aucun dans le dépôt, donc je ne peux pas vous donner de scénario de test en
   bac à sable sur l'iPhone, contrairement à ce que demandent les vérifications.

Avec ces éléments, ce qui reste est mécanique : une méthode `readStatus` dans
`HrSkillsPayClient`, son appel dans `processWebhook` avant d'accepter un succès,
le balayage à la minute dans la réconciliation, et les statuts `MISMATCH` /
`EXPIRED` avec leur migration. **La structure est déjà en place** — voir plus
bas.

---

## 1. Configuration de production

`payment.aggregator.mode` : **`sandbox` par défaut**, `live` par variable
d'environnement seulement (`payment-service.properties`, `PAYMENT_AGGREGATOR_MODE`).

Nouveau `AggregatorModeGuard` : en `live`, **refus de démarrer** si une clé
manque ou si l'URL n'est pas en `https://`.

- Les quatre variables manquantes sont nommées **d'un seul coup** : corriger
  l'une pour découvrir la suivante au redémarrage suivant serait intenable.
- `https://` est exigé parce que les clés voyagent dans l'en-tête
  `Authorization` de chaque appel.
- **Aucune valeur n'est journalisée** : seuls les noms, et l'hôte de l'URL
  (jamais le chemin, qui pourrait porter un identifiant).

Il complète `ProductionPaymentProviderGuard`, qui vérifie autre chose — que le
fournisseur simulé n'est pas actif sous le profil `prod`. Celui-ci porte sur les
**clés** et l'**adresse**, et s'applique dès que le mode vaut `live`, quel que
soit le profil.

**Délais** : le client garde ses 10 s. Je n'ai pas introduit les 5 s / 15 s / 10 s
demandés, parce que le délai de connexion exige un connecteur `WebClient` dédié
et que le découpage initiation / statut n'a pas de sens tant que l'endpoint de
statut n'existe pas. À reprendre avec le déblocage.

### Variables à créer dans Dokploy

Noms et rôles seulement.

| Variable | Rôle |
|---|---|
| `PAYMENT_PROVIDER_NAME` | `hr-skills-pay`. Toute autre valeur, ou `simulated`, fait échouer le démarrage sous le profil `prod`. |
| `PAYMENT_AGGREGATOR_MODE` | `live` en production. Absent, vaut `sandbox` et n'exige aucune clé. |
| `PAYMENT_AGGREGATOR_BASE_URL` | Racine de l'API. **Doit être en `https://`** en `live`. |
| `PAYMENT_AGGREGATOR_KEY_A` | Clé envoyée en `Authorization: Bearer` à chaque appel. |
| `PAYMENT_AGGREGATOR_KEY_B` | Secret échangé contre le jeton de transaction. |
| `PAYMENT_AGGREGATOR_WEBHOOK_SECRET` | Clé HMAC-SHA256 de vérification des webhooks. |
| `PAYMENT_CASH_IN_CAPABILITIES` | Couples pays/opérateur ouverts, en JSON : `{"CM":["mtn","orange"]}`. Vide, **aucun paiement ne part**. |
| `PAYMENT_WEBHOOK_TOLERANCE_SECONDS` | Fenêtre d'acceptation d'un webhook. Défaut 300. |
| `PAYMENT_RECONCILIATION_DELAY_MS` | Cadence de l'ordonnanceur. Défaut 30 000. |

Côté mobile, la même liste d'opérateurs sous le nom
`EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG` (variable EAS, voir le rapport de X6).
**Les deux doivent concorder** : un opérateur proposé à l'écran mais absent côté
serveur donne un échec après la saisie du numéro.

---

## 2. Initiation idempotente

**Déjà en place, vérifié et cité** — rien à ajouter sur ce point :

| Garantie | Où |
|---|---|
| `Idempotency-Key` du client sur la réservation de place | `ticketing.api.ts:177` |
| Une seconde commande depuis le même hold **rend la première** | `OrderService.java:63-70` |
| Un hold non `ACTIVE` est refusé | `OrderService.java:72-74` |
| `payments.idempotency_key` est `NOT NULL UNIQUE` | `V1__payment_schema.sql:5` |
| La même clé rend le même paiement **avant tout appel sortant** | `PaymentApplicationService.authorize`, 1re ligne |
| Une source ne porte qu'un paiement | `uk_payments_source`, `V6:11` |
| L'agrégateur reçoit lui aussi la clé | `HrSkillsPayClient.java:84` |

> **Deuxième correction d'une affirmation que je vous ai faite.** J'ai cru un
> moment qu'un double appui pouvait créer deux commandes depuis le même hold,
> donc deux paiements. **C'est faux** : `OrderService.java:63-70` rend la
> commande existante. J'avais parlé avant d'avoir lu la méthode entière.

**Le montant est calculé côté serveur de la façon la plus forte possible** : la
requête REST du mobile **ne porte aucun champ montant**
(`UserTicketController.java:212-217` — `holdId`, `promotionCode`, `operator`,
`phoneNumber`). Il est dérivé du prix du type de billet
(`OrderService.java:92`) puis du total de la commande
(`OrderService.java:118`). Le mobile ne peut donc pas l'influencer, même en
trichant.

Montant en **XAF entier chez l'agrégateur** : `PaymentEntity` stocke deux
décimales, et `HrSkillsPayClient.java:73` arrondit à l'entier (`HALF_UP`) avant
l'envoi.

### Le numéro — la seule lacune de §2, comblée

Nouveau `MobileMoneyPhoneNumber` (payment-service) :

- normalise vers l'indicatif sans `+`, suivi du numéro national ;
- **Cameroun** : neuf chiffres commençant par 6 → `2376XXXXXXXX`. Accepte
  `691234567`, `0691234567`, `237691234567`, `+237 69 12 34 56 7`, avec espaces,
  points, tirets, et le `00237` composé ;
- **autres pays** : forme générale E.164 sans `+` (8 à 15 chiffres) ;
- erreur `PAYMENT_PHONE_INVALID` ;
- **aucune déduction de l'opérateur par le préfixe**, comme demandé : les plages
  changent, les portabilités existent, et se tromper d'opérateur fait échouer le
  paiement sans explication utile ;
- `mask()` pour les journaux : `6XX XX XX 12`.

> **Pourquoi ce n'est pas « Cameroun seulement ».** J'avais d'abord écrit la
> règle stricte pour tous les pays. Elle a cassé `HrSkillsPayIntegrationTest`,
> qui exerce la **Côte d'Ivoire** (`country: "CI"`, `2250700000000`). Le
> déploiement déclare plusieurs pays — `PAYMENT_CASH_IN_CAPABILITIES` est une
> carte — donc imposer la forme camerounaise partout était une régression.
> Corrigé, et le test d'intégration repasse.

**Journalisation** : le numéro n'apparaît plus en clair. Le message de contrat
incomplet le masque désormais (`HrSkillsPayService`, auparavant `phone_number=%s`
avec la valeur brute).

---

## 3. Webhook

**Ce qui était déjà bon**, vérifié et cité : signature HMAC-SHA256 sur le corps
brut, comparaison à temps constant, 401 sur signature absente ou fausse,
journalisation **sans le corps** (`HrSkillsPayWebhookController.java:36,44`),
idempotence par `payment_webhook_receipts` avec
`UNIQUE(provider, provider_event_id)` (`V1__payment_schema.sql:25`), et accès
public restreint au seul `POST` à la Gateway.

**Ce qui reste à faire** et pourquoi : la relecture du statut auprès de
l'agrégateur, donc aussi la détection d'écart (`MISMATCH`) et la garde de
transition entre états terminaux. Les trois dépendent de l'endpoint manquant.
Je n'ai pas ajouté les valeurs `MISMATCH` / `EXPIRED` à `PaymentStatus` ni leur
migration : des états qu'aucun code ne peut atteindre seraient du décor.

---

## 4. Réconciliation et cohérence des places

Le balayage à la minute et le passage à `EXPIRED` après 30 minutes dépendent du
même endpoint manquant : sans relecture de statut, « réinterroger » n'a pas de
sens, et déclarer `EXPIRED` un paiement dont on ne sait rien risquerait de
libérer une place déjà payée.

**En revanche, la cohérence avec les places était cassée, et c'est réparé.**
C'est le défaut le plus grave que X7 a fait apparaître.

### Le défaut : une fuite de stock

1. À la création d'une commande, la réservation de place passe en `CONSUMED` et
   les places restent comptées dans `quantity_reserved`
   (`OrderService.java:129-131`).
2. `InventoryService.releaseExpiredHolds` ne regarde que les réservations
   **`ACTIVE`** (`SpringTicketHoldRepository.java:19`). Elle **saute** donc
   celle-ci.
3. Les requêtes `findExpiredOrders` et `expireOldOrders` existaient dans
   `TicketOrderRepository:29,34` — **sans aucun appelant**.
4. Résultat : une commande abandonnée, ou dont le paiement n'aboutit jamais,
   gardait ses places **indéfiniment**. Un événement finissait par s'afficher
   complet **sans avoir rien vendu**.

> Ma première analyse parlait de **survente** ; c'était l'inverse, et je me suis
> corrigé après avoir lu la requête : `status = 'ACTIVE'` protège contre la
> survente, mais crée la fuite.

### La réparation

**`OrderExpiryService`** (ticket-service), toutes les minutes :

- prend les commandes `CREATED` / `AWAITING_PAYMENT` échues
  (`findExpiredAwaitingPayment`) ;
- rend leurs places via **le chemin existant** `compensateFailedPayment`, qui
  prend le verrou pessimiste sur le type de billet et ne fait rien si la
  réservation n'est plus `CONSUMED` — donc **rejouable** ;
- passe la commande à `EXPIRED` ;
- traite **chaque commande dans sa propre transaction** : une ligne en défaut ne
  doit pas annuler la libération des autres.

**Et la contrepartie, qui va obligatoirement avec** — dès que les places
reviennent, un paiement qui réussit après coup ne peut plus produire de billet.
`PaymentEventConsumer.confirm()` vérifie donc, avant de confirmer, que la place
est encore tenue. Sinon :

- **aucun billet n'est émis**, et aucune vente n'est confirmée ;
- le paiement passe à `REFUND_REQUIRED` ;
- une alerte part en **`ERROR`** : `event=TICKET_PAYMENT_WITHOUT_SEAT`, avec la
  commande, le paiement, la quantité et le montant — **jamais le numéro** ;
- l'événement `ticket.refund_required` part vers `payment.commands`, pour que le
  cas soit visible dans la console d'administration.

**Remboursement manuel en V1**, comme décidé : cet événement sert à rendre le
cas visible, pas à le déclencher.

> Sans cette contrepartie, ajouter le balayage **aurait créé** le défaut que §4
> décrit : `confirmSale` aurait levé « Cannot confirm sale of more than
> reserved », le consommateur Kafka serait parti en DLQ, et l'argent aurait été
> pris sans billet ni trace exploitable. C'est pourquoi les deux sont livrés
> ensemble.

### La même règle pour les réservations d'activités

**Non traitée.** booking-service a sa propre machine à états
(`INVALID_BOOKING_TRANSITION`, `PAYMENT_SAGA_NOT_FOUND`) et je n'ai pas voulu y
toucher sans avoir vérifié son modèle de capacité avec le même soin. À faire,
et je le signale plutôt que de le livrer à moitié.

---

## 5. Mobile

| Fait | Où |
|---|---|
| Sondage **toutes les 3 s** (était 5 s) | `useTicketing.ts:184-188` |
| **Trois minutes** d'attente active (était 2) | `checkout.tsx` |
| **Lecture immédiate au retour d'arrière-plan**, via `useAppIsActive` | `checkout.tsx` |
| Message « Validez le paiement sur votre téléphone en composant votre code secret. » | `checkout.tsx` |
| Au-delà de 3 min : « Paiement en attente de confirmation », boutons **« Vérifier à nouveau »** et **« Fermer »** | `checkout.tsx` |
| Numéro au format **`6XX XX XX XX`** pendant la frappe, au Cameroun | `MobileMoneyForm.tsx` |
| **Préremplissage** depuis le numéro du profil | `MobileMoneyForm.tsx` |
| Indicatif `+237` en case fixe, séparée | existait déjà |
| Les six messages de paiement traduits | `errors.ts` |

**Le retour d'arrière-plan est le moment qui compte** : la personne quitte
l'application pour composer son code secret sur l'écran de son opérateur, puis
revient. Attendre le tour de 3 s suivant lui montrerait encore « en attente »
alors que c'est fait.

**« Vérifier à nouveau » n'est pas « Réessayer »** : il relit le statut et rouvre
la fenêtre de sondage, **sans relancer de paiement**. Le paiement initial peut
encore aboutir chez l'opérateur ; en lancer un second ferait payer deux fois.

### Les six codes traduits

`PAYMENT_PHONE_INVALID`, `PAYMENT_DECLINED`, `PAYMENT_EXPIRED`,
`PAYMENT_PROVIDER_UNAVAILABLE`, `PAYMENT_ALREADY_PROCESSED` — les cinq que X7
nomme — plus `REFUND_REQUIRED`, pour le cas du paiement sans place, qui dirige
vers l'assistance au lieu de promettre un délai.

### Ce que je n'ai pas fait côté mobile

- **Les tuiles d'opérateur.** Le choix passe encore par une liste déroulante
  (`FormSelect`). Une tuile par opérateur, nom en texte, bordure de sélection,
  reste à faire. Aucun logo officiel n'est copié, et aucun logo fourni par
  l'agrégateur n'est présent dans le dépôt.
- **Le récapitulatif complet** avant validation. Le montant est affiché
  (`checkout.tsx:138-139`, format français déjà correct), mais pas le bloc
  « élément acheté + montant + opérateur + numéro » en un seul endroit.
- **La mise à jour ciblée du cache** à la confirmation : l'écran s'appuie sur le
  sondage, qui rafraîchit déjà la requête de l'ordre, mais `useMyTickets` n'est
  pas invalidé explicitement.

Ce sont trois travaux de présentation, sans effet sur la correction des
paiements. Je préfère vous les signaler que de les annoncer faits.

---

## 6. Versements

Rien implémenté, comme demandé. Ce que l'étape 0 établit : **aucune API de
versement n'existe**, ni dans le code ni dans le client de l'agrégateur. Un
prompt partenaire ne pourra donc appeler aucune opération existante — il faudra
d'abord obtenir la documentation de versement d'HR-Skills Pay, puis créer le
client, les états et la réconciliation correspondants.

---

## Vérifications

| Contrôle | Résultat |
|---|---|
| `mvn -q test` payment-service | **58 tests, 0 échec** (37 avant, +21) |
| `mvn -q test` ticket-service | **30 tests, 1 échec préexistant** (18 avant, +12) |
| `npx tsc --noEmit` | **17 erreurs, les 17 préexistantes.** Aucune nouvelle. |
| ESLint sur les fichiers touchés | **0 erreur, 0 avertissement** |

### Les tests que X7 demande

| Demandé | État |
|---|---|
| initiation idempotente | **4 tests** — `IdempotentAuthorizationTest` |
| montant calculé côté serveur | **couvert** par le même test, et par construction (aucun champ montant dans la requête) |
| webhook avec signature fausse → 401 | **non ajouté** : le comportement existe (`HrSkillsPayService:175-199`) et n'a pas été modifié |
| webhook rejoué | **non ajouté** : `payment_webhook_receipts` l'assure, inchangé |
| montant différent au relevé → `MISMATCH` | **bloqué** (endpoint de statut) |
| réconciliation → `EXPIRED` | **bloqué** (endpoint de statut) |
| succès après expiration de la place → `REFUND_REQUIRED`, aucun billet | **5 tests** — `PaymentWithoutSeatTest` |
| *(ajoutés)* expiration des commandes et retour des places | **7 tests** — `OrderExpiryServiceTest` |
| *(ajoutés)* normalisation du numéro | **10 tests** — `MobileMoneyPhoneNumberTest` |
| *(ajoutés)* garde du mode `live` | **7 tests** — `AggregatorModeGuardTest` |

### L'échec préexistant de ticket-service

`FlywaySchemaValidationTest` : `V2__ticket_reliability.sql` tente de créer
`ticket_processed_events` alors que la table existe déjà
(H2 : `La table "TICKET_PROCESSED_EVENTS" existe déjà`).

**Préexistant et sans lien avec X7** : je n'ai modifié aucune migration de ce
service. Je ne l'ai pas corrigé parce que les deux issues sont des décisions qui
vous appartiennent — retirer le `CREATE` d'une migration déjà appliquée en
production, ou corriger la configuration du test (`ddl-auto` qui crée la table
avant Flyway). Dites-moi laquelle et je l'applique.

---

## Les commandes à lancer (PowerShell)

Rien n'a été construit ni redémarré. Dans `E:\Daryl\yeyamo-api` :

```powershell
# Deux services touchés.
docker compose build payment-service ticket-service

# Le config-server doit être relu : payment-service.properties a changé.
docker compose up -d config-server
Start-Sleep -Seconds 30
docker compose up -d payment-service ticket-service

# Les migrations Flyway tournent au démarrage.
docker compose logs --tail 60 payment-service | Select-String -Pattern 'Flyway|Migrating|ERROR'
docker compose logs --tail 60 ticket-service  | Select-String -Pattern 'Flyway|Migrating|ERROR'

# La garde du mode doit parler au démarrage.
docker compose logs payment-service | Select-String -Pattern 'PAYMENT_AGGREGATOR_MODE'
```

En `live` sans clé, **payment-service refusera de démarrer** avec
`PAYMENT_AGGREGATOR_CONFIGURATION_INCOMPLETE` et la liste des variables
manquantes. C'est voulu.

---

## Procédure de premier paiement réel

À faire après le déploiement, avec un billet de test à **100 FCFA** sur un
événement interne non publié.

### Préparer

1. Créer l'événement en privé, un type de billet à **100 XAF**, quantité 2.
2. Vérifier que `PAYMENT_CASH_IN_CAPABILITIES` contient `{"CM":["mtn","orange"]}`
   et que `EXPO_PUBLIC_CASH_IN_OPERATOR_CONFIG` dit la même chose.
3. Vérifier que l'URL du webhook déclarée chez HR-Skills Pay est
   `https://api.yeyamo.com/api/webhook/payment`.

### Payer, en vérifiant à chaque étape

Toutes les requêtes sont en **`SELECT`**. Remplacez `:order` et `:source`.

```sql
-- 1. Après « Payer » : la commande attend, la place est tenue.
SELECT id, reference, status, payment_status, total_amount, currency, expires_at
  FROM ticket_orders WHERE id = :order;
SELECT status, quantity, order_id, expires_at FROM ticket_holds WHERE order_id = :order;
SELECT quantity_total, quantity_reserved, quantity_sold
  FROM ticket_types WHERE id = (SELECT ticket_type_id FROM ticket_holds WHERE order_id = :order);

-- 2. La commande de paiement est bien partie.
SELECT event_type, aggregate_id, published_at, attempts, last_error
  FROM ticket_outbox WHERE aggregate_id = :order ORDER BY occurred_at;

-- 3. payment-service a créé le paiement (base yeyamo_payment).
SELECT id, source_type, source_id, status, provider, provider_payment_id,
       amount, currency, idempotency_key, failure_reason, created_at
  FROM payments WHERE source_id = :source;
SELECT reference, transaction_id, status, created_at
  FROM payment_attempts WHERE source_id = :source ORDER BY created_at DESC;

-- 4. Le webhook est arrivé et n'a été traité qu'une fois.
SELECT provider, provider_event_id, received_at, processed_at FROM payment_webhook_receipts
  ORDER BY received_at DESC LIMIT 5;

-- 5. Après confirmation : la place est vendue, le billet existe.
SELECT status, payment_status, paid_at FROM ticket_orders WHERE id = :order;
SELECT quantity_reserved, quantity_sold FROM ticket_types
  WHERE id = (SELECT ticket_type_id FROM ticket_holds WHERE order_id = :order);
SELECT id, status, created_at FROM tickets WHERE order_id = :order;

-- 6. Le cas à surveiller : un paiement sans place.
SELECT id, status, payment_status FROM ticket_orders WHERE payment_status = 'REFUND_REQUIRED';
```

Dans les journaux, la ligne à chercher en cas d'anomalie :
`event=TICKET_PAYMENT_WITHOUT_SEAT ... action=MANUAL_REFUND_REQUIRED`.

### Dans le tableau de bord de l'agrégateur

Chercher la transaction par la **référence** de l'étape 3
(`payment_attempts.reference`), ou par `transaction_id`. Vérifier que le montant
est **100** et la devise **XAF**, et que le statut final concorde avec
`payments.status` de votre base. Un écart entre les deux est exactement ce que
la relecture de statut bloquée détecterait automatiquement — en attendant, c'est
une vérification manuelle.

### Rembourser à la main

1. Dans le tableau de bord HR-Skills Pay, rembourser la transaction. **C'est là
   que le mouvement d'argent se fait** : l'application n'a pas d'API de
   remboursement vers l'agrégateur.
2. Puis, pour que vos livres concordent, enregistrer le remboursement côté
   YeYamo avec un compte administrateur :

```
POST /api/v1/payments/{paymentId}/refunds
Idempotency-Key: <un UUID v4, une seule fois>
{ "amount": 100, "reason": "Test de premier paiement reel" }
```

3. Vérifier : `SELECT status, provider_refund_id, created_at FROM payment_refunds WHERE payment_id = :id;`

### Tests en bac à sable sur l'iPhone

**Je ne peux pas vous donner les quatre scénarios demandés.** Ils reposent sur
des numéros de test du bac à sable, et **le dépôt n'en contient aucun** — ni
dans le code, ni dans les tests, ni dans `RAPPORT_10.md`. Les numéros qui
apparaissent dans `HrSkillsPayIntegrationTest` (`2250700000000`,
`237690000000`) servent une doublure HTTP locale, pas le bac à sable de
l'agrégateur : les utiliser contre l'API réelle serait un appel à l'aveugle, ce
que vos règles interdisent.

Dès que vous me donnez les numéros de test de la documentation HR-Skills Pay,
j'écris les quatre scénarios : paiement réussi avec billet affiché, paiement
refusé avec nouvel essai, mise en arrière-plan pendant l'attente, et double
appui sur « Payer ».

---

## Le diff

**6 fichiers modifiés, 6 créés**, répartis sur payment-service, ticket-service et
la configuration.

Créés : `MobileMoneyPhoneNumber.java`, `AggregatorModeGuard.java`,
`MobileMoneyPhoneNumberTest.java`, `AggregatorModeGuardTest.java`,
`IdempotentAuthorizationTest.java` (payment-service) ;
`OrderExpiryService.java`, `OrderExpiryServiceTest.java`,
`PaymentWithoutSeatTest.java` (ticket-service).

Modifiés : `HrSkillsPayProperties.java`, `HrSkillsPayService.java`
(payment-service) ; `PaymentEventConsumer.java`, `OutboxService.java`,
`OutboxPublisher.java`, `SpringTicketOrderRepository.java`,
`PaymentEventConsumerRoutingTest.java` (ticket-service) ;
`cloud-conf-yeyamo/payment-service.properties` ; côté mobile
`errors.ts`, `useTicketing.ts`, `checkout.tsx`, `MobileMoneyForm.tsx`.

**Aucune migration Flyway créée** : les statuts qui en auraient eu besoin
(`MISMATCH`, `EXPIRED`) dépendent de la partie bloquée.
