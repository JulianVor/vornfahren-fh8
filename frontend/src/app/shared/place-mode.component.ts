import { Component, inject } from '@angular/core';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { StateService } from '../core/state.service';

@Component({
  selector: 'app-place-mode',
  imports: [MatButtonToggleModule],
  template: `
    <span>Ortsnamen</span>
    <mat-button-toggle-group aria-label="Ortsnamen" [value]="state.displayMode()"
        (change)="state.setDisplayMode($event.value)" hideSingleSelectionIndicator>
      <mat-button-toggle value="historic">Historisch</mat-button-toggle>
      <mat-button-toggle value="modern">Heute</mat-button-toggle>
    </mat-button-toggle-group>
  `,
  styles: `
    :host { display: none; }
    @media (max-width: 700px) {
      :host { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; margin-block: 8px 12px; font: var(--mat-sys-label-large); }
    }
  `,
})
export class PlaceModeComponent {
  protected readonly state = inject(StateService);
}
