import { Component, DestroyRef, effect, inject, input, model, output, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { ApiService } from '../core/api.service';
import { DateCheck } from '../core/models';

/**
 * Datumsfeld für historische, ungenaue Angaben ("12.03.1854", "um 1854", "vor 1854", "nach 1854",
 * "zwischen 1850 und 1860"). Prüft live gegen das Backend und zeigt, wie die Angabe verstanden wurde.
 * Der eingegebene Text bleibt immer unverändert erhalten.
 */
@Component({
  selector: 'app-date-input',
  imports: [FormsModule, MatFormFieldModule, MatInputModule, MatIconModule],
  template: `
    <mat-form-field class="full-width" subscriptSizing="dynamic">
      <mat-label>{{ label() }}</mat-label>
      <input matInput [ngModel]="value()" (ngModelChange)="value.set($event)" [placeholder]="placeholder()"
             autocomplete="off" [attr.aria-invalid]="check()?.status === 'INVALID'" [name]="name()">
      <mat-hint [class.bad]="check()?.status === 'INVALID'" [class.info]="check()?.status === 'PHRASE'">
        @switch (check()?.status) {
          @case ('INVALID') { {{ check()?.message }} }
          @case ('PHRASE') { {{ check()?.message }} }
          @case ('OK') { Verstanden als <b>{{ check()?.gedcom }}</b>{{ range() }} }
          @default { z. B. 12.03.1854 · um 1854 · vor 1854 · zwischen 1850 und 1860 }
        }
      </mat-hint>
    </mat-form-field>
  `,
  styles: `
    .bad { color: var(--mat-sys-error); }
    .info { color: var(--mat-sys-tertiary); }
  `,
})
export class DateInputComponent {
  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);

  readonly label = input('Datum');
  readonly name = input('date');
  readonly placeholder = input('');
  readonly value = model<string>('');
  /** true, solange die Eingabe ungültige Werte enthält (z. B. 31.02.1854). */
  readonly invalid = output<boolean>();

  protected readonly check = signal<DateCheck | null>(null);
  private timer: ReturnType<typeof setTimeout> | undefined;
  private seq = 0;

  constructor() {
    effect(() => {
      const text = this.value();
      untracked(() => this.schedule(text ?? ''));
    });
    this.destroyRef.onDestroy(() => { if (this.timer) { clearTimeout(this.timer); } });
  }

  protected range(): string {
    const c = this.check();
    if (!c || !c.earliest && !c.latest) { return ''; }
    const f = (d?: string) => d ? new Date(d + 'T00:00:00').toLocaleDateString('de-DE') : '…';
    return c.earliest === c.latest ? ` (${f(c.earliest)})` : ` (${f(c.earliest)} – ${f(c.latest)})`;
  }

  private schedule(text: string): void {
    if (this.timer) { clearTimeout(this.timer); }
    if (!text.trim()) {
      this.check.set(null);
      this.invalid.emit(false);
      return;
    }
    const mine = ++this.seq;
    this.timer = setTimeout(() => {
      this.api.checkDate(text).subscribe({
        next: c => {
          if (mine === this.seq) {
            this.check.set(c);
            this.invalid.emit(c.status === 'INVALID');
          }
        },
        error: () => { /* Prüfung nicht möglich: Eingabe nicht blockieren */ },
      });
    }, 300);
  }
}
