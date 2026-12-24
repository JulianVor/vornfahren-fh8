-- Kartenfunktionen: Ereignisse eines Stammbaums mit Ort sowie Orte mit Koordinaten schnell finden
CREATE INDEX idx_events_tree_place ON events (tree_id, place_id) WHERE place_id IS NOT NULL;
CREATE INDEX idx_events_tree_date ON events (tree_id, date_earliest);
CREATE INDEX idx_places_tree_geo ON places (tree_id, latitude, longitude) WHERE latitude IS NOT NULL AND longitude IS NOT NULL;
