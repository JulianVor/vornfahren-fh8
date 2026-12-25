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

/** Anmelden und selbst registrieren; beim ersten Start das erste Konto anlegen. */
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
            <p class="muted">Legen Sie Ihr Konto an. Ihm gehören die vorhandenen Stammbäume. Weitere Nutzer registrieren sich danach selbst
              mit dem Einrichtungscode.</p>
          } @else if (register()) {
            <p class="muted">Sie bekommen ein eigenes Konto für Ihre Daten aus Family Historian. Andere Nutzer sehen Ihre Stammbäume nicht.
              Wer diesen Server betreibt, hat technisch Zugriff auf die gespeicherten Daten.</p>
          } @else if (reset()) {
            <p class="muted">Die Anwendung wurde mit <code>RECOVERY=true</code> gestartet: Vergeben Sie ein neues Passwort für Ihre E-Mail-Adresse.</p>
          }
          <form (ngSubmit)="submit()">
            @if (create()) {
              <mat-form-field><mat-label>Ihr Name</mat-label><input matInput [(ngModel)]="name" name="name" autocomplete="name" required></mat-form-field>
            }
            <mat-form-field><mat-label>E-Mail-Adresse</mat-label>
              <input matInput type="email" [(ngModel)]="email" name="email" autocomplete="username" required></mat-form-field>
            <mat-form-field><mat-label>{{ reset() ? 'Neues Passwort' : 'Passwort' }}</mat-label>
              <input matInput type="password" [(ngModel)]="password" name="password" [autocomplete]="newPassword() ? 'new-password' : 'current-password'" required>
              @if (newPassword()) { <mat-hint>Mindestens 10 Zeichen</mat-hint> }
            </mat-form-field>
            @if (newPassword() && !state.auth()?.local) {
              <mat-form-field><mat-label>Einrichtungscode</mat-label><input matInput [(ngModel)]="code" name="code" autocomplete="off">
                @if (register()) { <mat-hint>Von der Person, die den Server betreibt</mat-hint> }
              </mat-form-field>
            }
            @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
            <button mat-flat-button type="submit" [disabled]="busy() || !email.trim() || !password || (create() && !name.trim())">
              {{ first() ? 'Konto anlegen' : register() ? 'Registrieren' : reset() ? 'Passwort setzen' : 'Anmelden' }}</button>
          </form>
          @if (!first()) {
            @if (mode() === 'login') {
              <button mat-button type="button" (click)="show('register')">Neues Konto anlegen</button>
              @if (state.auth()?.recovery) { <button mat-button type="button" (click)="show('reset')">Passwort neu setzen</button> }
            } @else {
              <button mat-button type="button" (click)="show('login')">Zurück zum Anmelden</button>
            }
          }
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
  protected readonly mode = signal<'login' | 'register' | 'reset'>('login');
  protected readonly first = computed(() => !!this.state.auth()?.setupRequired);
  protected readonly register = computed(() => !this.first() && this.mode() === 'register');
  protected readonly reset = computed(() => !this.first() && this.mode() === 'reset');
  /** Ein Konto entsteht: mit Name */
  protected readonly create = computed(() => this.first() || this.register());
  protected readonly newPassword = computed(() => this.create() || this.reset());
  protected readonly title = computed(() => this.first() ? 'Einrichten' : this.register() ? 'Registrieren' : this.reset() ? 'Neues Passwort' : 'Anmelden');

  protected show(mode: 'login' | 'register' | 'reset'): void {
    this.mode.set(mode);
    this.password = '';
    this.error.set('');
  }

  protected async submit(): Promise<void> {
    if (this.busy() || !this.email.trim() || !this.password) { return; }
    this.busy.set(true);
    this.error.set('');
    try {
      const account = { email: this.email.trim(), name: this.name.trim(), password: this.password, code: this.code.trim() || undefined };
      await firstValueFrom(this.register() ? this.api.register(account)
        : this.newPassword() ? this.api.setup(account)
        : this.api.login(account.email, account.password));
      this.password = '';
      await this.state.loadAuth();
    } catch (e) {
      this.error.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
