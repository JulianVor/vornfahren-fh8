-- Der GOV-Zwischenspeicher enthaelt Ortstypen aus einer aelteren Zuordnung (Gerichte und Kirchen standen als "Sonstiges"
-- darin und wurden dadurch wie politische Zugehoerigkeiten behandelt). Alle Eintraege gelten als veraltet und werden beim
-- naechsten Zugriff neu geladen; ist der GOV nicht erreichbar, bleiben sie weiter nutzbar.
UPDATE gov_objects SET fetched_at = TIMESTAMPTZ '1970-01-01';
