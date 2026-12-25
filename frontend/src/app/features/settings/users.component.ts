import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { UserAccount } from '../../core/models';
import { confirmDialog } from '../../shared/confirm-dialog.component';

/** Die Nutzer auf diesem Server. Nur für das Konto aus der Ersteinrichtung. */
@Component({
  selector: 'app-users',
  imports: [DatePipe, MatButtonModule, MatCardModule, MatIconModule],
  template: `
    <mat-card>
      <mat-card-header><mat-card-title>Nutzer</mat-card-title></mat-card-header>
      <mat-card-content>
        <p class="muted">Jeder Nutzer hat sein eigenes Konto und synchronisiert aus seinem eigenen Family Historian. Stammbäume werden
          nicht geteilt: Niemand sieht die eines anderen. Neue Nutzer registrieren sich selbst auf der Anmeldeseite; dafür brauchen sie den
          Einrichtungscode (<code>SETUP_CODE</code> in der Datei <code>.env</code> auf dem Server).</p>

        @for (u of users(); track u.accountId) {
          <div class="entry">
            <div class="grow"><b>{{ u.name }}</b> @if (u.self) { <span class="chip ok">Sie</span> }
              <div class="muted small">{{ u.email }} · seit {{ u.since | date: 'dd.MM.yyyy' }} ·
                {{ u.trees === 1 ? '1 Stammbaum' : u.trees + ' Stammbäume' }}</div></div>
            @if (!u.self) { <button mat-icon-button type="button" (click)="remove(u)" aria-label="Konto löschen"><mat-icon>delete</mat-icon></button> }
          </div>
        }
      </mat-card-content>
    </mat-card>
  `,
  styles: `
    .entry { display: flex; align-items: center; gap: 8px; padding: 8px 0; border-bottom: 1px solid var(--mat-sys-outline-variant); }
    .small { font-size: 12px; }
  `,
})
export class UsersComponent {
  private readonly api = inject(ApiService);
  private readonly dialog = inject(MatDialog);

  protected readonly users = signal<UserAccount[]>([]);

  constructor() {
    void this.load();
  }

  protected async remove(u: UserAccount): Promise<void> {
    if (!await confirmDialog(this.dialog, { title: 'Konto löschen?', danger: true, confirmLabel: 'Endgültig löschen',
      message: `Das Konto von ${u.name} (${u.email}) wird samt seinen Stammbäumen hier gelöscht, auch mit den Orts-Zuordnungen und Nachnamen-Entscheidungen. Die Daten in Family Historian bleiben unverändert.` })) {
      return;
    }
    await firstValueFrom(this.api.removeUser(u.accountId));
    await this.load();
  }

  private async load(): Promise<void> {
    this.users.set(await firstValueFrom(this.api.users()));
  }
}
