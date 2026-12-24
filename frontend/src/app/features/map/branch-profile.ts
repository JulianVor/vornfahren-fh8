import { BranchMap, BranchPerson, BranchSpot, Couple, LifeCheck } from '../../core/models';
import { WayStep, buildWays, distanceKm } from './branch-utils';

/**
 * Auswertung ohne Karte: Heimatgegenden je Jahrhundert, frühester belegter Ort, weiteste Wechsel, Elternpaare, in denen sich
 * Zweige treffen, und Stellen zum Prüfen. Gezählt wird je Person ein Ort, im Jahrhundert ihrer Geburt (ersatzweise des
 * gezeigten Ereignisses).
 */

/** Orte höchstens so weit vom Mittelpunkt entfernt gehören zu einer Gegend */
export const REGION_KM = 15;
/** weiteste Wechsel: darunter ist es kein nennenswerter Ortswechsel */
const MOVE_KM = 20;
const MOVES_SHOWN = 3;
/** „weit weg und wieder zurück“: Hin- und Rückweg mindestens, Eltern und Kind höchstens */
export const DETOUR_FAR_KM = 60;
export const DETOUR_NEAR_KM = 30;

/** Eine Gegend heißt nach ihrem Ort mit den meisten Personen; es wird nichts Neues benannt. */
export interface Region { anchor: string; lat: number; lon: number; places: string[]; }
export type Regions = Map<string, Region>;

const spotKey = (s: BranchSpot): string => s.latitude.toFixed(4) + '/' + s.longitude.toFixed(4);

/** Häufigste Orte zuerst; jeder weitere Ort schließt sich der nächstgelegenen Gegend in Reichweite an oder bildet eine eigene. */
export function buildRegions(persons: BranchPerson[]): Regions {
  const points = new Map<string, { spot: BranchSpot; count: number }>();
  for (const p of persons) {
    if (!p.spot) { continue; }
    const key = spotKey(p.spot);
    const point = points.get(key) ?? { spot: p.spot, count: 0 };
    point.count++;
    points.set(key, point);
  }
  const regions: Region[] = [];
  const result: Regions = new Map();
  for (const [key, { spot }] of [...points].sort(([, a], [, b]) => b.count - a.count || a.spot.name.localeCompare(b.spot.name, 'de'))) {
    const away = (r: Region): number => distanceKm(spot, { latitude: r.lat, longitude: r.lon });
    let region = regions.filter(r => away(r) <= REGION_KM).sort((a, b) => away(a) - away(b))[0];
    if (!region) {
      region = { anchor: spot.name, lat: spot.latitude, lon: spot.longitude, places: [] };
      regions.push(region);
    }
    if (!region.places.includes(spot.name)) { region.places.push(spot.name); }
    result.set(key, region);
  }
  return result;
}

export function regionName(r: Region): string { return r.places.length > 1 ? 'um ' + r.anchor : r.anchor; }

export interface RegionCount { region: Region; persons: BranchPerson[]; }

/** Personen nach Gegend, die häufigste zuerst */
export function byRegion(persons: BranchPerson[], regions: Regions): RegionCount[] {
  const counts = new Map<Region, BranchPerson[]>();
  for (const p of persons) {
    const region = p.spot && regions.get(spotKey(p.spot));
    if (!region) { continue; }
    const list = counts.get(region);
    if (list) { list.push(p); } else { counts.set(region, [p]); }
  }
  return [...counts]
    .map(([region, list]) => ({ region, persons: [...list].sort((a, b) => (a.year ?? 9999) - (b.year ?? 9999) || a.name.localeCompare(b.name, 'de')) }))
    .sort((a, b) => b.persons.length - a.persons.length || a.region.anchor.localeCompare(b.region.anchor, 'de'));
}

export const centuryOf = (year: number): number => Math.floor(year / 100) * 100;
export const centuryLabel = (from: number): string => `${from}–${from + 99}`;

export interface CenturyCell { century: number; total: number; regions: RegionCount[]; }

function cells(persons: BranchPerson[], regions: Regions): CenturyCell[] {
  const groups = new Map<number, BranchPerson[]>();
  for (const p of persons) {
    if (p.year == null || !p.spot) { continue; }
    const century = centuryOf(p.year);
    const list = groups.get(century);
    if (list) { list.push(p); } else { groups.set(century, [p]); }
  }
  return [...groups].sort(([a], [b]) => a - b).map(([century, list]) => ({ century, total: list.length, regions: byRegion(list, regions) }));
}

// ---- Zeitband ----

/** key null = die Zeile der Personen zwischen Zweigbeginn und Ausgangsperson */
export interface BandRow { key: string | null; cells: Map<number, CenturyCell>; placed: number; withoutYear: number; }
export interface TimeBand {
  /** lückenlos vom ältesten bis zum jüngsten Jahrhundert, damit Abstände in der Zeit sichtbar bleiben */
  centuries: number[];
  rows: BandRow[];
  /** größtes Feld, Bezug für die Balken */
  max: number;
}

const visible = (p: BranchPerson, hidden: ReadonlySet<string>): boolean => !p.branches.length || p.branches.some(b => !hidden.has(b));

export function timeBand(map: BranchMap, hidden: ReadonlySet<string>, regions: Regions): TimeBand {
  const row = (key: string | null, persons: BranchPerson[]): BandRow => ({
    key, cells: new Map(cells(persons, regions).map(c => [c.century, c])),
    placed: persons.filter(p => p.spot).length, withoutYear: persons.filter(p => p.spot && p.year == null).length,
  });
  const rows = map.branches.filter(b => !hidden.has(b.key)).map(b => row(b.key, map.persons.filter(p => p.branches.includes(b.key))));
  const shared = row(null, map.junctions.filter(p => p.branches.length && visible(p, hidden)));
  if (shared.cells.size) { rows.push(shared); }
  const used = rows.flatMap(r => [...r.cells.keys()]);
  const centuries: number[] = [];
  if (used.length) {
    for (let c = Math.min(...used); c <= Math.max(...used); c += 100) { centuries.push(c); }
  }
  return { centuries, rows, max: Math.max(0, ...rows.flatMap(r => [...r.cells.values()].map(c => c.total))) };
}

// ---- Steckbrief je Zweig ----

export interface Earliest {
  person: BranchPerson;
  placeId?: string;
  place: string;
  /** woher das Jahr stammt, z. B. „geboren 1611“ */
  when: string;
}
export interface Move { from: BranchSpot; to: BranchSpot; km: number; documented: boolean; steps: WayStep[]; }
export interface BranchProfile {
  key: string; persons: number; placed: number;
  earliest?: Earliest;
  /** Personen mit Ort, aber ohne Jahr: sie fehlen bei den Jahrhunderten */
  withoutYear: number;
  centuries: CenturyCell[];
  moves: Move[];
}

/** Der früheste datierbare Vorfahr mit irgendeinem Ort; auch Orte ohne Koordinaten zählen als belegt. */
function earliestOf(persons: BranchPerson[]): Earliest | undefined {
  const dated = persons.filter(p => p.year != null && (p.spot || p.unlocated.length))
    .sort((a, b) => a.year! - b.year! || a.name.localeCompare(b.name, 'de'))[0];
  if (!dated) { return undefined; }
  // ein übergangener Ort (z. B. Geburt ohne Koordinaten) sagt mehr als der Ersatzort
  const missed = dated.passedOver ?? (dated.spot ? undefined : dated.unlocated[0]);
  const place = missed ?? dated.spot!;
  const when = dated.birthYear != null ? `geboren ${dated.birthYear}` : `${dated.spot!.eventLabel} ${dated.year}`;
  return { person: dated, placeId: place.placeId, place: place.name, when: `${when}, Ort aus: ${missed ? missed.eventLabel : dated.spot!.eventLabel}` };
}

export function branchProfiles(map: BranchMap, hidden: ReadonlySet<string>, regions: Regions): BranchProfile[] {
  const ways = buildWays(map, { hidden: new Set(), from: null, to: null, minKm: MOVE_KM, uncertain: true }).ways;
  const inBranches = new Set(map.persons.map(p => p.id));
  return map.branches.filter(b => !hidden.has(b.key)).map(b => {
    const persons = map.persons.filter(p => p.branches.includes(b.key));
    // je Ortspaar einmal; die letzten Schritte zur Ausgangsperson gehören keinem Zweig allein
    const moves = new Map<string, Move>();
    for (const way of ways) {
      const steps = way.steps.filter(s => inBranches.has(s.parent.id) && s.parent.branches.includes(b.key));
      if (!steps.length) { continue; }
      const id = way.id.split('|')[0];
      const known = moves.get(id);
      if (known) {
        known.steps.push(...steps);
        known.documented ||= way.documented;
      } else {
        moves.set(id, { from: steps[0].parent.spot!, to: steps[0].child.spot!, km: way.km, documented: way.documented, steps: [...steps] });
      }
    }
    return {
      key: b.key, persons: persons.length, placed: persons.filter(p => p.spot).length, earliest: earliestOf(persons),
      withoutYear: persons.filter(p => p.spot && p.year == null).length, centuries: cells(persons, regions),
      moves: [...moves.values()].sort((a, c) => c.km - a.km).slice(0, MOVES_SHOWN),
    };
  });
}

// ---- Wo kamen Zweige zusammen? ----

export interface Meeting { couple: Couple; child: BranchPerson; father: BranchPerson; mother: BranchPerson; }

const everyone = (map: BranchMap): Map<string, BranchPerson> => new Map([...map.persons, ...map.junctions].map(p => [p.id, p]));

/** Elternpaare, bei denen jede Seite einen Zweig mitbringt, den die andere nicht hat; die ältesten zuerst. */
export function meetings(map: BranchMap, hidden: ReadonlySet<string>): Meeting[] {
  const people = everyone(map);
  const year = (m: Meeting): number => m.couple.wedding?.year ?? m.child.year ?? 9999;
  return (map.couples ?? []).flatMap(couple => {
    const child = people.get(couple.childId);
    const father = people.get(couple.fatherId);
    const mother = people.get(couple.motherId);
    if (!child || !father || !mother) { return []; }
    const adds = (a: BranchPerson, b: BranchPerson): boolean => a.branches.some(k => !b.branches.includes(k));
    if (!adds(father, mother) || !adds(mother, father)) { return []; }
    if ([...father.branches, ...mother.branches].every(k => hidden.has(k))) { return []; }
    return [{ couple, child, father, mother }];
  }).sort((a, b) => year(a) - year(b) || a.father.name.localeCompare(b.father.name, 'de'));
}

export interface SharedAncestors { branches: string[]; persons: BranchPerson[]; }

/** Wer auf mehreren Wegen Vorfahr ist, verbindet Zweige schon weiter oben. */
export function sharedAncestors(map: BranchMap, hidden: ReadonlySet<string>): SharedAncestors[] {
  const groups = new Map<string, SharedAncestors>();
  for (const p of map.persons) {
    if (p.branches.length < 2 || !visible(p, hidden)) { continue; }
    const key = p.branches.join('+');
    const group = groups.get(key) ?? { branches: p.branches, persons: [] };
    group.persons.push(p);
    groups.set(key, group);
  }
  return [...groups.values()].sort((a, b) => b.persons.length - a.persons.length);
}

// ---- Zum Prüfen ----

export interface Doubt { check: LifeCheck; person: BranchPerson; }

export function lifeDoubts(map: BranchMap, hidden: ReadonlySet<string>): Doubt[] {
  const people = everyone(map);
  return (map.checks ?? []).flatMap(check => {
    const person = people.get(check.personId);
    return person && visible(person, hidden) ? [{ check, person }] : [];
  });
}

export interface Detour { person: BranchPerson; parent: BranchPerson; child: BranchPerson; there: number; back: number; apart: number; }

/** Eltern und Kind nah beieinander, die Person dazwischen weit weg: oft ein falsch gewählter gleichnamiger Ort, manchmal echt. */
export function detours(map: BranchMap, hidden: ReadonlySet<string>): Detour[] {
  const people = everyone(map);
  const children = new Map<string, BranchPerson[]>();
  for (const child of people.values()) {
    for (const id of child.parents) {
      const list = children.get(id);
      if (list) { list.push(child); } else { children.set(id, [child]); }
    }
  }
  const found: Detour[] = [];
  for (const person of people.values()) {
    if (!person.spot || !visible(person, hidden)) { continue; }
    let best: Detour | undefined;
    for (const parent of person.parents.map(id => people.get(id))) {
      if (!parent?.spot) { continue; }
      const there = distanceKm(parent.spot, person.spot);
      if (there < DETOUR_FAR_KM) { continue; }
      for (const child of children.get(person.id) ?? []) {
        if (!child.spot) { continue; }
        const back = distanceKm(person.spot, child.spot);
        const apart = distanceKm(parent.spot, child.spot);
        if (back >= DETOUR_FAR_KM && apart <= DETOUR_NEAR_KM && (!best || apart < best.apart)) {
          best = { person, parent, child, there, back, apart };
        }
      }
    }
    if (best) { found.push(best); }
  }
  return found.sort((a, b) => b.there - a.there || a.person.name.localeCompare(b.person.name, 'de'));
}
