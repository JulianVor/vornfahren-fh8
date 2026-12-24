import { Component, effect, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { ApiService } from '../../core/api.service';
import { TreeDto } from '../../core/models';
import { StateService } from '../../core/state.service';

@Component({
  selector: 'app-dashboard',
  imports: [RouterLink, MatCardModule, MatButtonModule, MatIconModule],
  template: `
    <div class="page">
      <div class="page-header">
        <h1>{{ state.currentTree()?.name }}</h1>
      </div>
      @if (state.currentTree()?.description; as d) { <p class="muted">{{ d }}</p> }

      @if (tree(); as t) {
        <div class="stats">
          @for (s of stats(t); track s.label) {
            <div class="stat"><mat-icon>{{ s.icon }}</mat-icon><b>{{ s.value }}</b>
              @if (s.link) { <a [routerLink]="s.link" [attr.aria-label]="s.value + ' ' + s.label">{{ s.label }}</a> }
              @else { <span>{{ s.label }}</span> }
            </div>
          }
        </div>
      }

      <mat-card>
        <mat-card-header><mat-card-title>Auswerten</mat-card-title></mat-card-header>
        <mat-card-content class="quick">
          <a mat-stroked-button routerLink="/personen"><mat-icon>search</mat-icon> Personen suchen</a>
          <a mat-stroked-button routerLink="/stammbaum"><mat-icon>account_tree</mat-icon> Stammbaum ansehen</a>
          <a mat-stroked-button routerLink="/herkunft"><mat-icon>diversity_3</mat-icon> Herkunft der Familienzweige</a>
          <a mat-stroked-button routerLink="/karte"><mat-icon>map</mat-icon> Familienlandkarte</a>
          <a mat-stroked-button routerLink="/orte"><mat-icon>place</mat-icon> Orte ansehen</a>
        </mat-card-content>
      </mat-card>
    </div>
  `,
  styles: `
    .stats { display: grid; grid-template-columns: repeat(auto-fit, minmax(130px, 1fr)); gap: 12px; margin: 12px 0 20px; }
    .stat { display: flex; flex-direction: column; align-items: center; padding: 14px; border-radius: 16px; background: var(--mat-sys-surface-container);
      position: relative; color: inherit; }
    .stat:has(a):hover { background: var(--mat-sys-surface-container-high); }
    .stat b { font: var(--mat-sys-headline-medium); } .stat span, .stat a { font-size: 13px; }
    .stat span { color: var(--mat-sys-on-surface-variant); }
    .stat a { color: var(--mat-sys-primary); text-underline-offset: 2px; }
    .stat a::after { content: ''; position: absolute; inset: 0; border-radius: 16px; }
    .stat a:focus-visible::after { outline: 2px solid var(--mat-sys-primary); }
    .quick { display: flex; flex-wrap: wrap; gap: 8px; }
  `,
})
export class DashboardComponent {
  protected readonly state = inject(StateService);
  private readonly api = inject(ApiService);

  protected readonly tree = signal<TreeDto | null>(null);

  constructor() {
    effect(onCleanup => {
      const id = this.state.currentTreeId();
      this.tree.set(null);
      if (!id) { return; }
      const tree = this.api.tree(id).subscribe(t => this.tree.set(t));
      onCleanup(() => tree.unsubscribe());
    });
  }

  protected stats(t: TreeDto): { label: string; value: number; icon: string; link?: string }[] {
    const s = t.stats;
    return s ? [
      { label: 'Personen', value: s.persons, icon: 'people', link: '/personen' }, { label: 'Familien', value: s.families, icon: 'family_restroom', link: '/stammbaum' },
      { label: 'Ereignisse', value: s.events, icon: 'event' }, { label: 'Orte', value: s.places, icon: 'place', link: '/orte' },
      { label: 'Quellen', value: s.sources, icon: 'menu_book', link: '/quellen' }, { label: 'Medien', value: s.media, icon: 'photo_library' },
    ] : [];
  }
}
