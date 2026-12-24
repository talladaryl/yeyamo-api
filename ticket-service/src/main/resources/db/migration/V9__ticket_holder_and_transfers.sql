-- T2-C 9.1 — Acheteur, titulaire, version du QR, et historique des transferts.
--
-- AUCUNE fonctionnalite visible : ni ecran, ni endpoint public. Cette migration
-- prepare le modele, rien de plus. Le drapeau `ticket.transfer.enabled` reste
-- faux et les frais sont lus sans etre appliques.
--
-- Pourquoi deux colonnes la ou il y en avait une. `owner_user_id` designait a la
-- fois celui qui a obtenu le billet et celui qui le detient : tant qu'un billet
-- ne change jamais de main, les deux sont la meme personne. Des qu'un transfert
-- existe, il faut pouvoir repondre a deux questions distinctes -- qui a paye, qui
-- entre -- et un seul champ ne le permet pas. `owner_user_id` reste le TITULAIRE
-- COURANT, celui que le controle a l'entree lit ; `purchaser_user_id` garde
-- l'acheteur d'origine.
--
-- `qr_version` rend l'invalidation AUDITABLE. Le mecanisme actuel remplace deja
-- la ligne de `ticket_qr_credentials` a chaque generation, donc l'ancien jeton
-- n'est plus trouve et le scan le refuse ; mais rien ne disait POURQUOI, ni
-- combien de fois le billet avait change de main. La version est portee par la
-- revendication `ver` du jeton et comparee a celle du billet.
--
-- AUCUN QR EXISTANT N'EST INVALIDE : les jetons deja emis portent `"ver": 1`, et
-- cette migration pose exactement `1` sur les billets existants. La comparaison
-- reste donc vraie. Au 24/12/2026 la production ne compte de toute facon aucun
-- billet.
--
-- Idempotente : ADD COLUMN IF NOT EXISTS, remplissages gardes par `IS NULL`,
-- CREATE TABLE IF NOT EXISTS. Aucun DELETE, aucun TRUNCATE, aucune valeur
-- existante ecrasee.

ALTER TABLE tickets ADD COLUMN IF NOT EXISTS purchaser_user_id VARCHAR(120);
ALTER TABLE tickets ADD COLUMN IF NOT EXISTS qr_version INTEGER;

UPDATE tickets
SET purchaser_user_id = owner_user_id
WHERE purchaser_user_id IS NULL;

UPDATE tickets
SET qr_version = 1
WHERE qr_version IS NULL;

-- L'historique des transferts. Vide tant que la fonctionnalite est fermee ; sa
-- forme est figee maintenant pour que les billets emis d'ici la soient
-- transferables sans nouvelle migration.
--
-- `fee_amount` et `fee_percent` sont enregistres AU MOMENT du transfert : le
-- parametre peut changer, mais ce qui a ete preleve ne doit pas se reecrire.
CREATE TABLE IF NOT EXISTS ticket_transfers (
    id UUID PRIMARY KEY,
    ticket_id UUID NOT NULL,
    from_user_id VARCHAR(120) NOT NULL,
    to_user_id VARCHAR(120) NOT NULL,
    status VARCHAR(20) NOT NULL,
    fee_percent NUMERIC(5,2),
    fee_amount NUMERIC(15,2),
    currency VARCHAR(3),
    qr_version_before INTEGER NOT NULL,
    qr_version_after INTEGER NOT NULL,
    requested_at TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE,
    cancelled_at TIMESTAMP WITH TIME ZONE,
    cancellation_reason VARCHAR(80)
);

CREATE INDEX IF NOT EXISTS idx_ticket_transfers_ticket ON ticket_transfers(ticket_id, requested_at);
