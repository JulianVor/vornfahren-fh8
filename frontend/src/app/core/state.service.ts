import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApiService } from './api.service';
import { AuthStatus, DisplayMode, TreeDto } from './models';

function load(key: string): string | null {
  try { return localStorage.getItem(key); } catch { return null; }
}
function save(key: string, value: string): void {
  try { localStorage.setItem(key, value); } catch { /* ohne Speicher weiterarbeiten */ }
}

/** Globaler Zustand: Anmeldung, aktueller Stammbaum und Anzeigeart der Orte (historisch / heute). */
@Injectable({ providedIn: 'root' })
export class StateService {
  private readonly api = inject(ApiService);

  readonly trees = signal<TreeDto[]>([]);
  readonly loaded = signal(false);
  readonly currentTreeId = signal<string | null>(load('vornfahren.tree'));
  readonly displayMode = signal<DisplayMode>((load('vornfahren.display') as DisplayMode) || 'historic');
  readonly currentTree = computed(() => this.trees().find(t => t.id === this.currentTreeId()) ?? null);
  readonly auth = signal<AuthStatus | null>(null);
  readonly account = computed(() => this.auth()?.account ?? null);
  /** Nur zum Ausblenden von Knöpfen; was erlaubt ist, entscheidet der Server. */
  readonly isOwner = computed(() => this.currentTree()?.role !== 'MEMBER');
  /** Läuft der Browser auf dem Rechner der Anwendung? Nur dann geht, was auf dessen Dateien zugreift. */
  readonly onThisComputer = computed(() => this.auth()?.local ?? true);

  async loadAuth(): Promise<void> {
    this.auth.set(await firstValueFrom(this.api.authStatus()));
  }

  /** Die Anmeldung ist abgelaufen: nichts vom bisherigen Konto stehen lassen. */
  signedOut(): void {
    this.auth.update(a => a && { ...a, account: null });
    this.trees.set([]);
    this.loaded.set(false);
  }

  async loadTrees(): Promise<void> {
    const trees = await firstValueFrom(this.api.trees());
    this.trees.set(trees);
    const current = this.currentTreeId();
    if (!current || !trees.some(t => t.id === current)) {
      this.selectTree(trees.length ? trees[0].id : null);
    }
    this.loaded.set(true);
  }

  selectTree(id: string | null): void {
    this.currentTreeId.set(id);
    if (id) { save('vornfahren.tree', id); }
  }

  setDisplayMode(mode: DisplayMode): void {
    this.displayMode.set(mode);
    save('vornfahren.display', mode);
  }

  /** Aktueller Stammbaum oder Fehler (Seiten werden nur mit Stammbaum gezeigt). */
  requireTreeId(): string {
    const id = this.currentTreeId();
    if (!id) { throw new Error('Kein Stammbaum gewählt'); }
    return id;
  }
}
