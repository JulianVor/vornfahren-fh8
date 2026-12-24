import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { errorMessage } from '../../core/error.interceptor';
import { StateService } from '../../core/state.service';

/** Anmelden; beim ersten Start das erste Konto anlegen. */
@Component({
  selector: 'app-sign-in',
  imports: [FormsModule, MatButtonModule, MatCardModule, MatFormFieldModule, MatIconModule, MatInputModule],
  template: `
    <div class="sign-in">
      <div class="brand"><mat-icon>account_tree</mat-icon><span>Vornfahren FH</span></div>
      <mat-card>
        <mat-card-header><mat-card-title>{{ title() }}</mat-card-title></mat-card-header>
        <mat-card-content>
          @if (first()) {
            <p class="muted">Legen Sie Ihr Konto an. Ihm gehören die vorhandenen Stammbäume. Familienmitglieder laden Sie danach unter „Einstellungen“ ein.</p>
          } @else if (reset()) {
            <p class="muted">Die Anwendung wurde mit <code>RECOVERY=true</code> gestartet: Vergeben Sie ein neues Passwort für Ihre E-Mail-Adresse.</p>
          }
          <form (ngSubmit)="submit()">
            @if (first()) {
              <mat-form-field><mat-label>Ihr Name</mat-label><input matInput [(ngModel)]="name" name="name" autocomplete="name" required></mat-form-field>
            }
            <mat-form-field><mat-label>E-Mail-Adresse</mat-label>
              <input matInput type="email" [(ngModel)]="email" name="email" autocomplete="username" required></mat-form-field>
            <mat-form-field><mat-label>{{ reset() ? 'Neues Passwort' : 'Passwort' }}</mat-label>
              <input matInput type="password" [(ngModel)]="password" name="password" [autocomplete]="setup() ? 'new-password' : 'current-password'" required>
              @if (setup()) { <mat-hint>Mindestens 10 Zeichen</mat-hint> }
            </mat-form-field>
            @if (setup() && !state.auth()?.local) {
              <mat-form-field><mat-label>Einrichtungscode</mat-label><input matInput [(ngModel)]="code" name="code" autocomplete="off"></mat-form-field>
            }
            @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
            <button mat-flat-button type="submit" [disabled]="busy() || !email.trim() || !password || (first() && !name.trim())">
              {{ first() ? 'Konto anlegen' : reset() ? 'Passwort setzen' : 'Anmelden' }}</button>
          </form>
          @if (state.auth()?.recovery && !state.auth()?.setupRequired) {
            <button mat-button (click)="reset.set(!reset()); error.set('')">{{ reset() ? 'Zurück zum Anmelden' : 'Passwort neu setzen' }}</button>
          }
          @if (!setup()) { <p class="muted small">Noch kein Konto? Öffnen Sie den Einladungslink, den Sie bekommen haben.</p> }
        </mat-card-content>
      </mat-card>
    </div>
  `,
  styles: `
    .sign-in { max-width: 420px; margin: 0 auto; padding: 48px 12px; }
    .brand { display: flex; align-items: center; justify-content: center; gap: 8px; margin-bottom: 16px; font: var(--mat-sys-title-large); color: var(--mat-sys-primary); }
    form { display: flex; flex-direction: column; gap: 12px; margin-top: 12px; }
    .error { margin: 0; color: var(--mat-sys-error); }
    .small { font-size: 12px; }
  `,
})
export class SignInComponent {
  protected readonly state = inject(StateService);
  private readonly api = inject(ApiService);

  protected name = '';
  protected email = '';
  protected password = '';
  protected code = '';
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly reset = signal(false);
  protected readonly first = computed(() => !!this.state.auth()?.setupRequired);
  protected readonly setup = computed(() => this.first() || this.reset());
  protected readonly title = computed(() => this.first() ? 'Einrichten' : this.reset() ? 'Neues Passwort' : 'Anmelden');

  protected async submit(): Promise<void> {
    if (this.busy() || !this.email.trim() || !this.password) { return; }
    this.busy.set(true);
    this.error.set('');
    try {
      await firstValueFrom(this.setup()
        ? this.api.setup({ email: this.email.trim(), name: this.name.trim(), password: this.password, code: this.code.trim() || undefined })
        : this.api.login(this.email.trim(), this.password));
      this.password = '';
      await this.state.loadAuth();
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
