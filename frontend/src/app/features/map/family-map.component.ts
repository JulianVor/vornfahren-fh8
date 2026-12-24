import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, linkedSignal, signal, untracked } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { Subscription } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { MapEvents } from '../../core/models';
import { StateService } from '../../core/state.service';
import { GenealogyMapComponent, MapView } from '../../shared/genealogy-map.component';
import { PlaceModeComponent } from '../../shared/place-mode.component';
import { MapFilterComponent } from './map-filter.component';
import { DEFAULT_FILTER, MapFilterState, bboxText, buildPlaceMarkers, filterToQuery, isFilterComplete } from './map-utils';

/**
 * Familienlandkarte: alle Ereignisse des Stammbaums mit Koordinaten, gruppiert je Ort (Marker-Clustering). Filter und
 * Kartenausschnitt wirken serverseitig; die Karte aktualisiert sich ohne Neuladen der Anwendung.
 */
@Component({
  selector: 'app-family-map',
  imports: [MatCardModule, MatButtonModule, MatIconModule, MatSlideToggleModule, GenealogyMapComponent, MapFilterComponent, PlaceModeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page">
      <div class="page-header"><h1>Familienlandkarte</h1></div>
      <p class="muted">Orte mit Koordinaten und den dort erfassten Ereignissen. Die Karte lädt nur den sichtbaren Ausschnitt; Ereignisse an Orten
        ohne Koordinaten erscheinen nicht auf der Karte.</p>

      @if (treeId(); as tid) {
        <mat-card class="filters">
          <mat-card-content><app-map-filter [treeId]="tid" [value]="filter()" (changed)="onFilter($event)" /></mat-card-content>
        </mat-card>

        <app-place-mode />
        <div class="status" role="status" aria-live="polite">
          @if (loading()) { <span>Lade …</span> }
          @else if (error()) { <span class="error" role="alert">Die Karte konnte nicht geladen werden.</span> <button mat-button (click)="reload()"><mat-icon>refresh</mat-icon> Erneut versuchen</button> }
          @else if (!complete()) { <span>Bitte eine Person auswählen.</span> }
          @else if (data(); as d) {
            <span>{{ d.eventCount }} {{ d.eventCount === 1 ? 'Ereignis' : 'Ereignisse' }} an {{ d.places.length }} {{ d.places.length === 1 ? 'Ort' : 'Orten' }}
              · {{ d.personCount }} {{ d.personCount === 1 ? 'Person' : 'Personen' }}</span>
            @if (d.withoutCoordinates > 0) { <span class="muted"> · {{ d.withoutCoordinates }} Ereignisse an Orten ohne Koordinaten (nicht dargestellt)</span> }
            @if (d.truncated) { <span class="warn"> · Sehr viele Ereignisse: bitte Filter einschränken oder hineinzoomen.</span> }
          }
          <span class="grow"></span>
          <mat-slide-toggle [checked]="clustered()" (change)="clustered.set($event.checked)">Orte zusammenfassen</mat-slide-toggle>
        </div>

        <app-genealogy-map [markers]="markers()" [cluster]="clustered()" [fitKey]="fitKey()" height="min(640px, 70vh)" ariaLabel="Familienlandkarte"
                           (viewChanged)="onView($event)" />
        @if (data() && complete() && !loading() && !error() && data()!.places.length === 0) {
          <div class="empty">Keine Ereignisse mit Koordinaten für diese Auswahl.</div>
        }
      } @else {
        <div class="empty">Bitte zuerst synchronisieren oder einen Stammbaum auswählen.</div>
      }
    </div>
  `,
  styles: `
    .filters { margin-bottom: 12px; }
    .status { display: flex; flex-wrap: wrap; align-items: center; gap: 4px 8px; margin: 8px 0; min-height: 40px; }
    .empty { padding: 16px; text-align: center; color: var(--mat-sys-on-surface-variant); }
    .muted { color: var(--mat-sys-on-surface-variant); } .error { color: var(--mat-sys-error); } .warn { color: var(--mat-sys-tertiary); }
  `,
})
export class FamilyMapComponent {
  private readonly api = inject(ApiService);
  private readonly state = inject(StateService);
  private readonly route = inject(ActivatedRoute);

  protected readonly treeId = this.state.currentTreeId;
  protected readonly filter = linkedSignal<string | null, MapFilterState>({
    source: this.treeId,
    computation: (_, previous) => previous?.source
      ? { ...previous.value, scope: 'ALL', personId: undefined, personName: undefined }
      : this.initialFilter(),
  });
  protected readonly data = linkedSignal<string | null, MapEvents | null>({ source: this.treeId, computation: () => null });
  protected readonly loading = signal(false);
  protected readonly error = signal(false);
  protected readonly clustered = signal(true);
  protected readonly fitKey = signal(0);
  protected readonly complete = computed(() => isFilterComplete(this.filter()));
  protected readonly markers = computed(() => buildPlaceMarkers(this.data()?.places ?? [], this.state.displayMode()));

  private request: Subscription | undefined;
  private view: MapView | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.request?.unsubscribe());
    // Stammbaum- oder Filterwechsel: alles neu laden und die Karte neu ausrichten
    effect(() => {
      this.treeId(); this.filter();
      untracked(() => { this.view = null; this.fetch(true); });
    });
  }

  private initialFilter(): MapFilterState {
    const person = this.route.snapshot.queryParamMap.get('person');
    return person ? { ...DEFAULT_FILTER, scope: 'PERSON', personId: person } : DEFAULT_FILTER;
  }

  protected onFilter(f: MapFilterState): void { this.filter.set(f); }

  /** Nutzer verschiebt/zoomt die Karte: nur den sichtbaren Ausschnitt nachladen, ohne neu auszurichten. */
  protected onView(v: MapView): void {
    this.view = v;
    this.fetch(false);
  }

  protected reload(): void { this.fetch(false); }

  private fetch(refit: boolean): void {
    const tid = this.treeId();
    this.request?.unsubscribe();
    if (!tid || !this.complete()) {
      this.data.set(null);
      this.loading.set(false);
      this.error.set(false);
      return;
    }
    this.loading.set(true);
    this.error.set(false);
    this.request = this.api.mapEvents(tid, filterToQuery(this.filter(), this.view ? bboxText(this.view) : undefined)).subscribe({
      next: d => { this.data.set(d); this.loading.set(false); if (refit) { this.fitKey.update(n => n + 1); } },
      error: () => { this.loading.set(false); this.error.set(true); },
    });
  }
}
