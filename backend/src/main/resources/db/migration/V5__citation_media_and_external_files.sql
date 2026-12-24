-- V5: Dokumente an Quellenangaben, Quellenangaben an Namen, Medien als Verweis auf lokale Dateien

-- Beleg zu einem bestimmten Namen der Person (zusaetzlich zu person_id)
ALTER TABLE citations ADD COLUMN name_id uuid REFERENCES person_names (id) ON DELETE CASCADE;
CREATE INDEX idx_citations_name ON citations (name_id);

-- Datei ausserhalb der Anwendung (wird nur verknuepft, nie veraendert oder geloescht)
ALTER TABLE media ADD COLUMN external_path varchar(1000);

-- Dokumente koennen auch an Quellenangaben (Zitaten) haengen
ALTER TABLE media_links ADD COLUMN citation_id uuid REFERENCES citations (id) ON DELETE CASCADE;
CREATE INDEX idx_media_links_citation ON media_links (citation_id);
ALTER TABLE media_links DROP CONSTRAINT chk_media_link_target;
ALTER TABLE media_links ADD CONSTRAINT chk_media_link_target CHECK ((person_id IS NOT NULL)::int + (family_id IS NOT NULL)::int
    + (event_id IS NOT NULL)::int + (source_id IS NOT NULL)::int + (citation_id IS NOT NULL)::int = 1);
