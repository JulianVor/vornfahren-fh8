import { ChangeDetectionStrategy, Component, ElementRef, effect, inject, input, output } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatTooltipModule } from '@angular/material/tooltip';
import { DisplayMode, Station } from '../../core/models';
import { EVENT_ICON, stationDateText, stationPlaceText } from './map-utils';

/** Chronologische Liste der Lebensstationen; Auswahl wird mit der Karte synchronisiert. */
@Component({
  selector: 'app-life-station-list',
  imports: [MatIconModule, MatTooltipModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ol class="stations" aria-label="Lebensstationen in zeitlicher Reihenfolge">
      @for (s of stations(); track s.eventId) {
        <li>
          <button type="button" class="station" [class.selected]="s.number === selected()" [class.at-place]="isAtSelectedPlace(s)"
                  [attr.data-number]="s.number" [attr.aria-current]="s.number === selected() ? 'true' : null" (click)="select.emit(s.number)">
            <span class="num" [class.nocoord]="!s.hasCoordinates">{{ s.number }}</span>
            <mat-icon class="ico">{{ icon(s) }}</mat-icon>
            <span class="text">
              <span class="head">
                <span class="date">{{ date(s) }}</span> – <b>{{ s.label }}</b>
                @if (s.withPartner) { <span class="muted"> mit {{ s.withPartner }}</span> }
              </span>
              <span class="place">{{ place(s) || 'ohne Ortsangabe' }}</span>
              @if (mode() === 'historic' && s.place && !s.place.historicalLabel) {
                <span class="muted small">{{ s.dateKnown ? 'historische Zuordnung nicht belegt' : 'Datum unbekannt – keine historische Zuordnung' }}</span>
              }
            </span>
            <span class="flags">
              @if (!s.hasCoordinates) { <mat-icon class="warn" matTooltip="Keine Koordinaten – kein Marker auf der Karte" aria-label="Keine Koordinaten">location_off</mat-icon> }
              @if (s.dateApproximate) { <mat-icon matTooltip="Ungefähres Datum" aria-label="Ungefähres Datum">schedule</mat-icon> }
              @if (s.conflict) { <mat-icon class="warn" [matTooltip]="s.conflict" aria-label="Widersprüchliche Angaben">warning</mat-icon> }
            </span>
          </button>
        </li>
      } @empty {
        <li class="empty">Keine Lebensstationen.</li>
      }
    </ol>
  `,
  styles: `
    .stations { list-style: none; margin: 0; padding: 0; max-height: 440px; overflow: auto; }
    .station { display: grid; grid-template-columns: 28px 24px 1fr auto; gap: 8px; align-items: start; width: 100%; text-align: left; cursor: pointer;
      padding: 8px 10px; border: 0; border-bottom: 1px solid var(--mat-sys-outline-variant); background: transparent; color: inherit; font: inherit; }
    .station:hover { background: var(--mat-sys-surface-container-high); }
    .station.at-place { background: var(--mat-sys-secondary-container); }
    .station.selected { background: var(--mat-sys-primary-container); outline: 2px solid var(--mat-sys-primary); outline-offset: -2px; }
    .num { display: inline-flex; width: 24px; height: 24px; border-radius: 50%; align-items: center; justify-content: center; font-size: 12px; font-weight: 600;
      background: var(--mat-sys-primary); color: var(--mat-sys-on-primary); }
    .num.nocoord { background: var(--mat-sys-outline); }
    .ico { font-size: 20px; width: 20px; height: 20px; color: var(--mat-sys-on-surface-variant); }
    .text { display: flex; flex-direction: column; min-width: 0; }
    .date { color: var(--mat-sys-on-surface-variant); }
    .place { overflow-wrap: anywhere; }
    .flags { display: flex; gap: 2px; } .flags mat-icon { font-size: 18px; width: 18px; height: 18px; color: var(--mat-sys-on-surface-variant); }
    .flags .warn { color: var(--mat-sys-error); }
    .small { font-size: 12px; } .muted { color: var(--mat-sys-on-surface-variant); }
    .empty { padding: 16px; text-align: center; color: var(--mat-sys-on-surface-variant); }
  `,
})
export class LifeStationListComponent {
  readonly stations = input.required<Station[]>();
  readonly mode = input<DisplayMode>('historic');
  readonly selected = input<number | null>(null);
  readonly selectedPlaceId = input<string | null>(null);
  readonly select = output<number>();

  private readonly el = inject(ElementRef<HTMLElement>);

  constructor() {
    // ausgewählten Eintrag sichtbar halten (Auswahl über die Karte)
    effect(() => {
      const n = this.selected();
      if (n == null) { return; }
      const btn = (this.el.nativeElement as HTMLElement).querySelector<HTMLElement>(`[data-number="${n}"]`);
      btn?.scrollIntoView?.({ block: 'nearest' });
    });
  }

  protected icon(s: Station): string { return EVENT_ICON[s.eventType] ?? 'event'; }
  protected date(s: Station): string { return stationDateText(s); }
  protected place(s: Station): string { return stationPlaceText(s, this.mode()); }
  protected isAtSelectedPlace(s: Station): boolean {
    const id = this.selectedPlaceId();
    return !!id && s.place?.placeId === id && s.number !== this.selected();
  }
}
