import { DatePipe } from '@angular/common';
import { Component, effect, inject, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { Member, NewInvitation, OpenInvitation } from '../../core/models';
import { StateService } from '../../core/state.service';
import { confirmDialog } from '../../shared/confirm-dialog.component';

/** Wer den aktuellen Stammbaum sehen darf, und Einladungen dazu. Nur für den Besitzer. */
@Component({
  selector: 'app-access',
  imports: [DatePipe, FormsModule, MatButtonModule, MatCardModule, MatFormFieldModule, MatIconModule, MatInputModule],
  template: `
    <mat-card>
      <mat-card-header><mat-card-title>Familienzugang</mat-card-title></mat-card-header>
      <mat-card-content>
        <p class="muted">Eingeladene sehen „{{ state.currentTree()?.name }}“ mit allen Daten, auch die lebender Personen. Sie können nichts
          ändern, nicht synchronisieren und niemanden einladen.</p>

        @for (m of members(); track m.accountId) {
          <div class="entry">
            <div class="grow"><b>{{ m.name }}</b> <span class="chip" [class.ok]="m.role === 'OWNER'">{{ m.role === 'OWNER' ? 'Besitzer' : 'Familie' }}</span>
              <div class="muted small">{{ m.email }}</div></div>
            @if (m.role === 'MEMBER') { <button mat-icon-button (click)="remove(m)" aria-label="Zugang entziehen"><mat-icon>person_remove</mat-icon></button> }
          </div>
        }
        @for (i of invitations(); track i.id) {
          <div class="entry">
            <div class="grow">{{ i.name }} <span class="chip">eingeladen</span>
              <div class="muted small">Link gültig bis {{ i.expiresAt | date: 'dd.MM.yyyy' }}</div></div>
            <button mat-button (click)="revoke(i)">Zurückziehen</button>
          </div>
        }

        <form class="invite" (ngSubmit)="invite()">
          <mat-form-field class="grow" subscriptSizing="dynamic"><mat-label>Für wen ist die Einladung?</mat-label>
            <input matInput [(ngModel)]="name" name="inviteName" maxlength="100" placeholder="z. B. Oma" autocomplete="off"></mat-form-field>
          <button mat-flat-button type="submit" [disabled]="busy() || !name.trim()"><mat-icon>person_add</mat-icon> Einladungslink erzeugen</button>
        </form>

        @if (created(); as c) {
          <div class="link-box" role="status">
            <p>Link für <b>{{ c.name }}</b>. Schicken Sie ihn selbst weiter, zum Beispiel per E-Mail oder Messenger. Er gilt 14 Tage und nur einmal
              und wird nur jetzt angezeigt.</p>
            <div class="invite">
              <input class="grow url" readonly [value]="link(c)" aria-label="Einladungslink" (focus)="select($event)">
              <button mat-stroked-button type="button" (click)="copy(c)"><mat-icon>content_copy</mat-icon> {{ copied() ? 'Kopiert' : 'Kopieren' }}</button>
            </div>
            @if (onlyHere) { <p class="muted small">Die Anwendung läuft zurzeit nur auf diesem Rechner. Auf anderen Geräten funktioniert der Link erst,
              wenn sie auf einem Server steht.</p> }
          </div>
        }
      </mat-card-content>
    </mat-card>
  `,
  styles: `
    .entry { display: flex; align-items: center; gap: 8px; padding: 8px 0; border-bottom: 1px solid var(--mat-sys-outline-variant); }
    .invite { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-top: 16px; }
    .invite .grow { flex: 1; min-width: 220px; }
    .link-box { margin-top: 12px; padding: 12px; border-radius: 12px; background: var(--mat-sys-secondary-container); }
    .link-box .invite { margin-top: 0; }
    .url { padding: 8px; border: 1px solid var(--mat-sys-outline); border-radius: 8px; background: var(--mat-sys-surface); color: inherit; }
    .small { font-size: 12px; }
  `,
})
export class AccessComponent {
  protected readonly state = inject(StateService);
  private readonly api = inject(ApiService);
  private readonly dialog = inject(MatDialog);

  protected name = '';
  protected readonly busy = signal(false);
  protected readonly copied = signal(false);
  protected readonly members = signal<Member[]>([]);
  protected readonly invitations = signal<OpenInvitation[]>([]);
  protected readonly created = signal<NewInvitation | null>(null);
  protected readonly onlyHere = ['localhost', '127.0.0.1', '[::1]'].includes(location.hostname);

  constructor() {
    effect(() => {
      this.state.currentTreeId();
      untracked(() => {
        this.members.set([]);
        this.invitations.set([]);
        this.created.set(null);
        void this.load();
      });
    });
  }

  protected link(c: NewInvitation): string { return `${location.origin}/einladung#${c.token}`; }

  protected select(event: Event): void { (event.target as HTMLInputElement).select(); }

  protected async copy(c: NewInvitation): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.link(c));
      this.copied.set(true);
    } catch {
      // ohne Zwischenablage bleibt das Feld zum Markieren
    }
  }

  protected async invite(): Promise<void> {
    const tree = this.state.currentTreeId();
    if (!tree || !this.name.trim() || this.busy()) { return; }
    this.busy.set(true);
    try {
      this.created.set(await firstValueFrom(this.api.invite(tree, this.name.trim())));
      this.copied.set(false);
      this.name = '';
      await this.load();
    } finally {
      this.busy.set(false);
    }
  }

  protected async revoke(i: OpenInvitation): Promise<void> {
    const tree = this.state.currentTreeId();
    if (!tree) { return; }
    await firstValueFrom(this.api.revokeInvitation(tree, i.id));
    if (this.created()?.id === i.id) { this.created.set(null); }
    await this.load();
  }

  protected async remove(m: Member): Promise<void> {
    const tree = this.state.currentTreeId();
    if (!tree || !await confirmDialog(this.dialog, { title: 'Zugang entziehen?', danger: true, confirmLabel: 'Entziehen',
      message: `${m.name} (${m.email}) sieht den Stammbaum dann nicht mehr. Hat die Person keinen anderen Stammbaum, wird ihr Konto gelöscht.` })) {
      return;
    }
    await firstValueFrom(this.api.removeMember(tree, m.accountId));
    await this.load();
  }

  private async load(): Promise<void> {
    const tree = this.state.currentTreeId();
    if (!tree) { return; }
    const [members, invitations] = await Promise.all([firstValueFrom(this.api.members(tree)), firstValueFrom(this.api.invitations(tree))]);
    if (tree !== this.state.currentTreeId()) { return; }
    this.members.set(members);
    this.invitations.set(invitations);
  }
}
