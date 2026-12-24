import { describe, expect, it } from 'vitest';
import { GraphFamily, GraphPerson, PersonRef, Relationship, TreeGraph } from '../../core/models';
import { NODE_H, NODE_W, TreeLayout } from './layout';
import { buildPathLayout, pathPersonIds, planPath } from './path-layout';

const ref = (id: string): PersonRef => ({ id, name: 'Person ' + id, sex: 'UNKNOWN' });

function relationship(from: string, to: string, extra: Partial<Relationship>): Relationship {
  return { from: ref(from), to: ref(to), kind: 'BLOOD', summary: '', lines: [], moreLines: 0, connection: [], notes: [], godparent: [], ...extra };
}

function line(ancestors: string[], pathA: string[], pathB: string[]) {
  return { ancestors: ancestors.map(ref), term: '', reverseTerm: '', generationsA: pathA.length, generationsB: pathB.length, half: false,
    pathA: pathA.map(ref), pathB: pathB.map(ref) };
}

/** families: [Eltern, Kinder]; childCount ergibt sich daraus, "more" markiert nicht geladene Eltern */
function graph(families: [string[], string[]][], more: string[] = [], extraPersons: string[] = []): TreeGraph {
  const ids = [...new Set([...families.flatMap(([p, c]) => [...p, ...c]), ...extraPersons])];
  const persons: GraphPerson[] = ids.map(id => ({ id, displayName: 'Person ' + id, sex: 'UNKNOWN', hasMoreDescendants: false, hasPhoto: false,
    hasMoreAncestors: more.includes(id), childCount: families.filter(([p]) => p.includes(id)).reduce((s, [, c]) => s + c.length, 0) }));
  const fams: GraphFamily[] = families.map(([partnerIds, children], i) => ({ id: 'F' + i, partnerIds,
    children: children.map(personId => ({ personId, relation: 'BIRTH' as const })), partnershipType: 'MARRIAGE', status: 'UNKNOWN' }));
  return { rootPersonId: ids[0], mode: 'selection', generations: 1, truncated: false, persons, families: fams };
}

const ids = (l: TreeLayout) => l.nodes.map(n => n.person.id).sort();
const at = (l: TreeLayout, id: string) => l.nodes.find(n => n.person.id === id)!;

function noOverlap(l: TreeLayout): void {
  for (const a of l.nodes) {
    for (const b of l.nodes) {
      if (a !== b) { expect(Math.abs(a.x - b.x) >= NODE_W - 0.5 || Math.abs(a.y - b.y) >= NODE_H, `${a.key} / ${b.key}`).toBe(true); }
    }
  }
}

describe('Verwandtschaftsweg im Stammbaum', () => {
  // J – M – C – (JW + E); C hat die Geschwister HG (dessen Sohn H) und S; J hat außerdem die Mutter MM, JW den Vater V
  const family: [string[], string[]][] = [
    [['M', 'MM'], ['J']], [['C'], ['M']], [['JW', 'E'], ['C', 'HG', 'S']], [['HG', 'HF'], ['H']], [['V'], ['JW']],
  ];
  const tree = graph(family, ['V']);
  const uncle = relationship('H', 'J', { lines: [line(['JW', 'E'], ['H', 'HG'], ['J', 'M', 'C'])] });
  const stem = '0:J/M/C';

  it('klappt anfangs genau entlang des Wegs auf, mit beiden Eltern wie im normalen Stammbaum', () => {
    const l = buildPathLayout(tree, uncle, 0, undefined);
    expect(ids(l)).toEqual(['C', 'E', 'H', 'HF', 'HG', 'J', 'JW', 'M', 'MM']);
    expect(at(l, 'MM').y).toBe(at(l, 'M').y);                        // J mit Vater und Mutter
    // auch im Zweig abwärts steht das Elternpaar nebeneinander, die Linie kommt von beiden
    expect(at(l, 'HF').y).toBe(at(l, 'HG').y);
    expect(Math.abs(at(l, 'HF').x - at(l, 'HG').x)).toBe(NODE_W + 28);
    expect(at(l, 'H').x).toBe((at(l, 'HF').x + at(l, 'HG').x) / 2);
    expect(at(l, 'HG').partnerLine).toBeUndefined();
    // Paare bleiben beisammen: der Zweig abwärts liegt außen und schiebt sich nirgends zwischen die Eltern
    for (const [a, b] of [['M', 'MM'], ['JW', 'E'], ['HG', 'HF']]) {
      expect(Math.abs(at(l, a).x - at(l, b).x), `${a}/${b}`).toBe(NODE_W + 28);
    }
    expect(at(l, 'HG').x).toBeLessThan(at(l, 'C').x);
    expect([at(l, 'J').parents, at(l, 'M').parents, at(l, 'C').parents]).toEqual([{ open: true }, { open: true }, { open: true }]);
    expect(at(l, 'JW').parents).toEqual({ open: false });            // abseits des Wegs bleibt zu
    expect([at(l, 'MM').parents, at(l, 'E').parents]).toEqual([undefined, undefined]);   // ohne Eltern kein Knopf
    expect(at(l, 'JW').kids).toEqual({ count: 1, open: false });     // weiteres Kind S
    expect(at(l, 'JW').moreKids).toBe(true);
    expect(at(l, 'HG').y).toBe(at(l, 'C').y);
    expect(at(l, 'H').y).toBe(at(l, 'M').y);
    noOverlap(l);
  });

  it('hebt den Weg hervor, den zweiten Elternteil aber nicht, und markiert beide Personen', () => {
    const l = buildPathLayout(tree, uncle, 0, undefined);
    expect(l.nodes.filter(n => !n.onPath).map(n => n.person.id).sort()).toEqual(['HF', 'MM']);
    expect(l.links.filter(k => !k.onPath)).toHaveLength(1);
    expect([at(l, 'H').badge, at(l, 'J').badge, at(l, 'M').badge]).toEqual(['Person A', 'Person B', undefined]);
    expect(l.nodes.filter(n => n.isRoot).map(n => n.person.id).sort()).toEqual(['H', 'J']);
  });

  it('lässt zusätzlich Eltern und Kinder aufklappen, ohne dass sich die Schlüssel des Wegs ändern', () => {
    const before = buildPathLayout(tree, uncle, 0, undefined);
    const l = buildPathLayout(tree, uncle, 0, undefined, new Set([stem + '/JW']), new Set([stem + '/JW']));
    expect(ids(l)).toEqual(['C', 'E', 'H', 'HF', 'HG', 'J', 'JW', 'M', 'MM', 'S', 'V']);
    expect(l.nodes.filter(n => !n.onPath).map(n => n.person.id).sort()).toEqual(['HF', 'MM', 'S', 'V']);
    expect(at(l, 'JW').parents).toEqual({ open: true });
    expect(at(l, 'JW').kids).toEqual({ count: 1, open: true });
    expect(at(l, 'V').parents).toEqual({ open: false });             // laut Server hat V selbst noch Eltern
    for (const n of before.nodes) { expect(l.nodes.some(x => x.key === n.key), n.key).toBe(true); }
    noOverlap(l);
  });

  it('lässt wie gewohnt auch Eltern auf dem Weg wieder zuklappen', () => {
    const l = buildPathLayout(tree, uncle, 0, undefined, new Set(), new Set(['0:J']));
    expect(ids(l)).toEqual(['J']);
    expect(at(l, 'J').parents).toEqual({ open: false });
  });

  it('bietet bei einem zweiten Elternteil dessen Eltern an, auch wenn die noch nicht geladen sind', () => {
    const l = buildPathLayout(graph(family, ['V', 'MM']), uncle, 0, undefined);
    expect(at(l, 'MM').parents).toEqual({ open: false });
  });

  it('stellt die Wurzelperson aus den Einstellungen unten an den Stamm, sonst Person B', () => {
    expect(planPath(uncle)[0].rootId).toBe('J');
    expect(planPath(uncle, 0, 'H')[0].rootId).toBe('H');
    expect(planPath(uncle, 0, 'jemand anderes')[0].rootId).toBe('J');
  });

  it('hält die Paare auch dann zusammen, wenn auf dem Weg die Mutter weiterführt', () => {
    // wie bei J – Vater M – Großmutter C: C hat außer ihren Eltern noch den Ehemann CM neben sich
    const g = graph([[['M', 'MM'], ['J']], [['CM', 'C'], ['M']], [['JW', 'E'], ['C', 'HG']], [['HF', 'HG'], ['H']]]);
    const l = buildPathLayout(g, uncle, 0, undefined);
    for (const [a, b] of [['M', 'MM'], ['C', 'CM'], ['JW', 'E'], ['HG', 'HF']]) {
      expect(at(l, a).y).toBe(at(l, b).y);
      expect(Math.abs(at(l, a).x - at(l, b).x), `${a}/${b}`).toBe(NODE_W + 28);
    }
    noOverlap(l);
  });

  it('beginnt in direkter Linie beim Nachkommen', () => {
    const g = graph([[['A'], ['k']], [['k'], ['B']]]);
    const r = relationship('A', 'B', { lines: [line(['A'], [], ['B', 'k'])] });
    const l = buildPathLayout(g, r, 0, 'A');
    expect(planPath(r, 0, 'A')[0].rootId).toBe('B');
    expect(l.nodes.map(n => n.x)).toEqual([0, 0, 0]);
    expect(at(l, 'A').y).toBeLessThan(at(l, 'B').y);
    expect(at(l, 'A').badge).toBe('Person A');
  });

  it('zeigt die gewählte Linie, lädt aber die Personen aller Linien', () => {
    // A und B sind über beide Elternteile verwandt: einmal über x, einmal über y
    const r = relationship('A', 'B', { lines: [line(['x'], ['A', 'a1'], ['B', 'b1']), line(['y'], ['A', 'a2'], ['B', 'b2'])] });
    expect(pathPersonIds(r).sort()).toEqual(['A', 'B', 'a1', 'a2', 'b1', 'b2', 'x', 'y']);
    const g = graph([[['x'], ['a1', 'b1']], [['y'], ['a2', 'b2']], [['a1', 'a2'], ['A']], [['b1', 'b2'], ['B']]]);
    const second = buildPathLayout(g, r, 1, undefined);
    expect(ids(second)).toEqual(['A', 'B', 'a1', 'a2', 'b1', 'b2', 'y']);
    expect(second.nodes.filter(n => n.onPath).map(n => n.person.id).sort()).toEqual(['A', 'B', 'a2', 'b2', 'y']);
  });

  // A heiratet F; Fs Vater SV und dessen Schwester T stammen von U ab; T heiratet Mann, dessen Mutter Mu auch B als Kind hat
  const marriages = relationship('A', 'B', { kind: 'CONNECTED', connection: [
    { person: ref('A') }, { person: ref('F'), type: 'PARTNER' }, { person: ref('SV'), type: 'PARENT' }, { person: ref('U'), type: 'PARENT' },
    { person: ref('T'), type: 'CHILD' }, { person: ref('Mann'), type: 'PARTNER' }, { person: ref('Mu'), type: 'PARENT' }, { person: ref('B'), type: 'CHILD' }] });
  const married = graph([[['SV', 'SM'], ['F']], [['U'], ['SV', 'T', 'Z']], [['Mu'], ['Mann', 'B']]], [], ['A']);

  it('stellt Verbindungen durch Heirat als Stammbäume nebeneinander dar, die Partner in derselben Generation', () => {
    expect(planPath(marriages).map(s => [s.rootId, s.startId, s.endId, s.join])).toEqual([
      ['A', 'A', 'A', undefined], ['T', 'F', 'T', 'partner'], ['B', 'Mann', 'B', 'partner']]);
    const l = buildPathLayout(married, marriages, 0, undefined);
    expect(ids(l)).toEqual(['A', 'B', 'F', 'Mann', 'Mu', 'SM', 'SV', 'T', 'U']);
    for (const [a, b] of [['A', 'F'], ['T', 'Mann']]) {
      expect(at(l, a).y).toBe(at(l, b).y);
      expect(at(l, a).x).toBeLessThan(at(l, b).x);
    }
    expect(l.links.filter(k => k.label?.text === '⚭')).toHaveLength(2);
    expect(at(l, 'SM').y).toBe(at(l, 'SV').y);                      // Fs Eltern als Paar
    expect(at(l, 'SM').onPath).toBe(false);
    expect(at(l, 'B').parents).toEqual({ open: true });
    expect(at(l, 'U').kids).toEqual({ count: 1, open: false });      // weiteres Kind Z
    expect([at(l, 'A').badge, at(l, 'B').badge]).toEqual(['Person A', 'Person B']);
    noOverlap(l);
  });

  it('lässt auch in Verbindungen durch Heirat weitere Verwandte aufklappen', () => {
    const closed = buildPathLayout(married, marriages, 0, undefined);
    const open = new Set(closed.nodes.filter(n => n.kids).map(n => n.key));
    const l = buildPathLayout(married, marriages, 0, undefined, open);
    expect(l.nodes.some(n => n.person.id === 'Z')).toBe(true);
    expect(at(l, 'Z').onPath).toBe(false);
    noOverlap(l);
  });

  it('bleibt auch dann überdeckungsfrei und in den Generationen, wenn der Anschluss zugeklappt ist', () => {
    const closed = buildPathLayout(married, marriages, 0, undefined);
    // der Baum um T wird unten zugeklappt: der Anschluss F verschwindet
    const l = buildPathLayout(married, marriages, 0, undefined, new Set(), new Set([at(closed, 'T').key]));
    expect(l.nodes.some(n => n.person.id === 'F')).toBe(false);
    expect(at(l, 'T').y).toBe(at(closed, 'T').y);
    expect(at(l, 'B').y).toBe(at(closed, 'B').y);
    expect(l.links.filter(k => k.label?.text === '⚭')).toHaveLength(1);
    noOverlap(l);
  });

  it('beginnt neu, wenn der Weg über ein Kind zu dessen zweitem Elternteil führt', () => {
    const r = relationship('A', 'P', { kind: 'CONNECTED', connection: [
      { person: ref('A') }, { person: ref('K'), type: 'CHILD' }, { person: ref('P'), type: 'PARENT' }] });
    expect(planPath(r).map(s => [s.startId, s.endId, s.join])).toEqual([['A', 'K', undefined], ['K', 'P', 'same']]);
    const l = buildPathLayout(graph([[['A'], ['K']], [['P'], ['K']]]), r, 0, undefined);
    expect(l.nodes.filter(n => n.person.id === 'K')).toHaveLength(2);
    noOverlap(l);
  });

  it('überdeckt auch bei zufälligen Verbindungen und beliebig auf- und zugeklappt keine Karten', () => {
    let seed = 11;
    const random = (n: number) => { seed = (seed * 48271) % 2147483647; return seed % n; };
    for (let run = 0; run < 60; run++) {
      let next = 0;
      const id = () => 'p' + next++;
      const families: [string[], string[]][] = [];
      const connection: Relationship['connection'] = [{ person: ref(id()) }];
      const steps = 1 + random(12);
      let descending = false;
      for (let i = 0; i < steps; i++) {
        const before = connection[connection.length - 1].person.id;
        const choices = ['PARENT', 'CHILD', 'PARTNER'] as const;
        const type: (typeof choices)[number] = choices[descending ? 1 + random(2) : random(3)];
        const person = id();
        const others = Array.from({ length: random(3) }, id);
        if (type === 'PARENT') { families.push([[person], [before, ...others]]); }
        if (type === 'CHILD') { families.push([[before], [person, ...others]]); }
        descending = type === 'CHILD';
        connection.push({ person: ref(person), type });
      }
      const r = relationship(connection[0].person.id, connection[connection.length - 1].person.id, { kind: 'CONNECTED', connection });
      const g = graph(families, [], connection.map(s => s.person.id));
      const open = new Set<string>();
      const toggled = new Set<string>();
      const flip = (set: Set<string>, key: string) => { if (!set.delete(key)) { set.add(key); } };
      let l = buildPathLayout(g, r, 0, undefined, open, toggled);
      for (let round = 0; round < 4; round++) {                      // erst alles öffnen
        l.nodes.filter(n => n.kids && !n.kids.open).forEach(n => open.add(n.key));
        l.nodes.filter(n => n.parents && !n.parents.open).forEach(n => flip(toggled, n.key));
        l = buildPathLayout(g, r, 0, undefined, open, toggled);
        noOverlap(l);
      }
      expect(new Set(l.nodes.map(n => n.key)).size).toBe(l.nodes.length);
      for (let click = 0; click < 12; click++) {                     // dann wahllos klicken, auch auf dem Weg
        const buttons = l.nodes.filter(n => n.kids || n.parents);
        if (!buttons.length) { break; }
        const n = buttons[random(buttons.length)];
        if (n.parents && (!n.kids || random(2))) { flip(toggled, n.key); } else { flip(open, n.key); }
        l = buildPathLayout(g, r, 0, undefined, open, toggled);
        noOverlap(l);
      }
    }
  });

  it('bleibt leer, wenn es keinen Weg über die Familie gibt', () => {
    const none = relationship('A', 'B', { kind: 'NONE' });
    expect(buildPathLayout(graph([], [], ['A', 'B']), none, 0, undefined).nodes).toEqual([]);
    expect(pathPersonIds(none)).toEqual([]);
  });
});
