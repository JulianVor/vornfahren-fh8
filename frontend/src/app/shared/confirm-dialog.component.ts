import { Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialog, MatDialogModule } from '@angular/material/dialog';
import { firstValueFrom } from 'rxjs';

export interface ConfirmData { title: string; message: string; confirmLabel?: string; danger?: boolean; focusCancel?: boolean; }

@Component({
  selector: 'app-confirm-dialog',
  imports: [MatDialogModule, MatButtonModule],
  template: `
    <h2 mat-dialog-title>{{ data.title }}</h2>
    <mat-dialog-content><p class="msg">{{ data.message }}</p></mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button class="cancel" [mat-dialog-close]="false">Abbrechen</button>
      <button mat-flat-button [mat-dialog-close]="true" [class.danger]="data.danger" cdkFocusInitial>{{ data.confirmLabel ?? 'OK' }}</button>
    </mat-dialog-actions>
  `,
  styles: `.msg { max-width: 460px; white-space: pre-line; } .danger { --mat-button-filled-container-color: var(--mat-sys-error); --mat-button-filled-label-text-color: var(--mat-sys-on-error); }`,
})
export class ConfirmDialogComponent {
  protected readonly data = inject<ConfirmData>(MAT_DIALOG_DATA);
}

/** Hilfsfunktion: Rückfrage anzeigen. */
export async function confirmDialog(dialog: MatDialog, data: ConfirmData): Promise<boolean> {
  const ref = dialog.open<ConfirmDialogComponent, ConfirmData, boolean>(ConfirmDialogComponent, { data, autoFocus: data.focusCancel ? '.cancel' : 'first-tabbable' });
  return (await firstValueFrom(ref.afterClosed())) === true;
}
