-- Dateien aus Family Historian. Der Inhalt liegt im Medienverzeichnis unter seiner Prüfsumme (gleiche Dateien nur
-- einmal); hier steht je Stammbaum, unter welchem Pfad das Projekt sie verknüpft.
CREATE TABLE fh_files (
    tree_id       uuid          NOT NULL REFERENCES trees (id) ON DELETE CASCADE,
    path          varchar(1000) NOT NULL,
    size          bigint        NOT NULL,
    modified      bigint        NOT NULL,
    sha256        varchar(64)   NOT NULL,
    content_type  varchar(150)  NOT NULL,
    -- seit wann das Projekt den Pfad nicht mehr verknüpft; danach noch eine Weile aufgehoben
    missing_since timestamptz,
    PRIMARY KEY (tree_id, path)
);
CREATE INDEX fh_files_sha256 ON fh_files (sha256);
CREATE INDEX media_tree_ref ON media (tree_id, original_file_ref);
