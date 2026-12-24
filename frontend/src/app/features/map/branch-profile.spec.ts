import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { BranchMap, BranchPerson } from '../../core/models';
import { BranchProfileComponent } from './branch-profile.component';
import {
  branchProfiles, buildRegions, byRegion, detours, lifeDoubts, meetings, regionName, sharedAncestors, timeBand,
} from './branch-profile';
import { BranchTimebandComponent } from './branch-timeband.component';

type At = [number, number, string];
const DORNFELD: At = [51.5, 10.92, 'Dornfeld'];
const BIRKUM: At = [51.52, 10.82, 'Birkum'];       // rund 7 km von Dornfeld
const WIESENAU: At = [53.19, 12.26, 'Wiesenau'];
const HAMBURG: At = [52.85, 10.8, 'Hamburg'];
const WEIT: At = [52.74, 15.5, 'Marienwiese'];

function person(id: string, branches: string[], year: number | undefined, at?: At, parents: string[] = []): BranchPerson {
  return {
    id, name: 'Person ' + id, branches, generation: 2, birthYear: year, year,
    spot: at ? { placeId: 'p-' + at[2], name: at[2], latitude: at[0], longitude: at[1], eventType: 'BIRT', eventLabel: 'Geburt' } : undefined,
    unlocated: [], parents,
  };
}

/** Vaters Vater aus Wiesenau, Vaters Mutter aus Dornfeld/Birkum, Mutters Vater mit einem Abstecher nach Marienwiese */
function data(): BranchMap {
  const alt = { ...person('alt', ['FF'], 1590), unlocated: [{ placeId: 'k', name: 'Kiebitzmoor', eventLabel: 'Geburt' }] };
  const persons = [
    alt,
    person('ff', ['FF'], 1860, HAMBURG, ['ffv']),
    person('ffv', ['FF'], 1830, WIESENAU),
    person('fm', ['FM'], 1862, DORNFELD, ['d1', 'd2']),
    person('d1', ['FM'], 1830, DORNFELD),
    person('d2', ['FM'], 1760, BIRKUM),
    person('doppelt', ['FM', 'MF'], 1750, BIRKUM),
    person('mf', ['MF'], 1865, HAMBURG, ['weg']),
    person('weg', ['MF'], 1835, WEIT, ['wegv']),
    person('wegv', ['MF'], 1800, HAMBURG),
  ];
  const vater = person('vater', ['FF', 'FM'], 1890, HAMBURG, ['ff', 'fm']);
  const mutter = person('mutter', ['MF'], 1892, HAMBURG, ['mf']);
  const kind = person('kind', ['FF', 'FM', 'MF'], 1920, HAMBURG, ['vater', 'mutter']);
  return {
    rootId: 'kind', rootName: 'Kim', depth: 4, connecting: 2, persons, junctions: [kind, vater, mutter],
    branches: [
      { key: 'FF', founders: [{ personId: 'ff', name: 'Otto Nord' }], personCount: 3 },
      { key: 'FM', founders: [{ personId: 'fm', name: 'Erna Süd' }], personCount: 4 },
      { key: 'MF', founders: [{ personId: 'mf', name: 'Paul West' }], personCount: 4 },
    ],
    couples: [
      { childId: 'kind', fatherId: 'vater', motherId: 'mutter' },
      { childId: 'vater', fatherId: 'ff', motherId: 'fm', wedding: { dateOriginal: '3 MAY 1888', year: 1888, place: 'Auenburg', placeId: 'a' } },
    ],
    checks: [{
      personId: 'd2', rule: 'BIRTH_BAPTISM', first: { place: 'Kiebitzmoor', region: 'Schleswig-Holstein', eventLabel: 'Geburt', dateOriginal: 'FEB 1702' },
      second: { place: 'Ilsum', region: 'Niedersachsen', eventLabel: 'Taufe', dateOriginal: '18 FEB 1702' },
    }],
  };
}
const none = new Set<string>();
const regionsOf = (m: BranchMap) => buildRegions([...m.persons, ...m.junctions]);

describe('Familienzweige: Steckbrief', () => {
  it('fasst nahe Orte zu einer Gegend zusammen, benannt nach dem häufigsten Ort', () => {
    const m = data();
    const counted = byRegion(m.persons.filter(p => p.branches.includes('FM')), regionsOf(m));
    expect(counted.map(r => [regionName(r.region), r.persons.length])).toEqual([['um Birkum', 4]]);
    expect(counted[0].region.places.sort()).toEqual(['Birkum', 'Dornfeld']);
    expect(regionName(byRegion([m.persons[2]], regionsOf(m))[0].region)).toBe('Wiesenau');
  });

  it('zählt je Jahrhundert und führt die Jahrhunderte im Zeitband lückenlos', () => {
    const m = data();
    const band = timeBand(m, none, regionsOf(m));
    expect(band.centuries).toEqual([1700, 1800, 1900]);   // „alt“ hat keinen Ort auf der Karte
    expect(band.rows.map(r => r.key)).toEqual(['FF', 'FM', 'MF', null]);
    expect(band.rows[1].cells.get(1700)!.total).toBe(2);
    expect(band.rows[3].cells.get(1800)!.total).toBe(2);
    expect(timeBand(m, new Set(['FM', 'MF']), regionsOf(m)).rows.map(r => r.key)).toEqual(['FF', null]);
  });

  it('nennt je Zweig den frühesten belegten Ort, auch ohne Koordinaten, und die weitesten Wechsel', () => {
    const m = data();
    const [ff, , mf] = branchProfiles(m, none, regionsOf(m));
    expect([ff.earliest!.person.id, ff.earliest!.place, ff.earliest!.when]).toEqual(['alt', 'Kiebitzmoor', 'geboren 1590, Ort aus: Geburt']);
    expect(ff.moves.map(x => x.from.name + ' → ' + x.to.name)).toEqual(['Wiesenau → Hamburg']);
    expect(mf.moves.map(x => x.from.name + ' → ' + x.to.name).sort()).toEqual(['Hamburg → Marienwiese', 'Marienwiese → Hamburg']);
  });

  it('findet die Elternpaare, in denen sich Zweige treffen, und gemeinsame Vorfahren weiter oben', () => {
    const m = data();
    expect(meetings(m, none).map(x => x.child.id)).toEqual(['vater', 'kind']);   // ältestes zuerst
    expect(meetings(m, new Set(['FF', 'FM'])).map(x => x.child.id)).toEqual(['kind']);
    expect(sharedAncestors(m, none).map(g => [g.branches.join('+'), g.persons.length])).toEqual([['FM+MF', 1]]);
    // ein Elternteil ohne erfasste Vorfahren bringt keinen Zweig mit
    m.junctions.find(p => p.id === 'mutter')!.branches = [];
    expect(meetings(m, none).map(x => x.child.id)).toEqual(['vater']);
  });

  it('meldet „weit weg und wieder zurück“ nur, wenn Eltern und Kind nah beieinander sind', () => {
    const m = data();
    const found = detours(m, none);
    expect(found.map(d => [d.person.id, d.parent.id, d.child.id])).toEqual([['weg', 'wegv', 'mf']]);
    expect(Math.round(found[0].apart)).toBe(0);
    expect(detours(m, new Set(['MF']))).toEqual([]);
    expect(lifeDoubts(m, none).map(d => d.person.id)).toEqual(['d2']);
    expect(lifeDoubts(m, new Set(['FM']))).toEqual([]);
  });
});

async function create<T>(type: new () => T, map: BranchMap): Promise<ComponentFixture<T>> {
  TestBed.configureTestingModule({ imports: [type], providers: [provideRouter([])] });
  const fixture = TestBed.createComponent(type);
  fixture.componentRef.setInput('map', map);
  fixture.componentRef.setInput('hidden', new Set<string>());
  fixture.detectChanges();
  await fixture.whenStable();
  return fixture;
}

describe('BranchProfileComponent', () => {
  const text = (el: Element | null): string => el!.textContent!.replace(/\s+/g, ' ');

  it('zeigt Treffpunkte mit Heirat, Steckbriefe und die Stellen zum Prüfen', async () => {
    const el: HTMLElement = (await create(BranchProfileComponent, data())).nativeElement;
    const met = el.querySelectorAll('.meetings li');
    expect(met).toHaveLength(2);
    expect(text(met[0])).toContain('1888');
    expect(text(met[0])).toContain('Heirat: 3 MAY 1888 in Auenburg');
    expect(text(met[1])).toContain('Heirat nicht erfasst');
    expect(text(met[1])).toContain('Geburt in Hamburg');
    expect(el.querySelectorAll('.profile')).toHaveLength(3);
    expect(text(el.querySelectorAll('.profile')[0])).toContain('Kiebitzmoor');
    expect(text(el.querySelectorAll('.profile')[1])).toContain('um Birkum 2');
    expect(text(el.querySelector('.lives'))).toContain('Geburt und Taufe weit auseinander');
    expect(text(el.querySelector('.lives'))).toContain('Entfernung unbekannt');
    expect(text(el.querySelector('.trips'))).toContain('Marienwiese');
    expect(el.querySelector('.outdated')).toBeNull();
  });

  it('sagt bei einem älteren Backend, was fehlt, und zeigt den Rest', async () => {
    const old = data();
    delete old.couples;
    delete old.checks;
    const el: HTMLElement = (await create(BranchProfileComponent, old)).nativeElement;
    expect(el.querySelectorAll('.outdated')).toHaveLength(2);
    expect(el.querySelectorAll('.profile')).toHaveLength(3);
    expect(el.querySelectorAll('.trips li')).toHaveLength(1);
  });
});

describe('BranchTimebandComponent', () => {
  it('zeigt je Zweig eine Zeile und listet die Personen eines angeklickten Feldes', async () => {
    const fixture = await create(BranchTimebandComponent, data());
    const el: HTMLElement = fixture.nativeElement;
    expect(Array.from(el.querySelectorAll('thead th')).map(t => t.textContent!.trim())).toEqual(['Zweig', '1700–1799', '1800–1899', '1900–1999']);
    expect(el.querySelectorAll('tbody tr')).toHaveLength(4);
    const cell = el.querySelector('.cell[aria-label="Vaters Mutter, 1700–1799: 2 Personen"]') as HTMLButtonElement;
    cell.click();
    fixture.detectChanges();
    expect(el.querySelector('.detail h2')!.textContent).toContain('Vaters Mutter, 1700–1799: 2 Personen');
    expect(el.querySelector('.detail a[href="/personen/d2"]')).not.toBeNull();
    expect(el.querySelector('.detail .relation')).toBeNull();   // ohne Angabe bleibt die Zeile wie bisher
    cell.click();
    fixture.detectChanges();
    expect(el.querySelector('.detail')).toBeNull();
  });
});
