-- Gespiegelte Family-Historian-Projekte: je Projekt ein Stammbaum, der beim Synchronisieren neu aufgebaut wird.
CREATE TABLE fh_mirror (
    tree_id       uuid          PRIMARY KEY REFERENCES trees (id) ON DELETE CASCADE,
    project       varchar(300)  NOT NULL UNIQUE,
    source_path   varchar(1000) NOT NULL,
    file_hash     varchar(64)   NOT NULL,
    file_modified timestamptz,
    synced_at     timestamptz   NOT NULL,
    persons       integer       NOT NULL,
    families      integer       NOT NULL,
    events        integer       NOT NULL
);
