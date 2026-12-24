import { describe, expect, it } from 'vitest';
import { GraphFamily, GraphPerson, TreeGraph } from '../../core/models';
import { NODE_H, buildAncestorLayout, buildDescendantLayout, buildFamilyLayout, mergeGraphs } from './layout';

function person(id: string, name: string, extra: Partial<GraphPerson> = {}): GraphPerson {
  return { id, displayName: name, sex: 'UNKNOWN', hasMoreAncestors: false, hasMoreDescendants: false, hasPhoto: false, ...extra };
}

function family(id: string, partners: string[], children: string[], relation: 'BIRTH' | 'ADOPTED' = 'BIRTH'): GraphFamily {
  return { id, partnerIds: partners, children: children.map(c => ({ personId: c, relation })), partnershipType: 'MARRIAGE', status: 'UNKNOWN' };
}

/** Kind K mit Eltern V, M; Vater V hat Eltern GV, GM. */
const graph: TreeGraph = {
  rootPersonId: 'K', mode: 'ancestors', generations: 2, truncated: false,
  persons: [person('K', 'Kind'), person('V', 'Vater'), person('M', 'Mutter'), person('GV', 'Opa'), person('GM', 'Oma', { hasMoreAncestors: true })],
  families: [family('F1', ['V', 'M'], ['K']), family('F2', ['GV', 'GM'], ['V'])],
};

describe('Stammbaum-Layout', () => {
  it('ordnet Vorfahren oberhalb der Wurzel an', () => {
    const l = buildAncestorLayout(graph, new Set());
    expect(l.nodes.length).toBe(5);
    const byName = (n: string) => l.nodes.find(x => x.person.displayName === n)!;
    expect(byName('Kind').y).toBeCloseTo(0, 5);
    expect(byName('Vater').y).toBeLessThan(byName('Kind').y);
    expect(byName('Opa').y).toBeLessThan(byName('Vater').y);
    // Eltern stehen nebeneinander und das Kind mittig darunter
    expect(byName('Vater').x).not.toBe(byName('Mutter').x);
    expect(byName('Kind').x).toBeCloseTo((byName('Vater').x + byName('Mutter').x) / 2, 5);
    expect(l.links.length).toBe(4);
  });

  it('blendet eingeklappte Zweige aus und merkt sich das', () => {
    const l = buildAncestorLayout(graph, new Set(['K/V']));
    expect(l.nodes.map(n => n.person.displayName).sort()).toEqual(['Kind', 'Mutter', 'Vater']);
    expect(l.nodes.find(n => n.person.displayName === 'Vater')!.collapsed).toBe(true);
  });

  it('markiert Personen an der Ladegrenze zum Nachladen', () => {
    const l = buildAncestorLayout(graph, new Set());
    expect(l.nodes.find(n => n.person.displayName === 'Oma')!.canLoadMore).toBe(true);
    expect(l.nodes.find(n => n.person.displayName === 'Vater')!.canLoadMore).toBe(false);
  });

  it('zeigt Ahnenschwund (dieselbe Person mehrfach) gekennzeichnet und ohne Endlosschleife', () => {
    const g: TreeGraph = {
      rootPersonId: 'K', mode: 'ancestors', generations: 3, truncated: false,
      persons: [person('K', 'Kind'), person('V', 'Vater'), person('M', 'Mutter'), person('A', 'Urahn')],
      families: [family('F1', ['V', 'M'], ['K']), family('F2', ['A'], ['V']), family('F3', ['A'], ['M'])],
    };
    const l = buildAncestorLayout(g, new Set());
    const urahn = l.nodes.filter(n => n.person.id === 'A');
    expect(urahn.length).toBe(2);
    expect(urahn.every(n => n.duplicate)).toBe(true);
    expect(new Set(l.nodes.map(n => n.key)).size).toBe(l.nodes.length);
  });

  it('stellt Adoptiveltern mit abweichender Beziehung dar', () => {
    const g: TreeGraph = {
      rootPersonId: 'K', mode: 'ancestors', generations: 1, truncated: false,
      persons: [person('K', 'Kind'), person('B', 'Leiblich'), person('A', 'Adoptiv')],
      families: [family('F1', ['B'], ['K']), family('F2', ['A'], ['K'], 'ADOPTED')],
    };
    const l = buildAncestorLayout(g, new Set());
    expect(l.nodes.find(n => n.person.id === 'A')!.relation).toBe('ADOPTED');
    expect(l.links.some(x => x.relation === 'ADOPTED')).toBe(true);
  });

  it('baut die Nachkommenansicht mit Partnerzeile nach unten auf', () => {
    const g: TreeGraph = {
      rootPersonId: 'A', mode: 'descendants', generations: 2, truncated: false,
      persons: [person('A', 'Ahn'), person('P', 'Partnerin', { birthYear: 1860 }), person('K1', 'Kind1'), person('K2', 'Kind2', { hasMoreDescendants: true })],
      families: [family('F', ['A', 'P'], ['K1', 'K2'])],
    };
    const l = buildDescendantLayout(g, new Set());
    expect(l.nodes.map(n => n.person.displayName).sort()).toEqual(['Ahn', 'Kind1', 'Kind2']);
    expect(l.nodes.find(n => n.person.id === 'A')!.partnerLine).toContain('Partnerin (1860)');
    expect(l.nodes.find(n => n.person.id === 'K1')!.y).toBeGreaterThan(l.nodes.find(n => n.person.id === 'A')!.y);
    expect(l.nodes.find(n => n.person.id === 'K2')!.canLoadMore).toBe(true);
  });

  it('baut die Familienansicht in drei Zeilen', () => {
    const g: TreeGraph = {
      rootPersonId: 'I', mode: 'family', generations: 1, truncated: false,
      persons: [person('I', 'Ich'), person('V', 'Vater'), person('M', 'Mutter'), person('S', 'Schwester'), person('P', 'Partnerin'), person('T', 'Tochter')],
      families: [family('F1', ['V', 'M'], ['I', 'S']), family('F2', ['I', 'P'], ['T'])],
    };
    const l = buildFamilyLayout(g);
    const y = (id: string) => l.nodes.find(n => n.person.id === id)!.y;
    expect(y('V')).toBeLessThan(y('I'));
    expect(y('S')).toBe(y('I'));
    expect(y('P')).toBe(y('I'));
    expect(y('T')).toBeGreaterThan(y('I'));
    expect(y('T') - y('I')).toBeGreaterThan(NODE_H);
    expect(l.links.length).toBeGreaterThanOrEqual(4);
  });

  it('fügt nachgeladene Daten zusammen, neue Angaben haben Vorrang', () => {
    const extra: TreeGraph = {
      rootPersonId: 'GM', mode: 'ancestors', generations: 2, truncated: false,
      persons: [person('GM', 'Oma', { hasMoreAncestors: false }), person('UG', 'Uroma')],
      families: [family('F3', ['UG'], ['GM'])],
    };
    const merged = mergeGraphs(graph, extra);
    expect(merged.persons.length).toBe(6);
    expect(merged.persons.find(p => p.id === 'GM')!.hasMoreAncestors).toBe(false);
    expect(merged.families.length).toBe(3);
    expect(merged.rootPersonId).toBe('K');
    const l = buildAncestorLayout(merged, new Set());
    expect(l.nodes.length).toBe(6);
  });
});
