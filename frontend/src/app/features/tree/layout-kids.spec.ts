import { describe, expect, it } from 'vitest';
import { GraphFamily, GraphPerson, TreeGraph } from '../../core/models';
import { NODE_H, NODE_W, TreeLayout, buildAncestorLayout, mergeChildren } from './layout';

function person(id: string, name: string, extra: Partial<GraphPerson> = {}): GraphPerson {
  return { id, displayName: name, sex: 'UNKNOWN', hasMoreAncestors: false, hasMoreDescendants: false, hasPhoto: false, ...extra };
}

function family(id: string, partners: string[], children: string[]): GraphFamily {
  return { id, partnerIds: partners, children: children.map(c => ({ personId: c, relation: 'BIRTH' as const })), partnershipType: 'MARRIAGE', status: 'UNKNOWN' };
}

/**
 * Wie im Nutzerfall (erfundene Namen): Wurzel J – Vater M – Großmutter C – Urgroßeltern U1/U2;
 * C hat den Bruder H, dessen Sohn der gesuchte Verwandte X ist.
 */
const cousinGraph: TreeGraph = {
  rootPersonId: 'J', mode: 'ancestors', generations: 4, truncated: false,
  persons: [
    person('J', 'Wurzel', { childCount: 0 }), person('M', 'Vater', { childCount: 1 }), person('Mu', 'Mutter', { childCount: 1 }),
    person('C', 'Oma', { childCount: 1 }), person('Co', 'Opa', { childCount: 1 }),
    person('U1', 'Uropa', { childCount: 2, hasMoreAncestors: true }), person('U2', 'Uroma', { childCount: 2 }),
  ],
  families: [family('F0', ['M', 'Mu'], ['J']), family('F1', ['Co', 'C'], ['M']), family('F2', ['U1', 'U2'], ['C'])],
};

/** Was die Kinder-Abfrage nachliefert. */
const childrenOfU1: TreeGraph = {
  rootPersonId: 'U1', mode: 'descendants', generations: 1, truncated: false,
  persons: [person('U1', 'Uropa', { childCount: 2 }), person('U2', 'Uroma', { childCount: 2 }), person('C', 'Oma', { childCount: 1 }),
    person('H', 'Großonkel', { childCount: 1, birthYear: 1930 })],
  families: [family('F2', ['U1', 'U2'], ['C', 'H'])],
};
const childrenOfH: TreeGraph = {
  rootPersonId: 'H', mode: 'descendants', generations: 1, truncated: false,
  persons: [person('H', 'Großonkel', { childCount: 1 }), person('X', 'Gesuchter', { childCount: 0 })],
  families: [family('F3', ['H'], ['X'])],
};

function noOverlap(l: TreeLayout): void {
  const rows = new Map<number, number[]>();
  for (const n of l.nodes) {
    const row = Math.round(n.y);
    rows.set(row, [...(rows.get(row) ?? []), n.x]);
  }
  for (const [row, xs] of rows) {
    xs.sort((a, b) => a - b);
    for (let i = 1; i < xs.length; i++) {
      expect(xs[i] - xs[i - 1], `Zeile ${row}`).toBeGreaterThanOrEqual(NODE_W);
    }
  }
}

const at = (l: TreeLayout, id: string) => l.nodes.find(n => n.person.id === id)!;

describe('Aufklappbare Kinder in der Vorfahrenansicht', () => {
  it('zeigt anfangs keine weiteren Kinder, bietet sie aber mit Anzahl an', () => {
    const l = buildAncestorLayout(cousinGraph, new Set());
    expect(l.nodes).toHaveLength(7);
    expect(at(l, 'U1').kids).toEqual({ count: 1, open: false });   // neben der gezeigten Oma
    expect(at(l, 'M').kids).toBeUndefined();                        // nur das gezeigte Kind
    expect(at(l, 'J').kids).toBeUndefined();
  });

  it('führt Schritt für Schritt von der Wurzel zum Verwandten im Seitenzweig', () => {
    const withH = mergeChildren(cousinGraph, childrenOfU1);
    const step1 = buildAncestorLayout(withH, new Set(), new Set(['J/M/C/U1']));
    const h = at(step1, 'H');
    expect(h.y).toBe(at(step1, 'C').y);                             // Geschwister stehen in derselben Generation
    expect(h.kids).toEqual({ count: 1, open: false });              // auch hier zunächst zugeklappt
    expect(step1.nodes.some(n => n.person.id === 'X')).toBe(false);
    noOverlap(step1);

    const withX = mergeChildren(withH, childrenOfH);
    const step2 = buildAncestorLayout(withX, new Set(), new Set(['J/M/C/U1', 'J/M/C/U1>H']));
    expect(at(step2, 'X').y).toBe(at(step2, 'M').y);                // Cousin des Vaters in dessen Generation
    expect(at(step2, 'X').y).toBeGreaterThan(at(step2, 'H').y);
    expect(step2.links.filter(k => k.key.endsWith(':kind'))).toHaveLength(2);
    noOverlap(step2);
  });

  it('führt die Linie zu einem Geschwister sichtbar von beiden Elternkarten aus', () => {
    const l = buildAncestorLayout(mergeChildren(cousinGraph, childrenOfU1), new Set(), new Set(['J/M/C/U1']));
    const path = l.links.find(k => k.key.endsWith(':kind'))!.d;
    for (const id of ['U1', 'U2']) {
      expect(path).toContain(`M${at(l, id).x},${at(l, id).y + NODE_H / 2} `);
    }
  });

  it('zeigt Geschwister nur einmal, auch wenn beide Elternteile aufgeklappt sind', () => {
    const l = buildAncestorLayout(mergeChildren(cousinGraph, childrenOfU1), new Set(), new Set(['J/M/C/U1', 'J/M/C/U2']));
    expect(l.nodes.filter(n => n.person.id === 'H')).toHaveLength(1);
    expect(at(l, 'U2').kids!.open).toBe(true);
    noOverlap(l);
  });

  it('klappt auch Kinder der Wurzel nach unten auf', () => {
    const g: TreeGraph = {
      rootPersonId: 'K', mode: 'ancestors', generations: 1, truncated: false,
      persons: [person('K', 'Kind', { childCount: 2 }), person('V', 'Vater'), person('E1', 'Enkel eins'), person('E2', 'Enkel zwei')],
      families: [family('F1', ['V'], ['K']), family('F9', ['K'], ['E1', 'E2'])],
    };
    expect(buildAncestorLayout(g, new Set()).nodes).toHaveLength(2);
    const l = buildAncestorLayout(g, new Set(), new Set(['K']));
    expect(at(l, 'E1').y).toBeGreaterThan(at(l, 'K').y);
    expect(at(l, 'E1').x).toBeLessThan(at(l, 'E2').x);
    noOverlap(l);
  });

  it('überschreibt beim Nachladen die Ladegrenze der Vorfahren nicht', () => {
    const merged = mergeChildren(cousinGraph, childrenOfU1);
    expect(merged.persons.find(p => p.id === 'U1')).toMatchObject({ hasMoreAncestors: true, childCount: 2 });
    expect(merged.families.find(f => f.id === 'F2')!.children.map(c => c.personId)).toEqual(['C', 'H']);
  });

  it('überdeckt auch in vielen zufälligen, vollständig aufgeklappten Bäumen keine Karten', () => {
    let seed = 7;
    const random = (n: number) => { seed = (seed * 48271) % 2147483647; return seed % n; };
    for (let run = 0; run < 60; run++) {
      const persons: GraphPerson[] = [person('p0', 'Wurzel')];
      const families: GraphFamily[] = [];
      let next = 1;
      const add = () => { const id = 'p' + next++; persons.push(person(id, id)); return id; };
      // Kinder und Enkel eines Seitenzweigs
      const descend = (parent: string, depth: number) => {
        if (depth === 0 || next > 90) { return; }
        const kids = Array.from({ length: random(4) }, add);
        if (kids.length) { families.push(family('d' + parent, [parent], kids)); }
        kids.forEach(k => descend(k, depth - 1));
      };
      const ascend = (child: string, generation: number) => {
        if (generation >= 4) { return; }
        const parents = Array.from({ length: generation === 0 ? 2 : random(3) }, add);
        if (!parents.length) { return; }
        const siblings = Array.from({ length: random(4) }, add);
        families.push(family('a' + child, parents, [child, ...siblings]));
        siblings.forEach(s => descend(s, random(3)));
        parents.forEach(p => ascend(p, generation + 1));
      };
      ascend('p0', 0);
      descend('p0', 2);
      const g: TreeGraph = { rootPersonId: 'p0', mode: 'ancestors', generations: 4, truncated: false, persons, families };
      // so lange alles Zugeklappte öffnen, bis nichts mehr dazukommt
      const open = new Set<string>();
      let l = buildAncestorLayout(g, new Set(), open);
      for (let round = 0; round < 8; round++) {
        l.nodes.filter(n => n.kids && !n.kids.open).forEach(n => open.add(n.key));
        l = buildAncestorLayout(g, new Set(), open);
      }
      expect(new Set(l.nodes.map(n => n.key)).size).toBe(l.nodes.length);
      noOverlap(l);
    }
  });
});
