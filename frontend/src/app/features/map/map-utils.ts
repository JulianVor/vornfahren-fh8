import { DisplayMode, MapEvent, MapPlace, MapPlaceInfo, MapQuery, MapScope, Station } from '../../core/models';
import { MapMarker } from '../../shared/genealogy-map.component';

export const ORIGIN_LABEL: Record<string, string> = {
  MANUAL: 'manuell erfasst', GOV: 'aus dem GOV', GEDCOM_IMPORT: 'aus GEDCOM (ungeprüft)', SAMPLE: 'Beispieldaten',
};

/** Ereignisgruppen der Familienlandkarte (Anzeigename → Ereignistypen). */
export const EVENT_GROUPS: { key: string; label: string; icon: string; types: string[] }[] = [
  { key: 'birth', label: 'Geburten', icon: 'child_care', types: ['BIRT'] },
  { key: 'baptism', label: 'Taufen', icon: 'water_drop', types: ['CHR', 'BAPM', 'CHRA'] },
  { key: 'marriage', label: 'Heiraten', icon: 'favorite', types: ['MARR'] },
  { key: 'residence', label: 'Wohnorte', icon: 'home', types: ['RESI'] },
  { key: 'death', label: 'Sterbefälle', icon: 'sentiment_dissatisfied', types: ['DEAT'] },
  { key: 'burial', label: 'Bestattungen', icon: 'church', types: ['BURI', 'CREM'] },
];

export const EVENT_ICON: Record<string, string> = {
  BIRT: 'child_care', CHR: 'water_drop', BAPM: 'water_drop', CHRA: 'water_drop', MARR: 'favorite', RESI: 'home', DEAT: 'sentiment_dissatisfied',
  BURI: 'church', CREM: 'church', OCCU: 'work', EMIG: 'flight_takeoff', IMMI: 'flight_land',
};

/** Ort einer Station in der gewählten Anzeigeart; ohne belegte historische Angabe wird nichts erfunden. */
export function stationPlaceText(s: Station, mode: DisplayMode): string {
  const p = s.place;
  if (!p) { return s.placeOriginal ?? ''; }
  if (mode === 'historic') { return p.historicalLabel ?? s.placeOriginal ?? p.modernLabel; }
  return p.modernLabel || s.placeOriginal || p.name;
}

export function stationDateText(s: Station): string {
  return s.dateOriginal?.trim() || 'Datum unbekannt';
}

/** Listenzeile: "1854 – Geburt – Neugraben, Königreich Hannover" */
export function stationLine(s: Station, mode: DisplayMode): string {
  const parts = [s.dateKnown && s.sortYear != null && !s.dateApproximate ? String(s.sortYear) : stationDateText(s), s.label];
  const place = stationPlaceText(s, mode);
  parts.push(place || 'ohne Ortsangabe');
  return parts.join(' – ');
}

function historicNote(p: MapPlaceInfo, s: Station): string {
  if (p.historicalLabel) { return p.historicalLabel + (p.certainty === 'POSSIBLE' ? ' (möglich – unscharfe Zeitangaben)' : ''); }
  if (!s.dateKnown) { return 'Ereignisdatum unbekannt – keine historische Zuordnung möglich'; }
  return 'nicht belegt';
}

/** Marker der Lebensstationen: mehrere Stationen am selben Ort ergeben einen gemeinsamen Marker. */
export function buildStationMarkers(stations: Station[], mode: DisplayMode): MapMarker[] {
  const groups = new Map<string, Station[]>();
  for (const s of stations) {
    if (s.hasCoordinates && s.place) {
      const list = groups.get(s.place.placeId) ?? [];
      list.push(s);
      groups.set(s.place.placeId, list);
    }
  }
  const markers: MapMarker[] = [];
  for (const [placeId, list] of groups) {
    const p = list[0].place!;
    const rows: MapMarker['popup']['rows'] = [];
    for (const s of list) {
      rows.push({ label: String(s.number), text: `${stationDateText(s)} – ${s.label}`, action: `station:${s.number}` });
      rows.push({ label: 'Historisch', text: historicNote(p, s), muted: !p.historicalLabel });
      if (s.withPartner) { rows.push({ label: 'Mit', text: s.withPartner, muted: true }); }
      if (s.conflict) { rows.push({ text: '⚠ ' + s.conflict, muted: true }); }
    }
    rows.push({ label: 'Heute', text: p.modernLabel });
    if (p.original && p.original !== p.name) { rows.push({ label: 'Ursprüngliche Angabe', text: p.original, muted: true }); }
    for (const n of p.notes ?? []) { rows.push({ text: n, muted: true }); }
    if (p.positionFromGov) { rows.push({ text: GOV_POSITION, muted: true }); }
    rows.push({ label: 'Quelle', text: [p.origin ? ORIGIN_LABEL[p.origin] : null, ...(p.sources ?? [])].filter(Boolean).join('; ') || 'keine Angabe', muted: true });
    markers.push({
      id: placeId, lat: p.latitude!, lon: p.longitude!, label: String(list[0].number), extra: list.length - 1,
      title: `${p.name}: ${list.map(s => s.label).join(', ')}`,
      popup: { title: p.name, subtitle: `${list.length} ${list.length === 1 ? 'Ereignis' : 'Ereignisse'} an diesem Ort`, rows },
    });
  }
  return markers;
}

/**
 * Verbindungslinie in zeitlicher Reihenfolge der bekannten, datierten Stationen mit Koordinaten (aufeinanderfolgende Stationen
 * am selben Ort ergeben keine Linie). Nur Visualisierung - keine belegte Reiseroute.
 */
export function buildJourneyLine(stations: Station[]): [number, number][][] {
  const pts: [number, number][] = [];
  let lastPlace = '';
  for (const s of stations) {
    if (s.hasCoordinates && s.place && s.dateKnown && s.place.placeId !== lastPlace) {
      pts.push([s.place.latitude!, s.place.longitude!]);
      lastPlace = s.place.placeId;
    }
  }
  return pts.length > 1 ? [pts] : [];
}

const GOV_POSITION = 'Lage aus dem GOV – in Family Historian ohne Koordinaten';

/** Marker der Familienlandkarte: ein Marker je Ort mit allen zugeordneten Ereignissen. */
export function buildPlaceMarkers(places: MapPlace[], mode: DisplayMode): MapMarker[] {
  return places.map(p => {
    const rows: MapMarker['popup']['rows'] = [{ label: 'Heute', text: p.modernLabel }];
    if (p.historicalLabels.length) { rows.push({ label: 'Historisch', text: p.historicalLabels.join(' · '), muted: true }); }
    rows.push({ text: `${p.eventCount} ${p.eventCount === 1 ? 'Ereignis' : 'Ereignisse'} · ${p.personCount} ${p.personCount === 1 ? 'Person' : 'Personen'}`, muted: true });
    if (p.positionFromGov) { rows.push({ text: GOV_POSITION, muted: true }); }
    for (const e of p.events) { rows.push(eventRow(e, mode)); }
    if (p.moreEvents) { rows.push({ text: `… und ${p.eventCount - p.events.length} weitere Ereignisse`, muted: true }); }
    return {
      id: p.placeId, lat: p.latitude, lon: p.longitude, label: String(p.eventCount),
      scale: Math.min(1.5, 1 + Math.log10(Math.max(1, p.eventCount)) * 0.25),
      title: `${p.name} (${p.eventCount})`,
      popup: { title: p.name, subtitle: mode === 'historic' && p.historicalLabels.length ? p.historicalLabels[0] : p.modernLabel, rows },
    };
  });
}

function eventRow(e: MapEvent, mode: DisplayMode): MapMarker['popup']['rows'][number] {
  const hist = mode === 'historic' && e.historicalLabel ? ` · ${e.historicalLabel}` : '';
  const text = `${e.dateOriginal ?? 'Datum unbekannt'} – ${e.typeLabel}: ${e.personNames ?? 'unbekannt'}${hist}`;
  return e.personIds.length ? { text, routerLink: ['/personen', e.personIds[0]] } : { text };
}

// ---- Filter der Familienlandkarte ----

export interface MapFilterState {
  scope: MapScope; personId?: string; personName?: string; groups: string[]; fromYear?: number | null; toYear?: number | null;
}

export const DEFAULT_FILTER: MapFilterState = { scope: 'ALL', groups: [], fromYear: null, toYear: null };

/** Übersetzt den Filterzustand in eine API-Anfrage; keine Auswahl bei Ereignissen = alle Ereignisse. */
export function filterToQuery(f: MapFilterState, bbox?: string): MapQuery {
  const types = f.groups.flatMap(k => EVENT_GROUPS.find(g => g.key === k)?.types ?? []);
  return {
    scope: f.scope, personId: f.scope === 'ALL' ? undefined : f.personId,
    fromYear: f.fromYear ?? undefined, toYear: f.toYear ?? undefined, eventTypes: types.length ? types : undefined, bbox,
  };
}

export function isFilterComplete(f: MapFilterState): boolean {
  return f.scope === 'ALL' || !!f.personId;
}

export function bboxText(v: { minLon: number; minLat: number; maxLon: number; maxLat: number }): string {
  // leicht erweitern, damit Marker am Rand nicht flackern
  const padLon = (v.maxLon - v.minLon) * 0.1;
  const padLat = (v.maxLat - v.minLat) * 0.1;
  // Laenge bis 180, Breite nur bis 90 - sonst lehnt der Server weit herausgezoomte Ausschnitte ab
  return [v.minLon - padLon, v.minLat - padLat, v.maxLon + padLon, v.maxLat + padLat]
    .map((n, i) => Math.max(i % 2 ? -90 : -180, Math.min(i % 2 ? 90 : 180, n)).toFixed(5)).join(',');
}
