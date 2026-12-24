import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { StateService } from '../../core/state.service';
import { PersonListComponent } from './person-list.component';

@Component({ template: '' })
class OtherPage {}

it('stellt Suche, Filter, Sortierung und Seite aus der URL wieder her', async () => {
  const tree = signal('baum');
  const searchPersons = vi.fn(() => of({ content: [], page: 1, size: 10, totalElements: 40, totalPages: 4 }));
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'personen', component: PersonListComponent }, { path: 'andere-seite', component: OtherPage }]),
      { provide: StateService, useValue: { currentTreeId: tree } },
      { provide: ApiService, useValue: { searchPersons } },
    ],
  });
  const harness = await RouterTestingHarness.create();
  const url = '/personen?q=Anna&surname=Muster&birthYearFrom=1850&size=10&page=2&sort=birthYear&dir=desc';
  await harness.navigateByUrl(url, PersonListComponent);
  await harness.navigateByUrl('/andere-seite');
  await harness.navigateByUrl(url, PersonListComponent);
  expect(searchPersons).toHaveBeenLastCalledWith(expect.objectContaining({
    treeId: 'baum', q: 'Anna', surname: 'Muster', birthYearFrom: 1850, size: 10, page: 1, sort: 'birthYear', dir: 'desc',
  }));
  expect(harness.routeNativeElement?.querySelector('input')?.value).toBe('Anna');
});
