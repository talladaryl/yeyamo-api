-- P5 palier 2 : la réservation porte ses propres conditions, et sa présence.
--
-- **Pourquoi copier.** Les règles d'annulation et de retard doivent être celles qui
-- étaient annoncées **au moment de la réservation**. Les lire sur l'offre les ferait
-- changer sous les pieds de l'acheteur dès que le partenaire modifie son offre. La
-- réservation garde donc sa copie, et c'est elle que le service lit.

ALTER TABLE bookings ADD COLUMN IF NOT EXISTS offer_id UUID;
ALTER TABLE bookings ADD COLUMN IF NOT EXISTS offer_kind VARCHAR(20);
ALTER TABLE bookings ADD COLUMN IF NOT EXISTS deposit_rate INTEGER;
ALTER TABLE bookings ADD COLUMN IF NOT EXISTS cancellation_window VARCHAR(20);
ALTER TABLE bookings ADD COLUMN IF NOT EXISTS late_tolerance_minutes INTEGER;
ALTER TABLE bookings ADD COLUMN IF NOT EXISTS slot_starts_at TIMESTAMP WITH TIME ZONE;

-- Ce qui reste acquis au partenaire : acompte gardé d'une annulation tardive, ou
-- montant d'une absence. P6 comptera ses revenus dessus, sans avoir à redériver la
-- règle qui l'a produit.
ALTER TABLE bookings ADD COLUMN IF NOT EXISTS amount_retained NUMERIC(12,2) NOT NULL DEFAULT 0;

-- La présence : contrôlée au QR, ou marquée à la main par le partenaire.
ALTER TABLE bookings ADD COLUMN IF NOT EXISTS checked_in_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE bookings ADD COLUMN IF NOT EXISTS attendance_marked_by VARCHAR(120);

ALTER TABLE bookings ADD CONSTRAINT ck_bookings_offer_kind
    CHECK (offer_kind IS NULL OR offer_kind IN ('ACTIVITY', 'TABLE'));
ALTER TABLE bookings ADD CONSTRAINT ck_bookings_cancellation_window
    CHECK (cancellation_window IS NULL
        OR cancellation_window IN ('MINUTES_30', 'HOURS_2', 'HOURS_24', 'HOURS_48'));
ALTER TABLE bookings ADD CONSTRAINT ck_bookings_retained CHECK (amount_retained >= 0);

CREATE INDEX IF NOT EXISTS idx_bookings_offer ON bookings (offer_id, status);
CREATE INDEX IF NOT EXISTS idx_bookings_slot_attendance ON bookings (slot_id, checked_in_at);
