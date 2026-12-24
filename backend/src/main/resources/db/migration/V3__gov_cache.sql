-- V3: lokaler Cache der GOV-Daten (Modul gov). Globaler Cache, nicht baumbezogen.

CREATE TABLE gov_objects (
    gov_id       varchar(60) PRIMARY KEY,
    primary_name varchar(300),
    latitude     numeric(9, 6),
    longitude    numeric(9, 6),
    status       varchar(12) NOT NULL DEFAULT 'OK',
    fetched_at   timestamptz NOT NULL
);

CREATE TABLE gov_object_names (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    gov_id     varchar(60)  NOT NULL REFERENCES gov_objects (gov_id) ON DELETE CASCADE,
    name       varchar(300) NOT NULL,
    language   varchar(10),
    begin_text varchar(100),
    end_text   varchar(100)
);
CREATE INDEX idx_gov_names_gov ON gov_object_names (gov_id);
CREATE INDEX idx_gov_names_trgm ON gov_object_names USING gin (lower(name) gin_trgm_ops);

CREATE TABLE gov_object_types (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    gov_id     varchar(60) NOT NULL REFERENCES gov_objects (gov_id) ON DELETE CASCADE,
    type_code  varchar(60) NOT NULL,
    begin_text varchar(100),
    end_text   varchar(100)
);
CREATE INDEX idx_gov_types_gov ON gov_object_types (gov_id);

-- Beziehung zu einem uebergeordneten GOV-Objekt (Verwaltungszugehoerigkeit) mit Zeitraum
CREATE TABLE gov_object_relations (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    gov_id         varchar(60) NOT NULL REFERENCES gov_objects (gov_id) ON DELETE CASCADE,
    parent_gov_id  varchar(60) NOT NULL,
    relation_type  varchar(60) NOT NULL,
    begin_text     varchar(100),
    end_text       varchar(100)
);
CREATE INDEX idx_gov_rel_gov ON gov_object_relations (gov_id);

CREATE TABLE gov_search_cache (
    query_key  varchar(300) PRIMARY KEY,
    result_ids text        NOT NULL,
    fetched_at timestamptz NOT NULL
);
