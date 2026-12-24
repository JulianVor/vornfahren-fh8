import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { GovExtent, ReviewAction, ReviewItem, ReviewSummary, ReviewTab } from '../../core/models';
import { GenealogyMapComponent } from '../../shared/genealogy-map.component';
import { StateService } from '../../core/state.service';
import { PlaceReviewComponent } from './place-review.component';

function item(id: string, name: string, events: number, extra: Partial<ReviewItem> = {}): ReviewItem {
  return {
    placeId: id, name, path: name + ' · Hamburg · Germany', originalTexts: [name + ', Hamburg, Germany'], eventCount: events, status: 'AMBIGUOUS',
    tab: 'AMBIGUOUS', flagged: false, canUndo: false, reason: '2 Objekte passen gleich gut – bitte auswählen.',
    candidates: [{ govId: id + '-A', name, matchedParents: 1, modernLabel: name + ', Hamburg' }, { govId: id + '-B', name, matchedParents: 0, modernLabel: name + ', Bayern' }],
    ...extra,
  };
}

const summary: ReviewSummary = {
  totalPlaces: 10, done: 4, openEvents: 99, flagged: 0,
  counts: { AMBIGUOUS: 2, NOT_FOUND: 1, UNCHECKED: 0, CONTROL: 3, DEFERRED: 0, DONE: 4 },
};

describe('PlaceReviewComponent', () => {
  let fixture: ComponentFixture<PlaceReviewComponent>;
  const items = [item('p1', 'Harburg', 72), item('p2', 'Hamburg', 9)];
  const api = {
    placeTypes: vi.fn(() => of([])),
    reviewSummary: vi.fn(() => of(summary)),
    reviewList: vi.fn((_t: string, tab: ReviewTab) => of({ content: tab === 'AMBIGUOUS' ? items : [], page: 0, size: 50, totalElements: tab === 'AMBIGUOUS' ? 2 : 0, totalPages: 1 })),
    reviewDecide: vi.fn((id: string, action: ReviewAction, govId?: string) => of(action === 'REOPEN'
      ? items.find(i => i.placeId === id)!
      : item(id, items.find(i => i.placeId === id)!.name, 1, { tab: 'DONE', status: 'CONFIRMED', linkedGovId: govId, canUndo: true }))),
    reviewCandidates: vi.fn(() => of({ status: 'AMBIGUOUS', candidates: [], reason: 'Im GOV gibt es kein Objekt mit dem Namen.' })),
    govBulkLatest: vi.fn(() => of(null)),
    govBulkStart: vi.fn(),
    govExtent: vi.fn((id: string) => of<GovExtent>({ govId: id, basis: 'UNKNOWN', outline: [], places: 0, complete: true })),
  };
  const square: [number, number][] = [[50.5, 10.5], [50.7, 10.5], [50.7, 10.8], [50.5, 10.8]];
  const map = () => fixture.debugElement.query(By.directive(GenealogyMapComponent))?.componentInstance as GenealogyMapComponent | undefined;

  async function settle(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }
  const el = (): HTMLElement => fixture.nativeElement;
  const entries = () => fixture.debugElement.queryAll(By.css('.entry'));
  const key = async (k: string) => { document.dispatchEvent(new KeyboardEvent('keydown', { key: k })); await settle(); };
  const applyButton = () => Array.from(el().querySelectorAll('button')).find(b => b.textContent?.includes('Übernehmen')) as HTMLButtonElement;

  beforeEach(async () => {
    Object.values(api).forEach(f => f.mockClear());
    TestBed.configureTestingModule({
      imports: [PlaceReviewComponent],
      providers: [provideRouter([]), { provide: ApiService, useValue: api }, { provide: StateService, useValue: { currentTreeId: signal('t1'), isOwner: signal(true), onThisComputer: signal(true) } }],
    });
    fixture = TestBed.createComponent(PlaceReviewComponent);
    await settle();
  });

  it('zeigt Fortschritt, Zähler und die Orte; kein Kandidat ist vorausgewählt', () => {
    expect(el().textContent).toContain('4 von 10 Orten mit Ereignissen erledigt');
    expect(entries()).toHaveLength(2);
    expect(entries()[0].nativeElement.classList).toContain('selected');
    expect(el().querySelectorAll('.cand')).toHaveLength(2);
    expect(el().querySelector('input[name=candidate]:checked')).toBeNull();
    expect(applyButton().disabled).toBe(true);
  });

  it('zeigt auch einen Kandidaten ohne eigene Koordinaten: gestrichelt als Gebiet, zu dem er gehört', async () => {
    api.govExtent.mockImplementation((id: string) => of<GovExtent>(id === 'p3-A'
      ? { govId: id, basis: 'OWN', latitude: 51.27, longitude: 9.96, outline: [], places: 0, complete: true }
      : { govId: id, basis: 'PARENT', latitude: 51.3, longitude: 9.85, outline: square, places: 89, areaName: 'Lindenrode', complete: true }));
    const sonnau = item('p3', 'Sonnau', 106, { candidates: [
      { govId: 'p3-A', name: 'Sonnau', typeCode: 'LOCALITY', matchedParents: 1, latitude: 51.27, longitude: 9.96 },
      { govId: 'p3-B', name: 'Sonnau', typeCode: 'MUNICIPALITY', matchedParents: 1 }] });
    api.reviewList.mockImplementationOnce(() => of({ content: [sonnau], page: 0, size: 50, totalElements: 1, totalPages: 1 }));
    (fixture.componentInstance as unknown as { setTab(t: ReviewTab): void }).setTab('DEFERRED');
    await settle();
    (entries()[0].nativeElement as HTMLElement).click();
    await settle();
    // der Ortsteil mit eigenem Punkt braucht keine Nachfrage, die Gemeinde schon
    expect(api.govExtent.mock.calls.map(c => c[0]).filter(id => id.startsWith('p3'))).toEqual(['p3-B']);
    expect(map()!.markers().map(m => [m.label, m.approximate])).toEqual([['1', false], ['2', true]]);
    expect(map()!.areas().map(a => [a.id, a.dashed])).toEqual([['p3-B', true]]);
    expect(el().textContent).toContain('gehört zu „Lindenrode“');
    api.govExtent.mockImplementation((id: string) => of<GovExtent>({ govId: id, basis: 'UNKNOWN', outline: [], places: 0, complete: true }));
  });

  it('sagt beim Kandidaten selbst, wenn er nicht auf der Karte sein kann', () => {
    expect(el().querySelectorAll('.where')).toHaveLength(2);
    expect(el().textContent).toContain('Im GOV ohne Lage – nicht auf der Karte.');
  });

  it('übernimmt nichts, solange kein Kandidat gewählt ist', async () => {
    await key('Enter');
    expect(api.reviewDecide).not.toHaveBeenCalled();
  });

  it('wählt per Zifferntaste, übernimmt mit Enter, entfernt den Eintrag und springt weiter', async () => {
    await key('1');
    expect(applyButton().disabled).toBe(false);
    await key('Enter');
    expect(api.reviewDecide).toHaveBeenCalledWith('p1', 'LINK', 'p1-A');
    expect(entries()).toHaveLength(1);
    expect(entries()[0].nativeElement.textContent).toContain('Hamburg');
    expect(entries()[0].nativeElement.classList).toContain('selected');
    expect(applyButton().disabled).toBe(true);
    expect(api.reviewSummary.mock.calls.length).toBeGreaterThan(1);
    expect(el().textContent).toContain('bestätigt gespeichert');
  });

  it('speichert „Ohne GOV“, „Kein Ort“ und „Später“ per Taste und macht die letzte Entscheidung rückgängig', async () => {
    await key('k');
    expect(api.reviewDecide).toHaveBeenLastCalledWith('p1', 'NOT_A_PLACE', undefined);
    const undo = Array.from(el().querySelectorAll('button')).find(b => b.textContent?.includes('Rückgängig')) as HTMLButtonElement;
    undo.click();
    await settle();
    expect(api.reviewDecide).toHaveBeenLastCalledWith('p1', 'REOPEN');
  });

  it('ignoriert Tastenkürzel beim Tippen in Eingabefeldern', async () => {
    const input = el().querySelector('input[name=otherName]') as HTMLInputElement;
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'o', bubbles: true }));
    await settle();
    expect(api.reviewDecide).not.toHaveBeenCalled();
  });

  it('meldet eine erfolglose Suche ruhig als Hinweis', async () => {
    (Array.from(el().querySelectorAll('button')).find(b => b.textContent?.includes('Kandidaten neu laden')) as HTMLButtonElement).click();
    await settle();
    expect(el().textContent).toContain('Im GOV gibt es kein Objekt');
    expect(el().querySelector('[role=alert]')).toBeNull();
  });

  it('zeigt bei einem Ladefehler eine Meldung mit neuem Versuch', async () => {
    api.reviewList.mockImplementationOnce(() => throwError(() => new Error('down')));
    (fixture.componentInstance as unknown as { setTab(t: ReviewTab): void }).setTab('DONE');
    await settle();
    expect(el().textContent).toContain('Die Liste konnte nicht geladen werden');
  });
});
