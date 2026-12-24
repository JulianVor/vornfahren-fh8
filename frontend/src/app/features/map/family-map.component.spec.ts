import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { MapEvents } from '../../core/models';
import { StateService } from '../../core/state.service';
import { GenealogyMapComponent } from '../../shared/genealogy-map.component';
import { FamilyMapComponent } from './family-map.component';
import { MapFilterComponent } from './map-filter.component';

const data: MapEvents = {
  treeId: 't1', eventCount: 4, personCount: 3, withoutCoordinates: 2, truncated: false,
  places: [
    { placeId: 'p1', name: 'Neugraben', latitude: 53.4, longitude: 9.8, modernLabel: 'Neugraben, Hamburg', historicalLabels: [], eventCount: 3, personCount: 2, moreEvents: false, events: [] },
    { placeId: 'p2', name: 'Harburg', latitude: 53.5, longitude: 9.9, modernLabel: 'Harburg, Hamburg', historicalLabels: [], eventCount: 1, personCount: 1, moreEvents: false, events: [] },
  ],
};

describe('FamilyMapComponent', () => {
  let fixture: ComponentFixture<FamilyMapComponent>;
  let result: () => Observable<MapEvents>;
  const api = { mapEvents: vi.fn((_tree: string, _q: unknown) => result()), searchPersons: vi.fn(() => of({ content: [] })) };

  async function settle(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  beforeEach(async () => {
    api.mapEvents.mockClear();
    result = () => of(data);
    TestBed.configureTestingModule({
      imports: [FamilyMapComponent],
      providers: [provideRouter([]), { provide: ApiService, useValue: api },
        { provide: StateService, useValue: { currentTreeId: signal('t1'), displayMode: signal('historic'), setDisplayMode: vi.fn() } }],
    });
    fixture = TestBed.createComponent(FamilyMapComponent);
    await settle();
  });

  it('lädt alle Ereignisse und zeigt Zusammenfassung und Marker', () => {
    expect(api.mapEvents).toHaveBeenCalledWith('t1', expect.objectContaining({ scope: 'ALL', eventTypes: undefined }));
    expect(fixture.nativeElement.querySelector('.status').textContent).toContain('4 Ereignisse an 2 Orten');
    expect(fixture.nativeElement.querySelector('.status').textContent).toContain('2 Ereignisse an Orten ohne Koordinaten');
    const map = fixture.debugElement.query(By.directive(GenealogyMapComponent)).componentInstance as GenealogyMapComponent;
    expect(map.markers()).toHaveLength(2);
  });

  it('wendet kombinierte Filter serverseitig an, ohne die Seite neu zu laden', async () => {
    const filter = fixture.debugElement.query(By.directive(MapFilterComponent)).componentInstance as MapFilterComponent;
    filter.changed.emit({ scope: 'ALL', groups: ['birth', 'death'], fromYear: 1850, toYear: 1900 });
    await settle();
    expect(api.mapEvents).toHaveBeenLastCalledWith('t1', expect.objectContaining({ fromYear: 1850, toYear: 1900, eventTypes: ['BIRT', 'DEAT'] }));
  });

  it('verlangt für Vorfahren/Nachkommen eine Person und fragt erst dann an', async () => {
    const filter = fixture.debugElement.query(By.directive(MapFilterComponent)).componentInstance as MapFilterComponent;
    api.mapEvents.mockClear();
    filter.changed.emit({ scope: 'ANCESTORS', groups: [] });
    await settle();
    expect(api.mapEvents).not.toHaveBeenCalled();
    expect(fixture.nativeElement.querySelector('.status').textContent).toContain('Bitte eine Person auswählen');
    filter.changed.emit({ scope: 'ANCESTORS', personId: 'x', personName: 'X', groups: [] });
    await settle();
    expect(api.mapEvents).toHaveBeenCalledWith('t1', expect.objectContaining({ scope: 'ANCESTORS', personId: 'x' }));
  });

  it('zeigt eine Meldung bei leerem Ergebnis', async () => {
    result = () => of({ ...data, places: [], eventCount: 0, personCount: 0 });
    const filter = fixture.debugElement.query(By.directive(MapFilterComponent)).componentInstance as MapFilterComponent;
    filter.changed.emit({ scope: 'ALL', groups: [], fromYear: 1000, toYear: 1100 });
    await settle();
    expect(fixture.nativeElement.textContent).toContain('Keine Ereignisse mit Koordinaten für diese Auswahl');
  });

  it('entfernt die Person des vorherigen Baums und behält den eingestellten Zeitraum', async () => {
    const filter = fixture.debugElement.query(By.directive(MapFilterComponent)).componentInstance as MapFilterComponent;
    filter.changed.emit({ scope: 'PERSON', personId: 'alt', groups: [], fromYear: 1850 });
    await settle();
    TestBed.inject(StateService).currentTreeId.set('t2');
    await settle();
    expect(api.mapEvents).toHaveBeenLastCalledWith('t2', expect.objectContaining({ scope: 'ALL', personId: undefined, fromYear: 1850 }));
  });

  it('meldet API-Fehler und lädt auf Wunsch erneut', async () => {
    result = () => throwError(() => new Error('down'));
    const filter = fixture.debugElement.query(By.directive(MapFilterComponent)).componentInstance as MapFilterComponent;
    filter.changed.emit({ scope: 'ALL', groups: ['birth'] });
    await settle();
    expect(fixture.nativeElement.querySelector('[role=alert]').textContent).toContain('konnte nicht geladen werden');
    result = () => of(data);
    (fixture.nativeElement.querySelector('.status button') as HTMLButtonElement).click();
    await settle();
    expect(fixture.nativeElement.querySelector('.status').textContent).toContain('4 Ereignisse');
  });
});
