import { ChangeDetectionStrategy, Component, effect, inject, input, signal, untracked } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { PersonRef, Relationship } from '../../core/models';
import { StateService } from '../../core/state.service';
import { lifespan } from '../../core/util';
import { PersonPickerComponent, PickedPerson } from '../../shared/person-picker.component';

/** "Wie ist Person A mit Person B verwandt?" – A und B stehen in der Adresse (?a=…&b=…); B ist anfangs die Wurzelperson. */
@Component({
  selector: 'app-relationship',
  imports: [RouterLink, MatButtonModule, MatCardModule, MatIconModule, PersonPickerComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page">
      <div class="page-header"><h1>Verwandtschaft</h1></div>
      @if (state.currentTreeId(); as tid) {
        <div class="pickers">
          <app-person-picker [treeId]="tid" label="Person A" [value]="personA()" (picked)="pick('a', $event)" />
          <button mat-icon-button (click)="swap()" aria-label="A und B tauschen" title="A und B tauschen"><mat-icon>swap_horiz</mat-icon></button>
          <app-person-picker [treeId]="tid" label="Person B" [value]="personB()" (picked)="pick('b', $event)" />
        </div>
        @if (rootId(); as root) {
          <p class="muted small">Wurzelperson: {{ state.currentTree()?.rootPersonName }}
            @if (idB() !== root) { <button mat-button class="mini" (click)="useRoot()">als Person B verwenden</button> }</p>
        } @else {
          <p class="muted small">Tipp: In den <a class="link" routerLink="/einstellungen">Einstellungen</a> lässt sich eine Wurzelperson festlegen; sie ist dann hier vorausgewählt.</p>
        }

        @if (loading()) { <div class="empty">Verwandtschaft wird ermittelt …</div> }
        @else if (failed()) { <div class="empty" role="alert">Die Verwandtschaft konnte nicht ermittelt werden. <button mat-button (click)="load()">Erneut versuchen</button></div> }
        @else if (result(); as r) {
          <mat-card class="answer">
            <mat-card-content>
              <p class="headline">{{ r.summary }}</p>
              @if (r.reverseSummary) { <p class="muted">{{ r.reverseSummary }}</p> }
              @for (n of r.notes; track n) { <p class="note muted"><mat-icon inline>info</mat-icon> {{ n }}</p> }
              @if (r.lines.length || r.connection.length > 1) {
                <a mat-flat-button class="show-tree" routerLink="/stammbaum" [queryParams]="{ von: r.from.id, bis: r.to.id }"><mat-icon>account_tree</mat-icon> Im Stammbaum anzeigen</a>
              }
            </mat-card-content>
          </mat-card>

          @if (r.godparent.length) {
            <mat-card class="line godparent">
              <mat-card-header><mat-card-title>{{ r.kind === 'GODPARENT' ? 'Verbindung über eine Patenschaft' : 'Außerdem: Patenschaft' }}</mat-card-title></mat-card-header>
              <mat-card-content>
                <ol class="chain">
                  @for (s of r.godparent; track s.text) {
                    <li>{{ s.text }}
                      <span class="small">@for (p of s.persons; track p.id) { <a class="link who" [routerLink]="['/personen', p.id]">{{ p.name }}</a> }</span></li>
                  }
                </ol>
              </mat-card-content>
            </mat-card>
          }

          @for (line of r.lines; track $index) {
            <mat-card class="line">
              <mat-card-header><mat-card-title>{{ r.lines.length > 1 ? 'Linie ' + ($index + 1) + ': ' : '' }}{{ line.term }}</mat-card-title></mat-card-header>
              <mat-card-content>
                <div class="ancestors">
                  <span class="muted small">{{ line.ancestors.length > 1 ? 'Gemeinsame Vorfahren' : (line.generationsA === 0 || line.generationsB === 0 ? 'Vorfahr in direkter Linie' : 'Gemeinsamer Vorfahr') }}</span>
                  <div class="row">@for (p of line.ancestors; track p.id) { <a class="box top" [routerLink]="['/personen', p.id]"><b>{{ p.name }}</b><span>{{ life(p) }}</span></a> }</div>
                </div>
                <div class="branches" [class.single]="!line.pathA.length || !line.pathB.length">
                  @for (branch of [line.pathA, line.pathB]; track $index) {
                    @if (branch.length) {
                      <ol class="branch" [attr.aria-label]="'Zweig zu ' + ($index === 0 ? r.from.name : r.to.name)">
                        @for (p of reversed(branch); track p.id) {
                          <li><mat-icon aria-hidden="true">south</mat-icon>
                            <a class="box" [class.end]="p.id === r.from.id || p.id === r.to.id" [routerLink]="['/personen', p.id]"><b>{{ p.name }}</b><span>{{ life(p) }}</span></a></li>
                        }
                      </ol>
                    }
                  }
                </div>
                @if (r.lines.length > 1) {
                  <a mat-button class="show-line" routerLink="/stammbaum" [queryParams]="{ von: r.from.id, bis: r.to.id, linie: $index + 1 }"><mat-icon>account_tree</mat-icon> Diese Linie im Stammbaum anzeigen</a>
                }
              </mat-card-content>
            </mat-card>
          }
          @if (r.moreLines > 0) { <p class="muted">Es gibt {{ r.moreLines }} weitere, entferntere Linien.</p> }

          @if (r.connection.length > 1) {
            <mat-card class="line">
              <mat-card-header><mat-card-title>Verbindung Schritt für Schritt</mat-card-title></mat-card-header>
              <mat-card-content>
                <ol class="chain">
                  @for (s of r.connection; track $index) {
                    <li>@if (s.link) { <span class="muted">deren/dessen {{ s.link }}:</span> }
                      <a class="link" [routerLink]="['/personen', s.person.id]">{{ s.person.name }}</a> <span class="muted small">{{ life(s.person) }}</span></li>
                  }
                </ol>
              </mat-card-content>
            </mat-card>
          }
        } @else { <div class="empty">Wählen Sie zwei Personen.</div> }
      } @else { <div class="empty">Bitte zuerst synchronisieren oder einen Stammbaum auswählen.</div> }
    </div>
  `,
  styles: `
    .pickers { display: grid; grid-template-columns: 1fr auto 1fr; gap: 8px; align-items: center; }
    @media (max-width: 700px) { .pickers { grid-template-columns: 1fr; justify-items: stretch; } }
    .mini { --mat-button-text-container-height: 28px; font-size: 12px; }
    .answer, .line { margin-top: 14px; }
    .headline { font: var(--mat-sys-title-large); margin: 4px 0; }
    .note { margin: 6px 0 0; }
    .show-tree, .show-line { margin-top: 12px; }
    .ancestors { text-align: center; } .row { display: flex; flex-wrap: wrap; gap: 8px; justify-content: center; margin-top: 4px; }
    .box { display: inline-flex; flex-direction: column; padding: 6px 12px; border-radius: 10px; border: 1px solid var(--mat-sys-outline-variant); text-decoration: none; color: inherit; text-align: center; max-width: 100%; overflow-wrap: anywhere; }
    .box span { font-size: 12px; color: var(--mat-sys-on-surface-variant); }
    .box.top { background: var(--mat-sys-secondary-container); } .box.end { border: 2px solid var(--mat-sys-primary); }
    .branches { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; } .branches.single { grid-template-columns: 1fr; }
    .branch { list-style: none; padding: 0; margin: 0; display: flex; flex-direction: column; align-items: center; }
    .branch li { display: flex; flex-direction: column; align-items: center; max-width: 100%; }
    .chain li { padding: 3px 0; } .who { margin-left: 8px; }
    .empty { padding: 20px; text-align: center; color: var(--mat-sys-on-surface-variant); }
    .muted { color: var(--mat-sys-on-surface-variant); } .small { font-size: 12px; }
  `,
})
export class RelationshipComponent {
  /** Query-Parameter */
  readonly a = input<string>();
  readonly b = input<string>();

  protected readonly state = inject(StateService);
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);

  protected readonly idA = signal<string | null>(null);
  protected readonly idB = signal<string | null>(null);
  protected readonly personA = signal<PickedPerson | null>(null);
  protected readonly personB = signal<PickedPerson | null>(null);
  protected readonly result = signal<Relationship | null>(null);
  protected readonly loading = signal(false);
  protected readonly failed = signal(false);
  private request: Subscription | undefined;

  protected readonly rootId = () => this.state.currentTree()?.rootPersonId ?? null;

  constructor() {
    effect(onCleanup => {
      const a = this.a() ?? null;
      const b = this.b() ?? null;
      const root = this.state.currentTree()?.rootPersonId ?? null;
      this.state.currentTreeId();
      untracked(() => {
        this.idA.set(a);
        this.idB.set(b ?? (root !== a ? root : null));
        const first = this.showName(this.idA(), this.personA);
        const second = this.showName(this.idB(), this.personB);
        this.load();
        onCleanup(() => { first?.unsubscribe(); second?.unsubscribe(); this.request?.unsubscribe(); });
      });
    });
  }

  private showName(id: string | null, target: typeof this.personA): Subscription | undefined {
    if (id && target()?.id === id) { return; }
    target.set(null);
    return id ? this.api.person(id).subscribe({ next: d => target.set({ id, name: d.summary.displayName }), error: () => target.set(null) }) : undefined;
  }

  protected pick(side: 'a' | 'b', p: PickedPerson): void {
    (side === 'a' ? this.personA : this.personB).set(p);
    this.go(side === 'a' ? p.id : this.idA(), side === 'b' ? p.id : this.idB());
  }

  protected swap(): void {
    const [a, b] = [this.personA(), this.personB()];
    this.personA.set(b);
    this.personB.set(a);
    this.go(this.idB(), this.idA());
  }

  protected useRoot(): void { this.go(this.idA(), this.rootId()); }

  private go(a: string | null, b: string | null): void {
    void this.router.navigate(['/verwandtschaft'], { queryParams: { a: a ?? undefined, b: b ?? undefined }, replaceUrl: true });
  }

  protected load(): void {
    this.request?.unsubscribe();
    this.result.set(null);
    this.failed.set(false);
    this.loading.set(false);
    const tree = this.state.currentTreeId();
    const a = this.idA();
    const b = this.idB();
    if (!tree || !a || !b) { return; }
    this.loading.set(true);
    this.request = this.api.relationship(tree, a, b).subscribe({
      next: r => { this.result.set(r); this.loading.set(false); },
      error: () => { this.failed.set(true); this.loading.set(false); },
    });
  }

  /** Vom gemeinsamen Vorfahren abwärts zur Person. */
  protected reversed(path: PersonRef[]): PersonRef[] { return [...path].reverse(); }
  protected life(p: PersonRef): string { return lifespan(p); }
}
