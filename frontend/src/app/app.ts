import { BreakpointObserver } from '@angular/cdk/layout';
import { Component, OnInit, computed, effect, inject, signal, untracked, viewChild } from '@angular/core';
import { Location } from '@angular/common';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatListModule } from '@angular/material/list';
import { MatSelectChange, MatSelectModule } from '@angular/material/select';
import { MatSidenav, MatSidenavContent, MatSidenavModule } from '@angular/material/sidenav';
import { MatToolbarModule } from '@angular/material/toolbar';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { ApiService } from './core/api.service';
import { errorMessage } from './core/error.interceptor';
import { StateService } from './core/state.service';
import { SignInComponent } from './features/auth/sign-in.component';
import { FhSyncComponent } from './shared/fh-sync.component';

interface NavItem { path: string; label: string; icon: string; }

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, MatSidenavModule, MatToolbarModule, MatListModule, MatIconModule,
    MatButtonModule, MatSelectModule, MatButtonToggleModule, FhSyncComponent, SignInComponent],
  template: `
    @if (unreachable()) {
      <div class="empty" role="alert">{{ unreachable() }} <button mat-button (click)="start()">Erneut versuchen</button></div>
    } @else if (!state.auth()) {
      <div class="empty">Lade …</div>
    } @else if (!state.account()) {
      <app-sign-in />
    } @else if (route() === '/verbinden') {
      <router-outlet />
    } @else {
    <mat-sidenav-container class="shell">
      <mat-sidenav #nav [mode]="handset() ? 'over' : 'side'" [opened]="!handset()" class="sidenav" aria-label="Hauptnavigation">
        <div class="brand"><mat-icon>account_tree</mat-icon><span>Vornfahren FH</span></div>
        <mat-nav-list>
          @for (item of items; track item.path) {
            <a mat-list-item [routerLink]="item.path" routerLinkActive="active-link" (click)="handset() && nav.close()">
              <mat-icon matListItemIcon>{{ item.icon }}</mat-icon>
              <span matListItemTitle>{{ item.label }}</span>
            </a>
          }
          <a mat-list-item tabindex="0" role="button" (click)="logout()" (keydown.enter)="logout()">
            <mat-icon matListItemIcon>logout</mat-icon>
            <span matListItemTitle>Abmelden</span>
          </a>
        </mat-nav-list>
      </mat-sidenav>
      <mat-sidenav-content>
        <mat-toolbar class="toolbar">
          @if (handset()) {
            <button mat-icon-button (click)="nav.toggle()" aria-label="Menü"><mat-icon>menu</mat-icon></button>
          }
          <span class="title">{{ title() }}</span>
          <span class="spacer"></span>
          @if (state.loaded()) { <app-fh-sync /> }
          @if (state.trees().length) {
            <mat-select class="tree-select" [value]="state.currentTreeId()" (selectionChange)="changeTree($event)" [disabled]="switching()" aria-label="Stammbaum wählen">
              @for (t of state.trees(); track t.id) { <mat-option [value]="t.id">{{ t.name }}</mat-option> }
            </mat-select>
          }
          <mat-button-toggle-group class="toolbar-mode" [value]="state.displayMode()" (change)="state.setDisplayMode($event.value)" aria-label="Ortsanzeige"
              hideSingleSelectionIndicator>
            <mat-button-toggle value="historic" title="Orte so, wie sie zum Zeitpunkt des Ereignisses hießen und zugehörten">Historisch</mat-button-toggle>
            <mat-button-toggle value="modern" title="Heutige Ortsbezeichnung">Heute</mat-button-toggle>
          </mat-button-toggle-group>
        </mat-toolbar>
        <main>
          @if (!state.loaded()) {
            <div class="empty">Lade …</div>
          } @else if (!state.trees().length && route() !== '/einstellungen') {
            <div class="page onboarding">
              <h1>Willkommen bei Vornfahren FH</h1>
              <p class="muted">Holen Sie Ihre Daten aus Family Historian: Starten Sie dort das Plugin „Vornfahren FH synchronisieren“.
                Beim ersten Mal fragt es nach der Adresse <code>{{ address }}</code>.</p>
              <p><a mat-stroked-button href="/api/fh/plugin" download><mat-icon>download</mat-icon> Plugin herunterladen</a></p>
              <p class="muted">Legen Sie die Datei in den Ordner <code>C:\\ProgramData\\Calico Pie\\Family Historian 8\\Plugins</code>.</p>
            </div>
          } @else {
            <router-outlet />
          }
        </main>
      </mat-sidenav-content>
    </mat-sidenav-container>
    }
  `,
  styles: `
    .shell { height: 100vh; }
    .sidenav { width: 270px; }
    .brand { display: flex; align-items: center; gap: 8px; padding: 16px; font: var(--mat-sys-title-large); color: var(--mat-sys-primary); }
    .toolbar { position: sticky; top: 0; z-index: 5; gap: 12px; background: var(--mat-sys-surface-container); }
    .title { font: var(--mat-sys-title-medium); }
    .tree-select { width: 200px; margin-left: 8px; }
    .active-link { background: var(--mat-sys-secondary-container); }
    main { min-height: calc(100vh - 64px); }
    .onboarding { text-align: center; padding-top: 64px; }
    @media (max-width: 700px) {
      .toolbar-mode, .toolbar .title { display: none; }
      .tree-select { width: auto; flex: 1; min-width: 0; margin: 0; }
      .toolbar .spacer { display: none; }
    }
  `,
})
export class App implements OnInit {
  protected readonly state = inject(StateService);
  private readonly router = inject(Router);
  private readonly api = inject(ApiService);
  private readonly location = inject(Location);
  protected readonly unreachable = signal('');
  protected readonly address = window.location.origin;
  private readonly breakpoints = inject(BreakpointObserver);
  protected readonly nav = viewChild<MatSidenav>('nav');
  private readonly content = viewChild(MatSidenavContent);
  protected readonly switching = signal(false);

  protected readonly items: NavItem[] = [
    { path: '/dashboard', label: 'Dashboard', icon: 'dashboard' },
    { path: '/personen', label: 'Personen', icon: 'people' },
    { path: '/stammbaum', label: 'Stammbaum', icon: 'account_tree' },
    { path: '/verwandtschaft', label: 'Verwandtschaft', icon: 'family_restroom' },
    { path: '/nachnamen', label: 'Nachnamen', icon: 'badge' },
    { path: '/karte', label: 'Familienlandkarte', icon: 'map' },
    { path: '/herkunft', label: 'Herkunft', icon: 'diversity_3' },
    { path: '/orte', label: 'Orte', icon: 'place' },
    { path: '/quellen', label: 'Quellen', icon: 'menu_book' },
    { path: '/einstellungen', label: 'Einstellungen', icon: 'settings' },
  ];

  protected readonly handset = toSignal(this.breakpoints.observe('(max-width: 900px)').pipe(map(r => r.matches)), { initialValue: false });
  protected readonly route = toSignal(this.router.events.pipe(filter(e => e instanceof NavigationEnd), map(() => '/' + this.router.url.split('/')[1].split(/[?#]/)[0])),
    { initialValue: '/' + this.location.path().split(/[/?#]/)[1] });
  protected readonly title = computed(() => this.items.find(i => i.path === this.route())?.label ?? 'Vornfahren FH');

  constructor() {
    // Nach dem Anmelden die Stammbäume laden
    const email = computed(() => this.state.account()?.email);
    effect(() => {
      if (email()) { untracked(() => { this.state.loadTrees().catch(() => this.state.loaded.set(true)); }); }
    });
    let lastPath = '';
    this.router.events.pipe(filter(e => e instanceof NavigationEnd)).subscribe(e => {
      const path = e.urlAfterRedirects.split(/[?#]/)[0];
      if (path !== lastPath) { this.content()?.scrollTo({ top: 0, behavior: 'instant' }); }
      lastPath = path;
    });
  }

  protected async changeTree(change: MatSelectChange): Promise<void> {
    const next = change.value as string;
    if (next === this.state.currentTreeId()) { return; }
    const destination: string | undefined = this.router.routerState.snapshot.root.firstChild?.data['onTreeChange'];
    if (destination && this.router.url !== destination) {
      // Erst die alte Detailansicht bzw. ihre personengebundenen Parameter verlassen.
      change.source.value = this.state.currentTreeId();
      this.switching.set(true);
      try {
        if (await this.router.navigateByUrl(destination, { replaceUrl: true })) { this.state.selectTree(next); }
      } finally { this.switching.set(false); }
    } else {
      this.state.selectTree(next);
    }
  }

  ngOnInit(): void {
    this.start();
  }

  protected start(): void {
    this.unreachable.set('');
    this.state.loadAuth().catch(e => this.unreachable.set(errorMessage(e)));
  }

  protected logout(): void {
    this.api.logout().subscribe(() => location.assign('/'));
  }
}
