-- P2 : la piece d'identite du responsable porte un type de piece et une face.
ALTER TABLE partner_documents ADD COLUMN identity_document_kind VARCHAR(20);
ALTER TABLE partner_documents ADD COLUMN document_side VARCHAR(10);

ALTER TABLE partner_documents ADD CONSTRAINT ck_partner_document_kind
    CHECK (identity_document_kind IN ('NATIONAL_ID_CARD', 'PASSPORT'));
ALTER TABLE partner_documents ADD CONSTRAINT ck_partner_document_side
    CHECK (document_side IN ('FRONT', 'BACK'));

CREATE INDEX idx_partner_documents_identity
    ON partner_documents (partner_id, document_type, identity_document_kind, document_side);

-- Les types de piece acceptes et leurs faces sont configures, pas codes en dur.
ALTER TABLE country_kyc_requirements ADD COLUMN accepted_kinds VARCHAR(200);

-- Exigence unique de la V1, valable pour tous les pays et tous les types de partenaire.
-- '**' et '*' sont les jokers lus par CountryKycRequirementsService quand aucune
-- regle propre au pays et au type n'existe.
INSERT INTO country_kyc_requirements
    (id, country_code, partner_type, document_type, required, validity_period_days,
     description, active, configuration_version, accepted_kinds, created_at, updated_at)
VALUES
    ('11111111-1111-4111-8111-111111111111', '**', '*', 'OWNER_IDENTITY', TRUE, NULL,
     'Piece d''identite du responsable', TRUE, 1,
     'NATIONAL_ID_CARD:FRONT,BACK|PASSPORT:FRONT', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
