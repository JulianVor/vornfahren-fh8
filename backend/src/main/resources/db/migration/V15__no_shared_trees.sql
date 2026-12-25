-- Stammbäume werden nicht geteilt: jeder gehört genau einem Konto. Bisherige Zugänge zum Mitlesen entfallen,
-- die Konten selbst bleiben und können eigene Daten synchronisieren.
DELETE FROM tree_members WHERE role <> 'OWNER';
ALTER TABLE tree_members DROP CONSTRAINT tree_members_pkey;
ALTER TABLE tree_members DROP COLUMN role, DROP COLUMN root_person_id, ADD PRIMARY KEY (tree_id);
ALTER TABLE tree_members RENAME TO tree_owners;
ALTER INDEX idx_tree_members_account RENAME TO idx_tree_owners_account;

-- Einladungen gibt es nicht mehr: Wer den Einrichtungscode kennt, registriert sich selbst
DROP TABLE invitations;
