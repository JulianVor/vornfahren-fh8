import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatSelectHarness } from '@angular/material/select/testing';
import { provideRouter, Router, withComponentInputBinding } from '@angular/router';
import { of } from 'rxjs';
import { expect, it, vi } from 'vitest';
import { App } from './app';
import { routes } from './app.routes';
import { ApiService } from './core/api.service';
import { StateService } from './core/state.service';

/** Anmeldestatus und Stammbäume kommen nacheinander; erst danach steht die Oberfläche. */
async function settle(fixture: ComponentFixture<App>): Promise<void> {
  for (let i = 0; i < 3; i++) {
    fixture.detectChanges();
    await new Promise(resolve => setTimeout(resolve));
    await fixture.whenStable();
  }
}

it('öffnet einen Orts-Direktlink im zugehörigen Baum und wechselt beim Baumwechsel zur neuen Ortsliste', async () => {
  const owner = 'nord', other = 'sued';
  const api = {
    trees: () => of([{ id: owner, name: 'Nord' }, { id: other, name: 'Süd' }]),
    fhMirrors: () => of([]),
    authStatus: () => of({ setupRequired: false, recovery: false, local: true, account: { email: 'a@b.test', name: 'A' } }),
    place: () => of({ id: 'hafen', treeId: owner, modernLabel: 'Hafen', origin: 'MANUAL', names: [], affiliations: [],
      history: [], externalIds: [], sources: [] }),
    placeOverview: vi.fn((tree: string) => of({ content: [{ id: 'stadt', modernLabel: tree === other ? 'Südstadt' : 'Nordstadt' }], totalElements: 1 })),
    reviewSummary: () => of({ counts: { AMBIGUOUS: 0, NOT_FOUND: 0, UNCHECKED: 0 }, flagged: 0 }),
  };
  TestBed.configureTestingModule({ providers: [provideRouter(routes, withComponentInputBinding()),
    { provide: ApiService, useValue: api }] });
  const state = TestBed.inject(StateService);
  state.selectTree(other);
  const fixture = TestBed.createComponent(App);
  const router = TestBed.inject(Router);
  await settle(fixture);
  fixture.nativeElement.querySelector('mat-sidenav-content').scrollTo = vi.fn();
  await router.navigateByUrl('/orte/hafen');
  await fixture.whenStable();
  expect(state.currentTreeId()).toBe(owner);
  expect(fixture.nativeElement.querySelector('main h1')?.textContent).toBe('Hafen');

  const selector = await TestbedHarnessEnvironment.loader(fixture).getHarness(MatSelectHarness.with({ selector: '.tree-select' }));
  await selector.clickOptions({ text: 'Süd' });
  await fixture.whenStable();
  expect(router.url).toBe('/orte');
  expect(state.currentTreeId()).toBe(other);
  expect(api.placeOverview.mock.lastCall?.[0]).toBe(other);
  expect(fixture.nativeElement.querySelector('main .item b')?.textContent).toBe('Südstadt');
});

function start(api: object): ComponentFixture<App> {
  TestBed.configureTestingModule({ providers: [provideRouter(routes, withComponentInputBinding()), { provide: ApiService, useValue: api }] });
  const fixture = TestBed.createComponent(App);
  fixture.detectChanges();
  return fixture;
}

const signedIn = { setupRequired: false, recovery: false, local: true, account: { email: 'a@b.test', name: 'A' } };

it('zeigt ohne Anmeldung nur die Anmeldung und lädt keine Daten', async () => {
  const trees = vi.fn(() => of([]));
  const fixture = start({ trees, authStatus: () => of({ ...signedIn, account: null }) });
  await settle(fixture);
  expect(fixture.nativeElement.querySelector('app-sign-in mat-card-title')?.textContent).toBe('Anmelden');
  expect(fixture.nativeElement.querySelector('mat-sidenav')).toBeNull();
  expect(trees).not.toHaveBeenCalled();
});

it('bietet beim ersten Start das Anlegen des Kontos an', async () => {
  const fixture = start({ authStatus: () => of({ ...signedIn, setupRequired: true, account: null }) });
  await settle(fixture);
  expect(fixture.nativeElement.querySelector('app-sign-in mat-card-title')?.textContent).toBe('Einrichten');
});

it('bietet ohne Stammbaum das Plugin zum Herunterladen an', async () => {
  const fixture = start({ trees: () => of([]), fhMirrors: () => of([]), authStatus: () => of(signedIn) });
  await settle(fixture);
  expect(fixture.nativeElement.querySelector('.onboarding a[href="/api/fh/plugin"]')).not.toBeNull();
});

it('bietet auf einem Server kein Synchronisieren an, meldet aber neue Daten des Plugins', async () => {
  let version = 'alt';
  const mirrors = vi.fn(() => of([{ treeId: 't', version }]));
  const fixture = start({ trees: () => of([{ id: 't', name: 'Baum' }]), fhMirrors: mirrors,
    authStatus: () => of({ ...signedIn, local: false }) });
  await settle(fixture);
  const sync = () => (fixture.nativeElement as HTMLElement).querySelector('app-fh-sync')!;
  expect(sync().textContent?.trim()).toBe('');

  version = 'neu';
  window.dispatchEvent(new Event('focus'));
  await settle(fixture);
  expect(sync().textContent).toContain('Neue Daten anzeigen');
  expect(sync().textContent).not.toContain('Synchronisieren');
});

it('lässt jeden mit dem Einrichtungscode ein eigenes Konto anlegen', async () => {
  const register = vi.fn(() => of({ email: 'neu@b.test', name: 'Neu' }));
  const fixture = start({ register, authStatus: () => of({ ...signedIn, local: false, account: null }) });
  await settle(fixture);
  const page = fixture.nativeElement as HTMLElement;
  const button = (text: string) => [...page.querySelectorAll('button')].find(b => b.textContent?.trim() === text)!;
  button('Neues Konto anlegen').click();
  await settle(fixture);
  expect(page.querySelector('mat-card-title')?.textContent).toBe('Registrieren');
  for (const [field, value] of [['name', 'Neu'], ['email', 'neu@b.test'], ['password', 'ein-langes-passwort'], ['code', ' geheim ']]) {
    const input = page.querySelector<HTMLInputElement>(`input[name="${field}"]`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }
  await settle(fixture);
  button('Registrieren').click();
  await settle(fixture);
  expect(register).toHaveBeenCalledWith({ name: 'Neu', email: 'neu@b.test', password: 'ein-langes-passwort', code: 'geheim' });
});

it('zeigt die Seite zum Verbinden des Plugins ohne die übrige Oberfläche und erlaubt erst auf Klick', async () => {
  const approve = vi.fn(() => of(undefined));
  const fixture = start({ trees: () => of([]), authStatus: () => of(signedIn), approveConnect: approve,
    connectRequest: (code: string) => of({ code, name: 'WOHNZIMMER-PC', approved: false }) });
  await settle(fixture);
  fixture.nativeElement.querySelector('mat-sidenav-content').scrollTo = vi.fn();
  await TestBed.inject(Router).navigateByUrl('/verbinden?code=ABCD-EFGH');
  await settle(fixture);
  const page = fixture.nativeElement as HTMLElement;
  expect(page.querySelector('mat-sidenav')).toBeNull();
  expect(page.querySelector('app-connect .code')?.textContent).toBe('ABCD-EFGH');
  expect(page.textContent).toContain('WOHNZIMMER-PC');
  expect(approve).not.toHaveBeenCalled();
  (page.querySelector('app-connect button') as HTMLButtonElement).click();
  await settle(fixture);
  expect(approve).toHaveBeenCalledWith('ABCD-EFGH');
  expect(page.textContent).toContain('Kehren Sie zu Family Historian zurück');
});
