import { Component, DestroyRef, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { RouterLink } from '@angular/router';
import { debounceTime } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { Citation, PageDto, SourceDto } from '../../core/models';
import { StateService } from '../../core/state.service';

@Component({
  selector: 'app-source-list',
  imports: [ReactiveFormsModule, RouterLink, MatButtonModule, MatIconModule, MatFormFieldModule, MatInputModule, MatPaginatorModule],
  template: `
    <div class="page">
      <div class="page-header"><h1>Quellen</h1></div>
      <mat-form-field class="full-width" subscriptSizing="dynamic"><mat-label>Quellen suchen</mat-label>
        <mat-icon matPrefix>search</mat-icon><input matInput [formControl]="search" autocomplete="off"></mat-form-field>
      <div class="list">
        @for (s of data().content; track s.id) {
          <div class="item">
            <div class="grow">
              <b>{{ s.title }}</b>
              <div class="muted small">{{ [s.author, s.publication, s.repository].filter(x => x).join(' · ') }}
                @if (s.url) { · <a class="link" [href]="s.url" target="_blank" rel="noopener noreferrer">Web</a> }</div>
              @if (s.notes) { <div class="small">{{ s.notes }}</div> }
              @if (expanded() === s.id) {
                @for (c of citations(); track c.id) {
                  <div class="small cit">
                    @if (c.personId) { <a class="link" [routerLink]="['/personen', c.personId]">Person</a> }
                    @else if (c.eventId) { Ereignis } @else { Familie } – {{ c.page }}</div>
                } @empty { <div class="small muted">Noch nicht verwendet.</div> }
              }
            </div>
            <span class="chip">{{ s.citationCount }} {{ s.citationCount === 1 ? 'Beleg' : 'Belege' }}</span>
            <button mat-icon-button (click)="toggle(s)" aria-label="Verwendung anzeigen"><mat-icon>{{ expanded() === s.id ? 'expand_less' : 'expand_more' }}</mat-icon></button>
          </div>
        } @empty { <div class="empty">{{ loading() ? 'Lade …' : 'Keine Quellen.' }}</div> }
      </div>
      <mat-paginator [length]="data().totalElements" [pageSize]="25" [pageIndex]="page()" (page)="onPage($event)" hidePageSize />
    </div>
  `,
  styles: `
    .list { margin-top: 12px; border: 1px solid var(--mat-sys-outline-variant); border-radius: 12px; overflow: hidden; }
    .item { display: flex; gap: 8px; align-items: flex-start; padding: 10px 14px; border-bottom: 1px solid var(--mat-sys-outline-variant); }
    .item:last-child { border-bottom: 0; } .small { font-size: 12px; } .cit { padding-left: 8px; }
  `,
})
export class SourceListComponent {
  private readonly api = inject(ApiService);
  private readonly state = inject(StateService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly data = signal<PageDto<SourceDto>>({ content: [], page: 0, size: 25, totalElements: 0, totalPages: 0 });
  protected readonly loading = signal(false);
  protected readonly page = signal(0);
  protected readonly expanded = signal<string | null>(null);
  protected readonly citations = signal<Citation[]>([]);
  protected readonly search = new FormControl('', { nonNullable: true });

  constructor() {
    this.search.valueChanges.pipe(debounceTime(300), takeUntilDestroyed(this.destroyRef)).subscribe(() => { this.page.set(0); this.load(); });
    effect(() => { this.state.currentTreeId(); untracked(() => this.load()); });
  }

  private load(): void {
    const treeId = this.state.currentTreeId();
    if (!treeId) { return; }
    this.loading.set(true);
    this.api.sources(treeId, this.search.value || undefined, this.page(), 25).subscribe({ next: d => { this.data.set(d); this.loading.set(false); }, error: () => this.loading.set(false) });
  }

  protected onPage(e: PageEvent): void { this.page.set(e.pageIndex); this.load(); }

  protected toggle(s: SourceDto): void {
    if (this.expanded() === s.id) { this.expanded.set(null); return; }
    this.expanded.set(s.id);
    this.api.sourceCitations(s.id).subscribe(c => this.citations.set(c));
  }
}
