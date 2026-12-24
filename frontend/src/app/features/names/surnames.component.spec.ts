import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { SurnameReport } from '../../core/models';
import { StateService } from '../../core/state.service';
import { SurnamesComponent } from './surnames.component';

const report: SurnameReport = {
  personsTotal: 100, personsWithSurname: 90, spellings: 5, groupCount: 2,
  groups: [
    { name: 'Lindfett', persons: 69, variants: [
      { surname: 'Lindfett', persons: 63, firstBirthYear: 1650, lastBirthYear: 1990, reasons: [] },
      { surname: 'Lindfeld', persons: 6, firstBirthYear: 1930, lastBirthYear: 2000, reasons: ['Eltern → Kind (2x) mit Lindfett'] },
    ] },
    { name: 'Tiedke', persons: 21, variants: [{ surname: 'Tiedke', persons: 21, reasons: [] }] },
  ],
  suggestions: [{ a: 'Kolbes', personsA: 3, b: 'Kolber', personsB: 1, reason: 'ähnlich geschrieben, ohne Beleg' }],
  decisions: [{ a: 'maier', b: 'meyer', same: false }], godparentOnly: 541, includeGodparents: false,
};

describe('SurnamesComponent', () => {
  let fixture: ComponentFixture<SurnamesComponent>;
  const api = { surnames: vi.fn(() => of(report)), surnameDecide: vi.fn(() => of(undefined)), surnameUndo: vi.fn(() => of(undefined)) };
  const el = (): HTMLElement => fixture.nativeElement;
  const button = (text: string) => Array.from(el().querySelectorAll('button')).find(b => b.textContent?.trim().includes(text)) as HTMLButtonElement;

  async function settle(): Promise<void> { fixture.detectChanges(); await fixture.whenStable(); fixture.detectChanges(); }

  beforeEach(async () => {
    Object.values(api).forEach(f => f.mockClear());
    TestBed.configureTestingModule({ imports: [SurnamesComponent], providers: [provideRouter([]), { provide: ApiService, useValue: api }, { provide: StateService, useValue: { currentTreeId: signal('t1'), isOwner: signal(true) } }] });
    fixture = TestBed.createComponent(SurnamesComponent);
    await settle();
  });

  it('zeigt die Rangliste mit Schreibweisen, Zeitraum und Begründung', () => {
    const text = el().textContent!;
    expect(text).toContain('Lindfett');
    expect(text).toContain('69 Personen');
    expect(text).toContain('(geb. 1930–2000)');
    expect(text).toContain('Eltern → Kind (2x) mit Lindfett');
    expect(el().querySelectorAll('.groups > li')).toHaveLength(2);
  });

  it('findet eine Gruppe auch über eine Schreibweise', async () => {
    const input = el().querySelector('input') as HTMLInputElement;
    input.value = 'feld';
    input.dispatchEvent(new Event('input'));
    await settle();
    expect(el().querySelectorAll('.groups > li')).toHaveLength(1);
  });

  it('zählt nur als Paten erfasste Personen erst auf Wunsch mit', async () => {
    expect(api.surnames).toHaveBeenLastCalledWith('t1', 2000, false);
    expect(el().textContent).toContain('Nur als Paten erfasste Personen mitzählen (541)');
    (el().querySelector('mat-slide-toggle button') as HTMLButtonElement).click();
    await settle();
    expect(api.surnames).toHaveBeenLastCalledWith('t1', 2000, true);
  });

  it('trennt eine Schreibweise, beantwortet Vorschläge und nimmt Entscheidungen zurück', async () => {
    button('trennen').click();
    await settle();
    expect(api.surnameDecide).toHaveBeenLastCalledWith('t1', 'Lindfeld', ['Lindfett'], false);
    button('Gehören zusammen').click();
    await settle();
    expect(api.surnameDecide).toHaveBeenLastCalledWith('t1', 'Kolbes', ['Kolber'], true);
    button('Zurücknehmen').click();
    await settle();
    expect(api.surnameUndo).toHaveBeenCalledWith('t1', 'maier', 'meyer');
  });
});
