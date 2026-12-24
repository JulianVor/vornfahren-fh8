import { BranchMap, BranchPerson, BranchSpot } from '../../core/models';
import { MapMarker, MapPath, MapSegment } from '../../shared/genealogy-map.component';

/**
 * Familienzweige auf der Karte: Farben, Namen der Linien, Filter und Zusammenfassung je Ort. Ein Zweig wird durch den Weg
 * nach oben bezeichnet ("FM" = Vaters Mutter). Die Farben hängen am Weg, nicht an der Reihenfolge: Fehlt eine Linie,
 * behalten die anderen ihre Farbe. Bei den Urgroßeltern teilen sich die zwei Linien eines Großelternteils eine Farbfamilie.
 */
const COLORS: Record<string, string> = {
  F: '#2a78d6', M: '#1baf7a',
  FF: '#2a78d6', FM: '#eb6834', MF: '#1baf7a', MM: '#eda100',
  FFF: '#17538f', FFM: '#64a6ee', FMF: '#a83f14', FMM: '#f6996f', MFF: '#0e6b4a', MFM: '#4fd3a0', MMF: '#8f6000', MMM: '#f7c948',
};

export function branchColor(key: string): string { return COLORS[key] ?? '#77727d'; }

/** "FM" → "Vaters Mutter", "MFF" → "Mutters Vaters Vater" */
export function branchLabel(key: string): string {
  return [...key].map((side, i) => {
    const word = side === 'F' ? 'Vater' : 'Mutter';
    return i < key.length - 1 ? word + 's' : word;
  }).join(' ');
}

export interface BranchPeriod { label: string; from: number | null; to: number | null; }
export const BRANCH_PERIODS: BranchPeriod[] = [
  { label: 'Alle Zeiten', from: null, to: null }, { label: 'vor 1700', from: null, to: 1699 }, { label: '1700–1799', from: 1700, to: 1799 },
  { label: '1800–1899', from: 1800, to: 1899 }, { label: 'ab 1900', from: 1900, to: null },
];

export interface BranchFilter { hidden: ReadonlySet<string>; from: number | null; to: number | null; }
export interface BranchSelection {
  /** verortete Personen, die zum Filter passen */
  shown: BranchPerson[];
  /** passen zum Filter, haben aber keinen Ort mit Koordinaten */
  unlocated: BranchPerson[];
  /** nur wegen fehlender Jahresangabe ausgeblendet */
  withoutYear: number;
}

export function selectPersons(persons: BranchPerson[], filter: BranchFilter): BranchSelection {
  const result: BranchSelection = { shown: [], unlocated: [], withoutYear: 0 };
  const period = filter.from != null || filter.to != null;
  for (const p of persons) {
    if (p.branches.every(b => filter.hidden.has(b))) { continue; }
    if (period) {
      if (p.year == null) { result.withoutYear++; continue; }
      if ((filter.from != null && p.year < filter.from) || (filter.to != null && p.year > filter.to)) { continue; }
    }
    (p.spot ? result.shown : result.unlocated).push(p);
  }
  return result;
}

export interface BranchPlaceSegment extends MapSegment { key: string; }
export interface BranchPlace {
  id: string; lat: number; lon: number; name: string; historicalNames: string[]; persons: BranchPerson[]; segments: BranchPlaceSegment[];
}

/** Ein Eintrag je Koordinate; mehrere eigene Orte an derselben Stelle werden zusammen genannt. */
export function groupPlaces(shown: BranchPerson[], hidden: ReadonlySet<string>): BranchPlace[] {
  const spots = new Map<string, BranchPerson[]>();
  for (const p of shown) {
    const id = p.spot!.latitude.toFixed(4) + '/' + p.spot!.longitude.toFixed(4);
    const list = spots.get(id);
    if (list) { list.push(p); } else { spots.set(id, [p]); }
  }
  return [...spots].map(([id, persons]) => {
    const counts = new Map<string, number>();
    for (const p of persons) {
      for (const b of p.branches) {
        if (!hidden.has(b)) { counts.set(b, (counts.get(b) ?? 0) + 1); }
      }
    }
    const first = persons[0].spot!;
    return {
      id, lat: first.latitude, lon: first.longitude,
      name: unique(persons.map(p => p.spot!.name)).join(' / '),
      historicalNames: unique(persons.map(p => p.spot!.historicalName ?? '').filter(Boolean)),
      persons: [...persons].sort((a, b) => a.branches[0].localeCompare(b.branches[0]) || (a.year ?? 9999) - (b.year ?? 9999) || a.name.localeCompare(b.name, 'de')),
      segments: [...counts].sort(([a], [b]) => a.localeCompare(b)).map(([key, count]) => ({ key, count, color: branchColor(key) })),
    };
  }).sort((a, b) => b.persons.length - a.persons.length || a.name.localeCompare(b.name, 'de'));
}

/**
 * Das Kerngebiet: die Orte nahe der Mitte, an denen zusammen {@code share} der Personen liegen. Wenige weit entfernte Orte
 * (Ostpreußen, Schlesien) würden die Karte sonst so weit herauszoomen, dass die Zweige ineinander verschwimmen.
 */
export function coreArea(places: BranchPlace[], share = 0.95): [number, number][] {
  const total = places.reduce((sum, p) => sum + p.persons.length, 0);
  const median = (value: (p: BranchPlace) => number): number => {
    let seen = 0;
    for (const p of [...places].sort((a, b) => value(a) - value(b))) {
      seen += p.persons.length;
      if (seen >= total / 2) { return value(p); }
    }
    return 0;
  };
  const lat = median(p => p.lat);
  const lon = median(p => p.lon);
  const distance = (p: BranchPlace): number => Math.hypot(p.lat - lat, (p.lon - lon) * Math.cos((lat * Math.PI) / 180));
  const result: [number, number][] = [];
  let covered = 0;
  for (const p of [...places].sort((a, b) => distance(a) - distance(b))) {
    if (covered >= total * share) { break; }
    covered += p.persons.length;
    result.push([p.lat, p.lon]);
  }
  return result;
}

export function branchMarkers(places: BranchPlace[]): MapMarker[] {
  return places.map(p => ({
    id: p.id, lat: p.lat, lon: p.lon, label: String(p.persons.length), title: `${p.name}: ${personCount(p.persons.length)}`,
    segments: p.segments, scale: Math.min(1.6, 0.9 + Math.log10(p.persons.length) * 0.35),
    popup: { title: p.name, rows: p.segments.map(s => ({ label: branchLabel(s.key), text: personCount(s.count) })) },
  }));
}

export interface MissingPlace { placeId?: string; name: string; persons: number; }
export interface MissingSummary { total: number; withoutPlace: number; places: MissingPlace[]; }

/** Wer nicht auf der Karte ist und an welchen Orten die Koordinaten fehlen (häufigste zuerst). */
export function missingSummary(unlocated: BranchPerson[]): MissingSummary {
  const places = new Map<string, MissingPlace>();
  let withoutPlace = 0;
  for (const p of unlocated) {
    if (!p.unlocated.length) { withoutPlace++; }
    for (const u of p.unlocated) {
      const key = u.placeId ?? 'text:' + u.name;
      const entry = places.get(key) ?? { placeId: u.placeId, name: u.name, persons: 0 };
      entry.persons++;
      places.set(key, entry);
    }
  }
  return { total: unlocated.length, withoutPlace, places: [...places.values()].sort((a, b) => b.persons - a.persons || a.name.localeCompare(b.name, 'de')) };
}

// ---- Wege: vom Ort eines Elternteils zum Ort des Kindes ----

export const WAY_DISTANCES = [5, 20, 50, 100];
/** Pfeile, in denen mehrere Zweige gemeinsam weitergehen (die letzten Schritte zur Ausgangsperson) */
export const SHARED_COLOR = '#5b5666';
/** Im Zeitraffer bleiben Wege der letzten Jahrzehnte kräftig, ältere verblassen */
export const FRESH_YEARS = 50;
export const TIME_STEP = 25;
const BIRTH_EVENTS = new Set(['BIRT', 'CHR', 'BAPM']);

export interface WayStep { parent: BranchPerson; child: BranchPerson; }
export interface WayEnd { lat: number; lon: number; name: string; }
export interface Way {
  id: string; from: WayEnd; to: WayEnd;
  /** Zweige des Elternteils */
  branches: string[];
  /** beide Orte stammen aus Geburt oder Taufe */
  documented: boolean;
  km: number; steps: WayStep[];
  /** jüngstes Geburtsjahr eines Kindes auf diesem Weg */
  latestYear?: number;
}
export interface WayOptions extends BranchFilter { minKm: number; uncertain: boolean; }
export interface WaySelection {
  ways: Way[];
  /** Schritte unter der Mindestentfernung (meist am selben Ort) */
  short: number;
  /** Schritte, bei denen Elternteil oder Kind keinen Ort mit Koordinaten hat */
  incomplete: number;
  /** ausgeblendete unsichere Schritte */
  uncertain: number;
}
export const NO_WAYS: WaySelection = { ways: [], short: 0, incomplete: 0, uncertain: 0 };

export function distanceKm(a: { latitude: number; longitude: number }, b: { latitude: number; longitude: number }): number {
  return Math.hypot((a.latitude - b.latitude) * 111.2, (a.longitude - b.longitude) * 111.2 * Math.cos((a.latitude + b.latitude) * Math.PI / 360));
}

/**
 * Ein Weg bedeutet nur: Ein Elternteil gehört an den einen Ort, das Kind an den anderen. Nie wird über eine Generation ohne
 * Ort hinweg verbunden. Der Zeitraum richtet sich nach dem Kind: Dann ist der Zweig am Ziel angekommen.
 */
export function buildWays(map: BranchMap, options: WayOptions): WaySelection {
  const everyone = new Map([...map.persons, ...map.junctions].map(p => [p.id, p]));
  const allHidden = map.branches.length > 0 && map.branches.every(b => options.hidden.has(b.key));
  const period = options.from != null || options.to != null;
  const ways = new Map<string, Way>();
  const result: WaySelection = { ways: [], short: 0, incomplete: 0, uncertain: 0 };
  for (const child of everyone.values()) {
    if (period && (child.year == null || (options.from != null && child.year < options.from) || (options.to != null && child.year > options.to))) {
      continue;
    }
    for (const parentId of child.parents) {
      const parent = everyone.get(parentId);
      if (!parent || allHidden || (parent.branches.length > 0 && parent.branches.every(b => options.hidden.has(b)))) { continue; }
      if (!parent.spot || !child.spot) { result.incomplete++; continue; }
      const km = distanceKm(parent.spot, child.spot);
      if (km < options.minKm) { result.short++; continue; }
      const documented = BIRTH_EVENTS.has(parent.spot.eventType) && BIRTH_EVENTS.has(child.spot.eventType);
      if (!documented && !options.uncertain) { result.uncertain++; continue; }
      const id = [end(parent.spot), end(child.spot)].map(e => e.lat.toFixed(4) + '/' + e.lon.toFixed(4)).join('>')
        + '|' + parent.branches.join('+') + (documented ? '' : '|?');
      const way = ways.get(id) ?? { id, from: end(parent.spot), to: end(child.spot), branches: parent.branches, documented, km, steps: [] };
      way.steps.push({ parent, child });
      if (child.year != null) { way.latestYear = Math.max(way.latestYear ?? child.year, child.year); }
      ways.set(id, way);
    }
  }
  // breite zuerst, damit schmale obenauf liegen und anklickbar bleiben
  result.ways = [...ways.values()].sort((a, b) => b.steps.length - a.steps.length || a.id.localeCompare(b.id));
  return result;
}

function end(spot: BranchSpot): WayEnd { return { lat: spot.latitude, lon: spot.longitude, name: spot.name }; }

export function wayColor(way: Way): string { return way.branches.length === 1 ? branchColor(way.branches[0]) : SHARED_COLOR; }
export function wayBranches(way: Way): string { return way.branches.length === 1 ? branchLabel(way.branches[0]) : 'mehrere Zweige gemeinsam'; }

/** @param until Stand des Zeitraffers; null = kein Zeitraffer */
export function wayPaths(ways: Way[], until: number | null): MapPath[] {
  const between = new Map<string, number>();
  return ways.map(w => {
    const pair = w.id.split('|')[0];
    const same = between.get(pair) ?? 0;
    between.set(pair, same + 1);
    return {
      id: w.id, from: [w.from.lat, w.from.lon], to: [w.to.lat, w.to.lon], color: wayColor(w), dashed: !w.documented,
      weight: Math.min(9, 2.5 + 1.8 * Math.log2(w.steps.length)), bend: 0.14 + 0.12 * same,
      faded: until != null && (w.latestYear ?? 0) <= until - FRESH_YEARS,
      title: `${w.from.name} → ${w.to.name} (${wayBranches(w)}, ${w.steps.length} ×)`,
    };
  });
}

/**
 * Spanne des Zeitraffers, auf volle Schritte gerundet; null ohne Jahresangaben. Er beginnt dort, wo nennenswert Daten
 * einsetzen: Die wenigen Ältesten (die ersten 3 %) sind beim ersten Schritt schon da, statt lange eine leere Karte zu zeigen.
 */
export function yearRange(persons: BranchPerson[]): { min: number; max: number } | null {
  const years = persons.flatMap(p => p.year == null ? [] : [p.year]).sort((a, b) => a - b);
  if (!years.length) { return null; }
  const round = (y: number): number => Math.ceil(y / TIME_STEP) * TIME_STEP;
  return { min: round(years[Math.floor((years.length - 1) * 0.03)]), max: round(years[years.length - 1]) };
}

export function personCount(n: number): string { return n === 1 ? '1 Person' : `${n} Personen`; }

function unique(values: string[]): string[] { return [...new Set(values)]; }
