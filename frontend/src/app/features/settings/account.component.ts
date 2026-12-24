import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { errorMessage } from '../../core/error.interceptor';
import { StateService } from '../../core/state.service';

/** Eigenes Konto: Passwort ändern. */
@Component({
  selector: 'app-account',
  imports: [FormsModule, MatButtonModule, MatCardModule, MatFormFieldModule, MatInputModule],
  template: `
    <mat-card>
      <mat-card-header><mat-card-title>Mein Konto</mat-card-title></mat-card-header>
      <mat-card-content>
        <p class="muted">{{ state.account()?.name }} · {{ state.account()?.email }}</p>
        <form (ngSubmit)="change()">
          <mat-form-field><mat-label>Bisheriges Passwort</mat-label>
            <input matInput type="password" [(ngModel)]="current" name="current" autocomplete="current-password"></mat-form-field>
          <mat-form-field><mat-label>Neues Passwort</mat-label>
            <input matInput type="password" [(ngModel)]="password" name="password" autocomplete="new-password">
            <mat-hint>Mindestens 10 Zeichen</mat-hint></mat-form-field>
          <button mat-stroked-button type="submit" [disabled]="busy() || !current || !password">Passwort ändern</button>
        </form>
        @if (message()) { <p role="status" [class.error]="failed()">{{ message() }}</p> }
      </mat-card-content>
    </mat-card>
  `,
  styles: `form { display: flex; gap: 12px; flex-wrap: wrap; align-items: flex-start; } form button { margin-top: 10px; } .error { color: var(--mat-sys-error); }`,
})
export class AccountComponent {
  protected readonly state = inject(StateService);
  private readonly api = inject(ApiService);

  protected current = '';
  protected password = '';
  protected readonly busy = signal(false);
  protected readonly failed = signal(false);
  protected readonly message = signal('');

  protected async change(): Promise<void> {
    if (!this.current || !this.password || this.busy()) { return; }
    this.busy.set(true);
    this.message.set('');
    try {
      await firstValueFrom(this.api.changePassword(this.current, this.password));
      this.current = '';
      this.password = '';
      this.failed.set(false);
      this.message.set('Passwort geändert.');
    } catch (e) {
      this.failed.set(true);
      this.message.set(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }
}
