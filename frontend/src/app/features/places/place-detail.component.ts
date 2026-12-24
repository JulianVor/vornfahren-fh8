import { Component, DestroyRef, effect, inject, input, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { HistoricalContext, PlaceDto } from '../../core/models';
import { StateService } from '../../core/state.service';
import { CERTAINTY_LABEL } from '../../core/util';
import { DateInputComponent } from '../../shared/date-input.component';
import { GovMatchDialogComponent } from './gov-dialogs.component';

const ORIGIN_LABEL: Record<string, string> = { MANUAL: 'manuell erfasst', GOV: 'aus dem GOV übernommen', GEDCOM_IMPORT: 'aus GEDCOM-Text (ungeprüft)', SAMPLE: 'Beispieldaten' };
const CONF_LABEL: Record<string, string> = { CERTAIN: 'sicher', PROBABLE: 'wahrscheinlich', DISPUTED: 'umstritten', UNVERIFIED: 'ungeprüft' };

@Component({
  selector: 'app-place-detail',
  imports: [RouterLink, MatCardModule, MatButtonModule, MatIconModule, DateInputComponent],
  template: `
    @if (place(); as p) {
      <div class="page">
        <div class="page-header">
          <div class="grow"><h1>{{ p.modernLabel }}</h1>
            <div class="muted">{{ p.typeLabel || 'ohne Ortstyp' }} · {{ originLabel[p.origin] }}
              @if (p.latitude !== null && p.latitude !== undefined) { · {{ p.latitude }}, {{ p.longitude }} }</div></div>
          @if (state.isOwner()) {
            @if (govId(); as g) {
              <button mat-stroked-button (click)="refreshGov(g)" title="Fehlende Namen und Zugehörigkeiten aus dem GOV nachladen"><mat-icon>sync</mat-icon> GOV-Daten aktualisieren</button>
            } @else {
              <button mat-flat-button (click)="matchGov()" title="Passendes Objekt im Geschichtlichen Ortsverzeichnis suchen und alle Informationen übernehmen"><mat-icon>travel_explore</mat-icon> Mit GOV abgleichen</button>
            }
          }
        </div>

        <mat-card>
          <mat-card-header><mat-card-title>Historische Abfrage</mat-card-title></mat-card-header>
          <mat-card-content>
            <div class="row">
              <app-date-input class="grow" label="Zu welchem Datum?" name="qdate" placeholder="z. B. 1854 oder 1854-06-12" [(value)]="queryDate" />
              <button mat-flat-button (click)="ask()">Abfragen</button>
            </div>
            @if (ctx(); as c) {
              @if (c.historicalLabel) {
                <div class="answer">
                  <div class="big">{{ c.historicalLabel }}</div>
                  <div><span class="chip" [class.ok]="c.certainty === 'CERTAIN'" [class.warn]="c.certainty !== 'CERTAIN'">{{ certaintyLabel[c.certainty] }}</span></div>
                  @if (c.historicalChain.length) {
                    <div class="muted small">Zugehörigkeit zum Zeitpunkt:
                      @for (l of c.historicalChain; track l.placeId) { {{ l.name }}{{ l.evidence === 'POSSIBLE' ? ' (möglich)' : '' }}{{ $last ? '' : ' → ' }} }</div>
                  }
                </div>
              }
              <div class="muted">Heutige Bezeichnung: <b>{{ c.modernLabel }}</b></div>
              @for (n of c.notes; track n) { <div class="note"><mat-icon inline>info</mat-icon> {{ n }}</div> }
              @for (k of c.conflicts; track k.message) { <div class="note warn"><mat-icon inline>warning</mat-icon> {{ k.message }}</div> }
            }
          </mat-card-content>
        </mat-card>

        <mat-card>
          <mat-card-header><mat-card-title>Namen</mat-card-title></mat-card-header>
          <mat-card-content>
            @for (n of p.names; track n.id) {
              <div class="entry">
                <div class="grow"><b>{{ n.name }}</b> <span class="muted small lang">{{ n.language }} · {{ n.type === 'OFFICIAL' ? 'amtlich' : n.type.toLowerCase() }}</span>
                  <div class="small">{{ period(n.validity, n.period) }}
                    <span class="chip" [class.warn]="n.confidence !== 'CERTAIN'">{{ conf[n.confidence] }}</span>
                    @if (n.origin !== 'MANUAL') { <span class="chip">{{ originLabel[n.origin] }}</span> }</div>
                  @if (n.note) { <div class="small muted">{{ n.note }}</div> }</div>
              </div>
            }
          </mat-card-content>
        </mat-card>

        <mat-card>
          <mat-card-header><mat-card-title>Zugehörigkeit (politisch / Verwaltung)</mat-card-title></mat-card-header>
          <mat-card-content>
            @for (a of p.affiliations; track a.id) {
              <div class="entry">
                <div class="grow"><a class="link" [routerLink]="['/orte', a.parentPlaceId]"><b>{{ a.parentName }}</b></a>
                  <span class="muted small"> · {{ a.kindLabel }}</span>
                  <div class="small">{{ period(a.validity, a.period) }}
                    <span class="chip" [class.warn]="a.confidence !== 'CERTAIN'">{{ conf[a.confidence] }}</span>
                    @if (a.origin !== 'MANUAL') { <span class="chip">{{ originLabel[a.origin] }}</span> }</div>
                  @if (a.note) { <div class="small muted">{{ a.note }}</div> }</div>
              </div>
            } @empty { <div class="muted">Keine Zugehörigkeit erfasst – für die historische Ansicht wird dann nichts angenommen.</div> }
          </mat-card-content>
        </mat-card>

        <mat-card>
          <mat-card-header><mat-card-title>Ortsgeschichte</mat-card-title></mat-card-header>
          <mat-card-content>
            @for (h of p.history; track h.id) {
              <div class="entry"><div class="grow"><b>{{ h.eventLabel }}</b> <span class="muted">{{ h.date }}</span>
                <div class="small">{{ h.description }} @if (h.relatedPlaceName) { <span class="muted"> → {{ h.relatedPlaceName }}</span> }</div></div></div>
            } @empty { <div class="muted">Keine Einträge.</div> }
          </mat-card-content>
        </mat-card>

        <div class="two">
          <mat-card>
            <mat-card-header><mat-card-title>Kennungen</mat-card-title></mat-card-header>
            <mat-card-content>
              @for (e of p.externalIds; track e.id) {
                <div class="entry"><div class="grow"><b>{{ e.system }}</b> {{ e.identifier }}
                  @if (e.uri) { <a class="link small" [href]="e.uri" target="_blank" rel="noopener noreferrer"> öffnen</a> }</div></div>
              } @empty { <div class="muted">Keine externen Kennungen.</div> }
            </mat-card-content>
          </mat-card>
          <mat-card>
            <mat-card-header><mat-card-title>Quellen und Lizenz</mat-card-title></mat-card-header>
            <mat-card-content>
              @for (s of p.sources; track s.id) {
                <div class="entry"><div class="grow small">{{ s.reference }}
                  @if (s.url) { <a class="link" [href]="s.url" target="_blank" rel="noopener noreferrer">{{ s.url }}</a> }
                  @if (s.attribution) { <div class="muted">{{ s.attribution }}</div> }</div></div>
              } @empty { <div class="muted">Keine Quellen angegeben.</div> }
            </mat-card-content>
          </mat-card>
        </div>

        @if (p.notes) {
          <mat-card>
            <mat-card-header><mat-card-title>Notizen</mat-card-title></mat-card-header>
            <mat-card-content><p class="notes">{{ p.notes }}</p></mat-card-content>
          </mat-card>
        }
      </div>
    }
  `,
  styles: `
    .entry { display: flex; align-items: center; gap: 4px; padding: 6px 0; border-bottom: 1px solid var(--mat-sys-outline-variant); }
    .lang { margin-left: 8px; }
    .entry:last-child { border-bottom: 0; } .small { font-size: 12px; } mat-card-header { align-items: center; }
    .two { display: grid; grid-template-columns: repeat(auto-fit, minmax(300px, 1fr)); gap: 16px; }
    .answer { margin: 12px 0; } .big { font: var(--mat-sys-headline-small); }
    .notes { white-space: pre-line; margin: 0; }
    .note { margin-top: 6px; color: var(--mat-sys-on-surface-variant); } .note.warn { color: var(--mat-sys-error); }
  `,
})
export class PlaceDetailComponent {
  private readonly api = inject(ApiService);
  private readonly dialog = inject(MatDialog);
  protected readonly state = inject(StateService);
  private readonly destroyRef = inject(DestroyRef);
  private contextRequest?: Subscription;

  readonly id = input.required<string>();
  protected readonly place = signal<PlaceDto | null>(null);
  protected readonly ctx = signal<HistoricalContext | null>(null);
  protected readonly originLabel = ORIGIN_LABEL;
  protected readonly conf = CONF_LABEL;
  protected readonly certaintyLabel = CERTAINTY_LABEL;
  protected readonly queryDate = signal('');

  constructor() {
    effect(onCleanup => {
      const id = this.id();
      this.place.set(null);
      this.ctx.set(null);
      this.queryDate.set('');
      const request = untracked(() => this.api.place(id).subscribe(p => { this.state.selectTree(p.treeId); this.apply(p); }));
      onCleanup(() => { request.unsubscribe(); this.contextRequest?.unsubscribe(); });
    });
  }

  private apply(p: PlaceDto): void {
    if (this.destroyRef.destroyed || p.id !== this.id()) { return; }
    this.place.set(p);
    if (this.ctx() || this.queryDate()) { this.ask(); }
  }

  protected govId(): string | null {
    return this.place()?.externalIds.find(e => e.system === 'GOV')?.identifier ?? null;
  }

  protected matchGov(): void {
    const p = this.place()!;
    this.dialog.open<GovMatchDialogComponent, { placeId: string; label: string }, PlaceDto>(GovMatchDialogComponent,
      { data: { placeId: p.id, label: p.modernLabel }, maxWidth: '96vw' }).afterClosed().subscribe(updated => { if (updated) { this.apply(updated); } });
  }

  protected refreshGov(govId: string): void {
    this.api.govApplyPlace(this.id(), govId).subscribe(p => this.apply(p));
  }

  protected period(validity: string, p: { from?: string; to?: string }): string {
    if (validity === 'UNDATED') { return 'ohne Zeitangabe (nicht als historisch belegt gewertet)'; }
    if (!p.from && !p.to) { return 'zeitlich unbegrenzt'; }
    return `${p.from ? 'ab ' + p.from : 'bis'}${p.to ? (p.from ? ' bis ' : ' ') + p.to : ''}`;
  }

  protected ask(): void {
    this.contextRequest?.unsubscribe();
    this.contextRequest = this.api.placeContext(this.id(), this.queryDate().trim() || undefined)
      .pipe(takeUntilDestroyed(this.destroyRef)).subscribe(c => this.ctx.set(c));
  }
}
