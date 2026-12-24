import { ChangeDetectionStrategy, Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { RouterLink } from '@angular/router';
import { ApiService } from '../../core/api.service';
import { SurnameGroup, SurnameReport, SurnameSuggestion, SurnameVariant } from '../../core/models';
import { StateService } from '../../core/state.service';

const STEP = 50;

/**
 * Häufigste Nachnamen mit Schreibweisen. Zusammengezählt wird nur mit Grund (gleicher Klang, belegter Übergang, eigene
 * Entscheidung); nur ähnliche Namen werden zur Entscheidung vorgeschlagen.
 */
@Component({
  selector: 'app-surnames',
  imports: [FormsModule, RouterLink, MatButtonModule, MatCardModule, MatFormFieldModule, MatIconModule, MatInputModule, MatSlideToggleModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page">
      <div class="page-header"><h1>Nachnamen</h1></div>
      @if (failed()) { <div class="empty" role="alert">Die Auswertung konnte nicht geladen werden. <button mat-button (click)="load()">Erneut versuchen</button></div> }
      @else if (report(); as r) {
        <p class="muted">{{ r.personsWithSurname }} von {{ r.personsTotal }} Personen haben einen Nachnamen · {{ r.spellings }} Schreibweisen in {{ r.groupCount }} Namensgruppen.
          Gezählt wird der Geburtsname, Ehenamen zählen nicht.</p>
        @if (r.godparentOnly > 0) {
          <p><mat-slide-toggle [checked]="withGodparents()" (change)="toggleGodparents($event.checked)">Nur als Paten erfasste Personen mitzählen ({{ r.godparentOnly }})</mat-slide-toggle></p>
        }
        <mat-form-field class="search" subscriptSizing="dynamic">
          <mat-label>Name suchen (auch Schreibweisen)</mat-label><mat-icon matPrefix>search</mat-icon>
          <input matInput [ngModel]="query()" (ngModelChange)="query.set($event); shown.set(step)" autocomplete="off">
        </mat-form-field>

        <ol class="groups">
          @for (g of visible(); track g.name) {
            <li>
              <div class="head">
                <span class="rank muted">{{ rank(g) }}</span>
                <div class="grow">
                  <b>{{ g.name }}</b> <span class="muted">{{ g.persons }} {{ g.persons === 1 ? 'Person' : 'Personen' }}</span>
                  <div class="bar" aria-hidden="true"><span [style.width.%]="share(g)"></span></div>
                  @if (g.variants.length > 1) {
                    <ul class="variants">
                      @for (v of g.variants; track v.surname) {
                        <li>
                          <a class="link" routerLink="/personen" [queryParams]="{ surname: v.surname }">{{ v.surname }}</a>
                          <span class="muted"> {{ v.persons }}× {{ years(v) }}</span>
                          @if (v.reasons.length) { <span class="muted small"> – {{ v.reasons.join('; ') }}</span> }
                          @if (v.surname !== g.name && state.isOwner()) { <button mat-button class="mini" (click)="split(g, v)" [disabled]="busy()">trennen</button> }
                        </li>
                      }
                    </ul>
                  } @else {
                    <span class="small"><a class="link" routerLink="/personen" [queryParams]="{ surname: g.name }">Personen anzeigen</a> <span class="muted">{{ years(g.variants[0]) }}</span></span>
                  }
                </div>
              </div>
            </li>
          } @empty { <li class="empty">Keine passenden Namen.</li> }
        </ol>
        @if (filtered().length > shown()) { <button mat-button (click)="shown.set(shown() + step)">Weitere anzeigen</button> }
        @if (r.groups.length < r.groupCount) { <p class="muted small">Durchsucht werden die {{ r.groups.length }} häufigsten Gruppen.</p> }

        @if (r.suggestions.length && state.isOwner()) {
          <mat-card class="block">
            <mat-card-header><mat-card-title>Mögliche Schreibvarianten ({{ r.suggestions.length }})</mat-card-title></mat-card-header>
            <mat-card-content>
              <p class="muted small">Ähnlich geschrieben, aber ohne ausreichenden Beleg – sie werden erst nach Ihrer Entscheidung zusammengezählt.</p>
              @for (s of r.suggestions.slice(0, suggestionsShown()); track s.a + s.b) {
                <div class="suggestion">
                  <span class="grow"><b>{{ s.a }}</b> <span class="muted">({{ s.personsA }})</span> und <b>{{ s.b }}</b> <span class="muted">({{ s.personsB }}) · {{ s.reason }}</span></span>
                  <button mat-stroked-button (click)="answer(s, true)" [disabled]="busy()">Gehören zusammen</button>
                  <button mat-button (click)="answer(s, false)" [disabled]="busy()">Nein</button>
                </div>
              }
              @if (r.suggestions.length > suggestionsShown()) { <button mat-button (click)="suggestionsShown.set(suggestionsShown() + 20)">Weitere Vorschläge</button> }
            </mat-card-content>
          </mat-card>
        }

        @if (r.decisions.length && state.isOwner()) {
          <mat-card class="block">
            <mat-card-header><mat-card-title>Ihre Entscheidungen</mat-card-title></mat-card-header>
            <mat-card-content>
              @for (d of r.decisions; track d.a + d.b) {
                <div class="suggestion"><span class="grow">„{{ d.a }}“ und „{{ d.b }}“: {{ d.same ? 'gehören zusammen' : 'getrennt' }}</span>
                  <button mat-button (click)="undo(d.a, d.b)" [disabled]="busy()"><mat-icon>undo</mat-icon> Zurücknehmen</button></div>
              }
            </mat-card-content>
          </mat-card>
        }
      } @else { <div class="empty">Lade …</div> }
    </div>
  `,
  styles: `
    .search { width: 100%; }
    .groups { list-style: none; padding: 0; margin: 12px 0; border: 1px solid var(--mat-sys-outline-variant); border-radius: 12px; }
    .groups > li { padding: 10px 14px; border-bottom: 1px solid var(--mat-sys-outline-variant); } .groups > li:last-child { border-bottom: 0; }
    .head { display: flex; gap: 12px; } .head b + .muted, .head a + .muted { margin-left: 6px; } .rank { min-width: 28px; text-align: right; } .grow { flex: 1; min-width: 0; }
    .bar { height: 6px; border-radius: 3px; background: var(--mat-sys-surface-container-high); margin: 4px 0; }
    .bar span { display: block; height: 100%; border-radius: 3px; background: var(--mat-sys-primary); }
    .variants { list-style: none; padding: 0; margin: 4px 0 0; } .variants li { padding: 1px 0; overflow-wrap: anywhere; }
    .mini { --mat-button-text-container-height: 24px; font-size: 12px; }
    .block { margin-top: 16px; }
    .suggestion { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding: 6px 0; border-bottom: 1px solid var(--mat-sys-outline-variant); }
    .empty { padding: 20px; text-align: center; color: var(--mat-sys-on-surface-variant); }
    .muted { color: var(--mat-sys-on-surface-variant); } .small { font-size: 12px; }
  `,
})
export class SurnamesComponent {
  private readonly api = inject(ApiService);
  protected readonly state = inject(StateService);

  protected readonly step = STEP;
  protected readonly report = signal<SurnameReport | null>(null);
  protected readonly failed = signal(false);
  protected readonly busy = signal(false);
  protected readonly query = signal('');
  protected readonly shown = signal(STEP);
  protected readonly withGodparents = signal(false);
  protected readonly suggestionsShown = signal(10);

  protected readonly filtered = computed(() => {
    const groups = this.report()?.groups ?? [];
    const q = this.query().trim().toLowerCase();
    return q ? groups.filter(g => g.variants.some(v => v.surname.toLowerCase().includes(q))) : groups;
  });
  protected readonly visible = computed(() => this.filtered().slice(0, this.shown()));

  constructor() {
    effect(() => { this.state.currentTreeId(); untracked(() => { this.report.set(null); this.load(); }); });
  }

  protected load(): void {
    const tree = this.state.currentTreeId();
    if (!tree) { return; }
    this.failed.set(false);
    this.api.surnames(tree, 2000, this.withGodparents()).subscribe({
      next: r => { this.report.set(r); this.busy.set(false); },
      error: () => { this.failed.set(true); this.busy.set(false); },
    });
  }

  protected toggleGodparents(include: boolean): void {
    this.withGodparents.set(include);
    this.load();
  }

  protected rank(g: SurnameGroup): number { return (this.report()?.groups.indexOf(g) ?? 0) + 1; }
  protected share(g: SurnameGroup): number {
    const max = this.report()?.groups[0]?.persons || 1;
    return (100 * g.persons) / max;
  }
  protected years(v: SurnameVariant | undefined): string {
    if (!v || v.firstBirthYear == null) { return ''; }
    return v.firstBirthYear === v.lastBirthYear ? `(geb. ${v.firstBirthYear})` : `(geb. ${v.firstBirthYear}–${v.lastBirthYear})`;
  }

  /** Eine Schreibweise aus ihrer Gruppe lösen: gegenüber allen anderen der Gruppe als „nicht gleich“ merken. */
  protected split(g: SurnameGroup, v: SurnameVariant): void {
    this.decide(v.surname, g.variants.map(x => x.surname).filter(s => s !== v.surname), false);
  }

  protected answer(s: SurnameSuggestion, same: boolean): void { this.decide(s.a, [s.b], same); }

  private decide(name: string, others: string[], same: boolean): void {
    const tree = this.state.currentTreeId();
    if (!tree) { return; }
    this.busy.set(true);
    this.api.surnameDecide(tree, name, others, same).subscribe({ next: () => this.load(), error: () => this.busy.set(false) });
  }

  protected undo(a: string, b: string): void {
    const tree = this.state.currentTreeId();
    if (!tree) { return; }
    this.busy.set(true);
    this.api.surnameUndo(tree, a, b).subscribe({ next: () => this.load(), error: () => this.busy.set(false) });
  }
}
