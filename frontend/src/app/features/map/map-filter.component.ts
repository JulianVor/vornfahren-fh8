import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, output } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatChipsModule } from '@angular/material/chips';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { debounceTime } from 'rxjs';
import { PersonPickerComponent } from '../../shared/person-picker.component';
import { MapScope } from '../../core/models';
import { DEFAULT_FILTER, EVENT_GROUPS, MapFilterState } from './map-utils';

const PERIODS: { label: string; from: number; to: number }[] = [
  { label: 'bis 1800', from: 0, to: 1800 }, { label: '1800–1850', from: 1800, to: 1850 }, { label: '1850–1900', from: 1850, to: 1900 },
  { label: '1900–1950', from: 1900, to: 1950 }, { label: 'ab 1950', from: 1950, to: 9999 },
];

/** Filter der Familienlandkarte: Personenbezug, Ereignisarten und Zeitraum (kombinierbar). */
@Component({
  selector: 'app-map-filter',
  imports: [ReactiveFormsModule, MatButtonModule, MatChipsModule, MatFormFieldModule, MatIconModule, MatInputModule, PersonPickerComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="filter" aria-label="Filter der Familienlandkarte">
      <div class="block">
        <h4>Personenbezug</h4>
        <mat-chip-listbox aria-label="Personenbezug" [value]="value().scope" (change)="setScope($event.value || 'ALL')">
          <mat-chip-option value="ALL">Gesamter Stammbaum</mat-chip-option>
          <mat-chip-option value="ANCESTORS">Vorfahren</mat-chip-option>
          <mat-chip-option value="DESCENDANTS">Nachkommen</mat-chip-option>
          <mat-chip-option value="PERSON">Einzelne Person</mat-chip-option>
        </mat-chip-listbox>
        @if (value().scope !== 'ALL') {
          <app-person-picker class="person" label="Person wählen" [treeId]="treeId()" [limit]="8" [value]="selectedPerson()"
              (picked)="choosePerson($event.id, $event.name)" />
          @if (!value().personId) { <span class="muted small">Bitte eine Person auswählen.</span> }
        }
      </div>

      <div class="block">
        <h4>Ereignisse</h4>
        <mat-chip-listbox multiple aria-label="Ereignisarten" [value]="value().groups" (change)="setGroups($event.value)">
          @for (g of groups; track g.key) { <mat-chip-option [value]="g.key"><mat-icon matChipAvatar>{{ g.icon }}</mat-icon>{{ g.label }}</mat-chip-option> }
        </mat-chip-listbox>
        <span class="muted small">{{ value().groups.length ? '' : 'Keine Auswahl = alle Ereignisse' }}</span>
      </div>

      <div class="block">
        <h4>Zeitraum</h4>
        <div class="years">
          <mat-form-field subscriptSizing="dynamic"><mat-label>Jahr von</mat-label><input matInput type="number" min="0" max="3000" [formControl]="from"></mat-form-field>
          <mat-form-field subscriptSizing="dynamic"><mat-label>Jahr bis</mat-label><input matInput type="number" min="0" max="3000" [formControl]="to"></mat-form-field>
          <button mat-button type="button" (click)="clearPeriod()" [disabled]="value().fromYear == null && value().toYear == null">Gesamter Zeitraum</button>
        </div>
        <mat-chip-listbox aria-label="Zeiträume" [value]="activePeriod()">
          @for (p of periods; track p.label) { <mat-chip-option [value]="p.label" (click)="applyPeriod(p)">{{ p.label }}</mat-chip-option> }
        </mat-chip-listbox>
        <span class="muted small">Mit Zeitraum werden Ereignisse ohne Datum ausgeblendet.</span>
      </div>
    </section>
  `,
  styles: `
    .filter { display: grid; grid-template-columns: repeat(auto-fit, minmax(260px, 1fr)); gap: 16px 24px; }
    h4 { margin: 0 0 8px; font: var(--mat-sys-title-small); }
    .block { display: flex; flex-direction: column; gap: 8px; align-items: flex-start; min-width: 0; }
    .years { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; } .years mat-form-field { width: 110px; }
    .person { width: min(340px, 100%); }
    .muted { color: var(--mat-sys-on-surface-variant); } .small { font-size: 12px; }
  `,
})
export class MapFilterComponent {
  readonly value = input<MapFilterState>(DEFAULT_FILTER);
  readonly treeId = input.required<string>();
  readonly changed = output<MapFilterState>();

  protected readonly groups = EVENT_GROUPS;
  protected readonly periods = PERIODS;
  protected readonly from = new FormControl<number | null>(null);
  protected readonly to = new FormControl<number | null>(null);
  protected readonly selectedPerson = computed(() => {
    const { personId, personName } = this.value();
    return personId ? { id: personId, name: personName ?? '' } : null;
  }, { equal: (a, b) => a?.id === b?.id && a?.name === b?.name });

  constructor() {
    const ref = inject(DestroyRef);
    this.from.valueChanges.pipe(debounceTime(400), takeUntilDestroyed(ref)).subscribe(v => this.emit({ fromYear: this.num(v) }));
    this.to.valueChanges.pipe(debounceTime(400), takeUntilDestroyed(ref)).subscribe(v => this.emit({ toYear: this.num(v) }));
  }


  private num(v: number | null): number | null { return v == null || Number.isNaN(Number(v)) ? null : Math.trunc(Number(v)); }
  private emit(patch: Partial<MapFilterState>): void { this.changed.emit({ ...this.value(), ...patch }); }

  protected setScope(scope: MapScope): void {
    this.emit({ scope, ...(scope === 'ALL' ? { personId: undefined, personName: undefined } : {}) });
  }
  protected choosePerson(personId: string, personName: string): void { this.emit({ personId, personName }); }
  protected setGroups(groups: string[]): void { this.emit({ groups }); }

  protected readonly activePeriod = (): string | null => {
    const v = this.value();
    return PERIODS.find(p => (p.from === 0 ? v.fromYear == null || v.fromYear === 0 : v.fromYear === p.from) && v.toYear === p.to)?.label ?? null;
  };

  protected applyPeriod(p: { from: number; to: number }): void {
    const fromYear = p.from === 0 ? null : p.from;
    const toYear = p.to === 9999 ? null : p.to;
    this.from.setValue(fromYear, { emitEvent: false });
    this.to.setValue(toYear, { emitEvent: false });
    this.emit({ fromYear, toYear });
  }

  protected clearPeriod(): void {
    this.from.setValue(null, { emitEvent: false });
    this.to.setValue(null, { emitEvent: false });
    this.emit({ fromYear: null, toYear: null });
  }
}
