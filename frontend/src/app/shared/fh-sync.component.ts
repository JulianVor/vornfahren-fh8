import { Component, HostListener, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatSnackBar } from '@angular/material/snack-bar';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../core/api.service';
import { FhMirror } from '../core/models';
import { StateService } from '../core/state.service';

const DONE = 'vornfahren.synced';

/** Fragt beim ersten Mal ohne Plugin nach der Projektdatei. */
@Component({
  selector: 'app-fh-path-dialog',
  imports: [FormsModule, MatButtonModule, MatDialogModule, MatFormFieldModule, MatInputModule],
  template: `
    <h2 mat-dialog-title>Family-Historian-Projekt</h2>
    <mat-dialog-content>
      <p>Am einfachsten starten Sie in Family Historian das Plugin „Vornfahren FH synchronisieren“. Ohne Plugin geben Sie hier einmal die
        Datei Ihres Projekts an.</p>
      <mat-form-field class="path">
        <mat-label>Projektdatei</mat-label>
        <input matInput [(ngModel)]="path" name="path" placeholder="…\\Projektname.fh_data\\Projektname.ged" (keyup.enter)="path.trim() && ref.close(path)">
      </mat-form-field>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>Abbrechen</button>
      <button mat-flat-button [mat-dialog-close]="path" [disabled]="!path.trim()">Einlesen</button>
    </mat-dialog-actions>
  `,
  styles: `.path { width: 100%; }`,
})
export class FhPathDialogComponent {
  protected readonly ref = inject<MatDialogRef<FhPathDialogComponent>>(MatDialogRef);
  protected path = '';
}

/** Knopf in der Kopfzeile: liest das Family-Historian-Projekt neu ein und zeigt an, wenn das Plugin Neues geschickt hat. */
@Component({
  selector: 'app-fh-sync',
  imports: [MatButtonModule, MatIconModule, MatProgressSpinnerModule],
  template: `
    @if (newer()) {
      <button mat-flat-button (click)="show()"><mat-icon>refresh</mat-icon> Neue Daten anzeigen</button>
    } @else if (state.onThisComputer()) {
      <!-- die Projektdatei lesen kann nur die Anwendung auf demselben Rechner; vom Server aus sendet allein das Plugin -->
      <button mat-stroked-button class="sync" (click)="sync()" [disabled]="busy()" [title]="hint()">
        @if (busy()) { <mat-spinner diameter="18" /> } @else { <mat-icon>sync</mat-icon> }
        <span>{{ busy() ? 'Liest ein …' : 'Synchronisieren' }}</span>
      </button>
    }
  `,
  styles: `
    :host { display: contents; }
    mat-spinner { display: inline-block; margin-right: 8px; vertical-align: middle; }
    @media (max-width: 700px) { .sync span { display: none; } .sync { min-width: 0; } .sync mat-icon { margin: 0; } }
  `,
})
export class FhSyncComponent implements OnInit {
  private readonly api = inject(ApiService);
  protected readonly state = inject(StateService);
  private readonly dialog = inject(MatDialog);
  private readonly snack = inject(MatSnackBar);

  protected readonly busy = signal(false);
  protected readonly newer = signal<FhMirror | null>(null);
  private mirrors: FhMirror[] = [];

  ngOnInit(): void {
    const done = readDone();
    if (done) { this.snack.open(done, 'OK', { duration: 6000 }); }
    void this.load().then(found => { this.mirrors = found; });
  }

  /** Nach dem Wechsel zurück aus Family Historian: hat das Plugin etwas Neues geschickt? */
  @HostListener('window:focus')
  async check(): Promise<void> {
    if (this.busy()) { return; }
    const found = await this.load();
    const changed = found.find(m => this.mirrors.find(k => k.treeId === m.treeId)?.version !== m.version);
    this.newer.set(changed ?? null);
  }

  protected hint(): string {
    const m = this.current();
    return m ? `Liest den in Family Historian gespeicherten Stand von „${m.project}“ (zuletzt ${new Date(m.syncedAt).toLocaleString('de-DE')})`
      : 'Daten aus Family Historian einlesen';
  }

  protected async sync(): Promise<void> {
    const path = this.current()?.sourcePath
      ?? await firstValueFrom(this.dialog.open(FhPathDialogComponent, { width: '560px' }).afterClosed()) as string | undefined;
    if (!path) { return; }
    this.busy.set(true);
    try {
      const result = await firstValueFrom(this.api.fhSyncFile(path));
      if (result.changed) {
        this.apply(result.mirror, `Eingelesen: ${result.mirror.persons} Personen, ${result.mirror.families} Familien.`);
      } else {
        this.snack.open('Keine Änderungen seit dem letzten Einlesen.', 'OK', { duration: 4000 });
      }
    } catch {
      // die Fehlermeldung zeigt der HTTP-Interceptor
    } finally {
      this.busy.set(false);
    }
  }

  protected show(): void {
    const m = this.newer();
    if (m) { this.apply(m, `Neuer Stand aus Family Historian: ${m.persons} Personen, ${m.families} Familien.`); }
  }

  /** Lädt die Seite neu, damit jede Ansicht den neuen Stand zeigt. */
  reload(): void { location.reload(); }

  private apply(mirror: FhMirror, message: string): void {
    this.state.selectTree(mirror.treeId);
    try { sessionStorage.setItem(DONE, message); } catch { /* ohne Speicher ohne Meldung */ }
    this.reload();
  }

  private current(): FhMirror | undefined {
    return this.mirrors.find(m => m.treeId === this.state.currentTreeId()) ?? this.mirrors[0];
  }

  private async load(): Promise<FhMirror[]> {
    try { return await firstValueFrom(this.api.fhMirrors()); } catch { return this.mirrors; }
  }
}

function readDone(): string | null {
  try {
    const message = sessionStorage.getItem(DONE);
    sessionStorage.removeItem(DONE);
    return message;
  } catch { return null; }
}
