import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { Observable, Subscription, finalize, forkJoin, map, of, switchMap } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { Relationship, TreeGraph } from '../../core/models';
import { mergeChildren, mergeGraphs } from './layout';
import { pathPersonIds } from './path-layout';

export type TreeMode = 'ancestors' | 'descendants' | 'family';
type Direction = Exclude<TreeMode, 'family'>;
interface Branch {
  key: string;
  fetch: () => Observable<TreeGraph>;
  merge: typeof mergeGraphs;
  graph: TreeGraph;
}

/** Die Lebensdauer aller Anfragen ist an die gerade geöffnete Ansicht gebunden. */
@Injectable()
export class TreeGraphLoader {
  private readonly api = inject(ApiService);
  private readonly pending = signal(0);
  readonly loading = computed(() => this.pending() > 0);
  readonly graph = signal<TreeGraph | null>(null);
  readonly path = signal<Relationship | null>(null);
  readonly pathFailed = signal(false);
  private requests = new Subscription();
  private expansions = new Subscription();
  private refreshRequest?: Subscription;
  private readonly branches = new Map<string, Branch>();
  private base?: () => Observable<TreeGraph>;
  private treeId: string | null = null;

  constructor() { inject(DestroyRef).onDestroy(() => this.requests.unsubscribe()); }

  private reset(treeId: string | null): void {
    this.requests.unsubscribe();
    this.requests = new Subscription();
    this.cancelExpansions();
    this.branches.clear();
    this.base = undefined;
    this.treeId = treeId;
    this.graph.set(null);
    this.path.set(null);
    this.pathFailed.set(false);
  }

  private load<T>(call: Observable<T>, next: (data: T) => void, error = () => {}): Subscription {
    this.pending.update(n => n + 1);
    const request = call.pipe(finalize(() => this.pending.update(n => n - 1))).subscribe({ next, error });
    this.requests.add(request);
    return request;
  }

  open(treeId: string | null, rootId: string | undefined, mode: TreeMode, generations: number): void {
    this.reset(treeId);
    if (!treeId) { return; }
    const root = rootId ? of(rootId) : this.api.recentPersons(treeId).pipe(map(list => list[0]?.id));
    this.load(root.pipe(switchMap(id => {
      if (!id) { return of(null); }
      this.base = () => mode === 'family' ? this.api.familyView(treeId, id) : this.api[mode](treeId, id, generations);
      return this.base();
    })), graph => this.graph.set(graph));
  }

  openPath(treeId: string | null, from: string, to: string): void {
    this.reset(treeId);
    if (!treeId) { return; }
    this.load(this.api.relationship(treeId, from, to).pipe(switchMap(path => {
      const ids = pathPersonIds(path);
      this.base = ids.length ? () => this.api.selectionGraph(treeId, ids) : undefined;
      return forkJoin({ path: of(path), graph: this.base ? this.base() : of(null) });
    })), result => { this.path.set(result.path); this.graph.set(result.graph); }, () => this.pathFailed.set(true));
  }

  expand(direction: Direction, person: string, depth: number, apply: (merge: () => void) => void): void {
    const tree = this.treeId;
    if (!tree || !this.graph()) { return; }
    const key = [direction, person, depth].join('/');
    if (this.branches.has(key)) { apply(() => {}); return; }
    const fetch = () => this.api[direction](tree, person, depth);
    const merge = depth === 1 ? mergeChildren : mergeGraphs;
    const request = this.load(fetch(), extra => {
      this.branches.set(key, { key, fetch, merge, graph: extra });
      apply(() => this.graph.update(current => current && merge(current, extra)));
    });
    this.expansions.add(request);
  }

  cancelExpansions(): void {
    this.expansions.unsubscribe();
    this.expansions = new Subscription();
  }

  /** Nach dem Bearbeiten auch bereits nachgeladene Zweige aktualisieren. */
  refresh(): void {
    if (!this.base) { return; }
    this.refreshRequest?.unsubscribe();
    const known = [...this.branches.values()];
    this.refreshRequest = this.load(forkJoin([this.base(), ...known.map(branch => branch.fetch())]), ([base, ...extras]) => {
      known.forEach((branch, i) => { if (this.branches.get(branch.key) === branch) { branch.graph = extras[i]; } });
      // Zweige, die während der Aktualisierung hinzugekommen sind, gehören ebenfalls zur Ansicht.
      for (const branch of this.branches.values()) { base = branch.merge(base, branch.graph); }
      this.graph.set(base);
    });
  }
}
