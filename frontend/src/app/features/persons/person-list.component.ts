import { Location } from '@angular/common';
import { Component, ElementRef, Injector, afterNextRender, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatExpansionModule } from '@angular/material/expansion';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatSortModule, Sort } from '@angular/material/sort';
import { MatTableModule } from '@angular/material/table';
import { ActivatedRoute, NavigationStart, ParamMap, Router, RouterLink } from '@angular/router';
import { debounceTime, filter } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { PageDto, PersonSummary } from '../../core/models';
import { StateService } from '../../core/state.service';
import { SEX_ICON } from '../../core/util';

@Component({
  selector: 'app-person-list',
  imports: [ReactiveFormsModule, RouterLink, MatTableModule, MatSortModule, MatPaginatorModule, MatFormFieldModule, MatInputModule, MatSelectModule,
    MatButtonModule, MatIconModule, MatExpansionModule, MatProgressBarModule],
  template: `
    <div class="page">
      <div class="page-header">
        <h1>Personen</h1>
      </div>

      <form [formGroup]="filters" class="search" (ngSubmit)="updateUrl(true)">
        <mat-form-field class="grow" subscriptSizing="dynamic">
          <mat-label>Suche in allen Namen (auch Namensvarianten)</mat-label>
          <mat-icon matPrefix>search</mat-icon>
          <input matInput formControlName="q" placeholder="z. B. Meyer Heinrich" autocomplete="off" #search>
        </mat-form-field>
      </form>
      <mat-expansion-panel class="adv" [formGroup]="filters" [(expanded)]="expanded">
        <mat-expansion-panel-header><mat-panel-title>Filter</mat-panel-title>
          <mat-panel-description>{{ activeFilters() ? activeFilters() + ' aktiv' : 'Vorname, Nachname, Jahre, Orte' }}</mat-panel-description></mat-expansion-panel-header>
        <div class="form-grid">
          <mat-form-field><mat-label>Vorname</mat-label><input matInput formControlName="given"></mat-form-field>
          <mat-form-field><mat-label>Nachname</mat-label><input matInput formControlName="surname"></mat-form-field>
          <mat-form-field><mat-label>Geboren ab Jahr</mat-label><input matInput type="number" formControlName="birthYearFrom"></mat-form-field>
          <mat-form-field><mat-label>Geboren bis Jahr</mat-label><input matInput type="number" formControlName="birthYearTo"></mat-form-field>
          <mat-form-field><mat-label>Gestorben ab Jahr</mat-label><input matInput type="number" formControlName="deathYearFrom"></mat-form-field>
          <mat-form-field><mat-label>Gestorben bis Jahr</mat-label><input matInput type="number" formControlName="deathYearTo"></mat-form-field>
          <mat-form-field><mat-label>Geburtsort</mat-label><input matInput formControlName="birthPlace"></mat-form-field>
          <mat-form-field><mat-label>Sterbeort</mat-label><input matInput formControlName="deathPlace"></mat-form-field>
          <mat-form-field><mat-label>Geschlecht</mat-label>
            <mat-select formControlName="sex"><mat-option value="">egal</mat-option><mat-option value="MALE">männlich</mat-option>
              <mat-option value="FEMALE">weiblich</mat-option><mat-option value="OTHER">divers</mat-option><mat-option value="UNKNOWN">unbekannt</mat-option></mat-select>
          </mat-form-field>
        </div>
        <button mat-button type="button" (click)="reset()">Filter zurücksetzen</button>
        <p class="muted hint">Jahresfilter berücksichtigen ungenaue Angaben: „vor 1850“ trifft auch auf Anfragen bis 1849 zu.</p>
      </mat-expansion-panel>

      @if (loading()) { <mat-progress-bar mode="indeterminate" /> }
      <table mat-table [dataSource]="data().content" matSort [matSortActive]="sort()" [matSortDirection]="dir()" (matSortChange)="onSort($event)" class="mat-elevation-z1">
        <ng-container matColumnDef="name">
          <th mat-header-cell *matHeaderCellDef mat-sort-header="name">Name</th>
          <td mat-cell *matCellDef="let p"><mat-icon class="sex">{{ iconFor(p) }}</mat-icon>
            <a class="link" [routerLink]="['/personen', p.id]" (click)="$event.stopPropagation()">{{ p.displayName }}</a></td>
        </ng-container>
        <ng-container matColumnDef="birth">
          <th mat-header-cell *matHeaderCellDef mat-sort-header="birthYear">Geboren</th>
          <td mat-cell *matCellDef="let p">{{ p.birthDate }}</td>
        </ng-container>
        <ng-container matColumnDef="birthPlace">
          <th mat-header-cell *matHeaderCellDef>Geburtsort</th>
          <td mat-cell *matCellDef="let p">{{ p.birthPlace }}</td>
        </ng-container>
        <ng-container matColumnDef="death">
          <th mat-header-cell *matHeaderCellDef mat-sort-header="deathYear">Gestorben</th>
          <td mat-cell *matCellDef="let p">{{ p.deathDate }}</td>
        </ng-container>
        <ng-container matColumnDef="deathPlace">
          <th mat-header-cell *matHeaderCellDef>Sterbeort</th>
          <td mat-cell *matCellDef="let p">{{ p.deathPlace }}</td>
        </ng-container>
        <tr mat-header-row *matHeaderRowDef="columns"></tr>
        <tr mat-row *matRowDef="let row; columns: columns" class="row-link" (click)="open(row)"></tr>
        <tr class="mat-row" *matNoDataRow><td class="empty" [attr.colspan]="columns.length">
          {{ loading() ? 'Lade …' : 'Keine Personen gefunden.' }}</td></tr>
      </table>
      <mat-paginator [length]="data().totalElements" [pageSize]="size()" [pageIndex]="page()" [pageSizeOptions]="[10, 25, 50, 100]"
        (page)="onPage($event)" showFirstLastButtons aria-label="Seitenwahl" />
    </div>
  `,
  styles: `
    .search { margin: 8px 0; display: flex; }
    .adv { margin-bottom: 12px; }
    .hint { font-size: 12px; margin: 8px 0 0; }
    .sex { font-size: 18px; vertical-align: middle; margin-right: 6px; color: var(--mat-sys-on-surface-variant); }
    .row-link { cursor: pointer; }
    .row-link:hover { background: var(--mat-sys-surface-container-high); }
    .mat-column-name { width: 34%; }
    @media (max-width: 800px) { .mat-column-birthPlace, .mat-column-deathPlace { display: none; } }
  `,
})
export class PersonListComponent {
  private readonly api = inject(ApiService);
  private readonly state = inject(StateService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly query = toSignal(this.route.queryParamMap, { requireSync: true });
  private readonly location = inject(Location);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly restored = (this.location.getState() as { personList?: { tree: string; top: number; expanded: boolean } } | null)?.personList;
  private restorePosition = this.restored?.tree === this.state.currentTreeId();
  protected expanded = this.restorePosition && !!this.restored?.expanded;

  protected iconFor(p: PersonSummary): string { return SEX_ICON[p.sex]; }
  protected readonly columns = ['name', 'birth', 'birthPlace', 'death', 'deathPlace'];
  protected readonly data = signal<PageDto<PersonSummary>>({ content: [], page: 0, size: 25, totalElements: 0, totalPages: 0 });
  protected readonly loading = signal(false);
  protected readonly page = signal(0);
  protected readonly size = signal(25);
  protected readonly sort = signal('name');
  protected readonly dir = signal<'asc' | 'desc'>('asc');

  protected readonly filters = new FormGroup({
    q: new FormControl('', { nonNullable: true }), given: new FormControl('', { nonNullable: true }),
    surname: new FormControl('', { nonNullable: true }), birthYearFrom: new FormControl<number | null>(null),
    birthYearTo: new FormControl<number | null>(null), deathYearFrom: new FormControl<number | null>(null),
    deathYearTo: new FormControl<number | null>(null), birthPlace: new FormControl('', { nonNullable: true }),
    deathPlace: new FormControl('', { nonNullable: true }), sex: new FormControl('', { nonNullable: true }),
  });

  constructor() {
    this.filters.valueChanges.pipe(debounceTime(300), takeUntilDestroyed()).subscribe(() => this.updateUrl(true));
    this.router.events.pipe(filter(e => e instanceof NavigationStart), takeUntilDestroyed()).subscribe(e => {
      if (e.navigationTrigger === 'imperative' && e.url.split(/[?#]/)[0] !== '/personen') {
        const top = this.scrollContainer()?.scrollTop ?? 0;
        this.location.replaceState(this.router.url, '', { ...history.state, personList: { tree: this.state.currentTreeId(), top, expanded: this.expanded } });
      }
    });
    let previousTree: string | null = null;
    effect(onCleanup => {
      const treeId = this.state.currentTreeId();
      const query = this.query();
      if (!treeId) { return; }
      untracked(() => {
        this.readQuery(query);
        const changedTree = previousTree !== null && previousTree !== treeId;
        previousTree = treeId;
        if (changedTree) {
          this.restorePosition = false;
          this.scrollContainer()?.scrollTo({ top: 0 });
          if (this.page() > 0) { this.updateUrl(true); return; }
        }
        this.loading.set(true);
        const request = this.api.searchPersons({ treeId, ...this.filters.getRawValue(), page: this.page(), size: this.size(), sort: this.sort(), dir: this.dir() })
          .subscribe({
            next: d => {
              if (this.page() > Math.max(0, d.totalPages - 1)) {
                this.page.set(Math.max(0, d.totalPages - 1));
                this.updateUrl();
                return;
              }
              this.data.set(d);
              this.loading.set(false);
              if (this.restorePosition) {
                this.restorePosition = false;
                afterNextRender(() => this.scrollContainer()?.scrollTo({ top: this.restored!.top }), { injector: this.injector });
              }
            },
            error: () => this.loading.set(false),
          });
        onCleanup(() => request.unsubscribe());
      });
    });
  }

  private scrollContainer(): HTMLElement | null {
    return this.host.nativeElement.closest('mat-sidenav-content');
  }

  private readQuery(q: ParamMap): void {
    const year = (key: string) => {
      const raw = q.get(key);
      return raw && /^-?\d+$/.test(raw) && Number.isSafeInteger(Number(raw)) ? Number(raw) : null;
    };
    this.filters.setValue({
      q: q.get('q') ?? '', given: q.get('given') ?? '', surname: q.get('surname') ?? '',
      birthYearFrom: year('birthYearFrom'), birthYearTo: year('birthYearTo'), deathYearFrom: year('deathYearFrom'), deathYearTo: year('deathYearTo'),
      birthPlace: q.get('birthPlace') ?? '', deathPlace: q.get('deathPlace') ?? '',
      sex: ['MALE', 'FEMALE', 'OTHER', 'UNKNOWN'].includes(q.get('sex') ?? '') ? q.get('sex')! : '',
    }, { emitEvent: false });
    const page = Number(q.get('page'));
    const size = Number(q.get('size'));
    this.page.set(Number.isSafeInteger(page) && page > 0 && page <= 2147483647 ? page - 1 : 0);
    this.size.set([10, 25, 50, 100].includes(size) ? size : 25);
    const sort = q.get('sort');
    this.sort.set(sort === 'birthYear' || sort === 'deathYear' ? sort : 'name');
    this.dir.set(q.get('dir') === 'desc' ? 'desc' : 'asc');
  }

  protected activeFilters(): number {
    const v = this.filters.getRawValue();
    return Object.entries(v).filter(([k, x]) => k !== 'q' && x !== null && x !== '').length;
  }

  protected updateUrl(resetPage = false): void {
    if (resetPage) { this.page.set(0); }
    const filters = Object.fromEntries(Object.entries(this.filters.getRawValue()).filter(([, value]) => value !== '' && value !== null));
    void this.router.navigate([], { relativeTo: this.route, replaceUrl: true, queryParams: {
      ...filters, page: this.page() ? this.page() + 1 : null, size: this.size() === 25 ? null : this.size(),
      sort: this.sort() === 'name' ? null : this.sort(), dir: this.dir() === 'asc' ? null : this.dir(),
    } });
  }

  protected onSort(s: Sort): void {
    this.sort.set(s.direction ? s.active : 'name');
    this.dir.set(s.direction === 'desc' ? 'desc' : 'asc');
    this.updateUrl(true);
  }

  protected onPage(e: PageEvent): void {
    this.page.set(e.pageIndex);
    this.size.set(e.pageSize);
    this.updateUrl();
  }

  protected reset(): void {
    this.filters.reset({ q: this.filters.controls.q.value, given: '', surname: '', birthYearFrom: null, birthYearTo: null, deathYearFrom: null,
      deathYearTo: null, birthPlace: '', deathPlace: '', sex: '' });
  }

  protected open(p: PersonSummary): void { this.router.navigate(['/personen', p.id]); }
}
