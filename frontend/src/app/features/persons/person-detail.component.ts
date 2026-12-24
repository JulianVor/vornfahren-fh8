import { Component, DestroyRef, afterRenderEffect, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { Certainty, PartnerFamily, PersonDetail, PlaceRef, Relationship, Associations, Participant } from '../../core/models';
import { StateService } from '../../core/state.service';
import { CERTAINTY_LABEL, SEX_LABEL, lifespan, placeLabel, placeLabelOther } from '../../core/util';
import { PlaceModeComponent } from '../../shared/place-mode.component';
import { LifeJourneyComponent } from '../map/life-journey.component';

const KIND_ICON: Record<string, string> = { OWN: 'event', FAMILY: 'favorite', CHILD_BIRTH: 'child_care', RELATIVE_DEATH: 'sentiment_dissatisfied' };

@Component({
  selector: 'app-person-detail',
  imports: [RouterLink, MatCardModule, MatButtonModule, MatIconModule, MatTooltipModule, LifeJourneyComponent, PlaceModeComponent],
  template: `
    @if (detail(); as d) {
      <div class="page">
        <div class="page-header profile-header">
          <div class="identity">
            @if (photo(); as ph) { <img class="avatar" [src]="ph" alt="Foto von {{ d.summary.displayName }}"> }
            <div>
              <h1>{{ d.summary.displayName }}</h1>
              <div class="muted">{{ sexLabel[d.summary.sex] }} {{ life() ? '· ' + life() : '' }}</div>
              @if (isRoot()) { <span class="chip ok">Wurzelperson</span> }
              @else if (toRoot(); as rel) {
                <div><a class="link" routerLink="/verwandtschaft" [queryParams]="{ a: d.summary.id, b: rel.to.id }">{{ rel.summary }}</a></div>
              }
            </div>
          </div>
          <nav class="section-links" aria-label="Abschnitte im Personenprofil">
            <a mat-button [href]="'personen/' + d.summary.id + '#familie'">Familie</a>
            <a mat-button [href]="'personen/' + d.summary.id + '#lebenslauf'">Lebenslauf</a>
            <a mat-button [href]="'personen/' + d.summary.id + '#quellen'">Quellen</a>
          </nav>
          <div class="profile-actions">
            <a mat-stroked-button routerLink="/verwandtschaft" [queryParams]="{ a: d.summary.id }"><mat-icon>family_restroom</mat-icon> Verwandtschaft</a>
            <a mat-stroked-button [routerLink]="['/stammbaum', d.summary.id]"><mat-icon>account_tree</mat-icon> Im Stammbaum</a>
            @if (!isRoot()) { <button mat-stroked-button (click)="makeRoot()"><mat-icon>star</mat-icon> Als Wurzelperson festlegen</button> }
          </div>
        </div>

        <div class="cols">
          <div class="col">
            <mat-card>
              <mat-card-header><mat-card-title>Stammdaten</mat-card-title></mat-card-header>
              <mat-card-content>
                @if (places().length) { <app-place-mode /> }
                <dl>
                  @for (n of d.names; track n.id) {
                    <dt>{{ n.typeLabel }}{{ n.primary ? ' (Hauptname)' : '' }}</dt>
                    <dd>{{ nameText(n) }}</dd>
                  }
                  @for (e of lifeEvents(); track e.id) {
                    <dt>{{ e.typeLabel }}</dt>
                    <dd>{{ e.date?.original }} <span class="muted">{{ placeText(e.place) ? '· ' + placeText(e.place) : '' }}</span></dd>
                  }
                </dl>
                @if (d.notes) {
                  <h4>Notizen</h4>
                  <p class="notes">{{ d.notes }}</p>
                }
              </mat-card-content>
            </mat-card>

            <mat-card id="lebenslauf" tabindex="-1" aria-label="Lebenslauf">
              <mat-card-header><mat-card-title>Lebenslauf</mat-card-title></mat-card-header>
              <mat-card-content>
                @if (!d.timeline.length) { <div class="empty">Noch keine Ereignisse erfasst.</div> }
                <ol class="timeline">
                  @for (t of d.timeline; track $index) {
                    <li [class.related]="t.kind !== 'OWN'">
                      <mat-icon class="ti">{{ icon(t.kind) }}</mat-icon>
                      <div class="tdate">{{ t.dateOriginal || '–' }}</div>
                      <div class="tbody">
                        <div>{{ t.label }}</div>
                        @if (t.event?.place; as pl) {
                          <div class="muted small" [matTooltip]="tip(pl)">{{ placeText(pl) }}
                            @if (state.displayMode() === 'historic' && pl.placeId) { <span class="chip" [class.warn]="pl.certainty !== 'CERTAIN'">{{ certainty(pl.certainty) }}</span> }
                          </div>
                        }
                      </div>
                    </li>
                  }
                </ol>
              </mat-card-content>
            </mat-card>

            <mat-card>
              <mat-card-header><mat-card-title>Ereignisse</mat-card-title></mat-card-header>
              <mat-card-content>
                @for (e of d.events; track e.id) {
                  <div class="event">
                    <div class="grow">
                      <b>{{ e.typeLabel }}{{ e.customType ? ' – ' + e.customType : '' }}</b>
                      @if (e.description) { <span>: {{ e.description }}</span> }
                      <div class="muted small">{{ e.date?.original }}
                        @if (e.date && !e.date.parsed) { <span class="chip warn" matTooltip="Als Text gespeichert, nicht sortierbar">Text</span> }
                        @if (placeText(e.place)) { · <span [matTooltip]="tip(e.place!)">{{ placeText(e.place) }}</span> }
                      </div>
                      @if (e.notes) { <div class="small">{{ e.notes }}</div> }
                      @if (participantsOf(e.id); as people) {
                        <div class="small participants">
                          @for (p of people; track p.personId + p.role) { <span>{{ p.roleLabel }}: <a class="link" [routerLink]="['/personen', p.personId]">{{ p.name }}</a></span> }
                        </div>
                      }
                    </div>
                  </div>
                } @empty { <div class="empty">Keine Ereignisse.</div> }
              </mat-card-content>
            </mat-card>
          </div>

          <div class="col">
            @if (associations()?.participations?.length) {
              <mat-card>
                <mat-card-header><mat-card-title>Patenschaften und Beteiligungen</mat-card-title></mat-card-header>
                <mat-card-content>
                  @for (p of associations()!.participations; track p.eventId + p.role) {
                    <div class="event">
                      <div class="grow">
                        <b>{{ p.roleLabel }}</b> bei: {{ p.eventLabel }} von
                        @for (o of p.owners; track o.personId; let last = $last) { <a class="link" [routerLink]="['/personen', o.personId]">{{ o.name }}</a>{{ last ? '' : ' und ' }} }
                        <div class="muted small">{{ p.date }}{{ p.date && p.place ? ' · ' : '' }}{{ p.place }}</div>
                      </div>
                    </div>
                  }
                  <p class="muted small">Eine Patenschaft ist keine Verwandtschaft.</p>
                </mat-card-content>
              </mat-card>
            }
            <mat-card id="familie" tabindex="-1" aria-label="Familie">
              <mat-card-header><mat-card-title>Familie</mat-card-title></mat-card-header>
              <mat-card-content>
                <h4>Eltern</h4>
                @for (f of d.relatives.parentFamilies; track f.familyId) {
                  <div class="rel-group">
                    @if (f.relation !== 'BIRTH') { <span class="chip">{{ f.relationLabel }}</span> }
                    @for (p of f.parents; track p.id) { <a class="link person" [routerLink]="['/personen', p.id]">{{ p.displayName }} <span class="muted small">{{ life(p) }}</span></a> }
                    @if (f.parents.length < 2) { <span class="muted small">weiterer Elternteil unbekannt</span> }
                  </div>
                } @empty { <div class="muted small">Keine Eltern erfasst.</div> }

                <h4>Partner</h4>
                @for (f of d.relatives.partnerFamilies; track f.familyId) {
                  <div class="rel-group">
                    @if (f.partner; as p) { <a class="link person" [routerLink]="['/personen', p.id]">{{ p.displayName }} <span class="muted small">{{ life(p) }}</span></a> }
                    @else { <span class="muted">Partner unbekannt</span> }
                    <div class="muted small">
                      {{ f.statusLabel !== 'Unbekannt' ? f.statusLabel : '' }}
                      @if (f.marriage) { · ⚭ {{ f.marriage.date?.original }} {{ placeText(f.marriage.place) }} }
                      @if (f.divorce) { · geschieden {{ f.divorce.date?.original }} }
                    </div>
                  </div>
                } @empty { <div class="muted small">Keine Partner erfasst.</div> }

                <h4>Kinder</h4>
                @for (f of d.relatives.partnerFamilies; track f.familyId) {
                  @if (f.children.length) {
                    <div class="rel-group">
                      @if (d.relatives.partnerFamilies.length > 1) { <span class="muted small">{{ f.partner ? 'mit ' + f.partner.displayName : 'mit unbekanntem Partner' }}</span> }
                      @for (c of f.children; track c.person.id) {
                        <a class="link person" [routerLink]="['/personen', c.person.id]">{{ c.person.displayName }} <span class="muted small">{{ life(c.person) }}</span>
                          @if (c.relation !== 'BIRTH') { <span class="chip">{{ c.relationLabel }}</span> }</a>
                      }
                    </div>
                  }
                }
                @if (!childCount(d.relatives.partnerFamilies)) { <div class="muted small">Keine Kinder erfasst.</div> }

                @if (d.relatives.siblings.length) {
                  <h4>Geschwister</h4>
                  <div class="rel-group">
                    @for (s of d.relatives.siblings; track s.person.id) {
                      <a class="link person" [routerLink]="['/personen', s.person.id]">{{ s.person.displayName }} <span class="muted small">{{ life(s.person) }}</span>
                        @if (s.type === 'HALF') { <span class="chip">Halbgeschwister</span> }</a>
                    }
                  </div>
                }
                @if (d.relatives.stepParents.length) {
                  <h4>Stiefeltern</h4>
                  <div class="rel-group">
                    @for (p of d.relatives.stepParents; track p.id) { <a class="link person" [routerLink]="['/personen', p.id]">{{ p.displayName }}</a> }
                  </div>
                }
              </mat-card-content>
            </mat-card>

            <mat-card>
              <mat-card-header><mat-card-title>Orte</mat-card-title></mat-card-header>
              <mat-card-content>
                @for (p of places(); track p.key) {
                  <div class="place">
                    @if (p.ref.placeId) { <a class="link" [routerLink]="['/orte', p.ref.placeId]">{{ placeText(p.ref) }}</a> } @else { {{ p.ref.original }} }
                    <span class="muted small"> · {{ p.what }}</span>
                    @if (placeLabelOther(p.ref) && placeLabelOther(p.ref) !== placeText(p.ref)) {
                      <div class="muted small">{{ state.displayMode() === 'historic' ? 'Heute' : 'Historisch' }}: {{ placeLabelOther(p.ref) }}</div>
                    }
                  </div>
                } @empty { <div class="muted small">Keine Orte erfasst.</div> }
              </mat-card-content>
            </mat-card>

            <mat-card id="quellen" tabindex="-1" aria-label="Quellen">
              <mat-card-header><mat-card-title>Quellen</mat-card-title></mat-card-header>
              <mat-card-content>
                @for (c of d.citations; track c.id) {
                  <div class="event">
                    <div class="grow"><b>{{ c.sourceTitle }}</b>
                      <div class="muted small">{{ citationContext(c) }}{{ c.page ? ' · ' + c.page : '' }} {{ c.quality !== null && c.quality !== undefined ? '· Qualität ' + c.quality : '' }}</div>
                      @if (c.dataText) { <div class="small quote">{{ c.dataText }}</div> }
                      @if (c.media.length) {
                        <div class="docs">
                          @for (m of c.media; track m.id) {
                            @if (m.hasFile && m.url) {
                              <a class="doc" [href]="m.url" target="_blank" rel="noopener" [matTooltip]="m.title || m.originalFileRef || ''">
                                @if (m.image) { <img [src]="m.url" [alt]="m.title ?? 'Dokument'" loading="lazy"> } @else { <mat-icon>description</mat-icon> }
                                <span>{{ m.title || m.originalFileRef }}</span></a>
                            } @else {
                              <span class="doc missing" [matTooltip]="m.originalFileRef || ''"><mat-icon>link_off</mat-icon><span>{{ m.title || 'Datei fehlt' }}</span></span>
                            }
                          }
                        </div>
                      }
                    </div>
                  </div>
                } @empty { <div class="muted small">Keine Quellenangaben.</div> }
              </mat-card-content>
            </mat-card>

            <mat-card>
              <mat-card-header><mat-card-title>Fotos und Dokumente</mat-card-title></mat-card-header>
              <mat-card-content>
                <div class="gallery">
                  @for (m of d.media; track m.id) {
                    <div class="media">
                      @if (m.hasFile && m.image) { <a [href]="m.url" target="_blank" rel="noopener"><img [src]="m.url" [alt]="m.title ?? 'Foto'"></a> }
                      @else if (m.hasFile) { <a [href]="m.url" target="_blank" rel="noopener"><mat-icon class="big">description</mat-icon></a> }
                      @else { <mat-icon class="big muted">link_off</mat-icon> }
                      <div class="small">{{ m.title || m.originalFileRef }}</div>
                      @if (!m.hasFile) {
                        <div class="muted small">Datei fehlt – den Bilderordner können Sie unter <a class="link" routerLink="/einstellungen">Einstellungen</a> angeben.</div>
                      } @else if (m.primary) { <span class="chip ok">Hauptfoto</span> }
                    </div>
                  } @empty { <div class="muted small">Keine Medien.</div> }
                </div>
              </mat-card-content>
            </mat-card>
          </div>
        </div>
        <app-life-journey class="journey" [personId]="d.summary.id" />
      </div>
    } @else if (error()) {
      <div class="page"><div class="empty">Die Person konnte nicht geladen werden. <a class="link" routerLink="/personen">Zur Personenliste</a></div></div>
    } @else {
      <div class="page"><div class="empty">Lade …</div></div>
    }
  `,
  styles: `
    .journey { display: block; margin-top: 16px; }
    .profile-header { display: grid; grid-template: "identity actions" auto "sections sections" auto / minmax(0, 1fr) auto; gap: 4px 8px; }
    .identity { grid-area: identity; display: flex; gap: 12px; align-items: center; overflow-wrap: anywhere; }
    .section-links { grid-area: sections; display: flex; gap: 4px; flex-wrap: wrap; }
    .profile-actions { grid-area: actions; display: flex; gap: 8px; flex-wrap: wrap; }
    @media (max-width: 1100px) {
      .profile-header { grid-template: "identity" auto "sections" auto "actions" auto / minmax(0, 1fr); margin-bottom: 12px; }
    }
    @media (max-width: 600px) {
      .col dl { grid-template-columns: minmax(0, 2fr) minmax(0, 3fr); overflow-wrap: anywhere; }
    }
    mat-card[id] { scroll-margin-top: 72px; }
    .cols { display: grid; grid-template-columns: minmax(0, 1.2fr) minmax(0, 1fr); gap: 16px; align-items: start; }
    @media (max-width: 960px) { .cols { grid-template-columns: 1fr; } }
    .avatar { width: 72px; height: 72px; object-fit: cover; border-radius: 50%; }
    mat-card-header { align-items: center; padding-bottom: 4px; }
    dl { display: grid; grid-template-columns: max-content 1fr; gap: 4px 16px; margin: 0 0 12px; }
    dt { color: var(--mat-sys-on-surface-variant); } dd { margin: 0; }
    h4 { margin: 14px 0 4px; font: var(--mat-sys-title-small); display: flex; align-items: center; gap: 4px; }
    .small { font-size: 12px; }
    .notes { white-space: pre-line; margin: 0; }
    .timeline { list-style: none; margin: 0; padding: 0 0 0 4px; border-left: 2px solid var(--mat-sys-outline-variant); }
    .timeline li { display: grid; grid-template-columns: 24px 110px 1fr; gap: 8px; align-items: start; padding: 6px 0 6px 0; margin-left: -13px; }
    .timeline li.related { opacity: .75; }
    .ti { font-size: 20px; background: var(--mat-sys-surface); color: var(--mat-sys-primary); }
    .tdate { color: var(--mat-sys-on-surface-variant); font-size: 13px; }
    .event { display: flex; align-items: center; gap: 4px; padding: 6px 0; border-bottom: 1px solid var(--mat-sys-outline-variant); }
    .event:last-child { border-bottom: 0; }
    .participants { display: flex; flex-wrap: wrap; gap: 2px 12px; }
    .rel-group { display: flex; flex-direction: column; gap: 2px; padding: 4px 0 8px 8px; border-left: 3px solid var(--mat-sys-secondary-container); margin-bottom: 6px; }
    .kids { display: flex; flex-direction: column; gap: 2px; padding-left: 16px; margin-top: 4px; }
    .person { display: inline-flex; gap: 6px; align-items: baseline; flex-wrap: wrap; }
    .quote { font-style: italic; color: var(--mat-sys-on-surface-variant); }
    .gallery { display: grid; grid-template-columns: repeat(auto-fill, minmax(120px, 1fr)); gap: 12px; }
    .media { text-align: center; } .media img { width: 100%; height: 100px; object-fit: cover; border-radius: 8px; }
    .big { font-size: 56px; width: 56px; height: 56px; }
    .place { padding: 4px 0; }
    .docs { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 6px; }
    .doc { display: inline-flex; align-items: center; gap: 4px; max-width: 220px; padding: 2px 8px 2px 2px; border-radius: 8px;
      background: var(--mat-sys-surface-container); color: inherit; text-decoration: none; font-size: 12px; }
    .doc img { width: 40px; height: 40px; object-fit: cover; border-radius: 6px; }
    .doc span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .doc.missing { opacity: .6; padding-left: 8px; }
  `,
})
export class PersonDetailComponent {
  private readonly api = inject(ApiService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly fragment = toSignal(inject(ActivatedRoute).fragment);
  protected readonly state = inject(StateService);

  /** Route-Parameter (withComponentInputBinding). */
  readonly id = input.required<string>();

  protected readonly detail = signal<PersonDetail | null>(null);
  private readonly displayedId = computed(() => this.detail()?.summary.id);
  /** Verwandtschaft dieser Person zur Wurzelperson (nur wenn eine festgelegt ist und eine Verbindung besteht) */
  protected readonly toRoot = signal<Relationship | null>(null);
  protected readonly associations = signal<Associations | null>(null);
  private readonly rootPersonId = computed(() => this.state.currentTree()?.rootPersonId ?? null);
  protected readonly isRoot = computed(() => !!this.rootPersonId() && this.rootPersonId() === this.id());
  protected readonly error = signal(false);
  protected readonly sexLabel = SEX_LABEL;

  protected readonly lifeEvents = computed(() => (this.detail()?.events ?? []).filter(e => e.type === 'BIRT' || e.type === 'DEAT'));
  protected readonly life = (p?: { birthYear?: number; deathYear?: number; birthDate?: string; deathDate?: string }) => lifespan(p ?? this.detail()?.summary ?? {});
  protected readonly photo = computed(() => this.detail()?.media.find(m => m.primary && m.hasFile && m.image)?.url ?? null);
  protected readonly places = computed(() => {
    const out: { key: string; ref: PlaceRef; what: string }[] = [];
    const seen = new Set<string>();
    for (const e of this.detail()?.events ?? []) {
      if (!e.place) { continue; }
      const key = (e.place.placeId ?? e.place.original ?? '') + '|' + e.typeLabel;
      if (!seen.has(key)) { seen.add(key); out.push({ key, ref: e.place, what: e.typeLabel + (e.date ? ' ' + e.date.original : '') }); }
    }
    return out;
  });

  private readonly associationEffect = effect(() => {
    const id = this.id();
    untracked(() => {
      this.associations.set(null);
      this.api.associations(id).subscribe({ next: a => { if (this.id() === id) { this.associations.set(a); } }, error: () => undefined });
    });
  });

  protected participantsOf(eventId: string): Participant[] | null {
    return this.associations()?.onOwnEvents.find(e => e.eventId === eventId)?.participants ?? null;
  }

  private readonly kinshipEffect = effect(() => {
    const root = this.rootPersonId();
    const id = this.id();
    const tree = this.detail()?.summary.treeId;
    untracked(() => {
      this.toRoot.set(null);
      if (root && tree && root !== id && this.detail()?.summary.id === id) {
        this.api.relationship(tree, id, root).subscribe({ next: r => this.toRoot.set(r.kind === 'NONE' ? null : r), error: () => undefined });
      }
    });
  });

  constructor() {
    effect(() => {
      const id = this.id();
      this.detail.set(null);
      this.error.set(false);
      this.load(id);
    });
    afterRenderEffect(() => {
      const id = this.displayedId();
      const anchor = this.fragment();
      if (id && anchor && ['familie', 'lebenslauf', 'quellen'].includes(anchor)) {
        document.getElementById(anchor)?.scrollIntoView({ block: 'start' });
      }
    });
  }

  protected placeText(p?: PlaceRef): string { return placeLabel(p, this.state.displayMode()); }
  protected placeLabelOther(p?: PlaceRef): string { return placeLabelOther(p, this.state.displayMode()); }
  protected certainty(c: Certainty): string { return CERTAINTY_LABEL[c]; }
  /** Woran die Quellenangabe hängt (Ereignis der Person oder die Person selbst). */
  protected citationContext(c: { eventId?: string }): string {
    const e = this.detail()?.events.find(x => x.id === c.eventId);
    return e ? `${e.typeLabel}${e.date ? ' ' + e.date.original : ''}` : 'Person';
  }
  protected icon(kind: string): string { return KIND_ICON[kind] ?? 'event'; }
  protected childCount(fams: PartnerFamily[]): number { return fams.reduce((n, f) => n + f.children.length, 0); }

  protected nameText(n: { prefix?: string; given?: string; surname?: string; suffix?: string; nickname?: string }): string {
    return [n.prefix, n.given, n.surname, n.suffix].filter(Boolean).join(' ') + (n.nickname ? ` („${n.nickname}“)` : '');
  }

  /** Tooltip: beide Anzeigearten + Hinweise zur Gewissheit. */
  protected tip(p: PlaceRef): string {
    const parts = [`Original: ${p.original ?? '–'}`];
    if (p.historicalLabel) { parts.push(`Historisch: ${p.historicalLabel}`); }
    if (p.modernLabel) { parts.push(`Heute: ${p.modernLabel}`); }
    parts.push(...(p.notes ?? []));
    return parts.join('\n');
  }

  private load(id: string): void {
    this.api.person(id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: d => {
        if (id !== this.id()) { return; }
        if (d.summary.treeId !== this.state.currentTreeId()) {
          // Ein direkter Link kann zu einer Person in einem anderen Stammbaum führen.
          this.state.selectTree(d.summary.treeId);
        }
        this.detail.set(d);
        this.error.set(false);
      },
      error: () => { if (id === this.id()) { this.error.set(true); } },
    });
  }

  protected async makeRoot(): Promise<void> {
    const tree = this.state.currentTreeId();
    if (!tree) { return; }
    await firstValueFrom(this.api.setRootPerson(tree, this.id()));
    await this.state.loadTrees();
  }
}
