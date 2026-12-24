import { TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiService } from '../core/api.service';
import { FhMirror } from '../core/models';
import { StateService } from '../core/state.service';
import { FhSyncComponent } from './fh-sync.component';

const mirror: FhMirror = { treeId: 't1', treeName: 'Zweig', project: 'Zweig', sourcePath: 'C:\\P\\Zweig.fh_data\\Zweig.ged',
  syncedAt: '2026-12-24T10:00:00Z', persons: 3, families: 1, events: 4, version: 'a' };

describe('FhSyncComponent', () => {
  let mirrors: FhMirror[];
  let changed: boolean;
  const api = { fhMirrors: vi.fn(() => of(mirrors)), fhSyncFile: vi.fn((_p: string) => of({ changed, mirror: { ...mirror, version: 'b' } })) };
  const dialog = { open: vi.fn(() => ({ afterClosed: () => of('C:\\P\\Neu.fh_data\\Neu.ged') })) };
  const snack = { open: vi.fn() };

  async function create() {
    TestBed.configureTestingModule({ imports: [FhSyncComponent], providers: [
      { provide: ApiService, useValue: api }, { provide: MatDialog, useValue: dialog }, { provide: MatSnackBar, useValue: snack }] });
    const fixture = TestBed.createComponent(FhSyncComponent);
    const reload = vi.spyOn(fixture.componentInstance, 'reload').mockImplementation(() => undefined);
    fixture.detectChanges();
    await fixture.whenStable();
    const el: HTMLElement = fixture.nativeElement;
    const click = async () => {
      el.querySelector('button')!.click();
      await new Promise(r => setTimeout(r));
      fixture.detectChanges();
    };
    return { fixture, el, click, reload };
  }

  beforeEach(() => {
    mirrors = [mirror];
    changed = true;
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
  });

  it('liest die bekannte Projektdatei neu ein, wählt ihren Stammbaum und lädt neu', async () => {
    const { click, reload } = await create();
    await click();
    expect(api.fhSyncFile).toHaveBeenCalledWith(mirror.sourcePath);
    expect(dialog.open).not.toHaveBeenCalled();
    expect(TestBed.inject(StateService).currentTreeId()).toBe('t1');
    expect(sessionStorage.getItem('vornfahren.synced')).toContain('3 Personen');
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('lädt ohne Änderungen nicht neu', async () => {
    changed = false;
    const { click, reload } = await create();
    await click();
    expect(reload).not.toHaveBeenCalled();
    expect(snack.open.mock.calls[0][0]).toContain('Keine Änderungen');
  });

  it('fragt beim ersten Mal nach der Projektdatei', async () => {
    mirrors = [];
    const { click } = await create();
    await click();
    expect(api.fhSyncFile).toHaveBeenCalledWith('C:\\P\\Neu.fh_data\\Neu.ged');
  });

  it('bietet nach der Rückkehr ins Fenster an, was das Plugin inzwischen geschickt hat', async () => {
    const { fixture, el, click, reload } = await create();
    window.dispatchEvent(new Event('focus'));
    await fixture.whenStable();
    fixture.detectChanges();
    expect(el.textContent).not.toContain('Neue Daten');
    mirrors = [{ ...mirror, version: 'vom Plugin' }];
    window.dispatchEvent(new Event('focus'));
    await new Promise(r => setTimeout(r));
    fixture.detectChanges();
    expect(el.textContent).toContain('Neue Daten anzeigen');
    await click();
    expect(reload).toHaveBeenCalledTimes(1);
    expect(api.fhSyncFile).not.toHaveBeenCalled();
  });
});
