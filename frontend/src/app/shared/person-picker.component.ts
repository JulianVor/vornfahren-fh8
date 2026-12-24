import { ChangeDetectionStrategy, Component, effect, inject, input, output, signal, untracked } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatAutocompleteModule } from '@angular/material/autocomplete';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { catchError, debounceTime, distinctUntilChanged, of, switchMap } from 'rxjs';
import { ApiService } from '../core/api.service';
import { PersonSummary } from '../core/models';
import { lifespan } from '../core/util';

export interface PickedPerson { id: string; name: string; }

/** Personenauswahl mit Suche über alle Namensvarianten. */
@Component({
  selector: 'app-person-picker',
  imports: [ReactiveFormsModule, MatAutocompleteModule, MatFormFieldModule, MatIconModule, MatInputModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <mat-form-field class="full" subscriptSizing="dynamic">
      <mat-label>{{ label() }}</mat-label><mat-icon matPrefix>person_search</mat-icon>
      <input matInput [formControl]="text" [matAutocomplete]="auto" autocomplete="off" placeholder="Name eingeben">
      <mat-autocomplete #auto="matAutocomplete" [displayWith]="display" (optionSelected)="choose($event.option.value)">
        @for (p of hits(); track p.id) { <mat-option [value]="p">{{ p.displayName }} <span class="muted">{{ years(p) }}</span></mat-option> }
      </mat-autocomplete>
    </mat-form-field>
  `,
  styles: `:host { display: block; min-width: 0; } .full { width: 100%; } .muted { color: var(--mat-sys-on-surface-variant); font-size: 12px; }`,
})
export class PersonPickerComponent {
  readonly treeId = input.required<string>();
  readonly label = input('Person');
  readonly limit = input(10);
  /** angezeigte Auswahl; null leert das Feld */
  readonly value = input<PickedPerson | null>(null);
  readonly picked = output<PickedPerson>();

  protected readonly text = new FormControl<string | PersonSummary>('', { nonNullable: true });
  protected readonly hits = signal<PersonSummary[]>([]);
  private readonly api = inject(ApiService);

  constructor() {
    effect(() => {
      const v = this.value();
      untracked(() => this.text.setValue(v?.name ?? '', { emitEvent: false }));
    });
    effect(onCleanup => {
      const treeId = this.treeId(), size = this.limit();
      this.hits.set([]);
      untracked(() => this.text.setValue(this.value()?.name ?? '', { emitEvent: false }));
      const search = this.text.valueChanges.pipe(
        debounceTime(250), distinctUntilChanged(),
        switchMap(v => typeof v === 'string' && v.trim().length >= 2
          ? this.api.searchPersons({ treeId, q: v.trim(), size }).pipe(catchError(() => of(null))) : of(null)),
      ).subscribe(page => this.hits.set(page?.content ?? []));
      onCleanup(() => search.unsubscribe());
    });
  }

  protected readonly display = (v: string | PersonSummary | null): string => (typeof v === 'string' ? v : v?.displayName ?? '');
  protected years(p: PersonSummary): string { return lifespan(p); }
  protected choose(p: PersonSummary): void { this.picked.emit({ id: p.id, name: p.displayName }); }
}
