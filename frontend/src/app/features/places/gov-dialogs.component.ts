import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { ApiService } from '../../core/api.service';
import { GovCandidate, GovMatch, GovSearchResponse, PlaceDto, PlaceType } from '../../core/models';

/**
 * GOV-Abgleich für einen einzelnen Ort: zeigt das passende GOV-Objekt bzw. mehrere Kandidaten (mit heutiger Lage) zur Auswahl.
 * Erst "Übernehmen" ergänzt den Ort um alle GOV-Informationen (historische Namen, Zugehörigkeiten mit Zeiträumen, Typ, Koordinaten);
 * vorhandene Angaben bleiben unverändert.
 */
@Component({
  selector: 'app-gov-match-dialog',
  imports: [FormsModule, MatDialogModule, MatButtonModule, MatIconModule, MatFormFieldModule, MatInputModule, MatProgressBarModule],
  template: `
    <h2 mat-dialog-title>GOV-Abgleich: {{ data.label }}</h2>
    <mat-dialog-content class="content">
      @if (loading()) { <mat-progress-bar mode="indeterminate" /> <p class="muted">Suche im GOV …</p> }
      @if (error()) { <p class="muted"><mat-icon inline>cloud_off</mat-icon> {{ error() }}</p> }
      @if (match(); as m) {
        @if (m.status === 'MATCHED') { <p><mat-icon inline class="ok">check_circle</mat-icon> <b>Passendes Objekt gefunden.</b> {{ m.reason }}</p> }
        @else if (m.status === 'AMBIGUOUS') { <p><mat-icon inline>help</mat-icon> {{ m.reason }}</p> }
        @else { <p><mat-icon inline>search_off</mat-icon> {{ m.reason }}</p> }
        @for (c of m.candidates; track c.govId) {
          <div class="cand">
            <div class="grow">
              <b>{{ c.name }}</b> <span class="muted small">{{ typeLabel(c.typeCode) }}</span>
              <div class="small">{{ c.modernLabel ?? '' }}</div>
              <a class="link small" [href]="'https://gov.genealogy.net/item/show/' + c.govId" target="_blank" rel="noopener noreferrer">{{ c.govId }} im GOV ansehen</a>
            </div>
            <button mat-flat-button (click)="apply(c.govId)" [disabled]="busy()">Übernehmen</button>
          </div>
        }
        @if (m.status !== 'MATCHED') {
          <form class="row search" (ngSubmit)="search()">
            <mat-form-field class="grow" subscriptSizing="dynamic"><mat-label>Anders suchen (Ortsname im GOV)</mat-label>
              <input matInput [(ngModel)]="q" name="q" autocomplete="off"></mat-form-field>
            <button mat-stroked-button type="submit" [disabled]="q.trim().length < 2 || busy()">Suchen</button>
          </form>
          @if (result(); as r) {
            @for (h of r.hits; track h.govId) {
              <div class="cand"><span class="grow"><b>{{ h.name }}</b> <span class="muted small">{{ h.govId }}</span></span>
                <button mat-stroked-button (click)="apply(h.govId)" [disabled]="busy()">Übernehmen</button></div>
            } @empty { <p class="muted">Keine Treffer.</p> }
          }
        }
      }
      <p class="muted small">{{ attribution }}</p>
    </mat-dialog-content>
    <mat-dialog-actions align="end"><button mat-button mat-dialog-close>Schließen</button></mat-dialog-actions>
  `,
  styles: `
    .content { min-width: min(640px, 88vw); } .cand { display: flex; gap: 8px; align-items: center; padding: 8px 0; border-bottom: 1px solid var(--mat-sys-outline-variant); }
    .small { font-size: 12px; } .ok { color: var(--mat-sys-tertiary); } .search { margin-top: 12px; }
  `,
})
export class GovMatchDialogComponent {
  protected readonly data = inject<{ placeId: string; label: string }>(MAT_DIALOG_DATA);
  private readonly ref = inject<MatDialogRef<GovMatchDialogComponent, PlaceDto>>(MatDialogRef);
  private readonly api = inject(ApiService);

  protected readonly match = signal<GovMatch | null>(null);
  protected readonly result = signal<GovSearchResponse | null>(null);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected q = '';
  protected attribution = 'Historische Ortsdaten: GOV – Geschichtliches Ortsverzeichnis, Verein für Computergenealogie e. V. (https://gov.genealogy.net/).';
  private types: PlaceType[] = [];

  constructor() {
    this.api.placeTypes().subscribe(t => this.types = t);
    this.api.govMatchPlace(this.data.placeId).subscribe({
      next: m => { this.match.set(m); this.loading.set(false); },
      error: () => { this.loading.set(false); this.error.set('GOV ist nicht erreichbar oder nicht aktiviert.'); },
    });
  }

  protected typeLabel(code?: string): string { return this.types.find(t => t.code === code)?.label ?? ''; }

  protected search(): void {
    this.busy.set(true);
    this.api.govSearch(this.q.trim()).subscribe({ next: r => { this.result.set(r); this.busy.set(false); }, error: () => this.busy.set(false) });
  }

  protected apply(govId: string): void {
    this.busy.set(true);
    this.api.govApplyPlace(this.data.placeId, govId).subscribe({ next: p => this.ref.close(p), error: () => this.busy.set(false) });
  }
}
