import { PersonRef, Relationship, TreeGraph } from '../../core/models';
import { Edge, LayoutLink, NODE_H, NODE_W, PinnedPath, Placed, SLOT, TreeLayout, ancestorBlock, besides, blockToLayout, rowY, shift } from './layout';

/**
 * Verwandtschaftsweg im normalen Stammbaum: Anfangs ist genau entlang der Verbindung zwischen A und B aufgeklappt
 * (mit beiden Eltern, wie gewohnt), weitere Eltern und Kinder lassen sich öffnen.
 *
 * Ein Abschnitt ist ein gewöhnlicher Vorfahrenbaum. Blutsverwandtschaft braucht nur einen; bei Verbindungen durch Heirat
 * beginnt mit jedem Partner ein weiterer, der rechts daneben steht.
 */
export interface Segment {
  /** Person unten am Stamm dieses Abschnitts */
  rootId: string;
  path: PinnedPath;
  /** erste und letzte Person in der Reihenfolge von A nach B */
  startId: string;
  endId: string;
  /** deren Generation über der Person unten am Stamm */
  startRow: number;
  endRow: number;
  /** Anschluss an den vorigen Abschnitt: über einen Partner oder über dieselbe Person (Kind mit zweiter Elternfamilie) */
  join?: 'partner' | 'same';
}

/** Alle Personen, die für den Weg (bei mehreren Linien: für alle) geladen werden müssen. */
export function pathPersonIds(r: Relationship): string[] {
  const people: PersonRef[] = [...r.lines.flatMap(l => [...l.ancestors, ...l.pathA, ...l.pathB]), ...r.connection.map(s => s.person)];
  return people.length ? [...new Set([r.from.id, r.to.id, ...people.map(p => p.id)])] : [];
}

/**
 * @param rootChain vom untersten Menschen aufwärts bis unmittelbar unter die Vorfahren
 * @param apex      oberste Person(en) des Abschnitts
 * @param otherChain der zweite Zweig, ebenfalls von unten nach oben
 */
function segment(rootChain: string[], apex: string[], otherChain: string[], startId: string, endId: string, join?: Segment['join']): Segment {
  const parents = new Map<string, string[]>();
  const children = new Map<string, string[]>();
  rootChain.forEach((id, i) => parents.set(id, i + 1 < rootChain.length ? [rootChain[i + 1]] : apex));
  if (otherChain.length) {
    apex.forEach(id => children.set(id, [otherChain[otherChain.length - 1]]));
    otherChain.forEach((id, i) => { if (i > 0) { children.set(id, [otherChain[i - 1]]); } });
  }
  const rowOf = (id: string) => {
    const up = rootChain.indexOf(id), other = otherChain.indexOf(id);
    return up >= 0 ? up : other >= 0 ? rootChain.length - otherChain.length + other : rootChain.length;
  };
  return { rootId: rootChain[0] ?? apex[0], path: { parents, children }, startId, endId, startRow: rowOf(startId), endRow: rowOf(endId), join };
}

/**
 * Zerlegt die Verwandtschaft in Abschnitte. Bei Blutsverwandtschaft ist "preferredRootId" (die Wurzelperson aus den
 * Einstellungen) unten am Stamm, wenn sie A oder B ist, sonst B. In direkter Linie ist es immer der Nachkomme.
 */
export function planPath(r: Relationship, lineIndex = 0, preferredRootId?: string): Segment[] {
  const line = r.lines[Math.min(Math.max(lineIndex, 0), r.lines.length - 1)];
  if (line) {
    const a = line.pathA.map(p => p.id);
    const b = line.pathB.map(p => p.id);
    const rootIsA = !b.length || (!!a.length && preferredRootId === r.from.id);
    return [segment(rootIsA ? a : b, line.ancestors.map(p => p.id), rootIsA ? b : a, r.from.id, r.to.id)];
  }
  if (r.connection.length < 2) { return []; }

  const segments: Segment[] = [];
  let up = [r.connection[0].person.id];
  let down: string[] = [];
  let join: Segment['join'];
  // jeder Abschnitt führt erst aufwärts und dann abwärts
  const close = () => {
    const top = up[up.length - 1];
    segments.push(down.length
      ? segment([...down].reverse(), [top], up.slice(0, -1), up[0], down[down.length - 1], join)
      : segment(up.slice(0, -1), [top], [], up[0], top, join));
  };
  for (const step of r.connection.slice(1)) {
    const id = step.person.id;
    if (step.type === 'CHILD') {
      down.push(id);
    } else if (step.type === 'PARENT' && !down.length) {
      up.push(id);
    } else {
      const turn = down[down.length - 1];
      close();
      up = step.type === 'PARENT' ? [turn, id] : [id];
      down = [];
      join = step.type === 'PARENT' ? 'same' : 'partner';
    }
  }
  close();
  return segments;
}

export function buildPathLayout(graph: TreeGraph, r: Relationship, lineIndex: number, preferredRootId: string | undefined,
                                expanded: Set<string> = new Set(), toggledParents: Set<string> = new Set()): TreeLayout {
  const nodes: Placed[] = [];
  const edges: Edge[] = [];
  const marriages: { from: Placed; to: Placed }[] = [];
  let previous: { segment: Segment; nodes: Placed[]; offset: number } | undefined;
  const onWay = (list: Placed[], id: string) => list.find(n => n.card.onPath && n.card.person.id === id);

  planPath(r, lineIndex, preferredRootId).forEach((s, i) => {
    const block = ancestorBlock(graph, s.rootId, new Set(), expanded, { ...s.path, toggledParents }, `${i}:`);
    if (!block) { return; }
    // Anschluss in derselben Generation; das gilt auch, wenn er gerade zugeklappt ist
    const offset = previous ? previous.offset + previous.segment.endRow - s.startRow : 0;
    block.nodes.forEach(n => { n.card.row += offset; });
    // so weit rechts, dass sich in keiner Zeile Karten überdecken
    if (nodes.length) { shift(block, besides(nodes, block.nodes, 1)); }
    const from = previous && onWay(previous.nodes, previous.segment.endId);
    const to = onWay(block.nodes, s.startId);
    if (from && to && s.join === 'partner') { marriages.push({ from, to }); }
    nodes.push(...block.nodes);
    edges.push(...block.edges);
    previous = { segment: s, nodes: block.nodes, offset };
  });
  if (!nodes.length) { return { nodes: [], links: [], minX: 0, maxX: 0, minY: 0, maxY: 0 }; }

  const layout = blockToLayout(nodes, edges, card => card.onPath && (card.person.id === r.from.id || card.person.id === r.to.id));
  layout.nodes.filter(n => n.isRoot).forEach(n => { n.badge = n.person.id === r.from.id ? 'Person A' : 'Person B'; });
  layout.links.push(...marriages.map(m => marriageLink(m.from, m.to, nodes)));
  return layout;
}

/** Waagerecht zwischen den Karten; liegt etwas dazwischen, führt die Linie unter der Zeile entlang. */
function marriageLink(from: Placed, to: Placed, all: Placed[]): LayoutLink {
  const y = rowY(from.card.row);
  const blocked = to.x - from.x > SLOT + 0.5 && all.some(n => n.card.row === from.card.row && n.x > from.x && n.x < to.x);
  const key = `ehe:${from.card.key}>${to.card.key}`;
  if (!blocked) {
    const left = from.x + NODE_W / 2, right = to.x - NODE_W / 2;
    return { key, onPath: true, d: `M${left},${y} L${right},${y}`, label: { text: '⚭', x: (left + right) / 2, y: y - 6 } };
  }
  const bottom = y + NODE_H / 2, low = bottom + 18, left = from.x + NODE_W / 2 - 20, right = to.x - NODE_W / 2 + 20;
  return { key, onPath: true, d: `M${left},${bottom} L${left},${low} L${right},${low} L${right},${bottom}`,
    label: { text: '⚭', x: (left + right) / 2, y: low + 14 } };
}
