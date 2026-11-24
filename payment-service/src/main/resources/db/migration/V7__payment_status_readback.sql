-- Relecture du statut aupres de l'agregateur (X7, cloture).
--
-- Les frais et le montant net que le statut relu fournit. Ils serviront aux
-- versements aux partenaires : le partenaire percoit le net, pas le brut.
-- L'agregateur preleve 1 % sur un versement, et le detail de la commission
-- d'encaissement n'apparait que dans la reponse de statut.
ALTER TABLE payment_attempts ADD COLUMN IF NOT EXISTS provider_fee NUMERIC(12, 2);
ALTER TABLE payment_attempts ADD COLUMN IF NOT EXISTS provider_net_amount NUMERIC(12, 2);

-- Quand l'initiation a eu lieu : la reconciliation s'en sert pour decider
-- l'expiration a trente minutes. `created_at` existe deja et porte la meme
-- information, mais un index le rend utilisable sur un balayage par lots.
CREATE INDEX IF NOT EXISTS idx_payment_attempts_pending
    ON payment_attempts(status, created_at);

-- Aucune contrainte sur `status` : la colonne est un VARCHAR(40) libre
-- (V5:7), donc les nouveaux etats MISMATCH, EXPIRED et REFUND_REQUIRED
-- n'exigent aucune migration de type. HOLD existait deja : c'est l'etat de
-- blocage pour conformite, qui n'expire jamais.
