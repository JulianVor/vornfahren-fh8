import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, signal, untracked } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { Branch, BranchMap, BranchPerson } from '../../core/models';
import { StateService } from '../../core/state.service';
import { GenealogyMapComponent } from '../../shared/genealogy-map.component';
import { PersonPickerComponent, PickedPerson } from '../../shared/person-picker.component';
import { BranchProfileComponent } from './branch-profile.component';
import { PlaceModeComponent } from '../../shared/place-mode.component';
import { BranchTimebandComponent } from './branch-timeband.component';
import {
  BRANCH_PERIODS, BranchPeriod, FRESH_YEARS, NO_WAYS, TIME_STEP, WAY_DISTANCES, Way, branchColor, branchLabel, branchMarkers, buildWays,
  coreArea, groupPlaces, missingSummary, personCount, selectPersons, wayBranches, wayColor, wayPaths, yearRange,
} from './branch-utils';

const MISSING_SHOWN = 8;
/** Pause zwischen zwei Schritten des Zeitraffers */
const PLAY_MILLIS = 900;

function remembered(treeId: string): string | null {
  try { return localStorage.getItem('vornfahren.branchRoot.' + treeId); } catch { return null; }
}
function remember(treeId: string, personId: string | null): void {
  try {
    if (personId) { localStorage.setItem('vornfahren.branchRoot.' + treeId, personId); } else { localStorage.removeItem('vornfahren.branchRoot.' + treeId); }
  } catch { /* nur eine Bequemlichkeit */ }
}

/**
 * Herkunft der Familienzweige: Wo lebten die Vorfahren, zu welcher Linie gehören sie, und wohin ging es von Eltern zu Kind?
 * Dieselben Daten gibt es ohne Karte als Steckbrief und als Zeitband.
 * Je Vorfahr ein Ort, je Ort ein Ring in den Farben der dort vertretenen Zweige; Pfeile verbinden den Ort eines Elternteils
 * mit dem des Kindes und lassen sich im Zeitraffer abspielen. Was nicht verortet werden kann, wird gezählt und benannt.
 */
@Component({
  selector: 'app-branch-map',
  imports: [RouterLink, MatButtonModule, MatButtonToggleModule, MatCardModule, MatFormFieldModule, MatIconModule, MatInputModule,
    MatSlideToggleModule, GenealogyMapComponent, PersonPickerComponent, BranchProfileComponent, BranchTimebandComponent, PlaceModeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page">
      <div class="page-header"><h1>Herkunft und Wege der Familienzweige</h1></div>
      <p class="muted">Wo lebten die Vorfahren, und zu welcher Linie gehören sie? Je Vorfahr wird <b>ein</b> Ort gezeigt: der Geburtsort,
        sonst Taufe, Wohnort, Heirat, Tod oder Bestattung. Koordinaten werden nicht geschätzt.</p>

      @if (treeId(); as tid) {
        <mat-card class="controls">
          <mat-card-content>
            <app-person-picker class="root" [treeId]="tid" label="Ausgehend von" [value]="picked()" (picked)="pickRoot($event)" />
            <div class="control">
              <span class="muted small">Zweige beginnen bei den</span>
              <mat-button-toggle-group [value]="depth()" (change)="depth.set($event.value)" aria-label="Zweigbeginn" hideSingleSelectionIndicator>
                <mat-button-toggle [value]="2">Eltern</mat-button-toggle>
                <mat-button-toggle [value]="4">Großeltern</mat-button-toggle>
                <mat-button-toggle [value]="8">Urgroßeltern</mat-button-toggle>
              </mat-button-toggle-group>
            </div>
            <div class="control periods" [hidden]="view() !== 'map'">
              <span class="muted small">Geboren (ersatzweise Jahr des gezeigten Ereignisses)</span>
              <div class="row">
                <mat-button-toggle-group [value]="activePeriod()" aria-label="Zeitraum" hideSingleSelectionIndicator>
                  @for (p of periods; track p.label) { <mat-button-toggle [value]="p.label" (change)="setPeriod(p)">{{ p.label }}</mat-button-toggle> }
                </mat-button-toggle-group>
                <mat-form-field class="year" subscriptSizing="dynamic"><mat-label>von</mat-label>
                  <input matInput type="number" [value]="from() ?? ''" (change)="from.set(year($event))"></mat-form-field>
                <mat-form-field class="year" subscriptSizing="dynamic"><mat-label>bis</mat-label>
                  <input matInput type="number" [value]="to() ?? ''" (change)="to.set(year($event))"></mat-form-field>
              </div>
            </div>
          </mat-card-content>
        </mat-card>

        <app-place-mode />
        <mat-button-toggle-group class="views" [value]="view()" (change)="setView($event.value)" aria-label="Darstellung" hideSingleSelectionIndicator>
          <mat-button-toggle value="map"><mat-icon>map</mat-icon> Karte</mat-button-toggle>
          <mat-button-toggle value="profile"><mat-icon>badge</mat-icon> Steckbrief</mat-button-toggle>
          <mat-button-toggle value="band"><mat-icon>view_timeline</mat-icon> Zeitband</mat-button-toggle>
        </mat-button-toggle-group>

        @if (!rootId()) {
          <div class="empty">Bitte wählen Sie oben, von wem die Zweige ausgehen sollen.</div>
        } @else if (error()) {
          <div class="empty" role="alert">Die Zweige konnten nicht geladen werden. Nach einer Aktualisierung der Anwendung muss das Backend neu
            gestartet werden. <button mat-button (click)="load()"><mat-icon>refresh</mat-icon> Erneut versuchen</button></div>
        } @else if (loading() && !data()) {
          <div class="empty">Lade …</div>
        }

        @if (data(); as d) {
          @if (!d.branches.length) {
            <div class="empty">Zu {{ d.rootName }} sind keine Vorfahren bis zum gewählten Zweigbeginn erfasst.</div>
          } @else {
            <div class="legend" role="group" aria-label="Zweige">
              @for (b of d.branches; track b.key) {
                <div class="branch" [class.off]="hidden().has(b.key)">
                  <button type="button" class="toggle" [attr.aria-pressed]="!hidden().has(b.key)" (click)="toggle(b.key)">
                    <i class="swatch" [style.background]="color(b.key)"></i>
                    <span><b>{{ label(b.key) }}</b>
                      <span class="small block">{{ founderNames(b) }}</span>
                      <span class="small muted block">{{ persons(b.personCount) }}@if (view() === 'map') { · {{ onMap().get(b.key) ?? 0 }} auf der Karte }</span></span>
                  </button>
                  @if (d.branches.length > 1) { <button type="button" class="only" (click)="only(b.key)" [attr.aria-label]="'Nur ' + label(b.key) + ' zeigen'">nur</button> }
                </div>
              }
              @if (hidden().size) { <button mat-button (click)="showAll()">Alle Zweige</button> }
            </div>

            @if (view() === 'profile') {
              <app-branch-profile [map]="d" [hidden]="hidden()" [historic]="state.displayMode() === 'historic'" />
            } @else if (view() === 'band') {
              <app-branch-timeband [map]="d" [hidden]="hidden()" />
            } @else {
            @if (waysUnavailable()) {
              <p class="note small outdated" role="status">Für die Wege muss das Backend neu gestartet werden; die Orte sehen Sie schon jetzt.</p>
            }
            <div class="waybar" role="group" aria-label="Wege" [hidden]="waysUnavailable()">
              <mat-slide-toggle class="ways-on" [checked]="showWays()" (change)="showWays.set($event.checked)">Wege zeigen</mat-slide-toggle>
              @if (showWays()) {
                <span class="muted small">ab</span>
                <mat-button-toggle-group [value]="minKm()" (change)="minKm.set($event.value)" aria-label="Mindestentfernung" hideSingleSelectionIndicator>
                  @for (km of distances; track km) { <mat-button-toggle [value]="km">{{ km }} km</mat-button-toggle> }
                </mat-button-toggle-group>
                <mat-slide-toggle class="uncertain-on" [checked]="uncertain()" (change)="uncertain.set($event.checked)">auch unsichere (gestrichelt)</mat-slide-toggle>
              }
            </div>

            <div class="status" role="status" aria-live="polite">
              <span>{{ persons(selection().shown.length) }} an {{ places().length }} {{ places().length === 1 ? 'Ort' : 'Orten' }}</span>
              @if (selection().withoutYear) { <span class="muted">· {{ persons(selection().withoutYear) }} ohne Jahresangabe ausgeblendet</span> }
              @if (substitutes()) { <span class="muted">· {{ substitutes() }} davon an einem Ersatzort, weil z. B. der Geburtsort keine Koordinaten hat</span> }
              <span class="grow"></span>
              <button mat-button (click)="showArea(!everything())">
                <mat-icon>{{ everything() ? 'center_focus_strong' : 'zoom_out_map' }}</mat-icon> {{ everything() ? 'Kerngebiet' : 'Alle Orte zeigen' }}</button>
              <mat-slide-toggle [checked]="clustered()" (change)="clustered.set($event.checked)">Orte zusammenfassen</mat-slide-toggle>
            </div>

            @if (range(); as r) {
              <div class="timeline" role="group" aria-label="Zeitraffer">
                <button mat-flat-button class="play" (click)="togglePlay()">
                  <mat-icon>{{ playing() ? 'pause' : 'play_arrow' }}</mat-icon> {{ playing() ? 'Anhalten' : 'Zeitraffer' }}</button>
                <input type="range" [min]="r.min" [max]="r.max" [step]="timeStep" [value]="timeline() ?? r.max" (input)="seek($event)"
                       aria-label="Geboren bis zum Jahr">
                <span class="until">{{ timeline() === null ? 'alle Jahre' : 'bis ' + timeline() }}</span>
                @if (timeline() !== null) { <button mat-button class="end" (click)="endTimeline()">Beenden</button> }
              </div>
            }

            <app-genealogy-map [markers]="markers()" [paths]="paths()" [cluster]="clustered()" [clusterRadius]="26" [focus]="focus()"
                               [selectedId]="selectedPlaceId()" [selectedPathId]="selectedWayId()" [fitKey]="fitKey()"
                               height="min(620px, 68vh)" ariaLabel="Herkunft der Familienzweige" (markerSelected)="selectPlace($event)"
                               (pathSelected)="selectWay($event)" />
            <p class="muted small">Die Zahl nennt die Personen, die Farben des Rings die Anteile der Zweige. Die Eltern zwischen Ausgangsperson
              und Zweigbeginn gehören zu mehreren Zweigen und haben keinen Ring.
              @if (d.connecting) { <span>Das betrifft {{ persons(d.connecting) }}.</span> }</p>
            @if (showWays() && !waysUnavailable()) {
              <p class="muted small ways-note"><b>Ein Pfeil ist keine Reiseroute.</b> Er heißt nur: Der Elternteil gehört an den einen Ort, das Kind
                an den anderen. Wann umgezogen wurde und über welche Stationen, ist unbekannt. Durchgezogen: beide Orte aus Geburt oder Taufe;
                gestrichelt: mindestens einer aus einem anderen Ereignis. Dicker = häufiger. Grau: mehrere Zweige gemeinsam (letzte Schritte
                zur Ausgangsperson).@if (timeline() !== null) { Im Zeitraffer verblassen Wege, die älter als {{ freshYears }} Jahre sind. }</p>
              <p class="muted small ways-count">{{ waySelection().ways.length }} {{ waySelection().ways.length === 1 ? 'Weg' : 'Wege' }} gezeichnet ·
                {{ waySelection().short }} Schritte unter {{ minKm() }} km (meist am selben Ort) ·
                {{ waySelection().incomplete }} Schritte ohne Ort bei Elternteil oder Kind@if (waySelection().uncertain) { · {{ waySelection().uncertain }} unsichere ausgeblendet }</p>
            }

            @if (selectedWay(); as way) {
              <mat-card class="detail way-detail">
                <mat-card-content>
                  <div class="detail-head">
                    <h2><i class="swatch" [style.background]="colorOfWay(way)"></i> {{ way.from.name }} → {{ way.to.name }}</h2>
                    <button mat-icon-button (click)="selectedWayId.set(null)" aria-label="Weg schließen"><mat-icon>close</mat-icon></button>
                  </div>
                  <p class="muted small">rund {{ round(way.km) }} km Luftlinie · {{ branchesOfWay(way) }}
                    @if (!way.documented) { · unsicher: mindestens ein Ort stammt nicht aus Geburt oder Taufe }</p>
                  <ul class="steps">
                    @for (s of way.steps; track s.parent.id + s.child.id) {
                      <li>
                        <span><span class="muted small role">Elternteil</span> <a class="link" [routerLink]="['/personen', s.parent.id]">{{ s.parent.name }}</a>
                          <span class="muted small years">{{ years(s.parent) }}</span><span class="small block">{{ source(s.parent) }}</span>
                          @if (s.parent.passedOver; as missed) { <span class="small block note">Ersatzort: Für „{{ missed.eventLabel }}“ ist „{{ missed.name }}“ erfasst, ohne Koordinaten.</span> }</span>
                        <mat-icon aria-hidden="true">arrow_forward</mat-icon>
                        <span><span class="muted small role">Kind</span> <a class="link" [routerLink]="['/personen', s.child.id]">{{ s.child.name }}</a>
                          <span class="muted small years">{{ years(s.child) }}</span><span class="small block">{{ source(s.child) }}</span>
                          @if (s.child.passedOver; as missed) { <span class="small block note">Ersatzort: Für „{{ missed.eventLabel }}“ ist „{{ missed.name }}“ erfasst, ohne Koordinaten.</span> }</span>
                      </li>
                    }
                  </ul>
                </mat-card-content>
              </mat-card>
            }

            @if (selectedPlace(); as place) {
              <mat-card class="detail">
                <mat-card-content>
                  <div class="detail-head">
                    <h2>{{ place.name }}</h2>
                    <button mat-icon-button (click)="selectedPlaceId.set(null)" aria-label="Liste schließen"><mat-icon>close</mat-icon></button>
                  </div>
                  @if (state.displayMode() === 'historic' && place.historicalNames.length) {
                    <p class="muted small">Damals: {{ place.historicalNames.join(', ') }}</p>
                  }
                  @if (relationsKnown()) {
                    <p class="muted small relation-note">Die Verwandtschaft gilt von {{ d.rootName }} aus.</p>
                  } @else {
                    <p class="muted small outdated">Die Verwandtschaft wird erst angezeigt, nachdem das Backend neu gestartet wurde.</p>
                  }
                  <ul class="people">
                    @for (p of place.persons; track p.id) {
                      <li>
                        <span class="dots">@for (b of p.branches; track b) { <i class="swatch" [style.background]="color(b)" [title]="label(b)"></i> }</span>
                        <span><a class="link" [routerLink]="['/personen', p.id]">{{ p.name }}</a> <span class="muted small years">{{ years(p) }}</span>
                          <span class="small block">@if (p.relation) {<b class="relation">{{ p.relation }}</b> · }{{ source(p) }}</span>
                          @if (p.passedOver; as missed) {
                            <span class="small block note">Ersatzort: Für „{{ missed.eventLabel }}“ ist „{{ missed.name }}“ erfasst, ohne Koordinaten.</span>
                          }</span>
                      </li>
                    }
                  </ul>
                </mat-card-content>
              </mat-card>
            }

            @if (missing().total) {
              <section class="missing" aria-label="Nicht darstellbar">
                <h2>Nicht auf der Karte: {{ persons(missing().total) }}</h2>
                <p class="muted small">{{ missing().withoutPlace }} ohne jede Ortsangabe, {{ missing().total - missing().withoutPlace }} nur mit Orten
                  ohne Koordinaten. Ein Klick auf einen Ort öffnet seine Seite. Koordinaten kommen aus Family Historian oder aus dem GOV.
                  @if (state.isOwner()) { Für noch nicht zugeordnete Orte: <a class="link" routerLink="/orte/zuordnen">Orte zuordnen</a> }</p>
                @if (missing().places.length) {
                  <ul class="gaps">
                    @for (m of missingShown(); track m.placeId ?? m.name) {
                      <li>@if (m.placeId) { <a class="link" [routerLink]="['/orte', m.placeId]">{{ m.name }}</a> } @else { <span>{{ m.name }} (nur Text)</span> }
                        <span class="muted small">{{ persons(m.persons) }}</span></li>
                    }
                  </ul>
                  @if (missing().places.length > missingLimit) {
                    <button mat-button (click)="allMissing.set(!allMissing())">{{ allMissing() ? 'Weniger zeigen' : 'Alle ' + missing().places.length + ' Orte zeigen' }}</button>
                  }
                }
              </section>
            }
            }
          }
        }
      } @else {
        <div class="empty">Bitte zuerst synchronisieren oder einen Stammbaum auswählen.</div>
      }
    </div>
  `,
  styles: `
    .controls { margin-bottom: 12px; }
    .controls mat-card-content { display: flex; flex-wrap: wrap; gap: 12px 24px; align-items: flex-end; }
    .root { width: min(340px, 100%); }
    .control[hidden] { display: none; }
    .views { margin-bottom: 12px; }
    .views mat-icon { vertical-align: middle; margin-right: 4px; font-size: 18px; width: 18px; height: 18px; }
    .control { display: flex; flex-direction: column; gap: 4px; min-width: 0; }
    .row { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; } .year { width: 96px; }
    mat-button-toggle-group { flex-wrap: wrap; max-width: 100%; }
    .legend { display: flex; flex-wrap: wrap; gap: 8px; align-items: stretch; margin-bottom: 8px; }
    .branch { display: flex; align-items: stretch; border: 1px solid var(--mat-sys-outline-variant); border-radius: 12px; overflow: hidden; }
    .branch.off { opacity: .55; }
    .toggle { display: flex; gap: 8px; align-items: flex-start; padding: 6px 12px; text-align: left; background: transparent; color: inherit; font: inherit; border: 0; cursor: pointer; }
    .only { padding: 0 10px; background: transparent; color: var(--mat-sys-primary); font: inherit; font-size: 12px; border: 0; border-left: 1px solid var(--mat-sys-outline-variant); cursor: pointer; }
    .toggle:hover, .only:hover { background: var(--mat-sys-surface-container-high); }
    .swatch { display: inline-block; flex: none; width: 14px; height: 14px; border-radius: 50%; border: 1px solid rgba(255, 255, 255, .7); }
    .toggle .swatch { margin-top: 3px; }
    .status { display: flex; flex-wrap: wrap; align-items: center; gap: 4px 8px; margin: 8px 0; }
    .waybar[hidden] { display: none; }
    .waybar, .timeline { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 12px; margin: 8px 0; }
    .timeline input { flex: 1; min-width: 160px; accent-color: var(--mat-sys-primary); }
    .until { min-width: 74px; font-variant-numeric: tabular-nums; }
    .steps { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 10px; }
    .steps li { display: grid; grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr); gap: 8px; align-items: center; }
    .way-detail h2 .swatch { vertical-align: -1px; }
    /* Angular entfernt Leerraum zwischen Elementen, der Abstand kommt deshalb von hier */
    .role { margin-right: 5px; } .years { margin-left: 5px; }
    .detail { margin-top: 12px; }
    .detail-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
    h2 { margin: 0 0 4px; font: var(--mat-sys-title-medium); overflow-wrap: anywhere; }
    .people { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fill, minmax(280px, 1fr)); gap: 10px 16px; }
    .people li { display: flex; gap: 8px; }
    .dots { display: flex; flex-direction: column; gap: 2px; padding-top: 3px; }
    .missing { margin-top: 20px; }
    .gaps .muted { margin-left: 5px; }
    .gaps { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); gap: 4px 16px; }
    .block { display: block; } .note { color: var(--mat-sys-tertiary); }
    .muted { color: var(--mat-sys-on-surface-variant); } .small { font-size: 12px; } .grow { flex: 1; }
    .empty { padding: 16px; text-align: center; color: var(--mat-sys-on-surface-variant); }
  `,
})
export class BranchMapComponent {
  private readonly api = inject(ApiService);
  protected readonly state = inject(StateService);
  private readonly fromLink = inject(ActivatedRoute).snapshot.queryParamMap.get('person');

  protected readonly periods = BRANCH_PERIODS;
  protected readonly missingLimit = MISSING_SHOWN;
  protected readonly color = branchColor;
  protected readonly label = branchLabel;
  protected readonly persons = personCount;
  protected readonly distances = WAY_DISTANCES;
  protected readonly timeStep = TIME_STEP;
  protected readonly freshYears = FRESH_YEARS;
  protected readonly round = Math.round;
  protected readonly colorOfWay = wayColor;
  protected readonly branchesOfWay = wayBranches;

  protected readonly treeId = this.state.currentTreeId;
  protected readonly view = signal<'map' | 'profile' | 'band'>('map');
  /** eigene Wahl für einen Stammbaum; sonst gilt die gemerkte bzw. dessen Wurzelperson */
  private readonly chosen = signal<{ tree: string; person: PickedPerson } | null>(null);
  protected readonly depth = signal(4);
  protected readonly from = signal<number | null>(null);
  protected readonly to = signal<number | null>(null);
  protected readonly hidden = signal<ReadonlySet<string>>(new Set());
  protected readonly clustered = signal(true);
  protected readonly selectedPlaceId = signal<string | null>(null);
  protected readonly allMissing = signal(false);
  protected readonly data = signal<BranchMap | null>(null);
  protected readonly loading = signal(false);
  protected readonly error = signal(false);
  protected readonly fitKey = signal(0);
  /** false = nur das Kerngebiet zeigen */
  protected readonly everything = signal(false);
  /** Das laufende Backend ist älter als die Oberfläche und liefert noch nichts für Wege */
  protected readonly waysUnavailable = signal(false);
  protected readonly showWays = signal(true);
  protected readonly minKm = signal(20);
  protected readonly uncertain = signal(true);
  protected readonly selectedWayId = signal<string | null>(null);
  /** Zeitraffer: nur wer bis zu diesem Jahr geboren ist; null = aus */
  protected readonly timeline = signal<number | null>(null);
  protected readonly playing = signal(false);
  private player: ReturnType<typeof setInterval> | undefined;
  private request: Subscription | undefined;
  private linkUsed = false;

  protected readonly rootId = computed<string | null>(() => {
    const tree = this.treeId();
    if (!tree) { return null; }
    const own = this.chosen();
    if (own && own.tree === tree) { return own.person.id; }
    return remembered(tree) ?? this.state.currentTree()?.rootPersonId ?? null;
  });
  protected readonly picked = computed<PickedPerson | null>(() => {
    const id = this.rootId();
    const d = this.data();
    const own = this.chosen();
    if (!id) { return null; }
    return { id, name: d && d.rootId === id ? d.rootName : own?.person.id === id ? own.person.name : '' };
  });

  /** obere Grenze aus Zeitraum und Zeitraffer */
  private readonly until = computed(() => {
    const t = this.timeline();
    const to = this.to();
    return t === null ? to : to === null ? t : Math.min(t, to);
  });
  protected readonly range = computed(() => {
    const d = this.data();
    return d ? yearRange([...d.persons, ...d.junctions]) : null;
  });
  protected readonly selection = computed(() => selectPersons(this.data()?.persons ?? [], { hidden: this.hidden(), from: this.from(), to: this.until() }));
  protected readonly waySelection = computed(() => {
    const d = this.data();
    return d && this.showWays()
      ? buildWays(d, { hidden: this.hidden(), from: this.from(), to: this.until(), minKm: this.minKm(), uncertain: this.uncertain() }) : NO_WAYS;
  });
  protected readonly paths = computed(() => wayPaths(this.waySelection().ways, this.timeline()));
  protected readonly selectedWay = computed(() => this.waySelection().ways.find(w => w.id === this.selectedWayId()) ?? null);
  protected readonly places = computed(() => groupPlaces(this.selection().shown, this.hidden()));
  protected readonly markers = computed(() => branchMarkers(this.places()));
  /** richtet sich nach allen geladenen Personen, damit Filtern den Ausschnitt nicht verspringen lässt */
  protected readonly focus = computed(() => this.everything() ? null
    : coreArea(groupPlaces(selectPersons(this.data()?.persons ?? [], { hidden: new Set(), from: null, to: null }).shown, new Set())));
  protected readonly selectedPlace = computed(() => this.places().find(p => p.id === this.selectedPlaceId()) ?? null);
  protected readonly substitutes = computed(() => this.selection().shown.filter(p => p.passedOver).length);
  protected readonly missing = computed(() => missingSummary(this.selection().unlocated));
  protected readonly missingShown = computed(() => this.allMissing() ? this.missing().places : this.missing().places.slice(0, MISSING_SHOWN));
  /** je Zweig die im Zeitraum verorteten Personen, auch wenn er gerade ausgeblendet ist */
  protected readonly onMap = computed(() => {
    const counts = new Map<string, number>();
    for (const p of selectPersons(this.data()?.persons ?? [], { hidden: new Set(), from: this.from(), to: this.until() }).shown) {
      for (const b of p.branches) { counts.set(b, (counts.get(b) ?? 0) + 1); }
    }
    return counts;
  });
  protected readonly activePeriod = computed(() => BRANCH_PERIODS.find(p => p.from === this.from() && p.to === this.to())?.label ?? null);

  constructor() {
    inject(DestroyRef).onDestroy(() => { this.request?.unsubscribe(); this.pause(); });
    effect(() => {
      const tree = this.treeId();
      untracked(() => {
        // ein Link auf eine Person gilt für den Stammbaum, mit dem die Seite geöffnet wurde
        if (tree && this.fromLink && !this.linkUsed) {
          this.linkUsed = true;
          this.chosen.set({ tree, person: { id: this.fromLink, name: '' } });
        }
      });
    });
    effect(() => {
      this.treeId(); this.rootId(); this.depth();
      untracked(() => this.load());
    });
  }

  protected load(): void {
    const tree = this.treeId();
    const root = this.rootId();
    this.request?.unsubscribe();
    this.endTimeline();
    this.error.set(false);
    const before = this.data();
    if (!tree || !root) { this.data.set(null); this.loading.set(false); return; }
    if (before && before.rootId !== root) { this.data.set(null); }
    this.loading.set(true);
    this.request = this.api.branchMap(tree, root, this.depth()).subscribe({
      next: received => {
        // Die Oberfläche lädt Änderungen sofort, das Backend erst nach einem Neustart: dann ohne Wege weiterarbeiten
        const answer = received as Omit<BranchMap, 'junctions'> & { junctions?: BranchPerson[] };
        this.waysUnavailable.set(!answer.junctions);
        const d: BranchMap = answer.junctions ? received
          : { ...received, junctions: [], persons: received.persons.map(p => ({ ...p, parents: [] })) };
        this.hidden.set(new Set());
        this.selectedPlaceId.set(null);
        this.selectedWayId.set(null);
        this.allMissing.set(false);
        this.everything.set(false);
        this.data.set(d);
        this.loading.set(false);
        this.fitKey.update(n => n + 1);
      },
      error: (e: { status?: number }) => {
        this.data.set(null);
        this.loading.set(false);
        this.error.set(true);
        if (e?.status === 404 && remembered(tree) === root) { remember(tree, null); }   // gemerkte Person gibt es nicht mehr
      },
    });
  }

  protected pickRoot(person: PickedPerson): void {
    const tree = this.treeId();
    if (!tree) { return; }
    remember(tree, person.id);
    this.chosen.set({ tree, person });
  }

  protected setView(view: 'map' | 'profile' | 'band'): void {
    this.endTimeline();
    this.view.set(view);
  }

  protected showArea(all: boolean): void {
    this.everything.set(all);
    this.fitKey.update(n => n + 1);
  }

  protected setPeriod(p: BranchPeriod): void { this.endTimeline(); this.from.set(p.from); this.to.set(p.to); }

  protected selectPlace(id: string): void { this.selectedWayId.set(null); this.selectedPlaceId.set(id); }
  protected selectWay(id: string): void { this.selectedPlaceId.set(null); this.selectedWayId.set(id); }

  /** Spielt Schritt für Schritt von den ältesten Vorfahren an; angehalten geht es an derselben Stelle weiter. */
  protected togglePlay(): void {
    if (this.playing()) { this.pause(); return; }
    const range = this.range();
    if (!range) { return; }
    const at = this.timeline();
    if (at === null || at >= range.max) { this.timeline.set(range.min); }
    this.playing.set(true);
    this.player = setInterval(() => {
      const next = Math.min(range.max, (this.timeline() ?? range.min) + TIME_STEP);
      this.timeline.set(next);
      if (next >= range.max) { this.pause(); }
    }, PLAY_MILLIS);
  }

  protected seek(event: Event): void {
    this.pause();
    this.timeline.set(Number((event.target as HTMLInputElement).value));
  }

  protected endTimeline(): void { this.pause(); this.timeline.set(null); }

  private pause(): void {
    clearInterval(this.player);
    this.player = undefined;
    this.playing.set(false);
  }
  protected year(event: Event): number | null {
    const text = (event.target as HTMLInputElement).value.trim();
    return text && Number.isFinite(Number(text)) ? Math.trunc(Number(text)) : null;
  }

  protected toggle(key: string): void {
    const next = new Set(this.hidden());
    if (!next.delete(key)) { next.add(key); }
    this.hidden.set(next);
  }
  protected only(key: string): void { this.hidden.set(new Set((this.data()?.branches ?? []).map(b => b.key).filter(k => k !== key))); }
  protected showAll(): void { this.hidden.set(new Set()); }

  protected founderNames(b: Branch): string { return b.founders.map(f => f.name).join(', '); }
  protected relationsKnown(): boolean { return !!this.selectedPlace()?.persons.some(p => p.relation); }
  protected years(p: BranchPerson): string { return p.birthYear == null && p.deathYear == null ? '' : `(${p.birthYear ?? '?'}–${p.deathYear ?? '?'})`; }
  /** "Geburt: 12 MAR 1850" in der erfassten Schreibweise */
  protected source(p: BranchPerson): string { return p.spot ? p.spot.eventLabel + (p.spot.dateOriginal ? ': ' + p.spot.dateOriginal : '') : ''; }
}
