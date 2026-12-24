import { ChangeDetectionStrategy, Component, effect, inject, input, output, signal, untracked } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { GovTakeoverPreview, GovTakeoverResult } from '../../core/models';

/**
 * Hinweis auf „Orte zuordnen“: die GOV-Zuordnungen der bisherigen Anwendung einmalig übernehmen. Ausgelöst wird das nur
 * von Hand; ohne etwas zu übernehmen bleibt der Hinweis unsichtbar.
 */
@Component({
  selector: 'app-gov-takeover',
  imports: [MatButtonModule, MatProgressBarModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (result(); as r) {
      <div class="banner" role="status">
        <span>Übernommen: {{ r.linked }} Orte zugeordnet ({{ r.confirmed }} selbst bestätigt, {{ r.automatic }} automatisch)@if (r.open) {, {{ r.open }} offen}.
          @if (r.conflicts) { {{ r.conflicts }} widersprüchliche bleiben ungeprüft. }</span>
      </div>
    } @else if (preview(); as p) {
      @if (p.available && (p.linked || p.open)) {
        <div class="banner" role="status">
          <span>Aus der bisherigen Anwendung übernehmbar: {{ p.linked }} GOV-Zuordnungen ({{ p.confirmed }} selbst bestätigt,
            {{ p.automatic }} automatisch)@if (p.open) { und {{ p.open }} offene Orte mit Prüfstand}.
            @if (p.conflicts) { {{ p.conflicts }} widersprüchliche werden ausgelassen. }
            Die alte Anwendung wird dabei nur gelesen.</span>
          <button mat-flat-button (click)="takeOver()" [disabled]="busy()">{{ busy() ? 'Wird übernommen …' : 'Übernehmen' }}</button>
        </div>
        @if (busy()) { <mat-progress-bar mode="indeterminate" aria-label="Übernahme läuft" /> }
      } @else if (!p.available && p.hint && nothingLinked()) {
        <div class="banner" role="status"><span>GOV-Zuordnungen übernehmen: {{ p.hint }}</span></div>
      }
    }
  `,
  styles: `
    .banner { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 8px 12px; margin: 8px 0; border-radius: 8px;
      background: var(--mat-sys-secondary-container); }
    .banner span { flex: 1; min-width: 240px; }
  `,
})
export class GovTakeoverComponent {
  private readonly api = inject(ApiService);

  readonly treeId = input.required<string>();
  /** noch nichts zugeordnet: nur dann lohnt der Hinweis, warum eine Übernahme gerade nicht geht */
  readonly nothingLinked = input(false);
  readonly done = output<void>();

  protected readonly preview = signal<GovTakeoverPreview | null>(null);
  protected readonly result = signal<GovTakeoverResult | null>(null);
  protected readonly busy = signal(false);

  constructor() {
    effect(() => {
      const tree = this.treeId();
      untracked(() => { void this.load(tree); });
    });
  }

  private async load(tree: string): Promise<void> {
    this.preview.set(null);
    this.result.set(null);
    try {
      const preview = await firstValueFrom(this.api.govTakeoverPreview(tree));
      if (tree === this.treeId()) { this.preview.set(preview); }
    } catch {
      // ohne Vorschau kein Hinweis
    }
  }

  protected async takeOver(): Promise<void> {
    this.busy.set(true);
    try {
      this.result.set(await firstValueFrom(this.api.govTakeover(this.treeId())));
      this.done.emit();
    } catch {
      // die Fehlermeldung zeigt der HTTP-Interceptor
    } finally {
      this.busy.set(false);
    }
  }
}
