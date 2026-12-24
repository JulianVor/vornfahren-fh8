import { ChangeDetectionStrategy, Component, computed, input, linkedSignal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { BranchMap, BranchPerson } from '../../core/models';
import { REGION_KM, buildRegions, centuryLabel, regionName, timeBand } from './branch-profile';
import { SHARED_COLOR, branchColor, branchLabel, personCount } from './branch-utils';

const REGIONS_SHOWN = 3;

/** Zeitband ohne Karte: je Zweig eine Zeile, je Jahrhundert ein Feld mit den häufigsten Gegenden. */
@Component({
  selector: 'app-branch-timeband',
  imports: [RouterLink, MatButtonModule, MatCardModule, MatIconModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <p class="muted small">Je Zeile ein Zweig, je Spalte ein Jahrhundert. Jedes Feld nennt die häufigsten Gegenden (Orte bis {{ regionKm }} km,
      „um …“) mit der Zahl der Personen; der Balken zeigt, wie viele es insgesamt sind. Gezählt wird je Person ein Ort, im Jahrhundert der
      Geburt (ersatzweise des gezeigten Ereignisses). Ein leeres Feld heißt: nichts Verortbares erfasst. Ein Klick listet die Personen.</p>

    @if (!band().centuries.length) {
      <p class="muted">Es gibt keine verortbaren Personen mit Jahresangabe.</p>
    } @else {
      <div class="scroll" role="region" aria-label="Zeitband" tabindex="0">
        <table>
          <thead>
            <tr><th scope="col" class="name">Zweig</th>
              @for (c of band().centuries; track c) { <th scope="col">{{ century(c) }}</th> }</tr>
          </thead>
          <tbody>
            @for (row of band().rows; track row.key ?? 'shared') {
              <tr [class.together]="!row.key">
                <th scope="row" class="name">
                  <span class="title"><i class="swatch" [style.background]="color(row.key)"></i>{{ rowLabel(row.key) }}</span>
                  <span class="muted small block">{{ founders(row.key) }}</span>
                  @if (row.withoutYear) { <span class="muted small block">{{ row.withoutYear }} ohne Jahr fehlen</span> }
                </th>
                @for (c of band().centuries; track c) {
                  <td>
                    @if (row.cells.get(c); as cell) {
                      <button type="button" class="cell" [class.on]="open()?.row === (row.key ?? '') && open()?.century === c"
                              [attr.aria-label]="rowLabel(row.key) + ', ' + century(c) + ': ' + persons(cell.total)" (click)="toggle(row.key, c)">
                        <span class="bar"><i [style.width.%]="share(cell.total)" [style.background]="color(row.key)"></i></span>
                        @for (r of cell.regions.slice(0, shown); track r.region.anchor) {
                          <span class="region"><span>{{ name(r.region) }}</span><b>{{ r.persons.length }}</b></span>
                        }
                        @if (cell.regions.length > shown) { <span class="muted small">+ {{ cell.regions.length - shown }} weitere</span> }
                      </button>
                    }
                  </td>
                }
              </tr>
            }
          </tbody>
        </table>
      </div>
    }

    @if (detail(); as d) {
      <mat-card class="detail">
        <mat-card-content>
          <div class="head">
            <h2>{{ rowLabel(d.row) }}, {{ century(d.cell.century) }}: {{ persons(d.cell.total) }}</h2>
            <button mat-icon-button (click)="open.set(null)" aria-label="Liste schließen"><mat-icon>close</mat-icon></button>
          </div>
          @for (r of d.cell.regions; track r.region.anchor) {
            <h3>{{ name(r.region) }} <span class="muted small">{{ persons(r.persons.length) }}</span></h3>
            <ul>
              @for (p of r.persons; track p.id) {
                <li><a class="link" [routerLink]="['/personen', p.id]">{{ p.name }}</a> <span class="muted small years">{{ years(p) }}</span>
                  <span class="small block">@if (p.relation) {<b class="relation">{{ p.relation }}</b> · }{{ p.spot!.name }} · {{ source(p) }}</span>
                  @if (p.passedOver; as missed) { <span class="small block note">Ersatzort: Für „{{ missed.eventLabel }}“ ist „{{ missed.name }}“ erfasst, ohne Koordinaten.</span> }</li>
              }
            </ul>
          }
        </mat-card-content>
      </mat-card>
    }
  `,
  styles: `
    :host { display: block; }
    .scroll { overflow-x: auto; max-width: 100%; border: 1px solid var(--mat-sys-outline-variant); border-radius: 12px; }
    table { border-collapse: separate; border-spacing: 0; min-width: 100%; }
    th, td { padding: 6px 8px; text-align: left; vertical-align: top; border-bottom: 1px solid var(--mat-sys-outline-variant); }
    tbody tr:last-child > * { border-bottom: 0; }
    thead th { font: var(--mat-sys-title-small); white-space: nowrap; font-variant-numeric: tabular-nums; }
    td { min-width: 150px; border-left: 1px solid var(--mat-sys-outline-variant); }
    /* die Zweignamen bleiben beim seitlichen Blättern stehen */
    .name { position: sticky; left: 0; z-index: 1; min-width: 130px; max-width: 190px; background: var(--mat-sys-surface); }
    .together > * { border-top: 2px solid var(--mat-sys-outline); }
    /* auf dem Handy darf die feste Spalte nicht den halben Platz belegen */
    @media (max-width: 599px) {
      .name { min-width: 92px; max-width: 112px; overflow-wrap: anywhere; }
      .name .block { display: none; }
      .title { font-size: 13px; }   /* sonst bricht „Gemeinsam“ mitten im Wort um */
      td { min-width: 136px; }
    }
    .title { display: flex; align-items: center; gap: 6px; }
    .cell { display: flex; flex-direction: column; gap: 2px; width: 100%; padding: 4px; text-align: left; background: transparent; color: inherit; font: inherit; font-size: 13px; border: 1px solid transparent; border-radius: 8px; cursor: pointer; }
    .cell:hover { background: var(--mat-sys-surface-container-high); }
    .cell.on { border-color: var(--mat-sys-primary); }
    .bar { display: block; height: 6px; margin-bottom: 3px; border-radius: 3px; background: var(--mat-sys-surface-container-high); }
    .bar i { display: block; height: 100%; min-width: 4px; border-radius: 3px; }
    .region { display: flex; justify-content: space-between; align-items: baseline; gap: 8px; }
    .swatch { display: inline-block; flex: none; width: 14px; height: 14px; border-radius: 50%; border: 1px solid rgba(255, 255, 255, .7); }
    .detail { margin-top: 12px; }
    .head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
    h2 { margin: 0; font: var(--mat-sys-title-medium); }
    h3 { margin: 10px 0 4px; font: var(--mat-sys-title-small); }
    ul { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fill, minmax(min(260px, 100%), 1fr)); gap: 8px 16px; }
    /* Angular entfernt Leerraum zwischen Elementen, der Abstand kommt deshalb von hier */
    .years { margin-left: 5px; }
    .block { display: block; } .note { color: var(--mat-sys-tertiary); }
    .muted { color: var(--mat-sys-on-surface-variant); } .small { font-size: 12px; font-weight: 400; }
  `,
})
export class BranchTimebandComponent {
  readonly map = input.required<BranchMap>();
  readonly hidden = input.required<ReadonlySet<string>>();

  protected readonly persons = personCount;
  protected readonly century = centuryLabel;
  protected readonly name = regionName;
  protected readonly regionKm = REGION_KM;
  protected readonly shown = REGIONS_SHOWN;

  private readonly regions = computed(() => buildRegions([...this.map().persons, ...this.map().junctions]));
  protected readonly band = computed(() => timeBand(this.map(), this.hidden(), this.regions()));
  /** das aufgeklappte Feld; row '' = gemeinsame Zeile. Bei neuen Daten wieder zu. */
  protected readonly open = linkedSignal<BranchMap, { row: string; century: number } | null>({ source: this.map, computation: () => null });
  protected readonly detail = computed(() => {
    const at = this.open();
    if (!at) { return null; }
    const row = this.band().rows.find(r => (r.key ?? '') === at.row);
    const cell = row?.cells.get(at.century);
    return row && cell ? { row: row.key, cell } : null;
  });

  protected toggle(key: string | null, century: number): void {
    const at = this.open();
    this.open.set(at && at.row === (key ?? '') && at.century === century ? null : { row: key ?? '', century });
  }

  protected color(key: string | null): string { return key ? branchColor(key) : SHARED_COLOR; }
  protected rowLabel(key: string | null): string { return key ? branchLabel(key) : 'Gemeinsam'; }
  protected founders(key: string | null): string {
    return key ? this.map().branches.find(b => b.key === key)?.founders.map(f => f.name).join(', ') ?? ''
      : 'Eltern zwischen Zweigbeginn und Ausgangsperson';
  }
  protected share(total: number): number { return (100 * total) / this.band().max; }
  protected years(p: BranchPerson): string { return p.birthYear == null && p.deathYear == null ? '' : `(${p.birthYear ?? '?'}–${p.deathYear ?? '?'})`; }
  protected source(p: BranchPerson): string { return p.spot ? p.spot.eventLabel + (p.spot.dateOriginal ? ': ' + p.spot.dateOriginal : '') : ''; }
}
