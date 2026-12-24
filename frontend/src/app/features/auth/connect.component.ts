import { Component, OnInit, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { ActivatedRoute } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { errorMessage } from '../../core/error.interceptor';
import { ConnectRequest } from '../../core/models';
import { StateService } from '../../core/state.service';

/** Die Seite, die das Family-Historian-Plugin im Browser öffnet: Der Besitzer erlaubt nach Vergleich des Codes. */
@Component({
  selector: 'app-connect',
  imports: [MatButtonModule, MatCardModule, MatIconModule],
  template: `
    <div class="connect">
      <div class="brand"><mat-icon>account_tree</mat-icon><span>Vornfahren FH</span></div>
      <mat-card>
        <mat-card-header><mat-card-title>Family Historian verbinden</mat-card-title></mat-card-header>
        <mat-card-content>
          @if (request(); as r) {
            @if (!r.allowed) {
              <p>Family Historian verbinden kann nur, wem ein Stammbaum gehört.</p>
              <a mat-button href="/">Zur Übersicht</a>
            } @else if (r.approved) {
              <p role="status"><mat-icon class="done">check_circle</mat-icon> <b>Erlaubt.</b> Kehren Sie zu Family Historian zurück und klicken Sie dort auf „OK“.</p>
              <p class="muted small">Die Verbindung können Sie unter „Einstellungen“ wieder trennen.</p>
              <a mat-button href="/">Zur Übersicht</a>
            } @else {
              <p>Family Historian auf dem Rechner <b>{{ r.name }}</b> möchte Ihre Projektdaten an das Konto {{ state.account()?.email }} senden.</p>
              <div class="code" aria-label="Code">{{ r.code }}</div>
              <p>Erlauben Sie das nur, wenn Sie <b>gerade selbst</b> in Family Historian das Plugin gestartet haben und dort derselbe Code steht.</p>
              <div class="actions">
                <button mat-flat-button type="button" (click)="approve(r)" [disabled]="busy()">Erlauben</button>
                <a mat-button href="/">Abbrechen</a>
              </div>
            }
          }
          @if (error()) {
            <p class="error" role="alert">{{ error() }}</p>
            @if (!request()) { <p class="muted">Starten Sie das Plugin in Family Historian noch einmal.</p> <a mat-button href="/">Zur Übersicht</a> }
          } @else if (!request()) {
            <p class="muted">Lade …</p>
          }
        </mat-card-content>
      </mat-card>
    </div>
  `,
  styles: `
    .connect { max-width: 460px; margin: 0 auto; padding: 48px 12px; }
    .brand { display: flex; align-items: center; justify-content: center; gap: 8px; margin-bottom: 16px; font: var(--mat-sys-title-large); color: var(--mat-sys-primary); }
    .code { margin: 16px 0; padding: 12px; border-radius: 12px; text-align: center; font: 700 28px/1.3 monospace; letter-spacing: 3px; background: var(--mat-sys-secondary-container); }
    .actions { display: flex; gap: 8px; }
    .done { vertical-align: middle; color: var(--mat-sys-primary); }
    .error { color: var(--mat-sys-error); }
    .small { font-size: 12px; }
  `,
})
export class ConnectComponent implements OnInit {
  protected readonly state = inject(StateService);
  private readonly api = inject(ApiService);
  private readonly code = inject(ActivatedRoute).snapshot.queryParamMap.get('code') ?? '';

  protected readonly request = signal<ConnectRequest | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  async ngOnInit(): Promise<void> {
    if (!this.code) {
      this.error.set('Dem Link fehlt der Code.');
      return;
    }
    try {
      this.request.set(await firstValueFrom(this.api.connectRequest(this.code)));
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  protected async approve(r: ConnectRequest): Promise<void> {
    this.busy.set(true);
    this.error.set('');
    try {
      await firstValueFrom(this.api.approveConnect(r.code));
      this.request.set({ ...r, approved: true });
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
