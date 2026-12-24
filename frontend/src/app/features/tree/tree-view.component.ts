import { Component, Directive, ElementRef, afterNextRender, afterRenderEffect, computed, effect, inject, input, output, signal, untracked, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatSliderModule } from '@angular/material/slider';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Router, RouterLink } from '@angular/router';
import { select } from 'd3-selection';
import { ZoomBehavior, ZoomTransform, zoom, zoomIdentity } from 'd3-zoom';
import { StateService } from '../../core/state.service';
import { lifespan } from '../../core/util';
import { PersonPickerComponent } from '../../shared/person-picker.component';
import { LayoutNode, NODE_H, NODE_W, TreeLayout, buildAncestorLayout, buildDescendantLayout, buildFamilyLayout, shortYears } from './layout';
import { buildPathLayout } from './path-layout';
import { TreeGraphLoader, TreeMode } from './tree-graph-loader';

@Directive({
  selector: '[treeAction]',
  host: {
    role: 'button', tabindex: '0',
    '(click)': 'activate($event)', '(keydown.enter)': 'activate($event)', '(keydown.space)': 'activate($event)',
    '(dblclick)': '$event.stopPropagation()',
  },
})
class TreeActionDirective {
  readonly activated = output<Event>();

  protected activate(event: Event): void {
    event.preventDefault();
    event.stopPropagation();
    if (!(event instanceof KeyboardEvent && event.repeat)) { this.activated.emit(event); }
  }
}

/**
 * Interaktiver Stammbaum (SVG): Vorfahren-, Nachkommen- und Familienansicht, Zoomen/Verschieben, Zweige ein-/ausklappen.
 * Es werden nur die jeweils benötigten Verwandten geladen; an der Ladegrenze lassen sich weitere Generationen nachladen.
 */
@Component({
  selector: 'app-tree-view',
  providers: [TreeGraphLoader],
  imports: [FormsModule, RouterLink, MatButtonModule, MatButtonToggleModule, MatIconModule, MatSliderModule, MatCardModule,
    PersonPickerComponent, MatTooltipModule, TreeActionDirective],
  template: `
    <div class="wrap">
      @if (pathMode()) {
        <div class="bar">
          <div class="path-title">
            <b>Verwandtschaftsweg</b>
            @if (pathInfo(); as p) { <span>{{ p.text }}</span> }
          </div>
          @if ((path()?.lines?.length ?? 0) > 1) {
            <mat-button-toggle-group [value]="lineIndex()" (change)="showLine($event.value)" aria-label="Verwandtschaftslinie" hideSingleSelectionIndicator>
              @for (l of path()!.lines; track $index) { <mat-button-toggle [value]="$index">Linie {{ $index + 1 }}</mat-button-toggle> }
            </mat-button-toggle-group>
          }
          <span class="spacer"></span>
          @if (expanded().size || toggledParents().size) {
            <button mat-button (click)="showOnlyPath()"><mat-icon>unfold_less</mat-icon> Nur den Weg</button>
          }
          <a mat-button routerLink="/verwandtschaft" [queryParams]="{ a: von(), b: bis() }"><mat-icon>arrow_back</mat-icon> Zur Verwandtschaft</a>
          <a mat-button [routerLink]="['/stammbaum', von()]"><mat-icon>account_tree</mat-icon> Ganzer Stammbaum</a>
          <span class="zoom">
          <button mat-icon-button (click)="zoomBy(1.25)" aria-label="Vergrößern" matTooltip="Vergrößern"><mat-icon>zoom_in</mat-icon></button>
          <button mat-icon-button (click)="zoomBy(0.8)" aria-label="Verkleinern" matTooltip="Verkleinern"><mat-icon>zoom_out</mat-icon></button>
          <button mat-icon-button (click)="fit()" aria-label="Einpassen" matTooltip="Alles einpassen"><mat-icon>fit_screen</mat-icon></button>
          </span>
        </div>
      } @else {
      <div class="bar">
        <mat-button-toggle-group [value]="mode()" (change)="setMode($event.value)" aria-label="Ansicht" hideSingleSelectionIndicator>
          <mat-button-toggle value="ancestors"><mat-icon>arrow_upward</mat-icon> Vorfahren</mat-button-toggle>
          <mat-button-toggle value="descendants"><mat-icon>arrow_downward</mat-icon> Nachkommen</mat-button-toggle>
          <mat-button-toggle value="family"><mat-icon>family_restroom</mat-icon> Familie</mat-button-toggle>
        </mat-button-toggle-group>

        @if (state.currentTreeId(); as tree) {
          <app-person-picker class="picker" [treeId]="tree" label="Wurzelperson" [limit]="8"
            [value]="rootPerson()" (picked)="setRoot($event.id)" />
        }

        @if (mode() !== 'family') {
          <label class="gens">Generationen: <b>{{ generations() }}</b>
            <mat-slider min="1" max="8" step="1" discrete><input matSliderThumb [ngModel]="generations()" (ngModelChange)="setGenerations($event)" aria-label="Generationen"></mat-slider>
          </label>
        }
        <span class="spacer"></span>
        <button mat-icon-button (click)="zoomBy(1.25)" aria-label="Vergrößern" matTooltip="Vergrößern"><mat-icon>zoom_in</mat-icon></button>
        <button mat-icon-button (click)="zoomBy(0.8)" aria-label="Verkleinern" matTooltip="Verkleinern"><mat-icon>zoom_out</mat-icon></button>
        <button mat-icon-button (click)="fit()" aria-label="Einpassen" matTooltip="Alles einpassen"><mat-icon>fit_screen</mat-icon></button>
      </div>
      }

      <div class="stage" #stage>
        @if (pathMode()) {
          @if (pathFailed()) {
            <div class="empty" role="alert">Der Verwandtschaftsweg konnte nicht geladen werden.</div>
          } @else if (path() && !layout().nodes.length) {
            <div class="empty">Zwischen diesen Personen gibt es keinen Weg über Eltern, Kinder oder Partner.</div>
          }
        } @else if (!graph() && !loading()) {
          <div class="empty">Wählen Sie eine Wurzelperson – oder <a class="link" routerLink="/personen">legen Sie zuerst Personen an</a>.</div>
        }
        @if (loading()) { <div class="loading">Lade …</div> }
        <svg #svg class="svg" role="group" aria-label="Stammbaum" tabindex="0" (keydown)="keys($event)">
          <g [attr.transform]="transformStr()">
            @for (l of layout().links; track l.key) {
              <path [attr.d]="l.d" class="link-path" [class.alt]="l.relation && l.relation !== 'BIRTH'" [class.on-path]="l.onPath" fill="none" />
              @if (l.label; as mark) { <text [attr.x]="mark.x" [attr.y]="mark.y" class="marriage" text-anchor="middle">{{ mark.text }}</text> }
            }
            @for (n of layout().nodes; track n.key) {
              <g class="node" [attr.transform]="'translate(' + (n.x - W / 2) + ',' + (n.y - H / 2) + ')'" [class.selected]="selectedKey() === n.key"
                 [class.root]="n.isRoot" [class.on-path]="n.onPath" (click)="select(n, $event)" (dblclick)="open(n)" (keydown.enter)="select(n, $event)" tabindex="0">
                <rect [attr.width]="W" [attr.height]="H" rx="10" class="card" [class.m]="n.person.sex === 'MALE'" [class.f]="n.person.sex === 'FEMALE'" />
                <text x="12" y="24" class="name">{{ clip(n.person.displayName, 26) }}</text>
                <text x="12" y="42" class="meta">{{ years(n) }}</text>
                <text x="12" y="58" class="meta">{{ clip(n.partnerLine ?? n.person.birthPlace ?? '', 32) }}</text>
                @if (n.badge) { <text [attr.x]="W - 10" y="42" class="rel badge" text-anchor="end">{{ n.badge }}</text> }
                @if (n.relation && n.relation !== 'BIRTH') { <text [attr.x]="W - 10" y="16" class="rel" text-anchor="end">{{ relationLabel(n.relation) }}</text> }
                @if (n.duplicate) { <text [attr.x]="W - 10" y="58" class="rel" text-anchor="end">↺ mehrfach</text> }
                @if (n.hasChildren) {
                  <g treeAction class="btn" [attr.transform]="'translate(' + (W / 2) + ',' + (mode() === 'ancestors' ? 0 : H) + ')'"
                     [attr.aria-expanded]="!n.collapsed" [attr.aria-label]="(n.collapsed ? 'Zweig einblenden' : 'Zweig ausblenden') + ' (' + n.person.displayName + ')'"
                     (activated)="toggle(n, $event)">
                    <path class="hit" d="M-22 -22h44v44h-44z" />
                    <circle r="11" /><text y="4" text-anchor="middle">{{ n.collapsed ? '+' : '−' }}</text>
                    <title>{{ n.collapsed ? 'Zweig einblenden' : 'Zweig ausblenden' }}</title>
                  </g>
                }
                @if (n.parents; as up) {
                  <g treeAction class="btn parents" [attr.transform]="'translate(' + (W / 2) + ',0)'" [attr.aria-label]="parentsTitle(n)"
                     [attr.aria-expanded]="up.open" (activated)="toggleParents(n, $event)">
                    <path class="hit" d="M-22 -22h44v44h-44z" />
                    <circle r="11" /><text y="4" text-anchor="middle">{{ up.open ? '−' : '+' }}</text>
                    <title>{{ parentsTitle(n) }}</title>
                  </g>
                }
                @if (n.kids; as k) {
                  <g treeAction class="btn kids" [class.open]="k.open" [attr.transform]="'translate(' + (W / 2) + ',' + H + ')'"
                     [attr.aria-label]="kidsTitle(n)" [attr.aria-expanded]="k.open" (activated)="toggleKids(n, $event)">
                    <path class="hit" d="M-24 -22h48v44h-48z" />
                    <rect x="-24" y="-10" width="48" height="20" rx="10" /><text y="4" text-anchor="middle">{{ k.open ? '▴' : '▾' }} {{ k.count }}</text>
                    <title>{{ kidsTitle(n) }}</title>
                  </g>
                }
                @if (n.canLoadMore) {
                  <g treeAction class="btn more" [attr.transform]="'translate(' + (W / 2) + ',' + (mode() === 'ancestors' ? 0 : H) + ')'"
                     [attr.aria-label]="'Weitere Verwandte laden (' + n.person.displayName + ')'" (activated)="loadMore(n, $event)">
                    <path class="hit" d="M-22 -22h44v44h-44z" />
                    <circle r="11" /><text y="4" text-anchor="middle">+</text><title>Weitere Verwandte laden</title>
                  </g>
                }
              </g>
            }
          </g>
        </svg>

        @if (selected(); as s) {
          <mat-card class="panel">
            <mat-card-header>
              <mat-card-title>{{ s.person.displayName }}</mat-card-title>
              <mat-card-subtitle>{{ life(s.person) }}</mat-card-subtitle>
            </mat-card-header>
            <mat-card-content>
              @if (s.person.birthPlace) { <div class="small">* {{ s.person.birthDate }} {{ s.person.birthPlace }}</div> }
              @if (s.person.deathDate) { <div class="small">† {{ s.person.deathDate }} {{ s.person.deathPlace }}</div> }
            </mat-card-content>
            <mat-card-actions class="actions">
              <a mat-flat-button [routerLink]="['/personen', s.person.id]"><mat-icon>person</mat-icon> Details</a>
              <button mat-stroked-button (click)="setRoot(s.person.id)"><mat-icon>my_location</mat-icon> Als Wurzel</button>
              <button mat-button (click)="selectedKey.set(null)">Schließen</button>
            </mat-card-actions>
          </mat-card>
        }
      </div>
      @if (graph()?.truncated) { <div class="trunc">Die Ansicht wurde aus Leistungsgründen begrenzt. Reduzieren Sie die Generationen oder blenden Sie Zweige aus.</div> }
    </div>
  `,
  styles: `
    .wrap { display: flex; flex-direction: column; height: calc(100vh - 64px); }
    .bar { display: flex; gap: 12px; align-items: center; flex-wrap: wrap; padding: 8px 12px; background: var(--mat-sys-surface-container-low); }
    .zoom { display: inline-flex; flex-wrap: nowrap; }
    .picker { width: 260px; } .gens { display: flex; align-items: center; gap: 4px; font-size: 14px; }
    .path-title { display: flex; flex-direction: column; font-size: 14px; max-width: 100%; } .badge { font-weight: 700; }
    .stage { position: relative; flex: 1 1 auto; overflow: hidden; background: var(--mat-sys-surface-container-lowest); }
    .svg { width: 100%; height: 100%; display: block; cursor: grab; outline: none; touch-action: none; } .svg:active { cursor: grabbing; }
    .link-path { stroke: var(--mat-sys-outline); stroke-width: 1.6; } .link-path.alt { stroke-dasharray: 6 4; stroke: var(--mat-sys-tertiary); }
    .link-path.on-path { stroke: var(--mat-sys-primary); stroke-width: 2.6; }
    .marriage { font: 14px Roboto, sans-serif; fill: var(--mat-sys-primary); }
    .node { cursor: pointer; outline: none; }
    .card { fill: var(--mat-sys-surface-container); stroke: var(--mat-sys-outline-variant); stroke-width: 1.5; }
    .card.m { stroke: #4a7fc1; } .card.f { stroke: #c1587f; }
    .node.on-path .card { stroke-width: 3; }
    .node.selected .card, .node:focus .card { stroke: var(--mat-sys-primary); stroke-width: 3; fill: var(--mat-sys-primary-container); }
    .node.root .card { fill: var(--mat-sys-secondary-container); }
    .name { font: 500 14px Roboto, sans-serif; fill: var(--mat-sys-on-surface); }
    .meta { font: 12px Roboto, sans-serif; fill: var(--mat-sys-on-surface-variant); }
    .rel { font: 11px Roboto, sans-serif; fill: var(--mat-sys-tertiary); }
    .btn { cursor: pointer; } .btn circle { fill: var(--mat-sys-primary); } .btn text { fill: var(--mat-sys-on-primary); font: 700 15px Roboto, sans-serif; pointer-events: none; }
    .btn.more circle { fill: var(--mat-sys-tertiary); }
    .btn .hit { fill: transparent; pointer-events: all; }
    .btn:focus-visible .hit { stroke: var(--mat-sys-on-surface); stroke-width: 2; vector-effect: non-scaling-stroke; }
    .btn.kids rect { fill: var(--mat-sys-surface-container-highest); stroke: var(--mat-sys-primary); stroke-width: 1.5; }
    .btn.kids text { fill: var(--mat-sys-on-surface); font-size: 12px; }
    .btn.kids.open rect { fill: var(--mat-sys-primary-container); }
    .btn.kids:focus rect { stroke-width: 3; }
    .panel { position: absolute; right: 12px; top: 12px; width: 300px; max-width: calc(100% - 24px); z-index: 2; }
    .actions { display: flex; flex-wrap: wrap; gap: 6px; padding: 8px 16px 12px; }
    .small { font-size: 13px; }
    .empty, .loading { position: absolute; inset: 0; display: grid; place-items: center; pointer-events: none; z-index: 1; }
    .loading { background: color-mix(in srgb, var(--mat-sys-surface) 50%, transparent); }
    .empty a { pointer-events: auto; }
    .trunc { padding: 6px 12px; background: var(--mat-sys-error-container); color: var(--mat-sys-on-error-container); font-size: 13px; }
    @media (max-width: 700px) { .panel { right: 4px; left: 4px; width: auto; top: auto; bottom: 4px; } }
  `,
})
export class TreeViewComponent {
  protected readonly state = inject(StateService);
  private readonly loader = inject(TreeGraphLoader);
  private readonly router = inject(Router);

  /** Optionaler Route-Parameter: Wurzelperson. */
  readonly id = input<string>();
  /** Query-Parameter "Im Stammbaum anzeigen": nur den Weg zwischen diesen beiden Personen zeigen (linie ab 1) */
  readonly von = input<string>();
  readonly bis = input<string>();
  readonly linie = input<string>();

  protected readonly pathMode = computed(() => !!this.von() && !!this.bis());
  protected readonly path = this.loader.path;
  protected readonly pathFailed = this.loader.pathFailed;
  protected readonly lineIndex = computed(() => {
    const last = Math.max((this.path()?.lines.length ?? 1) - 1, 0);
    return Math.min(Math.max((Number(this.linie()) || 1) - 1, 0), last);
  });
  protected readonly pathInfo = computed<{ text: string } | null>(() => {
    const r = this.path();
    if (!r) { return null; }
    const i = this.lineIndex();
    const text = i === 0 ? r.summary : `Linie ${i + 1}: ${r.from.name} ist ${r.lines[i].term} von ${r.to.name}.`;
    return { text: r.kind === 'NON_BIOLOGICAL' ? `${text} (nicht blutsverwandt)` : text };
  });

  protected readonly W = NODE_W;
  protected readonly H = NODE_H;
  private readonly svgRef = viewChild.required<ElementRef<SVGSVGElement>>('svg');
  private readonly stageRef = viewChild.required<ElementRef<HTMLElement>>('stage');
  private zoomBehavior?: ZoomBehavior<SVGSVGElement, unknown>;
  private needsFit = true;

  protected readonly mode = signal<TreeMode>('ancestors');
  protected readonly generations = signal(4);
  protected readonly graph = this.loader.graph;
  protected readonly rootPerson = computed(() => {
    const graph = this.graph();
    const person = graph?.persons.find(p => p.id === graph.rootPersonId);
    return person ? { id: person.id, name: person.displayName } : null;
  }, { equal: (a, b) => a?.id === b?.id && a?.name === b?.name });
  protected readonly collapsed = signal<Set<string>>(new Set());
  protected readonly selectedKey = signal<string | null>(null);
  /** Schlüssel der Karten, deren Kinder aufgeklappt sind (anfangs keine) */
  protected readonly expanded = signal<Set<string>>(new Set());
  /** Verwandtschaftsweg: Schlüssel der Karten, deren Eltern entgegen dem Anfangszustand auf- bzw. zugeklappt wurden */
  protected readonly toggledParents = signal<Set<string>>(new Set());
  protected readonly loading = this.loader.loading;
  protected readonly transform = signal<ZoomTransform>(zoomIdentity);
  protected readonly transformStr = computed(() => { const t = this.transform(); return `translate(${t.x},${t.y}) scale(${t.k})`; });

  protected readonly layout = computed<TreeLayout>(() => {
    const g = this.graph();
    if (this.pathMode()) {
      const r = this.path();
      return r && g ? buildPathLayout(g, r, this.lineIndex(), this.state.currentTree()?.rootPersonId, this.expanded(), this.toggledParents())
        : { nodes: [], links: [], minX: 0, maxX: 0, minY: 0, maxY: 0 };
    }
    if (!g) { return { nodes: [], links: [], minX: 0, maxX: 0, minY: 0, maxY: 0 }; }
    switch (this.mode()) {
      case 'ancestors': return buildAncestorLayout(g, this.collapsed(), this.expanded());
      case 'descendants': return buildDescendantLayout(g, this.collapsed());
      default: return buildFamilyLayout(g);
    }
  });
  protected readonly selected = computed<LayoutNode | null>(() => this.layout().nodes.find(n => n.key === this.selectedKey()) ?? null);
  protected readonly life = (p: { birthYear?: number; deathYear?: number }) => lifespan(p);

  constructor() {
    afterNextRender(() => {
      const svg = this.svgRef().nativeElement;
      this.zoomBehavior = zoom<SVGSVGElement, unknown>().scaleExtent([0.15, 2.5]).filter(ev => !ev.button && ev.type !== 'dblclick')
        .on('zoom', ev => this.transform.set(ev.transform));
      select(svg).call(this.zoomBehavior);
    });

    effect(() => {
      const tree = this.state.currentTreeId();
      const root = this.id() ?? this.state.currentTree()?.rootPersonId;
      const from = this.von(), to = this.bis();
      const mode = this.mode(), generations = this.generations();
      untracked(() => {
        this.needsFit = true;
        this.selectedKey.set(null);
        this.collapsed.set(new Set());
        this.closeAll();
        if (from && to) { this.loader.openPath(tree, from, to); }
        else { this.loader.open(tree, root, mode, generations); }
      });
    });

    effect(() => {
      this.linie();
      if (this.pathMode()) { untracked(() => this.showOnlyPath()); }
    });

    afterRenderEffect(() => {
      const layout = this.layout();
      if (this.needsFit && layout.nodes.length) {
        this.needsFit = false;
        untracked(() => this.showStart());
      }
    });
  }

  protected years(n: LayoutNode): string { return shortYears(n.person); }
  protected clip(s: string, n: number): string { return s.length > n ? s.slice(0, n - 1) + '…' : s; }
  protected relationLabel(r: string): string {
    return ({ ADOPTED: 'adoptiert', STEP: 'Stief-', FOSTER: 'Pflege-', SEALING: 'Siegelung', UNKNOWN: '?' } as Record<string, string>)[r] ?? '';
  }

  private closeAll(): void {
    this.expanded.set(new Set());
    this.toggledParents.set(new Set());
  }

  /** Zurück zum Anfang: nur entlang des Wegs aufgeklappt. */
  protected showOnlyPath(): void {
    this.loader.cancelExpansions();
    this.selectedKey.set(null);
    this.needsFit = true;
    this.closeAll();
  }

  protected showLine(index: number): void {
    void this.router.navigate(['/stammbaum'], { queryParams: { von: this.von(), bis: this.bis(), linie: index + 1 }, replaceUrl: true });
  }

  protected setMode(m: TreeMode): void {
    this.mode.set(m);
    this.generations.set(m === 'descendants' ? 3 : 4);
  }

  protected setGenerations(g: number): void { this.generations.set(g); }

  protected setRoot(id: string): void { void this.router.navigate(['/stammbaum', id], { replaceUrl: true }); }

  protected loadMore(n: LayoutNode, ev: Event): void {
    ev.stopPropagation();
    const descendants = this.mode() === 'descendants' || (this.mode() === 'family' && n.depth > 0);
    this.loader.expand(descendants ? 'descendants' : 'ancestors', n.person.id, 2, merge => merge());
  }

  // ------------------------------------------------------------------ Interaktion

  protected select(n: LayoutNode, ev: Event): void {
    ev.stopPropagation();
    this.selectedKey.set(n.key);
  }

  protected open(n: LayoutNode): void { this.router.navigate(['/personen', n.person.id]); }

  protected toggle(n: LayoutNode, ev: Event): void {
    ev.stopPropagation();
    const set = new Set(this.collapsed());
    if (set.has(n.key)) { set.delete(n.key); } else { set.add(n.key); }
    this.collapsed.set(set);
  }

  protected parentsTitle(n: LayoutNode): string {
    return `Eltern ${n.parents?.open ? 'ausblenden' : 'anzeigen'} (${n.person.displayName})`;
  }

  /** Verwandtschaftsweg: Eltern auf- oder zuklappen; beim ersten Aufklappen werden sie nachgeladen. */
  protected toggleParents(n: LayoutNode, ev: Event): void {
    ev.stopPropagation();
    // der gewünschte Zustand steht beim Klick fest, auch wenn erst noch geladen wird
    const toggled = !this.toggledParents().has(n.key);
    const apply = () => {
      const next = new Set(this.toggledParents());
      if (toggled) { next.add(n.key); } else { next.delete(n.key); }
      this.toggledParents.set(next);
    };
    if (n.parents?.open) { this.keepInPlace(n, apply); return; }
    this.loader.expand('ancestors', n.person.id, 1, merge => this.keepInPlace(n, () => { merge(); apply(); }));
  }

  protected kidsTitle(n: LayoutNode): string {
    const k = n.kids;
    if (!k) { return ''; }
    const what = k.count === 1 ? '1 Kind' : `${k.count} Kinder`;
    // z. B. bei Vorfahren ist das Kind, über das man zu ihnen kommt, schon sichtbar
    const more = n.moreKids ? (k.count === 1 ? 'weiteres ' : 'weitere ') : '';
    return `${more}${what} ${k.open ? 'ausblenden' : 'anzeigen'} (${n.person.displayName})`;
  }

  /** Kinder auf- oder zuklappen; beim ersten Aufklappen werden sie nachgeladen. */
  protected toggleKids(n: LayoutNode, ev: Event): void {
    ev.stopPropagation();
    const open = new Set(this.expanded());
    if (open.has(n.key)) {
      // auch alles darunter schließen: beim nächsten Öffnen ist wieder alles zugeklappt
      for (const key of [...open]) { if (key === n.key || key.startsWith(n.key + '>')) { open.delete(key); } }
      this.keepInPlace(n, () => this.expanded.set(open));
      return;
    }
    const reveal = () => this.expanded.set(new Set(this.expanded()).add(n.key));
    this.loader.expand('descendants', n.person.id, 1, merge => this.keepInPlace(n, () => { merge(); reveal(); }));
  }

  /** Die angeklickte Karte bleibt an ihrer Stelle, auch wenn sich der Baum um sie herum neu anordnet. */
  private keepInPlace(n: LayoutNode, change: () => void): void {
    const before = this.layout().nodes.find(x => x.key === n.key);
    change();
    const after = this.layout().nodes.find(x => x.key === n.key);
    if (before && after && this.zoomBehavior) {
      select(this.svgRef().nativeElement).call(this.zoomBehavior.translateBy, before.x - after.x, before.y - after.y);
    }
  }

  protected keys(ev: KeyboardEvent): void {
    if (ev.key === '+' || ev.key === '=') { this.zoomBy(1.2); }
    else if (ev.key === '-') { this.zoomBy(0.83); }
    else if (ev.key === '0') { this.fit(); }
    else if (ev.key === 'Escape') { this.selectedKey.set(null); }
  }

  protected zoomBy(k: number): void {
    if (this.zoomBehavior) { select(this.svgRef().nativeElement).call(this.zoomBehavior.scaleBy, k); }
  }

  /**
   * Erste Ansicht: alles eingepasst. Ein langer Verwandtschaftsweg wäre dabei nicht mehr lesbar; er beginnt dann in
   * lesbarer Größe bei der Person unten am Stamm.
   */
  private showStart(): void {
    const l = this.layout();
    const stage = this.stageRef().nativeElement;
    const start = this.pathMode() ? l.nodes.find(n => /^0:[^/>+]+$/.test(n.key)) : undefined;
    if (!this.zoomBehavior || !start || this.fitScale(l, stage) >= 0.55) { this.fit(); return; }
    const k = 0.8;
    select(this.svgRef().nativeElement).call(this.zoomBehavior.transform,
      zoomIdentity.translate(stage.clientWidth / 2 - k * start.x, stage.clientHeight - k * (start.y + NODE_H)).scale(k));
  }

  private fitScale(l: TreeLayout, stage: HTMLElement): number {
    return Math.min((stage.clientWidth - 60) / (l.maxX - l.minX), (stage.clientHeight - 60) / (l.maxY - l.minY));
  }

  protected fit(): void {
    const l = this.layout();
    const stage = this.stageRef().nativeElement;
    if (!this.zoomBehavior || !l.nodes.length) { return; }
    const w = stage.clientWidth, h = stage.clientHeight;
    const bw = l.maxX - l.minX, bh = l.maxY - l.minY;
    const k = Math.min(1.1, Math.max(0.15, this.fitScale(l, stage)));
    const tx = w / 2 - k * (l.minX + bw / 2), ty = h / 2 - k * (l.minY + bh / 2);
    select(this.svgRef().nativeElement).call(this.zoomBehavior.transform, zoomIdentity.translate(tx, ty).scale(k));
  }
}
