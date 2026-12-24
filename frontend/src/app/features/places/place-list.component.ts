import { Component, DestroyRef, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { RouterLink } from '@angular/router';
import { Subscription, debounceTime } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { PlaceOverviewItem, ReviewSummary } from '../../core/models';
import { StateService } from '../../core/state.service';

@Component({
  selector: 'app-place-list',
  imports: [ReactiveFormsModule, RouterLink, MatButtonModule, MatIconModule, MatFormFieldModule, MatInputModule, MatPaginatorModule, MatSlideToggleModule],
  template: `
    <div class="page">
      <div class="page-header">
        <h1>Orte</h1>
        @if (state.isOwner()) {
          <a mat-stroked-button routerLink="/orte/zuordnen"><mat-icon>rule</mat-icon> Orte zuordnen{{ openCount() ? ' (' + openCount() + ' offen)' : '' }}</a>
        }
      </div>
      <p class="muted">Ein Ort ist mehr als ein Text: Er hat historische Namen und – je nach Zeitraum – unterschiedliche Zugehörigkeiten
        (z. B. Königreich Hannover bis 1866, Hamburg seit 1937). Orte, die aus GEDCOM-Texten stammen, haben keine geprüften historischen Angaben.</p>
      <mat-form-field class="full-width" subscriptSizing="dynamic">
        <mat-label>Orte suchen (alle Namen)</mat-label><mat-icon matPrefix>search</mat-icon>
        <input matInput [formControl]="search" autocomplete="off">
      </mat-form-field>
      <mat-slide-toggle class="levels" [checked]="govLevels()" (change)="toggleLevels($event.checked)">GOV-Verwaltungsebenen anzeigen</mat-slide-toggle>
      <div class="list">
        @for (p of places(); track p.id) {
          <a class="item" [routerLink]="['/orte', p.id]">
            <div class="grow"><b>{{ p.modernLabel }}</b>
              <div class="muted small">{{ p.typeLabel || 'ohne Typ' }} · {{ p.eventCount }} {{ p.eventCount === 1 ? 'Ereignis' : 'Ereignisse' }}</div></div>
            @if (p.govLinked) { <span class="chip">GOV</span> }
            @if (p.origin === 'SAMPLE') { <span class="chip">Beispiel</span> }
          </a>
        } @empty { <div class="empty">{{ loading() ? 'Lade …' : 'Keine Orte gefunden.' }}</div> }
      </div>
      @if (total() > pageSize()) {
        <mat-paginator [length]="total()" [pageSize]="pageSize()" [pageIndex]="page()" [pageSizeOptions]="[25, 50, 100]" (page)="turn($event)" aria-label="Seiten" />
      }
    </div>
  `,
  styles: `
    .levels { display: block; margin-top: 10px; }
    .list { margin-top: 12px; border: 1px solid var(--mat-sys-outline-variant); border-radius: 12px; overflow: hidden; }
    .item { display: flex; gap: 8px; align-items: center; padding: 10px 14px; text-decoration: none; color: inherit; border-bottom: 1px solid var(--mat-sys-outline-variant); }
    .item:last-child { border-bottom: 0; } .item:hover { background: var(--mat-sys-surface-container-high); } .small { font-size: 12px; }
  `,
})
export class PlaceListComponent {
  private readonly api = inject(ApiService);
  protected readonly state = inject(StateService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly places = signal<PlaceOverviewItem[]>([]);
  protected readonly total = signal(0);
  protected readonly page = signal(0);
  protected readonly pageSize = signal(50);
  protected readonly govLevels = signal(false);
  protected readonly openCount = signal(0);
  protected readonly loading = signal(false);
  protected readonly search = new FormControl('', { nonNullable: true });
  private pageRequest?: Subscription;

  constructor() {
    this.search.valueChanges.pipe(debounceTime(300), takeUntilDestroyed(this.destroyRef)).subscribe(() => { this.page.set(0); this.load(); });
    effect(onCleanup => {
      const tree = this.state.currentTreeId();
      this.page.set(0);
      this.places.set([]);
      this.total.set(0);
      this.openCount.set(0);
      untracked(() => this.load());
      const count = tree && this.state.isOwner() ? this.api.reviewSummary(tree).subscribe((s: ReviewSummary) =>
        this.openCount.set(s.counts.AMBIGUOUS + s.counts.NOT_FOUND + s.counts.UNCHECKED + s.flagged)) : undefined;
      onCleanup(() => { this.pageRequest?.unsubscribe(); count?.unsubscribe(); });
    });
  }

  private load(): void {
    const treeId = this.state.currentTreeId();
    this.pageRequest?.unsubscribe();
    if (!treeId) { this.loading.set(false); return; }
    this.loading.set(true);
    this.pageRequest = this.api.placeOverview(treeId, this.search.value || undefined, this.govLevels(), this.page(), this.pageSize()).subscribe({
      next: p => { this.places.set(p.content); this.total.set(p.totalElements); this.loading.set(false); }, error: () => this.loading.set(false) });
  }

  protected toggleLevels(show: boolean): void { this.govLevels.set(show); this.page.set(0); this.load(); }

  protected turn(e: PageEvent): void { this.page.set(e.pageIndex); this.pageSize.set(e.pageSize); this.load(); }
}
