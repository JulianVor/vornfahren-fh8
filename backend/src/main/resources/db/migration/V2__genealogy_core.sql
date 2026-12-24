-- V2: Personen, Namen, Familien, Ereignisse, Quellen, Zitate, Medien

CREATE TABLE persons (
    id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tree_id            uuid         NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    sex                varchar(10)  NOT NULL DEFAULT 'UNKNOWN',
    notes              text,
    -- Lese-Zusammenfassung (wird vom Service aus Namen/Ereignissen abgeleitet)
    display_name       varchar(400) NOT NULL DEFAULT '',
    sort_surname       varchar(200) NOT NULL DEFAULT '',
    sort_given         varchar(200) NOT NULL DEFAULT '',
    birth_original     varchar(200),
    birth_year_from    integer,
    birth_year_to      integer,
    birth_place        varchar(500),
    death_original     varchar(200),
    death_year_from    integer,
    death_year_to      integer,
    death_place        varchar(500),
    gedcom_xref        varchar(60),
    import_id          uuid REFERENCES gedcom_imports (id) ON DELETE SET NULL,
    import_fingerprint varchar(64),
    created_at         timestamptz  NOT NULL DEFAULT now(),
    updated_at         timestamptz  NOT NULL DEFAULT now(),
    version            bigint       NOT NULL DEFAULT 0
);
CREATE INDEX idx_persons_tree_name ON persons (tree_id, sort_surname, sort_given);
CREATE INDEX idx_persons_tree_birth ON persons (tree_id, birth_year_from);
CREATE INDEX idx_persons_tree_death ON persons (tree_id, death_year_from);
CREATE INDEX idx_persons_tree_fp ON persons (tree_id, import_fingerprint);
CREATE INDEX idx_persons_tree_xref ON persons (tree_id, gedcom_xref);
CREATE INDEX idx_persons_display_trgm ON persons USING gin (lower(display_name) gin_trgm_ops);
CREATE INDEX idx_persons_birthplace_trgm ON persons USING gin (lower(birth_place) gin_trgm_ops);
CREATE INDEX idx_persons_deathplace_trgm ON persons USING gin (lower(death_place) gin_trgm_ops);

CREATE TABLE person_names (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    person_id     uuid        NOT NULL REFERENCES persons (id) ON DELETE CASCADE,
    name_type     varchar(20) NOT NULL DEFAULT 'BIRTH',
    given         varchar(300),
    surname       varchar(300),
    prefix        varchar(100),
    suffix        varchar(100),
    nickname      varchar(200),
    original_text varchar(600),
    is_primary    boolean     NOT NULL DEFAULT false,
    sort_order    integer     NOT NULL DEFAULT 0,
    note          text
);
CREATE INDEX idx_person_names_person ON person_names (person_id);
CREATE INDEX idx_person_names_given_trgm ON person_names USING gin (lower(coalesce(given, '')) gin_trgm_ops);
CREATE INDEX idx_person_names_surname_trgm ON person_names USING gin (lower(coalesce(surname, '')) gin_trgm_ops);

-- Familien sind eigenstaendige Entitaeten; Mitglieder haben Rolle und Beziehungstyp
CREATE TABLE families (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tree_id          uuid        NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    partnership_type varchar(20) NOT NULL DEFAULT 'UNKNOWN',
    status           varchar(20) NOT NULL DEFAULT 'UNKNOWN',
    notes            text,
    gedcom_xref      varchar(60),
    import_id        uuid REFERENCES gedcom_imports (id) ON DELETE SET NULL,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    version          bigint      NOT NULL DEFAULT 0
);
CREATE INDEX idx_families_tree ON families (tree_id);
CREATE INDEX idx_families_tree_xref ON families (tree_id, gedcom_xref);

CREATE TABLE family_members (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    family_id      uuid        NOT NULL REFERENCES families (id) ON DELETE CASCADE,
    person_id      uuid        NOT NULL REFERENCES persons (id) ON DELETE CASCADE,
    role           varchar(10) NOT NULL,
    child_relation varchar(12),
    position       integer     NOT NULL DEFAULT 0,
    CONSTRAINT uq_family_member UNIQUE (family_id, person_id),
    CONSTRAINT chk_member_role CHECK (role IN ('PARTNER', 'CHILD')),
    CONSTRAINT chk_member_relation CHECK ((role = 'CHILD') = (child_relation IS NOT NULL))
);
CREATE INDEX idx_family_members_person ON family_members (person_id, role);
CREATE INDEX idx_family_members_family ON family_members (family_id, role, position);

-- Quellen
CREATE TABLE sources (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tree_id     uuid         NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    title       varchar(500) NOT NULL,
    author      varchar(300),
    publication varchar(500),
    repository  varchar(300),
    url         varchar(1000),
    notes       text,
    gedcom_xref varchar(60),
    import_id   uuid REFERENCES gedcom_imports (id) ON DELETE SET NULL,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX idx_sources_tree ON sources (tree_id);
CREATE INDEX idx_sources_title_trgm ON sources USING gin (lower(title) gin_trgm_ops);
ALTER TABLE place_sources ADD CONSTRAINT fk_place_sources_source FOREIGN KEY (source_id) REFERENCES sources (id) ON DELETE SET NULL;

-- Ereignisse (Person ODER Familie); Datum immer mit Originaltext
CREATE TABLE events (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tree_id        uuid        NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    person_id      uuid REFERENCES persons (id) ON DELETE CASCADE,
    family_id      uuid REFERENCES families (id) ON DELETE CASCADE,
    type           varchar(20) NOT NULL,
    custom_type    varchar(200),
    date_original  varchar(200),
    date_qualifier varchar(20),
    date_calendar  varchar(20) NOT NULL DEFAULT 'GREGORIAN',
    date_earliest  date,
    date_latest    date,
    date_parsed    boolean     NOT NULL DEFAULT true,
    place_id       uuid REFERENCES places (id) ON DELETE SET NULL,
    place_original varchar(1000),
    description    text,
    notes          text,
    sort_order     integer     NOT NULL DEFAULT 0,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT chk_event_owner CHECK ((person_id IS NOT NULL)::int + (family_id IS NOT NULL)::int = 1)
);
CREATE INDEX idx_events_person ON events (person_id, type);
CREATE INDEX idx_events_family ON events (family_id, type);
CREATE INDEX idx_events_place ON events (place_id);
CREATE INDEX idx_events_tree ON events (tree_id);

-- Zitate: konkreter Beleg einer Quelle fuer Person, Familie oder Ereignis
CREATE TABLE citations (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tree_id    uuid        NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    source_id  uuid        NOT NULL REFERENCES sources (id) ON DELETE CASCADE,
    person_id  uuid REFERENCES persons (id) ON DELETE CASCADE,
    family_id  uuid REFERENCES families (id) ON DELETE CASCADE,
    event_id   uuid REFERENCES events (id) ON DELETE CASCADE,
    page       varchar(500),
    quality    smallint,
    data_text  text,
    notes      text,
    sort_order integer     NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT chk_citation_target CHECK ((person_id IS NOT NULL)::int + (family_id IS NOT NULL)::int + (event_id IS NOT NULL)::int = 1)
);
CREATE INDEX idx_citations_source ON citations (source_id);
CREATE INDEX idx_citations_person ON citations (person_id);
CREATE INDEX idx_citations_family ON citations (family_id);
CREATE INDEX idx_citations_event ON citations (event_id);

-- Medien (Fotos, Dokumente)
CREATE TABLE media (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tree_id           uuid         NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    title             varchar(500),
    original_file_ref varchar(1000),
    stored_file       varchar(500),
    content_type      varchar(150),
    file_size         bigint,
    sha256            varchar(64),
    notes             text,
    gedcom_xref       varchar(60),
    import_id         uuid REFERENCES gedcom_imports (id) ON DELETE SET NULL,
    created_at        timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX idx_media_tree ON media (tree_id);

CREATE TABLE media_links (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    media_id   uuid    NOT NULL REFERENCES media (id) ON DELETE CASCADE,
    person_id  uuid REFERENCES persons (id) ON DELETE CASCADE,
    family_id  uuid REFERENCES families (id) ON DELETE CASCADE,
    event_id   uuid REFERENCES events (id) ON DELETE CASCADE,
    source_id  uuid REFERENCES sources (id) ON DELETE CASCADE,
    is_primary boolean NOT NULL DEFAULT false,
    sort_order integer NOT NULL DEFAULT 0,
    CONSTRAINT chk_media_link_target CHECK ((person_id IS NOT NULL)::int + (family_id IS NOT NULL)::int
        + (event_id IS NOT NULL)::int + (source_id IS NOT NULL)::int = 1)
);
CREATE INDEX idx_media_links_media ON media_links (media_id);
CREATE INDEX idx_media_links_person ON media_links (person_id);
CREATE INDEX idx_media_links_family ON media_links (family_id);
CREATE INDEX idx_media_links_event ON media_links (event_id);
CREATE INDEX idx_media_links_source ON media_links (source_id);
