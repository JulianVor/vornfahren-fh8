import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { ActivatedRoute } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { errorMessage } from '../../core/error.interceptor';
import { InvitationInfo } from '../../core/models';
import { StateService } from '../../core/state.service';

/**
 * Seite hinter dem Einladungslink. Der Schlüssel steht hinter dem #, das der Browser nie an den Server schickt, und kommt
 * erst im Rumpf der Anfrage mit.
 */
@Component({
  selector: 'app-invitation',
  imports: [FormsModule, MatButtonModule, MatCardModule, MatFormFieldModule, MatIconModule, MatInputModule],
  template: `
    <div class="invitation">
      <div class="brand"><mat-icon>account_tree</mat-icon><span>Vornfahren FH</span></div>
      <mat-card>
        <mat-card-header><mat-card-title>Einladung</mat-card-title></mat-card-header>
        <mat-card-content>
          @if (info(); as i) {
            <p>{{ i.invitedBy }} hat Sie eingeladen, den Stammbaum „{{ i.treeName }}“ anzusehen.</p>
            <form (ngSubmit)="accept()">
              @if (state.account(); as a) {
                <p class="muted">Sie sind als {{ a.name }} ({{ a.email }}) angemeldet.</p>
                <button mat-flat-button type="submit" [disabled]="busy()">Einladung annehmen</button>
              } @else {
                <mat-form-field><mat-label>Ihr Name</mat-label><input matInput [(ngModel)]="name" name="name" autocomplete="name"></mat-form-field>
                <mat-form-field><mat-label>E-Mail-Adresse</mat-label>
                  <input matInput type="email" [(ngModel)]="email" name="email" autocomplete="username" required></mat-form-field>
                <mat-form-field subscriptSizing="dynamic"><mat-label>Passwort</mat-label>
                  <input matInput type="password" [(ngModel)]="password" name="password" autocomplete="new-password" required>
                  <mat-hint>Mindestens 10 Zeichen. Haben Sie schon ein Konto, geben Sie dessen Passwort ein.</mat-hint></mat-form-field>
                <button mat-flat-button type="submit" [disabled]="busy() || !email.trim() || !password">Zugang einrichten</button>
              }
            </form>
          }
          @if (error()) {
            <p class="error" role="alert">{{ error() }}</p>
          } @else if (!info()) {
            <p class="muted">Lade …</p>
          }
          @if (!info() && error()) { <a mat-button href="/">Zur Anmeldung</a> }
        </mat-card-content>
      </mat-card>
    </div>
  `,
  styles: `
    .invitation { max-width: 460px; margin: 0 auto; padding: 48px 12px; }
    .brand { display: flex; align-items: center; justify-content: center; gap: 8px; margin-bottom: 16px; font: var(--mat-sys-title-large); color: var(--mat-sys-primary); }
    form { display: flex; flex-direction: column; gap: 20px; margin-top: 12px; }
    .error { color: var(--mat-sys-error); }
  `,
})
export class InvitationComponent implements OnInit {
  protected readonly state = inject(StateService);
  private readonly api = inject(ApiService);
  private readonly token = inject(ActivatedRoute).snapshot.fragment ?? '';

  protected name = '';
  protected email = '';
  protected password = '';
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly info = signal<InvitationInfo | null>(null);

  async ngOnInit(): Promise<void> {
    if (!this.token) {
      this.error.set('Dieser Link ist unvollständig. Bitte öffnen Sie ihn so, wie Sie ihn bekommen haben.');
      return;
    }
    try {
      // zuerst der Status: er bringt das Kennzeichen mit, ohne das der Server nichts annimmt
      await this.state.loadAuth();
      const info = await firstValueFrom(this.api.invitationInfo(this.token));
      this.name = info.name;
      this.info.set(info);
    } catch (e) {
      this.error.set(errorMessage(e));
    }
  }

  protected async accept(): Promise<void> {
    if (this.busy()) { return; }
    this.busy.set(true);
    this.error.set('');
    try {
      await firstValueFrom(this.api.acceptInvitation(this.state.account() ? { token: this.token }
        : { token: this.token, email: this.email.trim(), name: this.name.trim(), password: this.password }));
      // vollständig neu laden: Anmeldung und Stammbäume haben sich geändert
      location.assign('/');
    } catch (e) {
      this.error.set(errorMessage(e));
      this.busy.set(false);
    }
  }
}
