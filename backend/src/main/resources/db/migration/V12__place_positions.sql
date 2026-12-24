-- Lage eines Ortes fuer die Karten: seine eigenen Koordinaten (aus Family Historian), sonst ersatzweise die des
-- zugeordneten GOV-Objekts. In places wird nichts geschrieben; sobald eigene Koordinaten da sind, gelten diese.
CREATE VIEW place_positions AS
SELECT p.id,
       CASE WHEN p.latitude IS NOT NULL AND p.longitude IS NOT NULL THEN p.latitude ELSE g.latitude END   AS latitude,
       CASE WHEN p.latitude IS NOT NULL AND p.longitude IS NOT NULL THEN p.longitude ELSE g.longitude END AS longitude,
       g.latitude IS NOT NULL                                                                            AS from_gov
FROM places p
LEFT JOIN LATERAL (
    SELECT o.latitude, o.longitude
    FROM place_external_identifiers e
    JOIN gov_objects o ON o.gov_id = e.identifier
    WHERE e.place_id = p.id AND e.system = 'GOV' AND o.latitude IS NOT NULL AND o.longitude IS NOT NULL
      AND (p.latitude IS NULL OR p.longitude IS NULL)
    ORDER BY e.identifier
    LIMIT 1
) g ON true;
