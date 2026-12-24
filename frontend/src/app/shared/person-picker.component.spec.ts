import { TestBed } from '@angular/core/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatAutocompleteHarness } from '@angular/material/autocomplete/testing';
import { Subject, of, throwError } from 'rxjs';
import { expect, it, vi } from 'vitest';
import { ApiService } from '../core/api.service';
import { PersonPickerComponent } from './person-picker.component';

it('sucht nach einem Fehler weiter und verwirft laufende Suchen beim Baumwechsel', async () => {
  const page = { content: [{ id: 'anna', displayName: 'Anna Berg' }] };
  const late = new Subject<typeof page>();
  const searchPersons = vi.fn()
    .mockReturnValueOnce(throwError(() => new Error('offline')))
    .mockReturnValueOnce(late)
    .mockReturnValue(of(page));
  TestBed.configureTestingModule({ providers: [{ provide: ApiService, useValue: { searchPersons } }] });
  const fixture = TestBed.createComponent(PersonPickerComponent);
  fixture.componentRef.setInput('treeId', 'one');
  fixture.componentRef.setInput('limit', 8);
  const selected = vi.fn();
  fixture.componentInstance.picked.subscribe(selected);
  fixture.detectChanges();
  const picker = await TestbedHarnessEnvironment.loader(fixture).getHarness(MatAutocompleteHarness);
  await picker.focus();
  await picker.enterText('An');
  await vi.waitFor(() => expect(searchPersons).toHaveBeenCalledTimes(1));
  await picker.enterText('n');
  await vi.waitFor(() => expect(late.observed).toBe(true));
  fixture.componentRef.setInput('treeId', 'two');
  fixture.detectChanges();
  expect(late.observed).toBe(false);
  expect(await picker.getValue()).toBe('');
  await picker.enterText('Anna');
  await vi.waitFor(() => expect(searchPersons).toHaveBeenLastCalledWith({ treeId: 'two', q: 'Anna', size: 8 }));
  await vi.waitFor(async () => expect(await picker.isOpen()).toBe(true));
  await picker.selectOption({ text: /Anna Berg/ });
  expect(selected).toHaveBeenCalledWith({ id: 'anna', name: 'Anna Berg' });
});
