import { TestBed } from '@angular/core/testing';
import { Subject, of } from 'rxjs';
import { expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { TreeGraph } from '../../core/models';
import { TreeGraphLoader } from './tree-graph-loader';

function graph(root: string, child: string): TreeGraph {
  return {
    rootPersonId: root, mode: 'descendants', generations: 2, truncated: false,
    persons: [root, child].map(id => ({ id, displayName: id, sex: 'UNKNOWN', hasMoreAncestors: false,
      hasMoreDescendants: false, hasPhoto: false })),
    families: [{ id: 'family', partnerIds: [root], children: [{ personId: child, relation: 'BIRTH' }],
      partnershipType: 'MARRIAGE', status: 'UNKNOWN' }],
  };
}

function setup() {
  const base = graph('root', 'first');
  const ancestors = vi.fn(() => of(base));
  const descendants = vi.fn(() => new Subject<TreeGraph>());
  TestBed.configureTestingModule({ providers: [TreeGraphLoader, { provide: ApiService, useValue: { ancestors, descendants } }] });
  const loader = TestBed.inject(TreeGraphLoader);
  loader.open('tree', 'root', 'ancestors', 4);
  return { loader, ancestors, descendants };
}

it('behält Personen und Familienverbindungen beider Zweige bei umgekehrter Antwortreihenfolge', () => {
  const { loader, descendants } = setup();
  loader.expand('descendants', 'a', 2, merge => merge());
  loader.expand('descendants', 'b', 1, merge => merge());
  const [a, b] = descendants.mock.results.map(r => r.value);
  b.next(graph('root', 'b'));
  b.complete();
  expect(loader.loading()).toBe(true);
  a.next(graph('root', 'a'));
  a.complete();
  expect(loader.graph()?.persons.map(p => p.id)).toEqual(['root', 'first', 'b', 'a']);
  expect(loader.graph()?.families[0].children.map(c => c.personId)).toEqual(['first', 'b', 'a']);
  expect(loader.loading()).toBe(false);
});

it('verwirft alte Antworten beim Wechsel von Baum, Wurzel oder Modus', () => {
  const { loader, ancestors, descendants } = setup();
  const apply = vi.fn();
  loader.expand('descendants', 'first', 1, apply);
  const branch = descendants.mock.results[0].value;
  loader.open('tree', 'next', 'descendants', 3);
  const oldRoot = descendants.mock.results[1].value;
  expect(branch.observed).toBe(false);
  ancestors.mockReturnValue(of(graph('newRoot', 'newChild')));
  loader.open('otherTree', 'newRoot', 'ancestors', 4);
  branch.next(graph('root', 'stale'));
  oldRoot.next(graph('next', 'stale'));
  expect(oldRoot.observed).toBe(false);
  expect(apply).not.toHaveBeenCalled();
  expect(loader.graph()?.rootPersonId).toBe('newRoot');
  expect(loader.loading()).toBe(false);
});

it('behält einen während der Aktualisierung geöffneten Zweig', () => {
  const { loader, descendants } = setup();
  loader.expand('descendants', 'a', 1, merge => merge());
  const a = descendants.mock.results[0].value;
  a.next(graph('root', 'a'));
  a.complete();
  loader.refresh();
  loader.expand('descendants', 'b', 1, merge => merge());
  const [, refresh, b] = descendants.mock.results.map(r => r.value);
  b.next(graph('root', 'b'));
  b.complete();
  refresh.next(graph('root', 'updated'));
  refresh.complete();
  expect(loader.graph()?.persons.map(p => p.id)).toEqual(['root', 'first', 'updated', 'b']);
});

it('ignoriert die nachträglich ermittelte Standardperson des vorherigen Baums', () => {
  const recent = new Subject<{ id: string }[]>();
  const ancestors = vi.fn(() => of(graph('neu', 'kind')));
  TestBed.configureTestingModule({ providers: [TreeGraphLoader,
    { provide: ApiService, useValue: { recentPersons: () => recent, ancestors } }] });
  const loader = TestBed.inject(TreeGraphLoader);
  loader.open('alt', undefined, 'ancestors', 4);
  loader.open('neu', 'neu', 'ancestors', 3);
  recent.next([{ id: 'alt' }]);
  expect(ancestors.mock.calls).toEqual([['neu', 'neu', 3]]);
  expect(loader.graph()?.rootPersonId).toBe('neu');
});
