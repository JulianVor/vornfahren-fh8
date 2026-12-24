import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { GovTakeoverPreview } from '../../core/models';
import { GovTakeoverComponent } from './gov-takeover.component';

const preview: GovTakeoverPreview = { available: true, linked: 254, confirmed: 88, automatic: 166, open: 33, conflicts: 0 };

async function create(found: GovTakeoverPreview, nothingLinked = true) {
  const api = {
    govTakeoverPreview: vi.fn(() => of(found)),
    govTakeover: vi.fn(() => of({ linked: 254, confirmed: 88, automatic: 166, open: 33, conflicts: 0, placesAdded: 900 })),
  };
  TestBed.configureTestingModule({ imports: [GovTakeoverComponent], providers: [{ provide: ApiService, useValue: api }] });
  const fixture = TestBed.createComponent(GovTakeoverComponent);
  fixture.componentRef.setInput('treeId', 't1');
  fixture.componentRef.setInput('nothingLinked', nothingLinked);
  const done = vi.fn();
  fixture.componentInstance.done.subscribe(done);
  const settle = async () => {
    fixture.detectChanges();
    await new Promise(r => setTimeout(r));
    fixture.detectChanges();
  };
  await settle();
  return { el: fixture.nativeElement as HTMLElement, api, done, settle };
}

describe('GovTakeoverComponent', () => {
  it('zeigt, was übernehmbar ist, und übernimmt erst auf Knopfdruck', async () => {
    const { el, api, done, settle } = await create(preview);
    expect(el.textContent).toContain('254 GOV-Zuordnungen');
    expect(api.govTakeover).not.toHaveBeenCalled();
    el.querySelector('button')!.click();
    await settle();
    expect(api.govTakeover).toHaveBeenCalledWith('t1');
    expect(el.textContent).toContain('Übernommen: 254 Orte zugeordnet');
    expect(done).toHaveBeenCalledTimes(1);
  });

  it('bleibt ohne etwas zu übernehmen unsichtbar', async () => {
    const { el } = await create({ ...preview, linked: 0, open: 0 });
    expect(el.textContent?.trim()).toBe('');
  });

  it('erklärt nur ohne eigene Zuordnungen, dass die alte Datenbank fehlt', async () => {
    const missing = { ...preview, available: false, hint: 'Die Datenbank ist nicht erreichbar.' };
    expect((await create(missing)).el.textContent).toContain('nicht erreichbar');
    TestBed.resetTestingModule();
    expect((await create(missing, false)).el.textContent?.trim()).toBe('');
  });
});
