import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { BranchMap, BranchPerson, LifeCheck } from '../../core/models';
import {
  DETOUR_FAR_KM, DETOUR_NEAR_KM, Meeting, REGION_KM, RegionCount, branchProfiles, buildRegions, centuryLabel, detours, lifeDoubts,
  meetings, regionName, sharedAncestors,
} from './branch-profile';
import { branchColor, branchLabel, personCount } from './branch-utils';

/** je Jahrhundert so viele Gegenden namentlich */
const REGIONS_SHOWN = 3;
const LIST_SHOWN = 10;
const SHARED_NAMES = 4;

const RULES: Record<LifeCheck['rule'], string> = {
  BIRTH_BAPTISM: 'Geburt und Taufe weit auseinander',
  DEATH_BURIAL: 'Tod und Bestattung weit auseinander',
  SAME_DAY: 'Am selben Tag an weit entfernten Orten',
};

/** Steckbrief der Familienzweige: wo sie zusammenkamen, was je Zweig auffällt und welche Angaben einen Blick lohnen. */
@Component({
  selector: 'app-branch-profile',
  imports: [RouterLink, MatButtonModule, MatCardModule, MatIconModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="meet" aria-label="Wo die Zweige zusammenkamen">
      <h2>Wo kamen die Zweige zusammen?</h2>
      @if (!map().couples) {
        <p class="note small outdated">Dafür muss das Backend neu gestartet werden.</p>
      } @else if (!met().length) {
        <p class="muted">Zu keinem Elternpaar sind für beide Seiten Vorfahren bis zum Zweigbeginn erfasst.</p>
      } @else {
        <ol class="meetings">
          @for (m of met(); track m.child.id) {
            <li>
              <span class="when">{{ m.couple.wedding?.year ?? '—' }}</span>
              <span class="what">
                <span class="sides">
                  @for (key of m.father.branches; track key) { <span class="tag"><i class="swatch" [style.background]="color(key)"></i>{{ label(key) }}</span> }
                  <mat-icon aria-label="trifft">join_inner</mat-icon>
                  @for (key of m.mother.branches; track key) { <span class="tag"><i class="swatch" [style.background]="color(key)"></i>{{ label(key) }}</span> }
                </span>
                <span class="block"><a class="link" [routerLink]="['/personen', m.father.id]">{{ m.father.name }}</a> und
                  <a class="link" [routerLink]="['/personen', m.mother.id]">{{ m.mother.name }}</a></span>
                <span class="block small wedding">{{ weddingText(m) }}
                  @if (m.couple.wedding; as w) {
                    @if (w.place) { in @if (w.placeId) { <a class="link" [routerLink]="['/orte', w.placeId]">{{ w.place }}</a> } @else { {{ w.place }} } }
                    @if (historic() && w.historicalName && w.historicalName !== w.place) { <span class="muted">(damals: {{ w.historicalName }})</span> }
                  }</span>
                <span class="block small muted">Gemeinsames Kind auf dem Weg zur Ausgangsperson:
                  <a class="link" [routerLink]="['/personen', m.child.id]">{{ m.child.name }}</a>@if (!m.couple.wedding?.place && m.child.spot) {,
                  {{ source(m.child) }} in {{ m.child.spot.name }}}</span>
              </span>
            </li>
          }
        </ol>
      }
      @for (g of shared(); track g.branches.join('+')) {
        <p class="small shared">Schon weiter oben verbunden: {{ persons(g.persons.length) }} {{ g.persons.length === 1 ? 'gehört' : 'gehören' }} zu
          {{ names(g.branches) }}, zum Beispiel
          @for (p of g.persons.slice(0, sharedNames); track p.id; let last = $last) {
            <a class="link" [routerLink]="['/personen', p.id]">{{ p.name }}</a>@if (!last) {<span>, </span>} }.</p>
      }
    </section>

    <section aria-label="Steckbriefe">
      <h2>Steckbrief je Zweig</h2>
      <p class="muted small">Je Person zählt ein Ort, im Jahrhundert der Geburt (ersatzweise des gezeigten Ereignisses). Eine Gegend fasst Orte
        bis {{ regionKm }} km zusammen und heißt nach dem Ort mit den meisten Personen („um …“). Die Zahl nennt die Personen.</p>
      <div class="cards">
        @for (b of profiles(); track b.key) {
          <mat-card class="profile">
            <mat-card-content>
              <h3><i class="swatch" [style.background]="color(b.key)"></i> {{ label(b.key) }}</h3>
              <p class="small">{{ founders(b.key) }}<span class="muted block">{{ persons(b.persons) }}, davon {{ b.placed }} auf der Karte</span></p>

              <h4>Frühester belegter Ort</h4>
              @if (b.earliest; as e) {
                <p class="earliest">@if (e.placeId) { <a class="link" [routerLink]="['/orte', e.placeId]">{{ e.place }}</a> } @else { {{ e.place }} }
                  <span class="small block"><a class="link" [routerLink]="['/personen', e.person.id]">{{ e.person.name }}</a>
                    <span class="muted gap">· {{ e.when }}</span></span></p>
              } @else { <p class="muted small">Keine Person mit Jahr und Ort.</p> }

              <h4>Heimatgegenden je Jahrhundert</h4>
              @if (b.centuries.length) {
                <dl>
                  @for (c of b.centuries; track c.century) {
                    <dt>{{ century(c.century) }}</dt>
                    <dd>@for (r of c.regions.slice(0, regionsShown); track r.region.anchor) {
                        <span class="region" [title]="r.region.places.join(', ')">{{ name(r.region) }} <b>{{ r.persons.length }}</b></span> }
                      @if (c.regions.length > regionsShown) { <span class="muted small">{{ rest(c.regions) }}</span> }</dd>
                  }
                </dl>
              } @else { <p class="muted small">Keine Person mit Jahr und Ort auf der Karte.</p> }
              @if (b.withoutYear) { <p class="muted small">{{ persons(b.withoutYear) }} mit Ort, aber ohne Jahr, sind hier nicht mitgezählt.</p> }

              <h4>Weiteste Wechsel von Elternteil zu Kind</h4>
              @if (b.moves.length) {
                <ol class="moves">
                  @for (m of b.moves; track m.steps[0].child.id + m.steps[0].parent.id) {
                    <li><span>{{ m.from.name }} → {{ m.to.name }}</span> <span class="muted small gap">rund {{ round(m.km) }} km@if (!m.documented) {, unsicher}</span>
                      <span class="small block"><a class="link" [routerLink]="['/personen', m.steps[0].parent.id]">{{ m.steps[0].parent.name }}</a> →
                        <a class="link" [routerLink]="['/personen', m.steps[0].child.id]">{{ m.steps[0].child.name }}</a>
                        @if (m.steps[0].child.year; as y) { <span class="muted gap">({{ y }})</span> }
                        @if (m.steps.length > 1) { <span class="muted gap">und {{ m.steps.length - 1 }} weitere</span> }</span></li>
                  }
                </ol>
                @if (hasUncertain(b.key)) { <p class="muted small">Unsicher: mindestens ein Ort stammt nicht aus Geburt oder Taufe.</p> }
              } @else { <p class="muted small">Keine Wechsel ab 20 km zwischen verorteten Eltern und Kindern.</p> }
            </mat-card-content>
          </mat-card>
        }
      </div>
    </section>

    <section class="doubts" aria-label="Zum Prüfen">
      <h2>Zum Prüfen: auffällige Sprünge</h2>
      <p class="muted small">Das sind keine festgestellten Fehler, sondern Stellen, bei denen sich ein Blick in die Quelle lohnt. Geändert wird nichts.
        Geprüft werden nur die Vorfahren in dieser Ansicht.</p>

      <h3>Einträge eines Lebens, die nicht zusammenpassen ({{ map().checks ? lives().length : '?' }})</h3>
      @if (!map().checks) {
        <p class="note small outdated">Dafür muss das Backend neu gestartet werden.</p>
      } @else {
        <p class="muted small">Verglichen werden Geburt und Taufe, Tod und Bestattung sowie Einträge vom selben Tag: ab 50 km Abstand. Fehlen
          Koordinaten, fällt ein Paar nur auf, wenn der Ortstext verschiedene Bundesländer nennt.</p>
        <ul class="list lives">
          @for (d of allLives() ? lives() : lives().slice(0, listShown); track $index) {
            <li><span class="dots">@for (key of d.person.branches; track key) { <i class="swatch" [style.background]="color(key)" [title]="label(key)"></i> }</span>
              <span><a class="link" [routerLink]="['/personen', d.person.id]">{{ d.person.name }}</a>
                <span class="small block"><b>{{ rule(d.check) }}</b> · {{ distance(d.check) }}</span>
                @for (m of [d.check.first, d.check.second]; track $index) {
                  <span class="small block">{{ m.eventLabel }}@if (m.dateOriginal) {: {{ m.dateOriginal }}} in
                    @if (m.placeId) { <a class="link" [routerLink]="['/orte', m.placeId]">{{ m.place }}</a> } @else { {{ m.place }} }
                    @if (m.region) { <span class="muted gap">({{ m.region }})</span> }</span>
                }</span></li>
          }
        </ul>
        @if (lives().length > listShown) {
          <button mat-button (click)="allLives.set(!allLives())">{{ allLives() ? 'Weniger zeigen' : 'Alle ' + lives().length + ' zeigen' }}</button>
        }
      }

      <h3>Weit weg und wieder zurück ({{ trips().length }})</h3>
      <p class="muted small">Eltern und Kind höchstens {{ nearKm }} km auseinander, die Person dazwischen mindestens {{ farKm }} km von beiden
        entfernt. Das kann echt sein, etwa bei einer Geburt unterwegs, oder ein falsch gewählter gleichnamiger Ort.</p>
      <ul class="list trips">
        @for (d of allTrips() ? trips() : trips().slice(0, listShown); track d.person.id) {
          <li><span class="dots">@for (key of d.person.branches; track key) { <i class="swatch" [style.background]="color(key)" [title]="label(key)"></i> }</span>
            <span><a class="link" [routerLink]="['/personen', d.person.id]">{{ d.person.name }}</a>
              <span class="small block"><b>{{ d.person.spot!.name }}</b> ({{ source(d.person) }}), rund {{ round(d.there) }} km vom Elternteil</span>
              <span class="small block">Elternteil <a class="link" [routerLink]="['/personen', d.parent.id]">{{ d.parent.name }}</a>:
                {{ d.parent.spot!.name }} ({{ source(d.parent) }})</span>
              <span class="small block">Kind <a class="link" [routerLink]="['/personen', d.child.id]">{{ d.child.name }}</a>:
                {{ d.child.spot!.name }} ({{ source(d.child) }}), rund {{ round(d.apart) }} km vom Ort des Elternteils</span></span></li>
        }
      </ul>
      @if (trips().length > listShown) {
        <button mat-button (click)="allTrips.set(!allTrips())">{{ allTrips() ? 'Weniger zeigen' : 'Alle ' + trips().length + ' zeigen' }}</button>
      }
    </section>
  `,
  styles: `
    :host { display: block; }
    section { margin-top: 20px; }
    h2 { margin: 0 0 6px; font: var(--mat-sys-title-large); }
    h3 { margin: 12px 0 4px; font: var(--mat-sys-title-medium); }
    h4 { margin: 14px 0 2px; font: var(--mat-sys-title-small); }
    p { margin: 4px 0; }
    .meetings { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 14px; }
    .meetings li { display: grid; grid-template-columns: 52px minmax(0, 1fr); gap: 12px; }
    .when { font: var(--mat-sys-title-medium); font-variant-numeric: tabular-nums; }
    .sides { display: flex; flex-wrap: wrap; align-items: center; gap: 4px 10px; }
    .sides mat-icon { color: var(--mat-sys-on-surface-variant); }
    .tag { display: inline-flex; align-items: center; gap: 5px; font-weight: 500; }
    .shared { margin-top: 12px; }
    .cards { display: grid; grid-template-columns: repeat(auto-fill, minmax(min(320px, 100%), 1fr)); gap: 12px; align-items: start; }
    .profile h3 { margin-top: 0; }
    dl { display: grid; grid-template-columns: auto minmax(0, 1fr); gap: 4px 12px; margin: 4px 0; }
    dt { font-variant-numeric: tabular-nums; color: var(--mat-sys-on-surface-variant); white-space: nowrap; }
    dd { margin: 0; display: flex; flex-wrap: wrap; align-items: baseline; gap: 0 12px; }
    .moves { margin: 4px 0; padding-left: 20px; display: flex; flex-direction: column; gap: 6px; }
    .list { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fill, minmax(min(340px, 100%), 1fr)); gap: 12px 20px; }
    .list li { display: flex; gap: 8px; }
    .dots { display: flex; flex-direction: column; gap: 2px; padding-top: 3px; min-width: 14px; }
    .swatch { display: inline-block; flex: none; width: 14px; height: 14px; border-radius: 50%; border: 1px solid rgba(255, 255, 255, .7); }
    .profile h3 .swatch { vertical-align: -1px; }
    /* Angular entfernt Leerraum zwischen Elementen, der Abstand kommt deshalb von hier */
    .gap { margin-left: 5px; }
    .block { display: block; } .note { color: var(--mat-sys-tertiary); }
    .muted { color: var(--mat-sys-on-surface-variant); } .small { font-size: 12px; }
  `,
})
export class BranchProfileComponent {
  readonly map = input.required<BranchMap>();
  readonly hidden = input.required<ReadonlySet<string>>();
  readonly historic = input(false);

  protected readonly color = branchColor;
  protected readonly label = branchLabel;
  protected readonly persons = personCount;
  protected readonly century = centuryLabel;
  protected readonly name = regionName;
  protected readonly round = Math.round;
  protected readonly regionKm = REGION_KM;
  protected readonly regionsShown = REGIONS_SHOWN;
  protected readonly listShown = LIST_SHOWN;
  protected readonly sharedNames = SHARED_NAMES;
  protected readonly farKm = DETOUR_FAR_KM;
  protected readonly nearKm = DETOUR_NEAR_KM;

  protected readonly allLives = signal(false);
  protected readonly allTrips = signal(false);

  private readonly regions = computed(() => buildRegions([...this.map().persons, ...this.map().junctions]));
  protected readonly profiles = computed(() => branchProfiles(this.map(), this.hidden(), this.regions()));
  protected readonly met = computed(() => meetings(this.map(), this.hidden()));
  protected readonly shared = computed(() => sharedAncestors(this.map(), this.hidden()));
  protected readonly lives = computed(() => lifeDoubts(this.map(), this.hidden()));
  protected readonly trips = computed(() => detours(this.map(), this.hidden()));

  protected founders(key: string): string { return this.map().branches.find(b => b.key === key)?.founders.map(f => f.name).join(', ') ?? ''; }
  protected names(keys: string[]): string { return keys.map(branchLabel).join(' und '); }
  protected rest(regions: RegionCount[]): string {
    const more = regions.slice(REGIONS_SHOWN);
    const people = more.reduce((sum, r) => sum + r.persons.length, 0);
    return `+ ${more.length} ${more.length === 1 ? 'weitere Gegend' : 'weitere Gegenden'} (${people})`;
  }
  protected hasUncertain(key: string): boolean { return !!this.profiles().find(p => p.key === key)?.moves.some(m => !m.documented); }
  protected weddingText(m: Meeting): string {
    const w = m.couple.wedding;
    if (!w) { return 'Heirat nicht erfasst'; }
    return 'Heirat' + (w.dateOriginal ? ': ' + w.dateOriginal : '') + (w.place ? '' : ', Ort nicht erfasst');
  }
  protected source(p: BranchPerson): string { return p.spot ? p.spot.eventLabel + (p.spot.dateOriginal ? ': ' + p.spot.dateOriginal : '') : ''; }
  protected rule(check: LifeCheck): string { return RULES[check.rule]; }
  protected distance(check: LifeCheck): string {
    return check.km != null ? `rund ${check.km} km Luftlinie` : 'Entfernung unbekannt, weil Koordinaten fehlen; laut Ortstext verschiedene Bundesländer';
  }
}
