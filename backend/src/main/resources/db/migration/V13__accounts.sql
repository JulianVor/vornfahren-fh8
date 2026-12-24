-- Anmeldung: Konten, Zugang je Stammbaum (Bereich) und Einladungen
CREATE TABLE accounts (
    id            uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    email         varchar(254) NOT NULL,
    display_name  varchar(100) NOT NULL,
    password_hash varchar(100) NOT NULL,
    created_at    timestamptz  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_accounts_email ON accounts (lower(email));

-- root_person_id ohne Fremdschluessel: die Synchronisierung loescht Personen und legt sie mit derselben Kennung neu an
CREATE TABLE tree_members (
    tree_id        uuid        NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    account_id     uuid        NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    role           varchar(10) NOT NULL,
    root_person_id uuid,
    created_at     timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (tree_id, account_id),
    CONSTRAINT chk_tree_member_role CHECK (role IN ('OWNER', 'MEMBER'))
);
CREATE INDEX idx_tree_members_account ON tree_members (account_id);

CREATE TABLE invitations (
    id         uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tree_id    uuid         NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    name       varchar(100) NOT NULL,
    token_hash varchar(64)  NOT NULL UNIQUE,
    created_by uuid         NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    created_at timestamptz  NOT NULL DEFAULT now(),
    expires_at timestamptz  NOT NULL,
    used_at    timestamptz,
    used_by    uuid         REFERENCES accounts (id) ON DELETE SET NULL
);
CREATE INDEX idx_invitations_tree ON invitations (tree_id);

-- Schluessel, mit dem die "angemeldet bleiben"-Kennung unterschrieben wird
CREATE TABLE app_secrets (
    name  varchar(40)  PRIMARY KEY,
    value varchar(100) NOT NULL
);

-- Zwei Konten duerfen je ein Projekt gleichen Namens haben
ALTER TABLE fh_mirror DROP CONSTRAINT fh_mirror_project_key;
