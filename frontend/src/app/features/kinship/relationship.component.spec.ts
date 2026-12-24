import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { Relationship } from '../../core/models';
import { StateService } from '../../core/state.service';
import { RelationshipComponent } from './relationship.component';

const p = (id: string, name: string) => ({ id, name, sex: 'UNKNOWN' as const });
const cousins: Relationship = {
  from: p('a', 'Anna'), to: p('b', 'Bernd'), kind: 'BLOOD', summary: 'Anna ist Cousine 1. Grades von Bernd.', reverseSummary: 'Bernd ist Cousin 1. Grades von Anna.',
  lines: [{ ancestors: [p('o1', 'Opa'), p('o2', 'Oma')], term: 'Cousine 1. Grades', reverseTerm: 'Cousin 1. Grades', generationsA: 2, generationsB: 2, half: false,
    pathA: [p('a', 'Anna'), p('on', 'Onkel')], pathB: [p('b', 'Bernd'), p('va', 'Vater')] }],
  moreLines: 0, connection: [], notes: [], godparent: [],
};

describe('RelationshipComponent', () => {
  let fixture: ComponentFixture<RelationshipComponent>;
  const api = {
    relationship: vi.fn(() => of(cousins)),
    person: vi.fn((id: string) => of({ summary: { id, displayName: 'Person ' + id } })),
    searchPersons: vi.fn(() => of({ content: [] })),
  };
  const state = { currentTreeId: signal('t1'), currentTree: signal({ id: 't1', rootPersonId: 'b', rootPersonName: 'Bernd' }) };

  async function create(a?: string, b?: string): Promise<HTMLElement> {
    fixture = TestBed.createComponent(RelationshipComponent);
    if (a) { fixture.componentRef.setInput('a', a); }
    if (b) { fixture.componentRef.setInput('b', b); }
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  beforeEach(() => {
    api.relationship.mockClear();
    TestBed.configureTestingModule({ imports: [RelationshipComponent], providers: [provideRouter([]), { provide: ApiService, useValue: api }, { provide: StateService, useValue: state }] });
  });

  it('nimmt ohne Angabe die Wurzelperson als B und zeigt Antwort, gemeinsame Vorfahren und beide Zweige', async () => {
    const el = await create('a');
    expect(api.relationship).toHaveBeenCalledWith('t1', 'a', 'b');
    expect(el.querySelector('.headline')!.textContent).toContain('Cousine 1. Grades');
    expect(el.querySelectorAll('.box.top')).toHaveLength(2);
    // Zweige laufen vom Vorfahren abwärts zur Person
    expect(Array.from(el.querySelectorAll('.branch')[0].querySelectorAll('b')).map(b => b.textContent)).toEqual(['Onkel', 'Anna']);
  });

  it('bietet "Im Stammbaum anzeigen" mit beiden Personen an, bei mehreren Linien auch je Linie', async () => {
    const el = await create('a');
    expect(el.querySelector('a.show-tree')!.getAttribute('href')).toBe('/stammbaum?von=a&bis=b');
    expect(el.querySelector('a.show-line')).toBeNull();

    api.relationship.mockImplementationOnce(() => of({ ...cousins, lines: [cousins.lines[0], cousins.lines[0]] }));
    const two = await create('a', 'c');
    expect(Array.from(two.querySelectorAll('a.show-line')).map(a => a.getAttribute('href')))
      .toEqual(['/stammbaum?von=a&bis=b&linie=1', '/stammbaum?von=a&bis=b&linie=2']);
  });

  it('fragt erst, wenn beide Personen feststehen', async () => {
    const el = await create();
    expect(api.relationship).not.toHaveBeenCalled();
    expect(el.textContent).toContain('Wählen Sie zwei Personen');
  });

  it('tauscht A und B über die Adresse', async () => {
    const el = await create('a', 'c');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    (el.querySelector('button[aria-label="A und B tauschen"]') as HTMLButtonElement).click();
    expect(navigate).toHaveBeenCalledWith(['/verwandtschaft'], expect.objectContaining({ queryParams: { a: 'c', b: 'a' } }));
  });

  it('zeigt eine Verbindung über Patenschaft getrennt und nennt sie nicht Verwandtschaft', async () => {
    api.relationship.mockImplementationOnce(() => of({ ...cousins, kind: 'GODPARENT' as const, lines: [], summary: 'Anna und Bernd sind nicht als verwandt erfasst, aber über eine Patenschaft verbunden.',
      godparent: [{ text: 'Anna war Patin bei der Taufe von Karl (1915).', persons: [p('a', 'Anna'), p('k', 'Karl')] }] }));
    const el = await create('a', 'c');
    expect(el.querySelector('.godparent')!.textContent).toContain('Verbindung über eine Patenschaft');
    expect(el.querySelector('.godparent')!.textContent).toContain('war Patin bei der Taufe von Karl');
    expect(el.querySelector('.branches')).toBeNull();
    expect(el.querySelector('a.show-tree')).toBeNull();   // eine Patenschaft ist kein Weg im Stammbaum
  });

  it('meldet Fehler mit neuem Versuch', async () => {
    api.relationship.mockImplementationOnce(() => throwError(() => new Error('down')));
    const el = await create('a', 'c');
    expect(el.querySelector('[role=alert]')!.textContent).toContain('konnte nicht ermittelt werden');
  });
});
