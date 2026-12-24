-- Beteiligte an fremden Ereignissen (Paten, Zeugen). Quelle sind die aufbewahrten GEDCOM-Strukturen "_SHAR" (Family Tree
-- Maker); sie bleiben fuer den Export unveraendert erhalten, diese Tabelle macht sie in der Anwendung nutzbar.
CREATE TABLE event_participants (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id      uuid        NOT NULL REFERENCES events (id) ON DELETE CASCADE,
    person_id     uuid        NOT NULL REFERENCES persons (id) ON DELETE CASCADE,
    role          varchar(12) NOT NULL,
    role_original varchar(200),
    sort_order    integer     NOT NULL DEFAULT 0,
    CONSTRAINT uq_event_participant UNIQUE (event_id, person_id, role),
    CONSTRAINT chk_participant_role CHECK (role IN ('GODPARENT', 'WITNESS', 'OTHER'))
);
CREATE INDEX idx_event_participants_person ON event_participants (person_id);

-- Uebernahme aus bereits importierten Daten (gleiche Abfrage wie nach jedem neuen Import, siehe EventParticipantService)
INSERT INTO event_participants (event_id, person_id, role, role_original, sort_order)
SELECT e.id, p.id,
       CASE
           WHEN lower(coalesce(s.role_text, '')) ~ '(godparent|godfather|godmother|sponsor|pate|patin)' THEN 'GODPARENT'
           WHEN lower(coalesce(s.role_text, '')) ~ '(witness|zeug)' THEN 'WITNESS'
           ELSE 'OTHER'
       END,
       left(s.role_text, 200), s.sort_order
FROM (SELECT r.owner_id, r.tree_id, r.sort_order,
             substring(r.raw_text FROM '^0 _SHAR @([^@]+)@') AS xref,
             btrim(substring(r.raw_text FROM '[\r\n]1 ROLE ([^\r\n]+)')) AS role_text
      FROM gedcom_raw_records r
      WHERE r.owner_type = 'EVENT' AND r.parent_path = '' AND r.raw_text LIKE '0 \_SHAR @%') s
JOIN events e ON e.id = s.owner_id
JOIN persons p ON p.tree_id = s.tree_id AND p.gedcom_xref = s.xref
    AND p.import_id IS NOT DISTINCT FROM coalesce(
        (SELECT o.import_id FROM persons o WHERE o.id = e.person_id),
        (SELECT o.import_id FROM family_members m JOIN persons o ON o.id = m.person_id WHERE m.family_id = e.family_id ORDER BY m.role DESC, m.position LIMIT 1))
ON CONFLICT (event_id, person_id, role) DO NOTHING;
