-- V1: Basis - Staemme (Trees), GEDCOM-Importe, historische Ortsverwaltung
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE trees (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name        varchar(200) NOT NULL,
    description text,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now()
);

-- GEDCOM-Importe ------------------------------------------------------------
CREATE TABLE gedcom_imports (
    id                      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tree_id                 uuid         NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    status                  varchar(20)  NOT NULL,
    file_name               varchar(500) NOT NULL,
    file_size               bigint       NOT NULL,
    file_hash               varchar(64)  NOT NULL,
    stored_path             varchar(1000),
    charset                 varchar(40),
    gedcom_version          varchar(20),
    source_system           varchar(200),
    persons_count           integer      NOT NULL DEFAULT 0,
    families_count          integer      NOT NULL DEFAULT 0,
    events_count            integer      NOT NULL DEFAULT 0,
    sources_count           integer      NOT NULL DEFAULT 0,
    media_count             integer      NOT NULL DEFAULT 0,
    notes_count             integer      NOT NULL DEFAULT 0,
    places_count            integer      NOT NULL DEFAULT 0,
    unknown_tags_count      integer      NOT NULL DEFAULT 0,
    probable_duplicates     integer      NOT NULL DEFAULT 0,
    duplicate_of_import_id  uuid REFERENCES gedcom_imports (id) ON DELETE SET NULL,
    error_message           text,
    created_at              timestamptz  NOT NULL DEFAULT now(),
    confirmed_at            timestamptz
);
CREATE INDEX idx_gedcom_imports_tree ON gedcom_imports (tree_id);
CREATE INDEX idx_gedcom_imports_hash ON gedcom_imports (tree_id, file_hash);

CREATE TABLE import_warnings (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    import_id   uuid         NOT NULL REFERENCES gedcom_imports (id) ON DELETE CASCADE,
    severity    varchar(10)  NOT NULL,
    code        varchar(60)  NOT NULL,
    message     text         NOT NULL,
    line_no     integer,
    record_xref varchar(60),
    sort_order  integer      NOT NULL DEFAULT 0
);
CREATE INDEX idx_import_warnings_import ON import_warnings (import_id, sort_order);

-- Unbekannte/nicht abgebildete GEDCOM-Strukturen (verlustfreier Roundtrip)
CREATE TABLE gedcom_raw_records (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tree_id     uuid         NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    owner_type  varchar(12)  NOT NULL,
    owner_id    uuid         NOT NULL,
    parent_path varchar(60)  NOT NULL DEFAULT '',
    raw_text    text         NOT NULL,
    sort_order  integer      NOT NULL DEFAULT 0
);
CREATE INDEX idx_raw_records_owner ON gedcom_raw_records (owner_id);
CREATE INDEX idx_raw_records_tree ON gedcom_raw_records (tree_id);

-- Historische Orte ----------------------------------------------------------
CREATE TABLE place_types (
    code     varchar(30) PRIMARY KEY,
    label_de varchar(100) NOT NULL,
    rank     integer      NOT NULL
);

-- HistoricalPlace: geografische Identitaet eines Ortes (ohne Namen/Zugehoerigkeit)
CREATE TABLE places (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tree_id    uuid        NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    type_code  varchar(30) REFERENCES place_types (code),
    latitude   numeric(9, 6),
    longitude  numeric(9, 6),
    notes      text,
    origin     varchar(20) NOT NULL DEFAULT 'MANUAL',
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_places_tree ON places (tree_id);

-- PlaceName: historische Namen, mehrsprachig, mit unscharfem Gueltigkeitszeitraum
CREATE TABLE place_names (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    place_id       uuid         NOT NULL REFERENCES places (id) ON DELETE CASCADE,
    name           varchar(300) NOT NULL,
    language       varchar(10),
    name_type      varchar(20)  NOT NULL DEFAULT 'OFFICIAL',
    validity       varchar(10)  NOT NULL DEFAULT 'DATED',
    start_text     varchar(100),
    start_earliest date,
    start_latest   date,
    end_text       varchar(100),
    end_earliest   date,
    end_latest     date,
    origin         varchar(20)  NOT NULL DEFAULT 'MANUAL',
    confidence     varchar(12)  NOT NULL DEFAULT 'CERTAIN',
    note           text
);
CREATE INDEX idx_place_names_place ON place_names (place_id);
CREATE INDEX idx_place_names_trgm ON place_names USING gin (lower(name) gin_trgm_ops);

-- PlaceAffiliation: Zugehoerigkeit (politisch/administrativ) zu einem uebergeordneten Ort in einem Zeitraum
CREATE TABLE place_affiliations (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    place_id        uuid        NOT NULL REFERENCES places (id) ON DELETE CASCADE,
    parent_place_id uuid        NOT NULL REFERENCES places (id) ON DELETE CASCADE,
    kind            varchar(20) NOT NULL DEFAULT 'ADMINISTRATIVE',
    validity        varchar(10) NOT NULL DEFAULT 'DATED',
    start_text      varchar(100),
    start_earliest  date,
    start_latest    date,
    end_text        varchar(100),
    end_earliest    date,
    end_latest      date,
    origin          varchar(20) NOT NULL DEFAULT 'MANUAL',
    confidence      varchar(12) NOT NULL DEFAULT 'CERTAIN',
    note            text,
    CONSTRAINT chk_affiliation_not_self CHECK (place_id <> parent_place_id)
);
CREATE INDEX idx_place_aff_place ON place_affiliations (place_id);
CREATE INDEX idx_place_aff_parent ON place_affiliations (parent_place_id);

-- PlaceHistory: Ereignisse der Ortsgeschichte (Eingemeindung, Umbenennung, ...)
CREATE TABLE place_histories (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    place_id         uuid        NOT NULL REFERENCES places (id) ON DELETE CASCADE,
    event_type       varchar(30) NOT NULL,
    date_text        varchar(100),
    date_earliest    date,
    date_latest      date,
    description      text,
    related_place_id uuid REFERENCES places (id) ON DELETE SET NULL,
    origin           varchar(20) NOT NULL DEFAULT 'MANUAL'
);
CREATE INDEX idx_place_hist_place ON place_histories (place_id);

-- PlaceExternalIdentifier: z.B. GOV-Kennung
CREATE TABLE place_external_identifiers (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    place_id   uuid         NOT NULL REFERENCES places (id) ON DELETE CASCADE,
    system     varchar(30)  NOT NULL,
    identifier varchar(100) NOT NULL,
    uri        varchar(500),
    UNIQUE (place_id, system, identifier)
);
CREATE INDEX idx_place_ext_lookup ON place_external_identifiers (system, identifier);

-- PlaceSource: Belege fuer Orte, Namen, Zugehoerigkeiten, Ortsgeschichte
CREATE TABLE place_sources (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    place_id    uuid        NOT NULL REFERENCES places (id) ON DELETE CASCADE,
    target_type varchar(20) NOT NULL DEFAULT 'PLACE',
    target_id   uuid,
    source_id   uuid,
    reference   varchar(1000),
    url         varchar(1000),
    attribution text
);
CREATE INDEX idx_place_sources_place ON place_sources (place_id);
