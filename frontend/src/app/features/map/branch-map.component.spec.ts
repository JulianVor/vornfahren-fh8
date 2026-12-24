import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { BranchMap, BranchPerson } from '../../core/models';
import { StateService } from '../../core/state.service';
import { GenealogyMapComponent, ringGradient } from '../../shared/genealogy-map.component';
import { BranchMapComponent } from './branch-map.component';
import {
  SHARED_COLOR, branchColor, branchLabel, buildWays, coreArea, groupPlaces, missingSummary, selectPersons, wayPaths, yearRange,
} from './branch-utils';

function person(id: string, branches: string[], year: number | undefined, at?: [number, number, string]): BranchPerson {
  return {
    id, name: 'Person ' + id, branches, generation: 2, birthYear: year, year,
    spot: at ? { placeId: 'p-' + at[2], name: at[2], latitude: at[0], longitude: at[1], eventType: 'BIRT', eventLabel: 'Geburt' } : undefined,
    unlocated: [], parents: [],
  };
}

/** Familie für die Wege: Großvater (Wiesenau) → Vater (Hamburg) → Kind (Hamburg); Großmutter aus Dornfeld, Todesort statt Geburtsort */
function wayData(): BranchMap {
  const opa = person('opa', ['FF'], 1850, [53.19, 12.26, 'Wiesenau']);
  const oma = person('oma', ['FM'], 1855, [51.47, 10.79, 'Dornfeld']);
  oma.spot = { ...oma.spot!, eventType: 'DEAT', eventLabel: 'Tod' };
  oma.passedOver = { name: 'Kiebitzmoor', eventLabel: 'Geburt' };
  const ur = person('ur', ['FF'], 1820, [53.23, 11.93, 'Dachsberg']);   // 22 km vor Wiesenau
  const lost = person('lost', ['FF'], 1790);
  ur.parents = ['lost'];
  opa.parents = ['ur'];
  const vater = { ...person('vater', ['FF', 'FM'], 1880, [52.85, 10.8, 'Hamburg']), parents: ['opa', 'oma'] };
  const kind = { ...person('kind', ['FF', 'FM'], 1910, [52.85, 10.8, 'Hamburg']), parents: ['vater'] };
  return {
    rootId: 'kind', rootName: 'Kim', depth: 4, connecting: 1, persons: [opa, oma, ur, lost], junctions: [vater, kind],
    branches: [{ key: 'FF', founders: [], personCount: 3 }, { key: 'FM', founders: [], personCount: 1 }],
  };
}
const wayOptions = { hidden: new Set<string>(), from: null, to: null, minKm: 20, uncertain: true };

const persons: BranchPerson[] = [
  person('a', ['FF'], 1750, [51.4, 10.8, 'Dornfeld']),
  person('b', ['FM'], 1850, [51.4, 10.8, 'Dornfeld']),
  person('c', ['FM', 'MF'], 1650, [53.2, 12, 'Wiesenau']),
  { ...person('d', ['FF'], undefined, [52.8, 10.8, 'Waldinsel']), passedOver: { placeId: 'x', name: 'Bachstedt', eventLabel: 'Geburt' } },
  { ...person('e', ['FF'], 1800), unlocated: [{ placeId: 'x', name: 'Bachstedt', eventLabel: 'Geburt' }] },
  { ...person('f', ['MF'], 1810), unlocated: [{ placeId: 'x', name: 'Bachstedt', eventLabel: 'Taufe' }, { name: 'Gehöft', eventLabel: 'Tod' }] },
  person('g', ['MF'], 1820),
];
persons[0].relation = 'Ururgroßvater';
persons[1].relation = 'Urgroßmutter';
const data: BranchMap = {
  rootId: 'r', rootName: 'Kim Zweig', depth: 4, connecting: 2, persons, junctions: [],
  branches: [
    { key: 'FF', founders: [{ personId: 'ff', name: 'Otto Nord' }], personCount: 3 },
    { key: 'FM', founders: [{ personId: 'fm', name: 'Erna Süd' }], personCount: 2 },
    { key: 'MF', founders: [{ personId: 'mf', name: 'Paul West' }], personCount: 3 },
  ],
};
const none = new Set<string>();

describe('Familienzweige: Auswertung', () => {
  it('benennt Linien und gibt jeder eine eigene Farbe, die am Weg hängt', () => {
    expect([branchLabel('F'), branchLabel('FM'), branchLabel('MFF')]).toEqual(['Vater', 'Vaters Mutter', 'Mutters Vaters Vater']);
    const keys = ['FFF', 'FFM', 'FMF', 'FMM', 'MFF', 'MFM', 'MMF', 'MMM'];
    expect(new Set(keys.map(branchColor)).size).toBe(8);
    expect(new Set(['FF', 'FM', 'MF', 'MM'].map(branchColor)).size).toBe(4);
  });

  it('fasst je Ort zusammen und teilt den Ring nach Zweigen', () => {
    const places = groupPlaces(selectPersons(persons, { hidden: none, from: null, to: null }).shown, none);
    const dornfeld = places.find(p => p.name === 'Dornfeld')!;
    expect(dornfeld.persons).toHaveLength(2);
    expect(dornfeld.segments.map(s => [s.key, s.count])).toEqual([['FF', 1], ['FM', 1]]);
    // wer auf zwei Wegen Vorfahr ist, zählt in beiden Zweigen, aber nur als eine Person
    const wiesenau = places.find(p => p.name === 'Wiesenau')!;
    expect(wiesenau.persons).toHaveLength(1);
    expect(wiesenau.segments.map(s => s.key)).toEqual(['FM', 'MF']);
  });

  it('richtet die Karte zunächst auf das Kerngebiet aus, nicht auf einzelne weit entfernte Orte', () => {
    const near = Array.from({ length: 30 }, (_, i) => person('n' + i, ['FF'], 1800, [52 + (i % 3) * 0.5, 10, 'Nah' + (i % 3)]));
    const places = groupPlaces([...near, person('weit', ['FF'], 1800, [54.2, 22.2, 'Weit'])], none);
    expect(coreArea(places).map(p => p[1])).toEqual([10, 10, 10]);
    expect(coreArea(places, 1)).toHaveLength(4);
  });

  it('blendet Zweige und Zeiträume aus und sagt, wer nur wegen fehlender Jahresangabe fehlt', () => {
    const hidden = new Set(['FM']);
    const shown = selectPersons(persons, { hidden, from: null, to: null }).shown;
    expect(shown.map(p => p.id)).toEqual(['a', 'c', 'd']);   // c bleibt wegen seines zweiten Zweigs
    expect(groupPlaces(shown, hidden).find(p => p.name === 'Wiesenau')!.segments.map(s => s.key)).toEqual(['MF']);
    const eighteenth = selectPersons(persons, { hidden: none, from: 1700, to: 1799 });
    expect(eighteenth.shown.map(p => p.id)).toEqual(['a']);
    expect(eighteenth.withoutYear).toBe(1);
  });

  it('nennt die Lücken: ohne Ortsangabe und die Orte ohne Koordinaten, häufigste zuerst', () => {
    const m = missingSummary(selectPersons(persons, { hidden: none, from: null, to: null }).unlocated);
    expect([m.total, m.withoutPlace]).toEqual([3, 1]);
    expect(m.places.map(p => [p.name, p.persons])).toEqual([['Bachstedt', 2], ['Gehöft', 1]]);
  });

  it('baut aus den Anteilen einen geschlossenen Ring', () => {
    expect(ringGradient([{ color: 'red', count: 1 }, { color: 'blue', count: 3 }])).toBe('conic-gradient(red 0.0deg 90.0deg, blue 90.0deg 360.0deg)');
  });
});

describe('Familienzweige: Wege', () => {
  const name = (w: { from: { name: string }; to: { name: string } }) => w.from.name + ' → ' + w.to.name;

  it('verbindet den Ort eines Elternteils mit dem des Kindes und zählt, was fehlt oder zu kurz ist', () => {
    const s = buildWays(wayData(), wayOptions);
    expect(s.ways.map(name).sort()).toEqual(['Dachsberg → Wiesenau', 'Dornfeld → Hamburg', 'Wiesenau → Hamburg']);
    expect(s.short).toBe(1);        // Vater und Kind beide in Hamburg
    expect(s.incomplete).toBe(1);   // „lost“ hat keinen Ort; über die Lücke wird nicht verbunden
    expect(buildWays(wayData(), { ...wayOptions, minKm: 50 }).ways).toHaveLength(2);
  });

  it('kennzeichnet Wege ohne belegte Geburtsorte und blendet sie auf Wunsch aus', () => {
    const all = buildWays(wayData(), wayOptions).ways;
    expect(all.find(w => w.from.name === 'Dornfeld')!.documented).toBe(false);
    expect(all.find(w => w.from.name === 'Wiesenau')!.documented).toBe(true);
    expect(wayPaths(all, null).find(p => p.title.startsWith('Dornfeld'))!.dashed).toBe(true);
    const sure = buildWays(wayData(), { ...wayOptions, uncertain: false });
    expect([sure.ways.length, sure.uncertain]).toEqual([2, 1]);
  });

  it('färbt nach dem Zweig des Elternteils; wo mehrere gemeinsam weitergehen, grau', () => {
    const s = buildWays(wayData(), { ...wayOptions, minKm: 0 });
    const paths = wayPaths(s.ways, null);
    expect(paths.find(p => p.title.startsWith('Wiesenau'))!.color).toBe(branchColor('FF'));
    expect(paths.find(p => p.title.startsWith('Hamburg → Hamburg'))!.color).toBe(SHARED_COLOR);
    // ohne FF bleiben die Wege von FM und der gemeinsame letzte Schritt
    expect(buildWays(wayData(), { ...wayOptions, minKm: 0, hidden: new Set(['FF']) }).ways.map(w => w.from.name).sort()).toEqual(['Dornfeld', 'Hamburg']);
  });

  it('richtet den Zeitraum nach dem Kind und lässt ältere Wege im Zeitraffer verblassen', () => {
    expect(buildWays(wayData(), { ...wayOptions, to: 1860 }).ways.map(name)).toEqual(['Dachsberg → Wiesenau']);
    const paths = wayPaths(buildWays(wayData(), wayOptions).ways, 1900);
    expect(paths.map(p => [p.title.split(' (')[0], p.faded]).sort()).toEqual([
      ['Dachsberg → Wiesenau', true], ['Dornfeld → Hamburg', false], ['Wiesenau → Hamburg', false]]);
    expect(yearRange(wayData().persons)).toEqual({ min: 1800, max: 1875 });
    // ein einzelner sehr alter Vorfahr verlängert den Anlauf nicht
    const many = Array.from({ length: 60 }, (_, i) => person('m' + i, ['FF'], 1700 + i * 3));
    expect(yearRange([person('uralt', ['FF'], 1390), ...many])!.min).toBe(1700);   // statt 1400
  });
});

describe('BranchMapComponent', () => {
  let fixture: ComponentFixture<BranchMapComponent>;
  let result: () => Observable<BranchMap>;
  const api = { branchMap: vi.fn((_t: string, _r: string, _d: number) => result()), searchPersons: vi.fn(() => of({ content: [] })) };
  const tree = signal<{ rootPersonId?: string } | null>({ rootPersonId: 'r' });
  const el = (): HTMLElement => fixture.nativeElement;
  const map = () => fixture.debugElement.query(By.directive(GenealogyMapComponent)).componentInstance as GenealogyMapComponent;
  const button = (text: string) => Array.from(el().querySelectorAll('button')).find(b => b.textContent?.trim() === text) as HTMLButtonElement;

  async function settle(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }
  async function render(): Promise<void> {
    TestBed.configureTestingModule({
      imports: [BranchMapComponent],
      providers: [provideRouter([]), { provide: ApiService, useValue: api },
        { provide: StateService, useValue: { currentTreeId: signal('t1'), currentTree: tree, displayMode: signal('historic'), isOwner: signal(true) } }],
    });
    fixture = TestBed.createComponent(BranchMapComponent);
    await settle();
  }

  beforeEach(() => {
    localStorage.clear();
    api.branchMap.mockClear();
    tree.set({ rootPersonId: 'r' });
    result = () => of(data);
  });

  it('geht von der Wurzelperson und den Großeltern aus und zeigt Legende, Marker und Lücken', async () => {
    await render();
    expect(api.branchMap).toHaveBeenCalledWith('t1', 'r', 4);
    expect(el().querySelectorAll('.branch')).toHaveLength(3);
    expect(el().querySelector('.legend')!.textContent).toContain('Vaters Mutter');
    expect(el().querySelector('.legend')!.textContent).toContain('Erna Süd');
    expect(map().markers().map(m => m.label).sort()).toEqual(['1', '1', '2']);
    expect(map().markers().every(m => !!m.segments?.length)).toBe(true);
    expect(el().querySelector('.status')!.textContent).toContain('4 Personen an 3 Orten');
    expect(el().querySelector('.status')!.textContent).toContain('1 davon an einem Ersatzort');
    expect(el().querySelector('.missing')!.textContent).toContain('Nicht auf der Karte: 3 Personen');
    expect(el().querySelector('.missing a[href="/orte/x"]')!.textContent).toContain('Bachstedt');
  });

  it('listet nach Klick auf einen Ort die Personen mit ihrer Verwandtschaft und der Herkunft des Orts', async () => {
    await render();
    map().markerSelected.emit(map().markers().find(m => m.label === '2')!.id);
    await settle();
    const detail = el().querySelector('.detail')!;
    expect(detail.querySelector('h2')!.textContent).toContain('Dornfeld');
    expect(detail.querySelectorAll('.people li')).toHaveLength(2);
    expect(detail.textContent).toContain('Ururgroßvater · Geburt');
    expect(detail.textContent).toContain('Urgroßmutter · Geburt');
    expect(detail.querySelector('.relation-note')!.textContent).toContain('von Kim Zweig aus');
    expect(detail.querySelector('.people')!.textContent).not.toContain('Vaters');
    expect(detail.querySelector('a[href="/personen/a"]')).not.toBeNull();
  });

  it('schaltet Zweige aus, zeigt auf Wunsch nur einen und wieder alle', async () => {
    await render();
    (el().querySelector('.only[aria-label="Nur Mutters Vater zeigen"]') as HTMLButtonElement).click();
    await settle();
    expect(map().markers()).toHaveLength(1);
    expect(el().querySelectorAll('.branch.off')).toHaveLength(2);
    button('Alle Zweige').click();
    await settle();
    expect(map().markers()).toHaveLength(3);
  });

  it('lädt bei anderem Zweigbeginn und anderer Ausgangsperson neu und merkt sich die Person', async () => {
    await render();
    const c = fixture.componentInstance as unknown as { depth: { set(n: number): void }; pickRoot(p: { id: string; name: string }): void };
    c.depth.set(8);
    await settle();
    expect(api.branchMap).toHaveBeenLastCalledWith('t1', 'r', 8);
    c.pickRoot({ id: 'andere', name: 'Andere Person' });
    await settle();
    expect(api.branchMap).toHaveBeenLastCalledWith('t1', 'andere', 8);
    expect(localStorage.getItem('vornfahren.branchRoot.t1')).toBe('andere');
  });

  it('zeigt Wege an, lässt sie anklicken und abschalten', async () => {
    result = () => of(wayData());
    await render();
    expect(map().paths()).toHaveLength(3);
    expect(el().querySelector('.ways-note')!.textContent).toContain('keine Reiseroute');
    expect(el().querySelector('.ways-count')!.textContent).toContain('1 Schritte ohne Ort');
    map().pathSelected.emit(map().paths().find(p => p.title.startsWith('Dornfeld'))!.id);
    await settle();
    const detail = el().querySelector('.way-detail')!;
    expect(detail.textContent).toContain('Dornfeld → Hamburg');
    expect(detail.textContent).toContain('unsicher');
    expect(detail.textContent).toContain('Für „Geburt“ ist „Kiebitzmoor“ erfasst');
    expect(detail.querySelector('a[href="/personen/oma"]')).not.toBeNull();
    expect(detail.querySelector('a[href="/personen/vater"]')).not.toBeNull();
    // ein Ort ersetzt die Liste des Weges
    map().markerSelected.emit(map().markers()[0].id);
    await settle();
    expect(el().querySelector('.way-detail')).toBeNull();
    (el().querySelector('.ways-on button') as HTMLButtonElement).click();
    await settle();
    expect(map().paths()).toHaveLength(0);
  });

  it('spielt die Zeit von den Ältesten an ab, hält an und endet wieder bei allen Jahren', async () => {
    result = () => of(wayData());
    await render();
    vi.useFakeTimers();
    try {
      const shown = () => map().markers().reduce((sum, m) => sum + Number(m.label), 0);
      button('play_arrow Zeitraffer').click();
      fixture.detectChanges();
      expect(el().querySelector('.until')!.textContent).toContain('bis 1800');
      expect(shown()).toBe(0);
      vi.advanceTimersByTime(900);
      fixture.detectChanges();
      expect(el().querySelector('.until')!.textContent).toContain('bis 1825');
      expect(shown()).toBe(1);
      button('pause Anhalten').click();
      vi.advanceTimersByTime(5000);
      fixture.detectChanges();
      expect(el().querySelector('.until')!.textContent).toContain('bis 1825');
      button('play_arrow Zeitraffer').click();
      vi.advanceTimersByTime(60_000);
      fixture.detectChanges();
      expect(el().querySelector('.until')!.textContent).toContain('bis 1925');
      expect(button('play_arrow Zeitraffer')).toBeTruthy();   // am Ende angehalten
      button('Beenden').click();
      fixture.detectChanges();
      expect(el().querySelector('.until')!.textContent).toContain('alle Jahre');
    } finally {
      vi.useRealTimers();
    }
  });

  it('arbeitet mit einem noch nicht neu gestarteten Backend weiter und sagt, was fehlt', async () => {
    const old = JSON.parse(JSON.stringify(data)) as Record<string, unknown> & { persons: Record<string, unknown>[] };
    delete old['junctions'];
    old.persons.forEach(p => delete p['parents']);
    result = () => of(old as unknown as BranchMap);
    await render();
    expect(map().markers()).toHaveLength(3);
    expect(map().paths()).toHaveLength(0);
    expect(el().querySelector('.outdated')!.textContent).toContain('Backend neu gestartet');
    expect(el().querySelector('.ways-note')).toBeNull();
  });

  it('nennt bei einem älteren Backend in der Ortsliste keine Verwandtschaft und sagt, warum', async () => {
    const old = JSON.parse(JSON.stringify(data)) as BranchMap;
    old.persons.forEach(p => delete p.relation);
    result = () => of(old);
    await render();
    map().markerSelected.emit(map().markers().find(m => m.label === '2')!.id);
    await settle();
    const detail = el().querySelector('.detail')!;
    expect(detail.querySelector('.outdated')!.textContent).toContain('Backend neu gestartet');
    expect(detail.querySelector('.relation')).toBeNull();
    expect(detail.querySelector('.relation-note')).toBeNull();
  });

  it('wechselt zwischen Karte, Steckbrief und Zeitband mit denselben Daten und Zweigfiltern', async () => {
    await render();
    const show = async (view: string) => {
      (fixture.componentInstance as unknown as { setView(v: string): void }).setView(view);
      await settle();
    };
    await show('profile');
    expect(el().querySelector('app-genealogy-map')).toBeNull();
    expect(el().querySelectorAll('app-branch-profile .profile')).toHaveLength(3);
    expect((el().querySelector('.periods') as HTMLElement).hidden).toBe(true);
    expect(el().querySelector('.legend')!.textContent).not.toContain('auf der Karte');
    (el().querySelector('.only[aria-label="Nur Mutters Vater zeigen"]') as HTMLButtonElement).click();
    await settle();
    expect(el().querySelectorAll('app-branch-profile .profile')).toHaveLength(1);
    await show('band');
    expect(el().querySelectorAll('app-branch-timeband tbody tr')).toHaveLength(1);
    await show('map');
    expect(map().markers()).toHaveLength(1);
    expect(api.branchMap).toHaveBeenCalledTimes(1);
  });

  it('bittet ohne Wurzelperson um eine Auswahl und erklärt einen Ladefehler', async () => {
    tree.set({});
    await render();
    expect(api.branchMap).not.toHaveBeenCalled();
    expect(el().textContent).toContain('von wem die Zweige ausgehen');
    result = () => throwError(() => ({ status: 404 }));
    (fixture.componentInstance as unknown as { pickRoot(p: { id: string; name: string }): void }).pickRoot({ id: 'weg', name: 'Weg' });
    await settle();
    expect(el().querySelector('[role=alert]')!.textContent).toContain('Backend neu');
    expect(localStorage.getItem('vornfahren.branchRoot.t1')).toBeNull();
  });
});
