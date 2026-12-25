import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { PluginKey } from '../../core/models';
import { confirmDialog } from '../../shared/confirm-dialog.component';

/** Die Family-Historian-Programme, die an das eigene Konto senden dürfen. */
@Component({
  selector: 'app-plugin',
  imports: [DatePipe, MatButtonModule, MatCardModule, MatIconModule],
  template: `
    <mat-card>
      <mat-card-header><mat-card-title>Family-Historian-Plugin</mat-card-title></mat-card-header>
      <mat-card-content>
        <p class="muted">Starten Sie in Family Historian das Plugin „Vornfahren FH synchronisieren“. Beim ersten Mal fragt es nach der
          Adresse <code>{{ address }}</code> und öffnet den Browser; dort erlauben Sie die Verbindung. Ein verbundenes Plugin kann nur
          Projektdaten senden, nichts ansehen.</p>
        <p><a mat-stroked-button href="/api/fh/plugin" download><mat-icon>download</mat-icon> Plugin herunterladen</a></p>
        <p class="muted small">Die Datei gehört in den Ordner <code>C:\\ProgramData\\Calico Pie\\Family Historian 8\\Plugins</code>.</p>

        @for (k of keys(); track k.id) {
          <div class="entry">
            <div class="grow"><b>{{ k.name }}</b>
              <div class="muted small">verbunden am {{ k.createdAt | date: 'dd.MM.yyyy' }} ·
                {{ k.lastUsedAt ? 'zuletzt gesendet am ' + (k.lastUsedAt | date: 'dd.MM.yyyy, HH:mm') : 'noch nichts gesendet' }}</div></div>
            <button mat-button type="button" (click)="remove(k)">Trennen</button>
          </div>
        } @empty {
          @if (loaded()) { <p class="muted small">Noch ist kein Plugin verbunden.</p> }
        }
      </mat-card-content>
    </mat-card>
  `,
  styles: `
    .entry { display: flex; align-items: center; gap: 8px; padding: 8px 0; border-bottom: 1px solid var(--mat-sys-outline-variant); }
    .small { font-size: 12px; }
  `,
})
export class PluginComponent {
  private readonly api = inject(ApiService);
  private readonly dialog = inject(MatDialog);

  protected readonly address = location.origin;
  protected readonly keys = signal<PluginKey[]>([]);
  protected readonly loaded = signal(false);

  constructor() {
    this.load();
  }

  private load(): void {
    this.api.pluginKeys().subscribe({ next: k => { this.keys.set(k); this.loaded.set(true); }, error: () => undefined });
  }

  protected async remove(key: PluginKey): Promise<void> {
    if (await confirmDialog(this.dialog, { title: 'Plugin trennen?', danger: true, confirmLabel: 'Trennen',
      message: `Family Historian auf „${key.name}“ kann dann nichts mehr senden, bis Sie es neu verbinden. Ihre Daten bleiben erhalten.` })) {
      await firstValueFrom(this.api.removePluginKey(key.id));
      this.load();
    }
  }
}
