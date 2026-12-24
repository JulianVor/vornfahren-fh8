-- Wurzelperson je Stammbaum (Ausgangspunkt fuer Stammbaumansicht und Verwandtschaftsangaben)
ALTER TABLE trees ADD COLUMN root_person_id uuid REFERENCES persons (id) ON DELETE SET NULL;

-- Eigene Entscheidungen zu Nachnamen-Schreibweisen: gehoeren zusammen (same = true) oder ausdruecklich nicht (false).
-- name_a/name_b sind kleingeschrieben und alphabetisch geordnet.
CREATE TABLE surname_decisions (
    tree_id    uuid         NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    name_a     varchar(300) NOT NULL,
    name_b     varchar(300) NOT NULL,
    same       boolean      NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    PRIMARY KEY (tree_id, name_a, name_b),
    CONSTRAINT chk_surname_pair CHECK (name_a < name_b)
);
