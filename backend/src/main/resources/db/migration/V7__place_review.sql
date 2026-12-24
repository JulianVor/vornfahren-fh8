-- Arbeitsstand der GOV-Zuordnung je Ort: Entscheidungen bleiben gespeichert und werden nie ungefragt neu gestellt.
-- Orte ohne Zeile gelten als ungeprueft.
CREATE TABLE place_review (
    place_id         uuid PRIMARY KEY REFERENCES places (id) ON DELETE CASCADE,
    tree_id          uuid        NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    status           varchar(20) NOT NULL,
    reason           varchar(500),
    candidates       text,
    flagged          boolean     NOT NULL DEFAULT false,
    rules_version    integer     NOT NULL DEFAULT 0,
    checked_at       timestamptz,
    decided_at       timestamptz,
    -- Stand vor der letzten Entscheidung (fuer "Rueckgaengig")
    previous_status  varchar(20),
    previous_gov_id  varchar(100),
    previous_flagged boolean     NOT NULL DEFAULT false,
    CONSTRAINT chk_place_review_status CHECK (status IN
        ('UNCHECKED', 'AMBIGUOUS', 'NOT_FOUND', 'AUTO_MATCHED', 'CONFIRMED', 'NO_GOV', 'NOT_A_PLACE', 'DEFERRED'))
);
CREATE INDEX idx_place_review_tree ON place_review (tree_id, status);

-- Bestehende Verknuepfungen: zur Kontrolle (ob selbst gewaehlt oder automatisch gesetzt, ist nicht unterscheidbar)
INSERT INTO place_review (place_id, tree_id, status, reason, rules_version)
SELECT DISTINCT p.id, p.tree_id, 'AUTO_MATCHED', 'Bestehende Verknüpfung – bitte einmal prüfen.', 0
FROM places p
JOIN place_external_identifiers e ON e.place_id = p.id AND e.system = 'GOV'
WHERE p.origin <> 'GOV';
