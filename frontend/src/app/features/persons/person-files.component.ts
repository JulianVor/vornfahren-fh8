import { Component, computed, inject, input, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { PersonFile } from '../../core/models';
import { fileKind, fileName, fileSize } from '../../core/util';

interface Shown { files: PersonFile[]; index: number; }

/** Ein Bild groß, mit Blättern durch die übrigen. */
@Component({
  selector: 'app-picture-viewer',
  imports: [MatDialogModule, MatButtonModule, MatIconModule],
  template: `
    @let file = current();
    <figure>
      @if (file.media.contentType === 'image/tiff') {
        <img [src]="file.media.thumbnailUrl ?? file.media.url" [alt]="name(file)">
        <div class="muted">TIFF-Bilder zeigt der Browser nur verkleinert.</div>
      } @else {
        <img [src]="file.media.url" [alt]="name(file)">
      }
      <figcaption>
        <b>{{ name(file) }}</b>
        @for (c of file.contexts; track c) { <div class="muted">{{ c }}</div> }
      </figcaption>
    </figure>
    <div class="bar">
      <button mat-icon-button (click)="step(-1)" aria-label="Vorheriges Bild" [disabled]="data.files.length < 2"><mat-icon>chevron_left</mat-icon></button>
      <span class="muted">{{ index() + 1 }} von {{ data.files.length }}</span>
      <button mat-icon-button (click)="step(1)" aria-label="Nächstes Bild" [disabled]="data.files.length < 2"><mat-icon>chevron_right</mat-icon></button>
      <span class="grow"></span>
      <a mat-button [href]="file.media.url" target="_blank" rel="noopener"><mat-icon>open_in_new</mat-icon> Original</a>
      <button mat-button mat-dialog-close>Schließen</button>
    </div>
  `,
  host: { '(keydown.arrowleft)': 'step(-1)', '(keydown.arrowright)': 'step(1)' },
  styles: `
    :host { display: flex; flex-direction: column; max-height: 90vh; padding: 12px; gap: 8px; }
    figure { margin: 0; min-height: 0; display: flex; flex-direction: column; align-items: center; gap: 8px; overflow: auto; }
    img { max-width: 100%; max-height: 68vh; object-fit: contain; image-orientation: from-image; }
    figcaption { text-align: center; font-size: 13px; overflow-wrap: anywhere; }
    .bar { display: flex; align-items: center; gap: 4px; flex-wrap: wrap; }
    .grow { flex: 1; }
  `,
})
export class PictureViewerComponent {
  protected readonly data = inject<Shown>(MAT_DIALOG_DATA);
  protected readonly index = signal(this.data.index);
  protected readonly current = computed(() => this.data.files[this.index()]);
  protected readonly name = (f: PersonFile) => fileName(f.media);

  step(by: number): void {
    this.index.update(i => (i + by + this.data.files.length) % this.data.files.length);
  }
}

/** Alle Bilder und Dokumente einer Person: Bilder als Vorschau, Dokumente als Liste. */
@Component({
  selector: 'app-person-files',
  imports: [MatIconModule],
  template: `
    @if (pictures().length) {
      <div class="pictures">
        @for (f of pictures(); track f.media.id; let i = $index) {
          <button type="button" class="picture" (click)="open(i)" [title]="caption(f)">
            <img [src]="f.media.thumbnailUrl ?? f.media.url" (error)="showOriginal($event, f)" [alt]="name(f)" loading="lazy">
            <span class="title">{{ name(f) }}</span>
            @if (f.contexts.length) { <span class="context muted">{{ f.contexts[0] }}</span> }
          </button>
        }
      </div>
    }
    @if (documents().length) {
      <h4>Dokumente</h4>
      <ul class="documents">
        @for (f of documents(); track f.media.id) {
          <li>
            <mat-icon>{{ f.media.contentType === 'application/pdf' ? 'picture_as_pdf' : 'description' }}</mat-icon>
            <div>
              <a class="link" [href]="f.media.url" target="_blank" rel="noopener">{{ name(f) }}</a>
              <span class="muted small">{{ kind(f) }}{{ size(f) ? ' · ' + size(f) : '' }}</span>
              @for (c of f.contexts; track c) { <div class="muted small">{{ c }}</div> }
            </div>
          </li>
        }
      </ul>
    }
    @if (missing().length) {
      <details>
        <summary class="muted small">{{ missing().length === 1 ? '1 Datei ist' : missing().length + ' Dateien sind' }} noch nicht übertragen</summary>
        <p class="muted small">Das Family-Historian-Plugin bietet beim nächsten Synchronisieren an, sie zu senden.</p>
        <ul class="small">@for (f of missing(); track f.media.id) { <li>{{ name(f) }}</li> }</ul>
      </details>
    }
    @if (!files().length) { <div class="muted small">Keine Bilder oder Dokumente.</div> }
  `,
  styles: `
    .pictures { display: grid; grid-template-columns: repeat(auto-fill, minmax(140px, 1fr)); gap: 12px; }
    .picture { display: flex; flex-direction: column; gap: 2px; padding: 0; border: 0; background: none; color: inherit; font: inherit;
      text-align: left; cursor: pointer; min-width: 0; }
    .picture img { width: 100%; height: 140px; object-fit: cover; border-radius: 8px; background: var(--mat-sys-surface-container); }
    .picture:focus-visible img, .picture:hover img { outline: 2px solid var(--mat-sys-primary); }
    .title, .context { font-size: 12px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    h4 { margin: 16px 0 4px; font: var(--mat-sys-title-small); }
    .documents { list-style: none; margin: 0; padding: 0; }
    .documents li { display: flex; gap: 8px; padding: 6px 0; border-bottom: 1px solid var(--mat-sys-outline-variant); overflow-wrap: anywhere; }
    .documents li:last-child { border-bottom: 0; }
    .documents mat-icon { flex: none; color: var(--mat-sys-primary); }
    .small { font-size: 12px; }
    .documents a { margin-right: 8px; }
    details { margin-top: 12px; }
    summary { cursor: pointer; }
  `,
})
export class PersonFilesComponent {
  private readonly dialog = inject(MatDialog);

  readonly files = input.required<PersonFile[]>();

  private readonly present = computed(() => this.files().filter(f => f.media.hasFile && f.media.url));
  protected readonly pictures = computed(() => this.present().filter(f => f.media.image));
  protected readonly documents = computed(() => this.present().filter(f => !f.media.image));
  protected readonly missing = computed(() => this.files().filter(f => !f.media.hasFile));

  protected readonly name = (f: PersonFile) => fileName(f.media);
  protected readonly kind = (f: PersonFile) => fileKind(f.media.contentType);
  protected readonly size = (f: PersonFile) => fileSize(f.media.fileSize);
  protected caption(f: PersonFile): string {
    return [fileName(f.media), ...f.contexts].join('\n');
  }

  /** Lässt sich keine Vorschau erzeugen, zeigt die Kachel das Original. */
  protected showOriginal(event: Event, f: PersonFile): void {
    const img = event.target as HTMLImageElement;
    if (f.media.url && !img.src.endsWith(f.media.url)) {
      img.src = f.media.url;
    }
  }

  protected open(index: number): void {
    this.dialog.open(PictureViewerComponent, {
      data: { files: this.pictures(), index } satisfies Shown, width: '900px', maxWidth: '96vw', maxHeight: '96vh',
    });
  }
}
