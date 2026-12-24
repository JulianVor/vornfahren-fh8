import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { ApiService } from '../../core/api.service';
import { LifeJourney } from '../../core/models';
import { StateService } from '../../core/state.service';
import { GenealogyMapComponent } from '../../shared/genealogy-map.component';
import { LifeStationListComponent } from './life-station-list.component';
import { buildJourneyLine, buildStationMarkers } from './map-utils';

/**
 * Lebensstationen einer Person: Karte mit nummerierten Markern und synchronisierter, chronologischer Ereignisliste.
 * Die Verbindungslinien zeigen nur die Reihenfolge bekannter Stationen - keine belegte Reiseroute.
 */
@Component({
  selector: 'app-life-journey',
  imports: [MatCardModule, MatButtonModule, MatIconModule, MatButtonToggleModule, MatSlideToggleModule, GenealogyMapComponent, LifeStationListComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <mat-card>
      <mat-card-header>
        <mat-card-title>Lebensstationen</mat-card-title>
        <div class="grow"></div>
        <mat-button-toggle-group [value]="state.displayMode()" (change)="state.setDisplayMode($event.value)" aria-label="Ortsanzeige" hideSingleSelectionIndicator>
          <mat-button-toggle value="historic">Historisch</mat-button-toggle>
          <mat-button-toggle value="modern">Heute</mat-button-toggle>
        </mat-button-toggle-group>
      </mat-card-header>
      <mat-card-content>
        @if (loading()) {
          <div class="empty">Lade Lebensstationen …</div>
        } @else if (error()) {
          <div class="empty error" role="alert">
            Die Lebensstationen konnten nicht geladen werden.
            <button mat-button (click)="load()"><mat-icon>refresh</mat-icon> Erneut versuchen</button>
          </div>
        } @else if (journey(); as j) {
          @if (j.stations.length === 0) {
            <div class="empty">Für diese Person gibt es keine Ereignisse mit Ortsangabe.</div>
          } @else {
            <div class="layout">
              <div class="mapcol">
                @if (j.withCoordinates > 0) {
                  <app-genealogy-map [markers]="markers()" [lines]="showLine() ? line() : []" [selectedId]="selectedPlaceId()" [fitKey]="j.personId + ':' + j.stations.length"
                                     height="420px" ariaLabel="Lebensstationen von {{ j.personName }}"
                                     (markerSelected)="onMarker($event)" (popupAction)="onPopupAction($event)" />
                  <div class="mapbar">
                    <mat-slide-toggle [checked]="showLine()" (change)="showLine.set($event.checked)">Reihenfolge als Linie</mat-slide-toggle>
                    <span class="muted small">Die Linie zeigt nur die zeitliche Reihenfolge bekannter Stationen – keine belegte Reiseroute.</span>
                  </div>
                } @else {
                  <div class="empty">Keine der Stationen hat Koordinaten, daher gibt es keine Karte. Koordinaten lassen sich auf der Ortsseite ergänzen
                    oder über den GOV-Abgleich übernehmen.</div>
                }
              </div>
              <app-life-station-list [stations]="j.stations" [mode]="state.displayMode()" [selected]="selected()" [selectedPlaceId]="selectedPlaceId()"
                                     (select)="onSelectStation($event)" />
            </div>
            @if (j.withoutCoordinates > 0 || j.withoutPlace > 0) {
              <p class="muted small note">
                @if (j.withoutCoordinates > 0) { {{ j.withoutCoordinates }} {{ j.withoutCoordinates === 1 ? 'Ereignis hat' : 'Ereignisse haben' }} einen Ort ohne Koordinaten (kein Marker). }
                @if (j.withoutPlace > 0) { {{ j.withoutPlace }} {{ j.withoutPlace === 1 ? 'Ereignis hat' : 'Ereignisse haben' }} keine Ortsangabe. }
              </p>
            }
          }
        }
      </mat-card-content>
    </mat-card>
  `,
  styles: `
    mat-card-header { align-items: center; gap: 12px; }
    .layout { display: grid; grid-template-columns: minmax(0, 1.5fr) minmax(280px, 1fr); gap: 16px; align-items: start; }
    @media (max-width: 960px) { .layout { grid-template-columns: 1fr; } }
    .mapbar { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 16px; margin-top: 8px; }
    .empty { padding: 20px; text-align: center; color: var(--mat-sys-on-surface-variant); }
    .empty.error { color: var(--mat-sys-error); }
    .small { font-size: 12px; } .muted { color: var(--mat-sys-on-surface-variant); } .note { margin: 8px 0 0; }
  `,
})
export class LifeJourneyComponent {
  readonly personId = input.required<string>();

  protected readonly state = inject(StateService);
  private readonly api = inject(ApiService);

  protected readonly journey = signal<LifeJourney | null>(null);
  protected readonly loading = signal(false);
  protected readonly error = signal(false);
  protected readonly selected = signal<number | null>(null);
  protected readonly showLine = signal(true);

  protected readonly markers = computed(() => buildStationMarkers(this.journey()?.stations ?? [], this.state.displayMode()));
  protected readonly line = computed(() => buildJourneyLine(this.journey()?.stations ?? []));
  protected readonly selectedPlaceId = computed(() => {
    const n = this.selected();
    return this.journey()?.stations.find(s => s.number === n)?.place?.placeId ?? null;
  });

  constructor() {
    effect(() => { this.personId(); untracked(() => this.load()); });
  }

  protected load(): void {
    this.loading.set(true);
    this.error.set(false);
    this.selected.set(null);
    this.api.lifeJourney(this.personId()).subscribe({
      next: j => { this.journey.set(j); this.loading.set(false); },
      error: () => { this.journey.set(null); this.error.set(true); this.loading.set(false); },
    });
  }

  /** Auswahl in der Liste: Marker hervorheben und Karte auf den Ort zentrieren. */
  protected onSelectStation(n: number): void {
    this.selected.set(n);
  }

  /** Klick auf einen Marker: erste Station an diesem Ort auswählen (bleibt, wenn bereits dort ausgewählt). */
  protected onMarker(placeId: string): void {
    const stations = this.journey()?.stations.filter(s => s.place?.placeId === placeId) ?? [];
    if (stations.length && !stations.some(s => s.number === this.selected())) {
      this.selected.set(stations[0].number);
    }
  }

  protected onPopupAction(action: string): void {
    if (action.startsWith('station:')) { this.selected.set(Number(action.slice(8))); }
  }
}
