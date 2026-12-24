import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { firstValueFrom } from 'rxjs';
import { ApiService } from '../../core/api.service';
import { GovStatus, TreeDto } from '../../core/models';
import { StateService } from '../../core/state.service';
import { confirmDialog } from '../../shared/confirm-dialog.component';
import { PersonPickerComponent, PickedPerson } from '../../shared/person-picker.component';
import { AccessComponent } from './access.component';
import { AccountComponent } from './account.component';
import { MediaFolderComponent } from './media-folder.component';
import { PluginComponent } from './plugin.component';

@Component({
  selector: 'app-settings',
  imports: [FormsModule, MatCardModule, MatButtonModule, MatIconModule, MatFormFieldModule, MatInputModule, MatButtonToggleModule, PersonPickerComponent, MediaFolderComponent, AccessComponent, AccountComponent, PluginComponent],
  template: `
    <div class="page">
      <div class="page-header"><h1>Einstellungen</h1></div>

      <mat-card>
        <mat-card-header><mat-card-title>Anzeige der Orte</mat-card-title></mat-card-header>
        <mat-card-content>
          <mat-button-toggle-group [value]="state.displayMode()" (change)="state.setDisplayMode($event.value)" hideSingleSelectionIndicator aria-label="Ortsanzeige">
            <mat-button-toggle value="historic">Historische Ansicht</mat-button-toggle><mat-button-toggle value="modern">Heutige Ansicht</mat-button-toggle>
          </mat-button-toggle-group>
          <p class="muted"><b>Historisch:</b> „Neugraben, Königreich Hannover“ – berücksichtigt das Datum des jeweiligen Ereignisses; ohne belegte Daten wird nichts angenommen.<br>
            <b>Heute:</b> „Neugraben, Hamburg, Deutschland“. Der ursprüngliche Ortstext bleibt immer erhalten.</p>
        </mat-card-content>
      </mat-card>

      @if (state.currentTree(); as tree) {
        <mat-card>
          <mat-card-header><mat-card-title>Wurzelperson</mat-card-title></mat-card-header>
          <mat-card-content>
            <p class="muted">Ausgangspunkt für „{{ tree.name }}“: Die Stammbaumansicht beginnt bei dieser Person, auf Personenseiten wird die Verwandtschaft zu ihr angezeigt, und in der Verwandtschaftssuche ist sie vorausgewählt.
              @if (!state.isOwner()) { Ihre Wahl gilt nur für Sie. }</p>
            <div class="root">
              <app-person-picker class="grow" [treeId]="tree.id" label="Wurzelperson wählen"
                                 [value]="tree.rootPersonId ? { id: tree.rootPersonId, name: tree.rootPersonName ?? '' } : null" (picked)="setRoot(tree.id, $event)" />
              @if (tree.rootPersonId) { <button mat-button (click)="setRoot(tree.id, null)">Entfernen</button> }
            </div>
          </mat-card-content>
        </mat-card>
      }

      <mat-card>
        <mat-card-header><mat-card-title>Stammbäume</mat-card-title></mat-card-header>
        <mat-card-content>
          @for (t of state.trees(); track t.id) {
            <div class="tree">
              <div class="grow">
                @if (editing() === t.id) {
                  <mat-form-field subscriptSizing="dynamic"><mat-label>Name</mat-label><input matInput [(ngModel)]="editName" name="en" (keydown.enter)="saveName(t)"></mat-form-field>
                  <button mat-flat-button (click)="saveName(t)">Speichern</button> <button mat-button (click)="editing.set(null)">Abbrechen</button>
                } @else {
                  <b>{{ t.name }}</b> @if (t.id === state.currentTreeId()) { <span class="chip ok">aktiv</span> }
                  <div class="muted small">{{ t.description }}</div>
                }
              </div>
              @if (editing() !== t.id) {
                @if (t.id !== state.currentTreeId()) { <button mat-stroked-button (click)="state.selectTree(t.id)">Wählen</button> }
                @if (t.role !== 'MEMBER') {
                  <button mat-icon-button (click)="rename(t)" aria-label="Umbenennen"><mat-icon>edit</mat-icon></button>
                  <button mat-icon-button (click)="remove(t)" aria-label="Löschen"><mat-icon>delete</mat-icon></button>
                }
              }
            </div>
          }
          <p class="muted small">Jedes synchronisierte Family-Historian-Projekt ist ein eigener Stammbaum.</p>
        </mat-card-content>
      </mat-card>

      @if (state.isOwner() && state.currentTree()) { <app-access /> }
      @if (state.account() && state.isOwner()) { <app-plugin /> }
      @if (state.account()) { <app-account /> }
      @if (state.isOwner() && state.onThisComputer()) { <app-media-folder /> }

      <mat-card>
        <mat-card-header><mat-card-title>Geschichtliches Ortsverzeichnis (GOV)</mat-card-title></mat-card-header>
        <mat-card-content>
          @if (gov(); as g) {
            <p>Status: <span class="chip" [class.ok]="g.enabled">{{ g.enabled ? 'aktiviert' : 'nicht aktiviert' }}</span></p>
            @if (!g.enabled) { <p class="muted">Die Anwendung arbeitet vollständig lokal. Die GOV-Anbindung wird über <code>vornfahren.gov.mode</code> (Umgebungsvariable <code>GOV_MODE</code>) konfiguriert – siehe README.</p> }
            <p class="muted small">{{ g.attribution }}</p>
          }
        </mat-card-content>
      </mat-card>

      <mat-card>
        <mat-card-header><mat-card-title>Über Vornfahren</mat-card-title></mat-card-header>
        <mat-card-content><p class="muted">Auswertung für Family Historian: Ihre Daten pflegen Sie dort, hier werden sie ausgewertet. @if (state.onThisComputer()) { REST-API-Dokumentation: <a class="link" href="/swagger-ui.html" target="_blank" rel="noopener">Swagger UI</a> (Backend). }</p></mat-card-content>
      </mat-card>
    </div>
  `,
  styles: `.root { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; } .root .grow { flex: 1; min-width: 240px; } .tree { display: flex; align-items: center; gap: 8px; padding: 8px 0; border-bottom: 1px solid var(--mat-sys-outline-variant); } .small { font-size: 12px; }`,
})
export class SettingsComponent {
  protected readonly state = inject(StateService);
  private readonly api = inject(ApiService);
  private readonly dialog = inject(MatDialog);

  protected readonly gov = signal<GovStatus | null>(null);
  protected readonly editing = signal<string | null>(null);
  protected editName = '';

  constructor() {
    this.api.govStatus().subscribe({ next: g => this.gov.set(g), error: () => undefined });
  }

  protected async setRoot(treeId: string, person: PickedPerson | null): Promise<void> {
    await firstValueFrom(this.api.setRootPerson(treeId, person?.id ?? null));
    await this.state.loadTrees();
  }

  protected rename(t: TreeDto): void { this.editName = t.name; this.editing.set(t.id); }

  protected async saveName(t: TreeDto): Promise<void> {
    if (!this.editName.trim()) { return; }
    await firstValueFrom(this.api.updateTree(t.id, this.editName.trim(), t.description));
    this.editing.set(null);
    await this.state.loadTrees();
  }

  protected async remove(t: TreeDto): Promise<void> {
    if (await confirmDialog(this.dialog, { title: 'Stammbaum löschen?', danger: true, confirmLabel: 'Endgültig löschen',
      message: `„${t.name}“ wird hier mit allem gelöscht, auch mit Ihren Orts-Zuordnungen und Nachnamen-Entscheidungen. Die Daten in Family Historian bleiben unverändert.` })) {
      await firstValueFrom(this.api.deleteTree(t.id));
      await this.state.loadTrees();
    }
  }
}
