import { Component, effect, inject, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { ApiService } from '../../core/api.service';
import { LinkFolderResult } from '../../core/models';
import { StateService } from '../../core/state.service';

/** Family Historian speichert zu Bildern nur den Pfad; hier werden die Dateien auf diesem Rechner dazu gefunden. */
@Component({
  selector: 'app-media-folder',
  imports: [FormsModule, MatCardModule, MatButtonModule, MatIconModule, MatFormFieldModule, MatInputModule, MatCheckboxModule],
  template: `
    <mat-card>
      <mat-card-header><mat-card-title>Bilder und Dokumente</mat-card-title></mat-card-header>
      <mat-card-content>
        <p class="muted">Family Historian übergibt zu jedem Bild nur den Dateipfad. Geben Sie den Ordner an, in dem die Dateien liegen (z. B. den
          Medienordner Ihres Projekts). Zugeordnet wird über den <b>Dateinamen</b>, Unterordner werden durchsucht. Die Dateien bleiben an ihrem
          Ort und werden nie verändert. Nach dem Synchronisieren muss die Zuordnung wiederholt werden.</p>
        <mat-form-field class="full-width"><mat-label>Ordner auf diesem Rechner</mat-label>
          <input matInput [(ngModel)]="folder" name="mediaFolder" placeholder="C:/Users/…/Medien" autocomplete="off"></mat-form-field>
        <mat-checkbox [(ngModel)]="copy" name="mediaCopy">Dateien zusätzlich in den Medienordner der Anwendung kopieren (benötigt Speicherplatz)</mat-checkbox>
        <div><button mat-flat-button (click)="link()" [disabled]="busy() || !folder.trim() || !state.currentTree()">
          <mat-icon>link</mat-icon> Zuordnen</button></div>
        @if (result(); as r) {
          <div class="result"><mat-icon>check_circle</mat-icon>
            <div>{{ r.linked }} von {{ r.withoutFile }} Einträgen ohne Datei zugeordnet.
              @if (r.notFound) { <div>{{ r.notFound }} nicht gefunden{{ r.notFoundExamples.length ? ', z. B.: ' + r.notFoundExamples.join(', ') : '' }}.</div> }
              @if (r.unsupportedType) { <div>{{ r.unsupportedType }} mit nicht unterstütztem Dateityp übersprungen.</div> }
              @if (r.ambiguousNames) { <div>{{ r.ambiguousNames }} Dateinamen kommen im Ordner mehrfach vor (es wurde jeweils die erste Datei verwendet).</div> }
            </div></div>
        }
      </mat-card-content>
    </mat-card>
  `,
  styles: `.result { display: flex; gap: 8px; align-items: center; padding: 12px; border-radius: 12px; margin-top: 8px; background: var(--mat-sys-secondary-container); }`,
})
export class MediaFolderComponent {
  protected readonly state = inject(StateService);
  private readonly api = inject(ApiService);

  protected folder = '';
  protected copy = false;
  protected readonly busy = signal(false);
  protected readonly result = signal<LinkFolderResult | null>(null);

  constructor() {
    effect(() => { this.state.currentTreeId(); untracked(() => this.result.set(null)); });
  }

  protected link(): void {
    const treeId = this.state.currentTreeId();
    if (!treeId) { return; }
    this.busy.set(true);
    this.api.linkMediaFolder(treeId, this.folder.trim(), this.copy).subscribe({
      next: r => { this.result.set(r); this.busy.set(false); },
      error: () => this.busy.set(false),
    });
  }
}
