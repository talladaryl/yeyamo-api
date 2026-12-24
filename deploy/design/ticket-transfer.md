# Transfert et revente d'un billet — note de conception

**État : fermé en V1.** Aucun écran, aucun endpoint public. Cette note décrit ce
qui est préparé (T2-C phase 9) et ce qui reste à construire.

## Ce qui existe déjà en base

| Élément | Où | Rôle |
|---|---|---|
| `tickets.owner_user_id` | existait | le **titulaire courant** — c'est lui que le contrôle à l'entrée lit |
| `tickets.purchaser_user_id` | `V9` | l'**acheteur d'origine**, figé |
| `tickets.qr_version` | `V9` | incrémentée à chaque changement de titulaire ; portée par la revendication `ver` du jeton |
| `ticket_transfers` | `V9` | l'historique : billet, ancien titulaire, nouveau, date, frais, statut, versions de QR avant/après |
| `ticket.transfer.enabled` | configuration | **faux** ; aucun code ne le lit encore |
| `ticket.transfer.fee-percent` | configuration | **5 %** par défaut, lu et jamais appliqué |

`owner_user_id` n'a pas changé de sens : il désigne toujours la personne qui
entre. C'est pourquoi aucun code de contrôle n'a été touché.

## Le parcours envisagé

1. Le titulaire ouvre son billet et choisit « Transférer ».
2. Il désigne le destinataire **par l'adresse e-mail de son compte YeYamo** —
   jamais par un numéro ni par un lien public, qui rendraient le billet porteur.
3. Le serveur crée une ligne `ticket_transfers` en `PENDING`, calcule les frais
   au taux **du moment** et les y enregistre.
4. Le destinataire accepte. Dans une seule transaction : `owner_user_id` devient
   le destinataire, `qr_version` est incrémentée, un nouveau QR est émis, la
   ligne passe en `COMPLETED`.
5. L'ancien QR est refusé au scan suivant, avec la raison « billet transféré ».

## Les règles, et pourquoi

- **Pas de transfert après le début de l'événement.** La frontière est la date de
  début, pas celle de fin : une fois les portes ouvertes, un transfert sert à
  revendre une place à quelqu'un qui est déjà dans la file, et le contrôle ne
  peut plus distinguer les deux personnes.
- **Pas de transfert d'un billet scanné.** `used_at` non nul ⇒ refus. La place a
  été consommée ; la transférer vendrait du vide.
- **Pas de transfert d'un billet annulé, remboursé, révoqué ou expiré.** Seul
  `VALID` est transférable.
- **Un transfert à la fois par billet.** Une ligne `PENDING` existante bloque
  toute nouvelle demande, sinon deux destinataires pourraient accepter.
- **Les frais sont figés à la demande.** Le paramètre peut changer ; ce qui a été
  prélevé ne se réécrit pas.
- **Aucune revente à prix libre en V1.** Le transfert est gratuit pour le
  destinataire ou au prix d'origine ; un marché secondaire à prix libre demande
  un encadrement légal que YeYamo n'a pas, et `PAYMENTS_ENABLED` est faux.

## Sécurité

- **Usurpation.** Le titulaire courant est le seul à pouvoir transférer ; le
  destinataire est le seul à pouvoir accepter. Les deux identités viennent du
  jeton, jamais du corps de la requête.
- **Énumération de comptes.** La recherche par e-mail doit répondre la même chose
  pour un compte inexistant et pour un compte inactif — comme
  `StaffInvitationService.invite` le fait déjà — et être limitée en fréquence.
- **Rejeu de l'ancien QR.** Fermé par `qr_version` : le jeton porte la version,
  le serveur compare à celle du billet, et un écart vaut refus explicite
  « billet transféré » plutôt qu'un vague « jeton inconnu ».
- **Course entre transfert et scan.** Le changement de titulaire doit prendre le
  **même verrou pessimiste** que le scan (`findByIdForUpdate`), sinon une entrée
  pourrait être validée sur l'ancienne version pendant le transfert.
- **Traçabilité.** `ticket_transfers` garde qui, vers qui, quand, à quel taux.
  Les journaux, eux, ne portent que des identifiants — jamais une adresse.

## Impact sur le contrôle à l'entrée

Aucun, tant que la fonctionnalité est fermée. Une fois ouverte : le portier voit
le titulaire courant, et un billet transféré pendant l'événement — cas interdit
ci-dessus — ne peut pas se produire.

## Ce qui reste à construire

1. Les endpoints `POST /tickets/{id}/transfers` et
   `POST /tickets/transfers/{id}/accept`, tous deux derrière
   `ticket.transfer.enabled`.
2. L'écran « Transférer » dans le détail d'un billet, et l'acceptation dans
   « Mes billets ».
3. Les notifications des deux parties (demande, acceptation, expiration).
4. L'expiration automatique d'une demande non acceptée.
5. Le prélèvement des frais, qui dépend de l'ouverture des paiements.
