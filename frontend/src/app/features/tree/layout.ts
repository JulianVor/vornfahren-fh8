import { hierarchy, tree } from 'd3-hierarchy';

import { ChildRelation, GraphFamily, GraphPerson, TreeGraph } from '../../core/models';

export const NODE_W = 210;
export const NODE_H = 76;
const GAP_X = 28;
const GAP_Y = 64;
/** Abstand zweier Generationen bzw. zweier Karten nebeneinander (Mitte zu Mitte) */
export const ROW_H = NODE_H + GAP_Y;
export const SLOT = NODE_W + GAP_X;

export interface LayoutNode {
  /** eindeutiger Schlüssel (Pfad); dieselbe Person kann bei Ahnenschwund mehrfach vorkommen */
  key: string;
  person: GraphPerson;
  x: number;
  y: number;
  depth: number;
  relation?: ChildRelation;
  /** Partner (Nachkommenansicht) als Textzeile */
  partnerLine?: string;
  /** Verwandtschaftsweg: gehört zum Weg (hervorgehoben), Marke rechts ("Person A") */
  onPath?: boolean;
  badge?: string;
  /** Verwandtschaftsweg: Eltern, die sich auf- und zuklappen lassen */
  parents?: { open: boolean };
  /** neben schon gezeigten Kindern gibt es weitere (für die Beschriftung des Knopfs) */
  moreKids?: boolean;
  /** hat ausgeblendete (eingeklappte) Zweige */
  collapsed: boolean;
  /** kann eingeklappt werden */
  hasChildren: boolean;
  /** weitere Verwandte müssen vom Server nachgeladen werden */
  canLoadMore: boolean;
  isRoot: boolean;
  /** Vorfahrenansicht: weitere Kinder, die sich auf- und zuklappen lassen */
  kids?: { count: number; open: boolean };
  /** dieselbe Person erscheint an anderer Stelle des Baums ebenfalls (Ahnenschwund) */
  duplicate: boolean;
}

export interface LayoutLink { key: string; d: string; relation?: ChildRelation; onPath?: boolean; label?: { text: string; x: number; y: number }; }
export interface TreeLayout { nodes: LayoutNode[]; links: LayoutLink[]; minX: number; maxX: number; minY: number; maxY: number; }

interface H { key: string; person: GraphPerson; relation?: ChildRelation; partnerLine?: string; children: H[]; hiddenChildren: boolean; canLoadMore: boolean; }

const RELATION_ORDER: Record<ChildRelation, number> = { BIRTH: 0, ADOPTED: 1, FOSTER: 2, STEP: 3, SEALING: 4, UNKNOWN: 5 };

function personMap(graph: TreeGraph): Map<string, GraphPerson> {
  return new Map(graph.persons.map(p => [p.id, p]));
}

export function shortYears(p: GraphPerson): string {
  const b = p.birthYear, d = p.deathYear;
  return b && d ? `${b} – ${d}` : b ? `* ${b}` : d ? `† ${d}` : '';
}

// ---------------------------------------------------------------------------- Vorfahrenansicht

/** Eine Karte im Baum. row zählt Generationen: Wurzel 0, Eltern +1, Kinder −1. */
export interface Card {
  key: string; person: GraphPerson; relation?: ChildRelation; partnerLine?: string; row: number;
  collapsed: boolean; hasParents: boolean; canLoadMore: boolean; kids?: { count: number; open: boolean };
  moreKids: boolean; parents?: { open: boolean }; onPath: boolean;
}
/** Vorfahr mit seinen Eltern (nach oben) und – falls aufgeklappt – seinen weiteren Kindern (nach unten). */
interface Ancestor { card: Card; up: Ancestor[]; side: Descendant[]; }
/** mates: auf dem Verwandtschaftsweg der zweite Elternteil, der als Karte neben dieser steht */
interface Descendant { card: Card; parentIds: string[]; down: Descendant[]; mates: Card[]; }

export interface Placed { card: Card; x: number; }
export interface Edge { from: Placed[]; to: Placed; down: boolean; relation?: ChildRelation; onPath: boolean; }
/** Bereits angeordneter Teilbaum; anchor ist die Karte, an der er aufgehängt ist. */
export interface Block { nodes: Placed[]; edges: Edge[]; anchor: Placed; }

/** Verwandtschaftsweg im Baum: Entlang dieser Verbindungen ist anfangs aufgeklappt, alles Übrige ist zu. */
export interface PinnedPath {
  /** je Person die Eltern auf dem Weg */
  parents: Map<string, string[]>;
  /** je Person die Kinder auf dem Weg */
  children: Map<string, string[]>;
}
export interface PathOptions extends PinnedPath {
  /** Schlüssel der Karten, deren Eltern entgegen diesem Anfangszustand auf- bzw. zugeklappt wurden */
  toggledParents: Set<string>;
}

export function shift(b: Block, dx: number): void { b.nodes.forEach(n => { n.x += dx; }); }

function rowRange(nodes: Placed[]): Map<number, [number, number]> {
  const out = new Map<number, [number, number]>();
  for (const n of nodes) {
    const r = out.get(n.card.row);
    out.set(n.card.row, r ? [Math.min(r[0], n.x), Math.max(r[1], n.x)] : [n.x, n.x]);
  }
  return out;
}

/** Kleinste Verschiebung, mit der "add" in jeder gemeinsamen Zeile rechts (1) bzw. links (−1) neben "base" liegt. */
export function besides(base: Placed[], add: Placed[], side: 1 | -1): number {
  const a = rowRange(base), b = rowRange(add);
  let dx: number | null = null;
  for (const [row, [min, max]] of b) {
    const r = a.get(row);
    if (!r) { continue; }
    const need = side > 0 ? r[1] - min + SLOT : r[0] - max - SLOT;
    dx = dx === null ? need : side > 0 ? Math.max(dx, need) : Math.min(dx, need);
  }
  return dx ?? side * SLOT;
}

/** Teilbäume nebeneinander setzen. */
function pack(blocks: Block[]): void {
  const done: Placed[] = [];
  blocks.forEach((block, i) => {
    if (i > 0) { shift(block, besides(done, block.nodes, 1)); }
    done.push(...block.nodes);
  });
}

/** side: auf welcher Seite (außen) ein Partner neben der Karte steht */
function layoutDown(d: Descendant, side: 1 | -1 = 1): Block {
  const blocks = d.down.map(k => layoutDown(k, side));
  pack(blocks);
  const self: Placed = { card: d.card, x: 0 };
  const couple = [self, ...d.mates.map((card, i) => ({ card, x: side * (i + 1) * SLOT }))];
  if (blocks.length) {
    // Kinder mittig unter der Karte bzw. unter dem Paar
    const center = (blocks[0].anchor.x + blocks[blocks.length - 1].anchor.x) / 2;
    blocks.forEach(b => shift(b, side * d.mates.length * SLOT / 2 - center));
  }
  return {
    anchor: self,
    nodes: [...couple, ...blocks.flatMap(b => b.nodes)],
    edges: [...blocks.flatMap(b => b.edges), ...blocks.map((b, i) => ({
      from: couple.filter(n => n === self || d.down[i].parentIds.includes(n.card.person.id)),
      to: b.anchor, down: true, relation: b.anchor.card.relation, onPath: b.anchor.card.onPath,
    }))],
  };
}

function layoutUp(a: Ancestor): Block {
  const parents = a.up.map(layoutUp);
  pack(parents);
  const split = Math.ceil(parents.length / 2);
  if (parents.length) {
    const center = parents.reduce((s, b) => s + b.anchor.x, 0) / parents.length;
    parents.forEach(b => shift(b, -center));
    // Platz für die eigene Karte: aufgeklappte Seitenzweige weiter oben dürfen bis in diese Zeile reichen
    for (let attempt = 0; attempt < 100; attempt++) {
      const hits = parents.flatMap(b => b.nodes).filter(n => n.card.row === a.card.row && Math.abs(n.x) < SLOT - 0.5);
      if (!hits.length) { break; }
      if (parents.length > 1) {
        const d = Math.max(...hits.map(n => SLOT - Math.abs(n.x)));
        parents.forEach((b, i) => shift(b, i < split ? -d : d));
      } else {
        const right = Math.max(...hits.map(n => SLOT - n.x)), left = Math.min(...hits.map(n => -SLOT - n.x));
        shift(parents[0], right <= -left ? right : left);
      }
    }
  }
  const self: Placed = { card: a.card, x: 0 };
  const nodes: Placed[] = [self, ...parents.flatMap(b => b.nodes)];
  const edges: Edge[] = parents.flatMap(b => b.edges);
  parents.forEach(b => edges.push({ from: [self], to: b.anchor, down: false, relation: b.anchor.card.relation,
    onPath: self.card.onPath && b.anchor.card.onPath }));

  // Aufgeklappte Kinder der Eltern stehen als Geschwister neben dieser Karte: beim ersten Elternteil links, sonst rechts
  const shown = new Set<string>();
  a.up.forEach((parent, i) => {
    const side: 1 | -1 = i < split ? -1 : 1;
    const kids = side < 0 ? [...parent.side].reverse() : parent.side;
    for (const kid of kids) {
      if (shown.has(kid.card.person.id)) { continue; }   // über den anderen Elternteil bereits gezeigt
      shown.add(kid.card.person.id);
      const block = layoutDown(kid, side);
      let dx = besides(nodes, block.nodes, side);
      dx = side < 0 ? Math.min(dx, -SLOT) : Math.max(dx, SLOT);
      shift(block, dx);
      nodes.push(...block.nodes);
      const from = parents.filter(b => kid.parentIds.includes(b.anchor.card.person.id)).map(b => b.anchor);
      edges.push(...block.edges, { from: from.length ? from : [parents[i].anchor], to: block.anchor, down: true, relation: kid.card.relation,
        onPath: kid.card.onPath });
    }
  });
  return { nodes, edges, anchor: self };
}

/** Kinder der Wurzel mittig darunter; ist dort schon ein Seitenzweig, an die nächste freie Stelle. */
function attachRootChildren(base: Block, kids: Descendant[]): void {
  if (!kids.length) { return; }
  const blocks = kids.map(k => layoutDown(k));
  pack(blocks);
  const center = (blocks[0].anchor.x + blocks[blocks.length - 1].anchor.x) / 2;
  blocks.forEach(b => shift(b, -center));
  const added = blocks.flatMap(b => b.nodes);
  const free = (dx: number) => added.every(n => base.nodes.every(o => o.card.row !== n.card.row || Math.abs(n.x + dx - o.x) >= SLOT - 0.5));
  const candidates = [0, ...base.nodes.flatMap(o => added.filter(n => n.card.row === o.card.row).flatMap(n => [o.x + SLOT - n.x, o.x - SLOT - n.x]))];
  const dx = candidates.filter(free).sort((x, y) => Math.abs(x) - Math.abs(y))[0] ?? besides(base.nodes, added, 1);
  blocks.forEach(b => shift(b, dx));
  base.nodes.push(...added);
  base.edges.push(...blocks.flatMap(b => b.edges),
    ...blocks.map(b => ({ from: [base.anchor], to: b.anchor, down: true, relation: b.anchor.card.relation, onPath: b.anchor.card.onPath })));
}

interface ChildRef { id: string; relation: ChildRelation; parentIds: string[]; }

/**
 * Vorfahrenansicht: Wurzel unten, Eltern darüber. Eltern aus mehreren Familien (leiblich, adoptiert, ...) erscheinen
 * nebeneinander. Bei jeder Person lassen sich die weiteren Kinder aufklappen (Schlüssel in "expanded"); sie sind nie von
 * sich aus sichtbar.
 */
export function buildAncestorLayout(graph: TreeGraph, collapsed: Set<string>, expanded: Set<string> = new Set()): TreeLayout {
  const block = ancestorBlock(graph, graph.rootPersonId, collapsed, expanded);
  return block ? blockToLayout(block.nodes, block.edges, card => card.key === graph.rootPersonId) : empty();
}

/**
 * Ordnet den Vorfahrenbaum einer Person an. Mit "path" (Verwandtschaftsweg) sind anfangs genau die Karten aufgeklappt,
 * über die der Weg führt: wie gewohnt erscheint dabei das Elternpaar, und von den Kindern die auf dem Weg. Alles Übrige
 * ist zu. "prefix" hält die Schlüssel mehrerer Bäume eindeutig.
 */
export function ancestorBlock(graph: TreeGraph, rootId: string, collapsed: Set<string>, expanded: Set<string>,
                              path?: PathOptions, prefix = ''): Block | null {
  const persons = personMap(graph);
  const parentLinks = new Map<string, { parent: string; relation: ChildRelation }[]>();
  const childLinks = new Map<string, ChildRef[]>();
  for (const f of graph.families) {
    for (const c of f.children) {
      const list = parentLinks.get(c.personId) ?? [];
      for (const pid of f.partnerIds) {
        list.push({ parent: pid, relation: c.relation });
        const kids = childLinks.get(pid) ?? [];
        if (!kids.some(k => k.id === c.personId)) { kids.push({ id: c.personId, relation: c.relation, parentIds: f.partnerIds }); }
        childLinks.set(pid, kids);
      }
      parentLinks.set(c.personId, list);
    }
  }
  const childrenOf = (id: string, exclude: string[]): ChildRef[] => (childLinks.get(id) ?? [])
    .filter(k => !exclude.includes(k.id) && persons.has(k.id))
    .map((k, i) => ({ k, i }))
    .sort((a, b) => (persons.get(a.k.id)!.birthYear ?? 9999) - (persons.get(b.k.id)!.birthYear ?? 9999) || a.i - b.i)
    .map(e => e.k);

  const partnerText = (id: string): string | undefined => {
    const fams = graph.families.filter(f => f.partnerIds.includes(id));
    const names = fams.flatMap(f => f.partnerIds.filter(p => p !== id)).map(p => persons.get(p)).filter((p): p is GraphPerson => !!p)
      .map(p => p.displayName + (p.birthYear ? ` (${p.birthYear})` : ''));
    return names.length ? '⚭ ' + names.join(', ') : undefined;
  };

  /** Kinder einer Karte: aufgeklappt alle, sonst nur die auf dem Weg. Der Knopf zählt die, die er verbirgt. */
  const children = (id: string, key: string, exclude: string[], total: number) => {
    const all = childrenOf(id, exclude);
    const pinned = path?.children.get(id) ?? [];
    const onWay = all.filter(k => pinned.includes(k.id));
    const open = expanded.has(key);
    const count = Math.max(total, all.length) - onWay.length;
    return { shown: open ? all : onWay, pinned, kids: count > 0 ? { count, open } : undefined, open, onWay };
  };

  const descendant = (ref: ChildRef, key: string, row: number, line: string[], onPath: boolean): Descendant => {
    const person = persons.get(ref.id)!;
    const c = children(ref.id, key, line, person.childCount ?? 0);
    // führt der Weg zu einem Kind weiter, erscheint wie bei den Vorfahren das Elternpaar
    const mates: Card[] = [...new Set(c.onWay.flatMap(k => k.parentIds))].filter(p => p !== ref.id && persons.has(p))
      .map(p => ({ key: `${key}+${p}`, person: persons.get(p)!, row, collapsed: false, hasParents: false, canLoadMore: false,
        moreKids: false, onPath: false }));
    return {
      parentIds: ref.parentIds, mates,
      card: { key, person, relation: ref.relation, partnerLine: !mates.length && (c.open || c.shown.length) ? partnerText(ref.id) : undefined,
        row, collapsed: false, hasParents: false, canLoadMore: false, kids: c.kids, moreKids: c.onWay.length > 0, onPath },
      down: c.shown.map(k => descendant(k, `${key}>${k.id}`, row - 1, [...line, k.id], onPath && c.pinned.includes(k.id))),
    };
  };

  const ancestor = (id: string, ids: string[], row: number, onPath: boolean, relation?: ChildRelation): Ancestor | null => {
    const person = persons.get(id);
    if (!person) { return null; }
    const key = prefix + ids.join('/');
    const parents = (parentLinks.get(id) ?? []).slice().sort((a, b) => RELATION_ORDER[a.relation] - RELATION_ORDER[b.relation]);
    const isCollapsed = !path && collapsed.has(key);
    const pinnedUp = path?.parents.get(id) ?? [];
    // Führt vom Weg ein zweiter Zweig abwärts, liegt er links. Dann steht in jedem Paar der Elternteil auf dem Weg links,
    // damit sich der Zweig nicht zwischen die Eltern schiebt. In direkter Linie bleibt die gewohnte Reihenfolge.
    if (path?.children.size) { parents.sort((a, b) => Number(!pinnedUp.includes(a.parent)) - Number(!pinnedUp.includes(b.parent))); }
    // auf dem Weg sind die Eltern anfangs offen, abseits davon zu; ein Klick kehrt das um
    const opened = !!path && (pinnedUp.length > 0) !== path.toggledParents.has(key);
    const visible = (path ? opened : !isCollapsed) ? parents : [];
    const up: Ancestor[] = [];
    for (const p of visible) {
      if (ids.includes(p.parent)) { continue; }   // Zyklus
      const n = ancestor(p.parent, [...ids, p.parent], row + 1, onPath && pinnedUp.includes(p.parent), p.relation);
      if (n) { up.push(n); }
    }
    // weitere Kinder: alle außer dem, über das diese Person erreicht wurde
    const via = ids.length > 1 ? [ids[ids.length - 2]] : [];
    const c = children(id, key, via, (person.childCount ?? 0) - via.length);
    const side = c.shown.map(k => descendant(k, `${key}>${k.id}`, row - 1, [...ids, k.id], onPath && c.pinned.includes(k.id)));
    return {
      up, side,
      card: { key, person, relation, row, collapsed: isCollapsed && parents.length > 0, hasParents: !path && up.length > 0,
        canLoadMore: !path && person.hasMoreAncestors && parents.length === 0,
        parents: path && (parents.length > 0 || person.hasMoreAncestors) ? { open: opened } : undefined,
        kids: c.kids, moreKids: via.length + c.onWay.length > 0, onPath },
    };
  };

  const root = ancestor(rootId, [rootId], 0, !!path);
  if (!root) { return null; }
  const block = layoutUp(root);
  attachRootChildren(block, root.side);
  return block;
}

export function rowY(row: number): number {
  return row === 0 ? 0 : -row * ROW_H;
}

/** Wandelt angeordnete Karten in Knoten und Verbindungslinien um. */
export function blockToLayout(placed: Placed[], edges: Edge[], isRoot: (card: Card) => boolean): TreeLayout {
  const counts = new Map<string, number>();
  placed.forEach(n => counts.set(n.card.person.id, (counts.get(n.card.person.id) ?? 0) + 1));
  const nodes: LayoutNode[] = placed.map(({ card, x }) => ({
    key: card.key, person: card.person, x, y: rowY(card.row), depth: Math.abs(card.row), relation: card.relation, partnerLine: card.partnerLine,
    collapsed: card.collapsed, hasChildren: card.hasParents || card.collapsed, canLoadMore: card.canLoadMore, kids: card.kids,
    moreKids: card.moreKids, parents: card.parents, onPath: card.onPath,
    isRoot: isRoot(card), duplicate: (counts.get(card.person.id) ?? 0) > 1,
  }));
  const links: LayoutLink[] = edges.map(e => {
    const sx = e.from.reduce((s, n) => s + n.x, 0) / e.from.length, sy = rowY(e.from[0].card.row);
    return { key: `${e.from[0].card.key}>${e.to.card.key}${e.down ? ':kind' : ''}`, relation: e.relation, onPath: e.onPath,
      d: e.down && e.from.length > 1 ? familyFork(e.from.map(n => n.x), sy, e.to.x, rowY(e.to.card.row))
        : elbow(sx, sy, e.to.x, rowY(e.to.card.row), e.down ? 1 : -1) };
  });
  return bounds({ nodes, links, minX: 0, maxX: 0, minY: 0, maxY: 0 });
}

/** Nachkommenansicht: Wurzel oben, Kinder darunter, Partner als Zeile in der Karte. */
export function buildDescendantLayout(graph: TreeGraph, collapsed: Set<string>): TreeLayout {
  const persons = personMap(graph);
  const byPartner = new Map<string, GraphFamily[]>();
  for (const f of graph.families) {
    for (const pid of f.partnerIds) { byPartner.set(pid, [...(byPartner.get(pid) ?? []), f]); }
  }
  const build = (id: string, path: string[], relation?: ChildRelation): H | null => {
    const person = persons.get(id);
    if (!person) { return null; }
    const key = path.join('/');
    const fams = byPartner.get(id) ?? [];
    const partners = fams.flatMap(f => f.partnerIds.filter(p => p !== id)).map(p => persons.get(p)).filter((p): p is GraphPerson => !!p);
    const partnerLine = partners.length
      ? '⚭ ' + partners.map(p => p.displayName + (p.birthYear ? ` (${p.birthYear})` : '')).join(', ')
      : fams.length ? '⚭ Partner unbekannt' : undefined;
    const kids = fams.flatMap(f => f.children.map(c => ({ id: c.personId, relation: c.relation })));
    const isCollapsed = collapsed.has(key);
    const children: H[] = [];
    if (!isCollapsed) {
      for (const k of kids) {
        if (path.includes(k.id)) { continue; }
        const n = build(k.id, [...path, k.id], k.relation);
        if (n) { children.push(n); }
      }
    }
    return { key, person, relation, partnerLine, children, hiddenChildren: isCollapsed && kids.length > 0,
      canLoadMore: person.hasMoreDescendants && kids.length === 0 };
  };
  const root = build(graph.rootPersonId, [graph.rootPersonId]);
  return root ? layout(root, graph.rootPersonId, 1) : empty();
}

function layout(root: H, rootId: string, direction: 1 | -1): TreeLayout {
  const h = hierarchy<H>(root, d => d.children);
  const t = tree<H>().nodeSize([NODE_W + GAP_X, NODE_H + GAP_Y]).separation(() => 1);
  const laid = t(h);
  const counts = new Map<string, number>();
  laid.each(n => counts.set(n.data.person.id, (counts.get(n.data.person.id) ?? 0) + 1));

  const nodes: LayoutNode[] = [];
  const links: LayoutLink[] = [];
  laid.each(n => {
    nodes.push({
      key: n.data.key, person: n.data.person, x: n.x, y: direction * n.y, depth: n.depth, relation: n.data.relation,
      partnerLine: n.data.partnerLine, collapsed: n.data.hiddenChildren, hasChildren: n.data.children.length > 0 || n.data.hiddenChildren,
      canLoadMore: n.data.canLoadMore, isRoot: n.data.person.id === rootId && n.depth === 0,
      duplicate: (counts.get(n.data.person.id) ?? 0) > 1,
    });
  });
  for (const n of laid.links()) {
    const s = { x: n.source.x, y: direction * n.source.y }, tg = { x: n.target.x, y: direction * n.target.y };
    links.push({ key: n.source.data.key + '>' + n.target.data.key, d: elbow(s.x, s.y, tg.x, tg.y, direction), relation: n.target.data.relation });
  }
  return bounds({ nodes, links, minX: 0, maxX: 0, minY: 0, maxY: 0 });
}

/** Verbindung zwischen Kartenrändern: Kind unten/oben, Eltern gegenüber. */
export function elbow(sx: number, sy: number, tx: number, ty: number, direction: 1 | -1): string {
  const y1 = sy + direction * (NODE_H / 2), y2 = ty - direction * (NODE_H / 2), mid = (y1 + y2) / 2;
  return `M${sx},${y1} C${sx},${mid} ${tx},${mid} ${tx},${y2}`;
}

/** Kind zweier gezeigter Eltern: von beiden Karten zu einem gemeinsamen Punkt und von dort zum Kind. */
export function familyFork(parentXs: number[], parentY: number, childX: number, childY: number): string {
  const bottom = parentY + NODE_H / 2, top = childY - NODE_H / 2, join = bottom + (top - bottom) * 0.4, mid = (join + top) / 2;
  const center = parentXs.reduce((s, x) => s + x, 0) / parentXs.length;
  const arms = parentXs.map(x => `M${x},${bottom} C${x},${join} ${x},${join} ${center},${join}`).join(' ');
  return `${arms} M${center},${join} C${center},${mid} ${childX},${mid} ${childX},${top}`;
}

/** Familienansicht: Eltern (mit Geschwistern in der Mitte), Wurzel + Partner, Kinder darunter. */
export function buildFamilyLayout(graph: TreeGraph): TreeLayout {
  const persons = personMap(graph);
  const root = persons.get(graph.rootPersonId);
  if (!root) { return empty(); }
  const parentFamilies = graph.families.filter(f => f.children.some(c => c.personId === root.id));
  const partnerFamilies = graph.families.filter(f => f.partnerIds.includes(root.id));
  const nodes: LayoutNode[] = [];
  const links: LayoutLink[] = [];
  const step = NODE_W + GAP_X, rowH = NODE_H + GAP_Y;
  const place = (row: GraphPerson[], y: number, keyPrefix: string, depth: number, extra?: (p: GraphPerson) => Partial<LayoutNode>) => {
    const w = (row.length - 1) * step;
    const xs = new Map<string, number>();
    row.forEach((p, i) => {
      const x = -w / 2 + i * step;
      xs.set(p.id, x);
      nodes.push({ key: `${keyPrefix}:${p.id}`, person: p, x, y, depth, collapsed: false, hasChildren: false, canLoadMore: false,
        isRoot: p.id === root.id, duplicate: false, ...(extra?.(p) ?? {}) });
    });
    return xs;
  };

  // Zeile 0: Eltern
  const parentRow: GraphPerson[] = [];
  for (const f of parentFamilies) {
    for (const pid of f.partnerIds) { const p = persons.get(pid); if (p && !parentRow.includes(p)) { parentRow.push(p); } }
  }
  const parentX = place(parentRow, -rowH, 'p', -1, p => ({ canLoadMore: p.hasMoreAncestors }));

  // Zeile 1: Geschwister, Wurzel, Partner
  const siblings: GraphPerson[] = [];
  for (const f of parentFamilies) {
    for (const c of f.children) { const p = persons.get(c.personId); if (p && p.id !== root.id && !siblings.includes(p)) { siblings.push(p); } }
  }
  const partners: GraphPerson[] = [];
  for (const f of partnerFamilies) {
    for (const pid of f.partnerIds) { const p = persons.get(pid); if (p && p.id !== root.id && !partners.includes(p)) { partners.push(p); } }
  }
  const mid = [...siblings, root, ...partners];
  // Wurzel soll mittig unter den Eltern stehen: Zeile so verschieben, dass die Wurzel bei x = Elternmitte liegt
  const midX0 = place(mid, 0, 'm', 0, p => ({ relation: undefined, canLoadMore: false, hasChildren: false, isRoot: p.id === root.id }));
  const parentCenter = parentRow.length ? parentRow.reduce((s, p) => s + (parentX.get(p.id) ?? 0), 0) / parentRow.length : 0;
  const shift = parentCenter - (midX0.get(root.id) ?? 0);
  nodes.filter(n => n.key.startsWith('m:')).forEach(n => { n.x += shift; });
  const midX = new Map<string, number>(); nodes.filter(n => n.key.startsWith('m:')).forEach(n => midX.set(n.person.id, n.x));

  // Zeile 2: Kinder
  const kids: GraphPerson[] = [];
  const kidFamily = new Map<string, GraphFamily>();
  for (const f of partnerFamilies) {
    for (const c of f.children) { const p = persons.get(c.personId); if (p && !kids.includes(p)) { kids.push(p); kidFamily.set(p.id, f); } }
  }
  const kidX = place(kids, rowH, 'c', 1, p => ({ canLoadMore: p.hasMoreDescendants, relation: kidFamily.get(p.id)?.children.find(c => c.personId === p.id)?.relation }));
  const kidShift = (midX.get(root.id) ?? 0) - (kids.length ? kids.reduce((s, p) => s + (kidX.get(p.id) ?? 0), 0) / kids.length : 0);
  nodes.filter(n => n.key.startsWith('c:')).forEach(n => { n.x += kidShift; });

  const xOf = (prefix: string, id: string) => nodes.find(n => n.key === `${prefix}:${id}`)?.x ?? 0;
  for (const f of parentFamilies) {
    const px = f.partnerIds.length ? f.partnerIds.reduce((s, id) => s + xOf('p', id), 0) / f.partnerIds.length : parentCenter;
    for (const c of f.children) {
      if (persons.has(c.personId)) { links.push({ key: `pf:${f.id}:${c.personId}`, d: elbow(px, -rowH, xOf('m', c.personId), 0, 1), relation: c.relation }); }
    }
  }
  for (const f of partnerFamilies) {
    const ids = f.partnerIds.filter(id => persons.has(id));
    const fx = ids.length ? ids.reduce((s, id) => s + xOf('m', id), 0) / ids.length : xOf('m', root.id);
    for (const c of f.children) {
      if (persons.has(c.personId)) { links.push({ key: `cf:${f.id}:${c.personId}`, d: elbow(fx, 0, xOf('c', c.personId), rowH, 1), relation: c.relation }); }
    }
    if (ids.length === 2) {
      const [a, b] = ids.map(id => xOf('m', id));
      links.push({ key: `mf:${f.id}`, d: `M${Math.min(a, b) + NODE_W / 2},0 L${Math.max(a, b) - NODE_W / 2},0` });
    }
  }
  return bounds({ nodes, links, minX: 0, maxX: 0, minY: 0, maxY: 0 });
}

/** Fügt nachgeladene Verwandte in den vorhandenen Graphen ein (neue Daten haben Vorrang). */
export function mergeGraphs(base: TreeGraph, extra: TreeGraph): TreeGraph {
  const persons = new Map(base.persons.map(p => [p.id, p]));
  extra.persons.forEach(p => persons.set(p.id, p));
  return { ...base, truncated: base.truncated || extra.truncated, persons: [...persons.values()], families: mergeFamilies(base, extra) };
}

/**
 * Fügt nachgeladene Kinder ein, ohne Bekanntes zu überschreiben: Die Kinder-Abfrage kennt z. B. die Ladegrenze der
 * Vorfahren nicht. Familien werden zusammengeführt (alle Kinder beider Quellen).
 */
export function mergeChildren(base: TreeGraph, extra: TreeGraph): TreeGraph {
  const persons = new Map(base.persons.map(p => [p.id, p]));
  extra.persons.forEach(p => {
    const known = persons.get(p.id);
    persons.set(p.id, known ? { ...known, childCount: p.childCount ?? known.childCount,
      hasMoreAncestors: known.hasMoreAncestors || p.hasMoreAncestors } : p);
  });
  return { ...base, truncated: base.truncated || extra.truncated, persons: [...persons.values()], families: mergeFamilies(base, extra) };
}

function mergeFamilies(base: TreeGraph, extra: TreeGraph): GraphFamily[] {
  const families = new Map(base.families.map(f => [f.id, f]));
  extra.families.forEach(f => {
    const known = families.get(f.id);
    families.set(f.id, known ? {
      ...known,
      ...f,
      partnerIds: [...known.partnerIds, ...f.partnerIds.filter(id => !known.partnerIds.includes(id))],
      children: [...new Map([...known.children, ...f.children].map(c => [c.personId, c])).values()],
    } : f);
  });
  return [...families.values()];
}

function empty(): TreeLayout { return { nodes: [], links: [], minX: 0, maxX: 0, minY: 0, maxY: 0 }; }

export function bounds(l: TreeLayout): TreeLayout {
  if (!l.nodes.length) { return l; }
  l.minX = Math.min(...l.nodes.map(n => n.x)) - NODE_W / 2;
  l.maxX = Math.max(...l.nodes.map(n => n.x)) + NODE_W / 2;
  l.minY = Math.min(...l.nodes.map(n => n.y)) - NODE_H / 2;
  l.maxY = Math.max(...l.nodes.map(n => n.y)) + NODE_H / 2;
  return l;
}
