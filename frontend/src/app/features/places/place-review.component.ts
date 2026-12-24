import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatMenuModule } from '@angular/material/menu';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { RouterLink, Router } from '@angular/router';
import { catchError, from, map, mergeMap, of } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { GovBulkJob, GovBulkMode, GovCandidate, GovExtent, PlaceType, ReviewAction, ReviewItem, ReviewSummary, ReviewTab } from '../../core/models';
import { StateService } from '../../core/state.service';
import { confirmDialog } from '../../shared/confirm-dialog.component';
import { GenealogyMapComponent, MapArea, MapMarker } from '../../shared/genealogy-map.component';
import { GovTakeoverComponent } from './gov-takeover.component';

export const REVIEW_TABS: { id: ReviewTab; label: string }[] = [
  { id: 'AMBIGUOUS', label: 'Mehrdeutig' }, { id: 'NOT_FOUND', label: 'Nicht gefunden' }, { id: 'UNCHECKED', label: 'Ungeprüft' },
  { id: 'CONTROL', label: 'Zur Kontrolle' }, { id: 'DEFERRED', label: 'Zurückgestellt' }, { id: 'DONE', label: 'Erledigt' },
];

const STATUS_TEXT: Record<string, string> = {
  UNCHECKED: 'noch nicht geprüft', AMBIGUOUS: 'mehrdeutig', NOT_FOUND: 'im GOV nicht gefunden', AUTO_MATCHED: 'automatisch zugeordnet',
  CONFIRMED: 'bestätigt', NO_GOV: 'ohne GOV', NOT_A_PLACE: 'kein Ort', DEFERRED: 'zurückgestellt',
};

const PAGE_SIZE = 50;
/** Für so viele Kandidaten eines Orts werden Lage bzw. Fläche nachgeladen (mehr zeigt die Arbeitsliste nicht an) */
const MAX_EXTENTS = 30;

/** Ein Dorf oder Ortsteil mit eigenen Koordinaten ist ein Punkt; alles andere kann eine Fläche haben oder erst zu verorten sein. */
function needsExtent(c: GovCandidate): boolean {
  return c.latitude == null || c.longitude == null || (c.typeCode !== 'VILLAGE' && c.typeCode !== 'LOCALITY');
}

/**
 * Arbeitsliste "Orte zuordnen": gespeicherter Stand je eigenem Ort, sortiert nach Zahl der Ereignisse. Es ist nie ein
 * Kandidat vorausgewählt. Tastatur: 1–9 Kandidat wählen, Enter übernehmen, O ohne GOV, K kein Ort, S später.
 */
@Component({
  selector: 'app-place-review',
  imports: [FormsModule, RouterLink, MatButtonModule, MatButtonToggleModule, MatFormFieldModule, MatIconModule, MatInputModule, MatMenuModule,
    MatProgressBarModule, GenealogyMapComponent, GovTakeoverComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(document:keydown)': 'onKey($event)' },
  template: `
    <div class="page">
      <div class="page-header">
        <h1>Orte zuordnen</h1>
        <a mat-button routerLink="/orte"><mat-icon>list</mat-icon> Ortsliste</a>
        <button mat-flat-button (click)="startBulk('NEW')" [disabled]="running() || !summary()?.counts?.UNCHECKED">
          <mat-icon>travel_explore</mat-icon> Neue Orte prüfen</button>
        <button mat-icon-button [matMenuTriggerFor]="more" aria-label="Weitere Aktionen"><mat-icon>more_vert</mat-icon></button>
        <mat-menu #more="matMenu">
          <button mat-menu-item (click)="startBulk('RECHECK_OPEN')" [disabled]="running() || !(summary()?.counts?.AMBIGUOUS || summary()?.counts?.NOT_FOUND)">Offene mit neuen Regeln erneut prüfen</button>
          <button mat-menu-item (click)="startBulk('RETRY_NOT_FOUND')" [disabled]="running() || !summary()?.counts?.NOT_FOUND">Nicht gefundene erneut suchen</button>
          <button mat-menu-item (click)="startBulk('AUDIT')" [disabled]="running() || !summary()?.counts?.CONTROL">Verknüpfungen nachprüfen (ändert nichts)</button>
          <button mat-menu-item (click)="unlinkFlagged()" [disabled]="running() || !summary()?.flagged">Unsichere Zuordnungen lösen ({{ summary()?.flagged ?? 0 }})</button>
          <button mat-menu-item (click)="unlinkAll()" [disabled]="running()">Nicht bestätigte Zuordnungen zurücksetzen</button>
        </mat-menu>
      </div>

      @if (state.isOwner() && state.onThisComputer() && state.currentTreeId(); as tree) {
        <app-gov-takeover [treeId]="tree" [nothingLinked]="!summary()?.counts?.CONTROL && !summary()?.counts?.DONE" (done)="afterTakeover()" />
      }
      @if (summary(); as s) {
        <mat-progress-bar mode="determinate" [value]="s.totalPlaces ? (100 * s.done) / s.totalPlaces : 0" aria-label="Fortschritt" />
        <p class="progress muted">{{ s.done }} von {{ s.totalPlaces }} Orten mit Ereignissen erledigt · {{ s.openEvents }} Ereignisse noch offen</p>
      }
      @if (job(); as j) {
        @if (j.state === 'RUNNING') {
          <div class="banner" role="status">
            <span>{{ j.mode === 'AUDIT' ? 'Verknüpfungen werden nachgeprüft' : 'Orte werden geprüft' }}: {{ j.processed }} von {{ j.total }}</span>
            <button mat-button (click)="cancelBulk()">Abbrechen</button>
          </div>
        } @else if (jobDone()) {
          <div class="banner" role="status">
            @if (j.mode === 'AUDIT') { <span>Nachprüfung: {{ j.matched }} bestätigt, {{ j.ambiguous }} unsicher (unter „Zur Kontrolle“ oben).</span> }
            @else { <span>Prüfung beendet: {{ j.matched }} sicher zugeordnet, {{ j.ambiguous }} mehrdeutig, {{ j.notFound }} nicht gefunden.</span> }
            @if (j.message) { <span>{{ j.message }}</span> }
            <button mat-button (click)="jobDone.set(false)">Ausblenden</button>
          </div>
        }
      }

      <mat-button-toggle-group class="tabs" [value]="tab()" (change)="setTab($event.value)" aria-label="Reiter" hideSingleSelectionIndicator>
        @for (t of tabs; track t.id) {
          <mat-button-toggle [value]="t.id">{{ t.label }} <span class="count">{{ summary()?.counts?.[t.id] ?? 0 }}</span></mat-button-toggle>
        }
      </mat-button-toggle-group>

      @if (undoable(); as u) {
        <div class="banner" role="status"><span>„{{ u.name }}“: {{ statusText(u.status) }} gespeichert.</span>
          <button mat-button (click)="undoLast()" [disabled]="busy()"><mat-icon>undo</mat-icon> Rückgängig</button></div>
      }

      <div class="layout">
        <section class="listcol" aria-label="Orte">
          <mat-form-field class="full" subscriptSizing="dynamic">
            <mat-label>Suchen</mat-label><mat-icon matPrefix>search</mat-icon>
            <input matInput [ngModel]="query()" (ngModelChange)="setQuery($event)" autocomplete="off">
          </mat-form-field>
          <ul class="list">
            @for (i of items(); track i.placeId) {
              <li><button type="button" class="entry" [class.selected]="i.placeId === selectedId()" (click)="select(i.placeId)">
                <span class="grow"><b>{{ i.name }}</b><span class="muted small">{{ i.path }}</span></span>
                @if (i.flagged) { <mat-icon class="flag" aria-label="Unsichere Zuordnung">help</mat-icon> }
                <span class="muted small">{{ i.eventCount }} Ereig.</span>
              </button></li>
            } @empty {
              <li class="empty">{{ loading() ? 'Lade …' : failed() ? 'Die Liste konnte nicht geladen werden.' : emptyText() }}
                @if (failed()) { <button mat-button (click)="reload()">Erneut versuchen</button> }</li>
            }
          </ul>
          @if (items().length < totalInTab()) { <button mat-button (click)="loadMore()">Weitere laden ({{ totalInTab() - items().length }})</button> }
        </section>

        <section class="detail" aria-label="Zuordnung">
          @if (selected(); as it) {
            <h2>{{ it.path }}</h2>
            <p class="muted">{{ statusText(it.status) }} · {{ it.eventCount }} {{ it.eventCount === 1 ? 'Ereignis' : 'Ereignisse' }} ·
              <a class="link" [routerLink]="['/orte', it.placeId]">Ortsseite</a></p>
            @if (it.originalTexts.length) { <p class="small">Ihre Angaben: @for (o of it.originalTexts; track o) { <span class="quote">„{{ o }}“ </span> }</p> }
            @if (it.reason) { <p class="reason">{{ it.reason }}</p> }

            @if (it.linkedGovId) {
              <div class="linked">
                <div class="grow"><b>Verknüpft mit:</b> {{ it.linkedLabel }}
                  <a class="link small" [href]="govUrl(it.linkedGovId)" target="_blank" rel="noopener noreferrer">{{ it.linkedGovId }} im GOV ansehen</a></div>
                @if (it.status === 'AUTO_MATCHED') { <button mat-flat-button (click)="decide('CONFIRM')" [disabled]="busy()">Passt</button> }
                <button mat-stroked-button (click)="decide('UNLINK')" [disabled]="busy()">Falsch – lösen</button>
              </div>
            }

            @if (candidates().length) {
              <div class="cands" role="radiogroup" aria-label="Kandidaten">
                @for (c of candidates(); track c.govId; let n = $index) {
                  <label class="cand" [class.chosen]="chosen() === c.govId">
                    <input type="radio" name="candidate" [value]="c.govId" [checked]="chosen() === c.govId" (change)="chosen.set(c.govId)">
                    <span class="nr">{{ n + 1 }}</span>
                    <span class="grow"><b>{{ c.name }}</b> <span class="muted small">{{ typeLabel(c.typeCode) }}</span>
                      <span class="small block">{{ c.modernLabel || 'keine Zugehörigkeit im GOV' }}</span>
                      @if (c.matchedParents > 0) { <span class="muted small">passt zu {{ c.matchedParents }} Ihrer übergeordneten Angaben</span> }
                      @if (locationNotes()[c.govId]; as note) { <span class="small block where">{{ note }}</span> }</span>
                    <a class="link small" [href]="govUrl(c.govId)" target="_blank" rel="noopener noreferrer" (click)="$event.stopPropagation()">GOV</a>
                  </label>
                }
              </div>
              @if (markers().length) {
                <app-genealogy-map [markers]="markers()" [areas]="areas()" [selectedId]="chosen()" [keepView]="true"
                                   [fitKey]="it.placeId + ':' + markers().length + ':' + areas().length" height="300px"
                                   ariaLabel="Lage der Kandidaten" (markerSelected)="chosen.set($event)" />
                @if (areas().length) {
                  <p class="muted small">Flächen sind keine amtlichen Grenzen, sondern der Umriss der Orte, die laut GOV heute oder früher dazugehörten.
                    Gestrichelt: Die genaue Lage ist unbekannt, gezeigt wird das Gebiet, zu dem der Kandidat gehört.</p>
                }
              }
            } @else if (!it.linkedGovId || it.flagged) {
              <p class="muted">Keine Kandidaten gespeichert.</p>
            }

            <form class="searchrow" (ngSubmit)="findCandidates(otherName)">
              <mat-form-field class="grow" subscriptSizing="dynamic"><mat-label>Anderer Name im GOV</mat-label>
                <input matInput [(ngModel)]="otherName" name="otherName" autocomplete="off"></mat-form-field>
              <button mat-stroked-button type="submit" [disabled]="busy() || otherName.trim().length < 2">Suchen</button>
              <button mat-button type="button" (click)="findCandidates('')" [disabled]="busy()">Kandidaten neu laden</button>
            </form>
            @if (searchNote()) { <p class="muted small">{{ searchNote() }}</p> }

            <div class="actions">
              <button mat-flat-button (click)="apply()" [disabled]="busy() || !chosen()">Übernehmen <kbd>⏎</kbd></button>
              <button mat-stroked-button (click)="decide('NO_GOV')" [disabled]="busy()" title="Echter Ort, bleibt ohne GOV-Verknüpfung">Ohne GOV <kbd>O</kbd></button>
              <button mat-stroked-button (click)="decide('NOT_A_PLACE')" [disabled]="busy()" title="Kein Ort, z. B. ein Hinweistext">Kein Ort <kbd>K</kbd></button>
              <button mat-button (click)="decide('DEFER')" [disabled]="busy()">Später <kbd>S</kbd></button>
              @if (it.canUndo) { <button mat-button (click)="reopen(it.placeId)" [disabled]="busy()"><mat-icon>undo</mat-icon> Entscheidung zurücknehmen</button> }
            </div>
            @if (it.linkedGovId) { <p class="muted small">„Ohne GOV“, „Kein Ort“ und „Später“ lösen die bestehende Verknüpfung.</p> }
          } @else {
            <div class="empty">Links einen Ort auswählen.</div>
          }
        </section>
      </div>
    </div>
  `,
  styles: `
    .progress { margin: 6px 0 12px; }
    .banner { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding: 6px 12px; margin-bottom: 10px; border-radius: 10px; background: var(--mat-sys-surface-container-high); }
    .tabs { display: flex; flex-wrap: wrap; margin-bottom: 12px; max-width: 100%; }
    .count { margin-left: 6px; opacity: .7; font-size: 12px; }
    .layout { display: grid; grid-template-columns: minmax(240px, 1fr) minmax(0, 1.7fr); gap: 16px; align-items: start; }
    @media (max-width: 960px) { .layout { grid-template-columns: 1fr; } .list { max-height: 260px; } }
    .full { width: 100%; }
    .list { list-style: none; margin: 8px 0 0; padding: 0; max-height: 65vh; overflow: auto; border: 1px solid var(--mat-sys-outline-variant); border-radius: 12px; }
    .entry { display: flex; gap: 8px; align-items: center; width: 100%; text-align: left; padding: 8px 12px; background: transparent; color: inherit; font: inherit;
      border: 0; border-bottom: 1px solid var(--mat-sys-outline-variant); cursor: pointer; }
    .entry:hover { background: var(--mat-sys-surface-container-high); }
    .entry.selected { background: var(--mat-sys-primary-container); color: var(--mat-sys-on-primary-container); }
    .entry .grow { display: flex; flex-direction: column; min-width: 0; overflow-wrap: anywhere; }
    .flag { font-size: 18px; width: 18px; height: 18px; color: var(--mat-sys-tertiary); }
    .detail h2 { margin: 0 0 4px; font: var(--mat-sys-title-medium); overflow-wrap: anywhere; }
    .linked { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding: 10px 12px; margin-bottom: 10px; border: 1px solid var(--mat-sys-outline-variant); border-radius: 12px; }
    .linked .grow { display: flex; flex-direction: column; }
    .cands { display: flex; flex-direction: column; gap: 6px; margin-bottom: 10px; }
    .cand { display: flex; gap: 10px; align-items: flex-start; padding: 8px 12px; border: 1px solid var(--mat-sys-outline-variant); border-radius: 12px; cursor: pointer; }
    .cand.chosen { border-color: var(--mat-sys-primary); background: var(--mat-sys-secondary-container); }
    .cand input { margin-top: 4px; }
    .nr { min-width: 20px; font-weight: 600; }
    .block { display: block; }
    .where { color: var(--mat-sys-tertiary); }
    .searchrow { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; margin: 12px 0 4px; }
    .actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 12px; }
    kbd { margin-left: 6px; font-size: 11px; opacity: .7; }
    .reason, .quote { color: var(--mat-sys-on-surface-variant); } .quote { font-style: italic; }
    .empty { padding: 20px; text-align: center; color: var(--mat-sys-on-surface-variant); }
    .muted { color: var(--mat-sys-on-surface-variant); } .small { font-size: 12px; } .grow { flex: 1; }
  `,
})
export class PlaceReviewComponent {
  private readonly api = inject(ApiService);
  protected readonly state = inject(StateService);
  private readonly dialog = inject(MatDialog);

  protected readonly tabs = REVIEW_TABS;
  protected readonly tab = signal<ReviewTab>('AMBIGUOUS');
  protected readonly query = signal('');
  protected readonly summary = signal<ReviewSummary | null>(null);
  protected readonly items = signal<ReviewItem[]>([]);
  protected readonly totalInTab = signal(0);
  protected readonly selectedId = signal<string | null>(null);
  protected readonly chosen = signal<string | null>(null);
  protected readonly loading = signal(false);
  protected readonly failed = signal(false);
  protected readonly busy = signal(false);
  protected readonly searchNote = signal('');
  protected readonly job = signal<GovBulkJob | null>(null);
  protected readonly jobDone = signal(false);
  protected readonly undoable = signal<ReviewItem | null>(null);
  /** Kandidaten einer Suche unter anderem Namen bzw. neu geladene */
  private readonly searched = signal<{ placeId: string; list: GovCandidate[] } | null>(null);
  protected otherName = '';
  private types: PlaceType[] = [];
  private page = 0;
  private searchTimer: ReturnType<typeof setTimeout> | undefined;
  private pollTimer: ReturnType<typeof setInterval> | undefined;
  private firstSummary = true;

  protected readonly selected = computed(() => this.items().find(i => i.placeId === this.selectedId()) ?? null);
  protected readonly candidates = computed<GovCandidate[]>(() => {
    const it = this.selected();
    if (!it) { return []; }
    const s = this.searched();
    return s && s.placeId === it.placeId ? s.list : it.candidates;
  });
  /** Nachgeladene Lagen je GOV-Kennung; null = ließ sich nicht abrufen */
  private readonly extents = signal<Record<string, GovExtent | null>>({});
  protected readonly markers = computed<MapMarker[]>(() => this.candidates().flatMap((c, n) => {
    const e = this.extents()[c.govId];
    const lat = e?.latitude ?? c.latitude;
    const lon = e?.longitude ?? c.longitude;
    if (lat == null || lon == null) { return []; }
    return [{
      id: c.govId, lat, lon, label: String(n + 1), title: c.name, approximate: e?.basis === 'PARENT',
      popup: { title: c.name, rows: [{ text: c.modernLabel || 'keine Zugehörigkeit im GOV' }] },
    }];
  }));
  protected readonly areas = computed<MapArea[]>(() => this.candidates().flatMap((c, n) => {
    const e = this.extents()[c.govId];
    if (!e || e.outline.length < 3) { return []; }
    const title = e.basis === 'PARENT' ? `${n + 1}: ${c.name} gehört zu ${e.areaName}` : `${n + 1}: ${c.name} (ungefähres Gebiet)`;
    return [{ id: c.govId, points: e.outline, title, dashed: e.basis === 'PARENT' }];
  }));
  /** Was die Karte zu einem Kandidaten zeigt, wenn es nicht einfach sein eigener Punkt ist */
  protected readonly locationNotes = computed<Record<string, string>>(() => {
    const extents = this.extents();
    return Object.fromEntries(this.candidates().map((c, n) => {
      const e = extents[c.govId];
      const own = c.latitude != null && c.longitude != null;
      let note = '';
      if (e === undefined) {
        note = !own && n < MAX_EXTENTS ? 'Lage wird ermittelt …' : !own ? 'Im GOV ohne eigene Koordinaten.' : '';
      } else if (e?.basis === 'MEMBERS' && e.outline.length >= 3) {
        note = `Auf der Karte als Gebiet (ungefähr, aus ${e.places} zugehörigen Orten).`;
      } else if (e?.basis === 'PARENT') {
        const kind = this.typeLabel(e.areaType);
        note = `Eigene Lage im GOV unbekannt, nur: gehört zu „${e.areaName}“${kind ? ` (${kind})` : ''}. `
          + (e.outline.length >= 3 ? 'Die Karte zeigt gestrichelt dieses Gebiet.' : 'Die Markierung steht für diesen Ort.');
      } else if (!own && (e === null || !e.complete)) {
        note = 'Die Lage ließ sich gerade nicht abrufen.';
      } else if (!own && e?.latitude == null) {
        note = 'Im GOV ohne Lage – nicht auf der Karte.';
      }
      return [c.govId, note];
    }));
  });
  protected readonly running = computed(() => this.job()?.state === 'RUNNING');
  protected readonly emptyText = computed(() => this.tab() === 'UNCHECKED' ? 'Alle Orte sind geprüft.' : 'Hier ist nichts zu tun.');

  constructor() {
    this.api.placeTypes().subscribe(t => this.types = t);
    effect(onCleanup => {
      const wanted = this.candidates().slice(0, MAX_EXTENTS).filter(needsExtent).map(c => c.govId);
      untracked(() => {
        const todo = wanted.filter(id => this.extents()[id] === undefined);
        if (!todo.length) { return; }
        const loading = from(todo).pipe(mergeMap(id => this.api.govExtent(id).pipe(catchError(() => of(null)), map(e => [id, e] as const)), 3))
          .subscribe(([id, e]) => this.extents.update(known => ({ ...known, [id]: e })));
        onCleanup(() => loading.unsubscribe());
      });
    });
    const router = inject(Router);
    effect(() => {
      this.state.currentTreeId();
      untracked(() => {
        // Familienmitglieder ordnen keine Orte zu
        if (!this.state.isOwner()) { void router.navigate(['/orte']); return; }
        this.firstSummary = true; this.undoable.set(null); this.reload(); this.loadJob();
      });
    });
    inject(DestroyRef).onDestroy(() => { this.stopPolling(); clearTimeout(this.searchTimer); });
  }

  protected statusText(s: string): string { return STATUS_TEXT[s] ?? s; }
  protected typeLabel(code?: string): string { return this.types.find(t => t.code === code)?.label ?? ''; }
  protected govUrl(id: string): string { return 'https://gov.genealogy.net/item/show/' + encodeURIComponent(id); }

  protected setTab(tab: ReviewTab): void { this.tab.set(tab); this.loadList(); }
  protected setQuery(q: string): void {
    this.query.set(q);
    clearTimeout(this.searchTimer);
    this.searchTimer = setTimeout(() => this.loadList(), 300);
  }

  protected reload(): void { this.loadSummary(); this.loadList(); }
  protected afterTakeover(): void { this.firstSummary = true; this.undoable.set(null); this.reload(); }

  private loadSummary(): void {
    const tid = this.state.currentTreeId();
    if (!tid) { return; }
    this.api.reviewSummary(tid).subscribe(s => {
      this.summary.set(s);
      if (this.firstSummary) {
        this.firstSummary = false;
        // mit dem ersten Reiter beginnen, in dem es etwas zu tun gibt
        const start = (['AMBIGUOUS', 'NOT_FOUND', 'UNCHECKED', 'CONTROL'] as ReviewTab[]).find(t => s.counts[t] > 0);
        if (start && start !== this.tab()) { this.setTab(start); }
      }
    });
  }

  private loadList(append = false): void {
    const tid = this.state.currentTreeId();
    if (!tid) { return; }
    if (!append) { this.page = 0; }
    this.loading.set(true);
    this.failed.set(false);
    this.api.reviewList(tid, this.tab(), this.query() || undefined, this.page, PAGE_SIZE).subscribe({
      next: p => {
        this.items.set(append ? [...this.items(), ...p.content] : p.content);
        this.totalInTab.set(p.totalElements);
        this.loading.set(false);
        if (!this.selected()) { this.select(this.items()[0]?.placeId ?? null); }
      },
      error: () => { this.loading.set(false); this.failed.set(true); if (!append) { this.items.set([]); } },
    });
  }

  protected loadMore(): void { this.page++; this.loadList(true); }

  protected select(id: string | null): void {
    if (id !== this.selectedId()) { this.otherName = ''; this.searchNote.set(''); this.searched.set(null); }
    this.selectedId.set(id);
    this.chosen.set(null);   // nie vorausgewählt: im Zweifel wird nichts zugeordnet
  }

  protected findCandidates(name: string): void {
    const it = this.selected();
    if (!it) { return; }
    this.busy.set(true);
    this.searchNote.set('');
    // erneut versuchen, was vorher nicht (vollständig) abgerufen werden konnte
    this.extents.update(known => Object.fromEntries(Object.entries(known).filter(([, e]) => e?.complete)));
    this.api.reviewCandidates(it.placeId, name.trim() || undefined).subscribe({
      next: m => {
        this.searched.set({ placeId: it.placeId, list: m.candidates });
        this.chosen.set(null);
        this.searchNote.set(m.candidates.length ? '' : (m.reason ?? 'Keine Treffer.'));
        this.busy.set(false);
      },
      error: () => this.busy.set(false),
    });
  }

  protected apply(): void {
    const govId = this.chosen();
    if (govId) { this.decide('LINK', govId); }
  }

  protected decide(action: ReviewAction, govId?: string): void {
    const it = this.selected();
    if (!it || this.busy()) { return; }
    this.busy.set(true);
    this.api.reviewDecide(it.placeId, action, govId).subscribe({
      next: result => { this.busy.set(false); this.undoable.set(result); this.replace(result); this.loadSummary(); },
      error: () => this.busy.set(false),
    });
  }

  /** Eintrag aktualisieren; wechselt er den Reiter, verschwindet er hier und der nächste wird ausgewählt. */
  private replace(result: ReviewItem): void {
    const list = this.items();
    const index = list.findIndex(i => i.placeId === result.placeId);
    if (index < 0) { return; }
    this.searched.set(null);
    if (result.tab === this.tab()) {
      this.items.set(list.map(i => i.placeId === result.placeId ? result : i));
      this.select(result.placeId);
      return;
    }
    const rest = list.filter(i => i.placeId !== result.placeId);
    this.items.set(rest);
    this.totalInTab.update(n => Math.max(0, n - 1));
    this.select(rest[Math.min(index, rest.length - 1)]?.placeId ?? null);
    if (!rest.length && this.totalInTab() > 0) { this.loadList(); }
  }

  protected undoLast(): void {
    const u = this.undoable();
    if (u) { this.reopen(u.placeId); }
  }

  protected reopen(placeId: string): void {
    this.busy.set(true);
    this.api.reviewDecide(placeId, 'REOPEN').subscribe({
      next: result => {
        this.busy.set(false);
        this.undoable.set(null);
        this.selectedId.set(result.placeId);
        if (result.tab !== this.tab()) { this.tab.set(result.tab); }
        this.loadList();
        this.loadSummary();
      },
      error: () => this.busy.set(false),
    });
  }

  protected onKey(ev: KeyboardEvent): void {
    const target = ev.target as HTMLElement | null;
    if (ev.ctrlKey || ev.metaKey || ev.altKey || !this.selected() || this.dialog.openDialogs.length) { return; }
    if (target && (target.tagName === 'TEXTAREA' || (target.tagName === 'INPUT' && (target as HTMLInputElement).type !== 'radio'))) { return; }
    if (/^[1-9]$/.test(ev.key)) {
      const c = this.candidates()[Number(ev.key) - 1];
      if (c) { this.chosen.set(c.govId); ev.preventDefault(); }
      return;
    }
    if (ev.key === 'Enter') {
      // Enter auf Knöpfen und Links behält seine normale Bedeutung
      if (target && (target.tagName === 'BUTTON' || target.tagName === 'A')) { return; }
      if (this.chosen()) { this.apply(); ev.preventDefault(); }
      return;
    }
    const action = ({ o: 'NO_GOV', k: 'NOT_A_PLACE', s: 'DEFER' } as Record<string, ReviewAction>)[ev.key.toLowerCase()];
    if (action && !ev.repeat) { this.decide(action); ev.preventDefault(); }
  }

  // ---- Sammelaktionen ----

  private loadJob(): void {
    this.stopPolling();
    this.job.set(null);
    const tid = this.state.currentTreeId();
    if (!tid) { return; }
    this.api.govBulkLatest(tid).subscribe(j => { if (j?.state === 'RUNNING') { this.job.set(j); this.poll(j.id); } });
  }

  protected startBulk(mode: GovBulkMode): void {
    const tid = this.state.currentTreeId();
    if (!tid) { return; }
    this.undoable.set(null);
    this.api.govBulkStart(tid, mode).subscribe(j => this.follow(j));
  }

  private follow(j: GovBulkJob): void {
    this.job.set(j);
    this.jobDone.set(false);
    if (j.state === 'RUNNING') { this.poll(j.id); } else { this.finished(); }
  }

  private poll(id: string): void {
    this.stopPolling();
    let ticks = 0;
    this.pollTimer = setInterval(() => this.api.govBulkGet(id).subscribe({
      next: j => {
        this.job.set(j);
        if (j.state !== 'RUNNING') { this.stopPolling(); this.finished(); }
        else if (++ticks % 5 === 0) { this.loadSummary(); }
      },
      error: () => this.stopPolling(),
    }), 1500);
  }

  private finished(): void { this.jobDone.set(true); this.reload(); }

  private stopPolling(): void {
    if (this.pollTimer) { clearInterval(this.pollTimer); this.pollTimer = undefined; }
  }

  protected cancelBulk(): void {
    const j = this.job();
    if (j) { this.api.govBulkCancel(j.id).subscribe(v => this.job.set(v)); }
  }

  protected async unlinkFlagged(): Promise<void> {
    const tid = this.state.currentTreeId();
    if (!tid || !(await confirmDialog(this.dialog, { title: 'Unsichere Zuordnungen lösen?', confirmLabel: 'Lösen', danger: true,
      message: `Bei ${this.summary()?.flagged ?? 0} Orten wird die GOV-Verknüpfung samt den daraus übernommenen Angaben entfernt. Sie stehen danach unter „Mehrdeutig“. Eigene und GEDCOM-Angaben bleiben erhalten.` }))) { return; }
    this.api.reviewUnlinkFlagged(tid).subscribe(() => { this.undoable.set(null); this.reload(); });
  }

  protected async unlinkAll(): Promise<void> {
    const tid = this.state.currentTreeId();
    if (!tid || !(await confirmDialog(this.dialog, { title: 'Zuordnungen zurücksetzen?', confirmLabel: 'Zurücksetzen', danger: true,
      message: 'Entfernt alle nicht von Ihnen bestätigten GOV-Verknüpfungen samt den daraus übernommenen Angaben. Bestätigte Zuordnungen sowie eigene und GEDCOM-Angaben bleiben erhalten.' }))) { return; }
    this.api.govUnlink(tid).subscribe(() => { this.undoable.set(null); this.reload(); });
  }
}
