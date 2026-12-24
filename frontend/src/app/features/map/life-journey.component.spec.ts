import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { LifeJourney, MapPlaceInfo, Station } from '../../core/models';
import { StateService } from '../../core/state.service';
import { GenealogyMapComponent } from '../../shared/genealogy-map.component';
import { LifeJourneyComponent } from './life-journey.component';
import { LifeStationListComponent } from './life-station-list.component';

function info(id: string, name: string, lat?: number): MapPlaceInfo {
  return { placeId: id, name, latitude: lat, longitude: lat === undefined ? undefined : 9 + lat / 100, modernLabel: name + ', Deutschland', certainty: 'CERTAIN',
    hasHistoricalData: false, notes: [], sources: [] };
}
function st(n: number, type: string, label: string, p?: MapPlaceInfo): Station {
  return { number: n, eventId: 'e' + n, eventType: type, typeLabel: label, label, dateOriginal: String(1850 + n), dateKnown: true, dateApproximate: false, sortYear: 1850 + n, place: p, hasCoordinates: p?.latitude !== undefined };
}

const journey: LifeJourney = {
  personId: 'p1', personName: 'Johann Beispiel', withCoordinates: 3, withoutCoordinates: 1, withoutPlace: 0,
  stations: [st(1, 'BIRT', 'Geburt', info('a', 'Neugraben', 53)), st(2, 'MARR', 'Heirat', info('b', 'Harburg', 54)), st(3, 'RESI', 'Wohnort', info('c', 'Ohne Koordinaten')),
    st(4, 'DEAT', 'Tod', info('a', 'Neugraben', 53))],
};

describe('LifeJourneyComponent', () => {
  let fixture: ComponentFixture<LifeJourneyComponent>;
  let result: () => Observable<LifeJourney>;
  const api = { lifeJourney: vi.fn(() => result()) };

  async function create(): Promise<void> {
    fixture = TestBed.createComponent(LifeJourneyComponent);
    fixture.componentRef.setInput('personId', 'p1');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  beforeEach(() => {
    api.lifeJourney.mockClear();
    result = () => of(journey);
    TestBed.configureTestingModule({
      imports: [LifeJourneyComponent],
      providers: [provideRouter([]), { provide: ApiService, useValue: api },
        { provide: StateService, useValue: { displayMode: signal('historic'), setDisplayMode: vi.fn() } }],
    });
  });

  it('zeigt chronologische Liste und einen Marker je Ort mit Koordinaten', async () => {
    await create();
    const items = fixture.debugElement.queryAll(By.css('.station'));
    expect(items.map(i => i.nativeElement.getAttribute('data-number'))).toEqual(['1', '2', '3', '4']);
    expect(items[0].nativeElement.textContent).toContain('Geburt');
    // Ort ohne Koordinaten bleibt in der Liste, erzeugt aber keinen Marker (Neugraben zählt doppelt, Harburg einfach)
    const map = fixture.debugElement.query(By.directive(GenealogyMapComponent)).componentInstance as GenealogyMapComponent;
    expect(map.markers().map(m => m.id).sort()).toEqual(['a', 'b']);
    expect(items[2].nativeElement.querySelector('.nocoord')).not.toBeNull();
    expect(fixture.nativeElement.textContent).toContain('1 Ereignis hat einen Ort ohne Koordinaten');
  });

  it('synchronisiert Liste und Karte: Klick auf einen Eintrag wählt den Ort, Klick auf einen Marker den Eintrag', async () => {
    await create();
    const map = fixture.debugElement.query(By.directive(GenealogyMapComponent)).componentInstance as GenealogyMapComponent;
    fixture.debugElement.queryAll(By.css('.station'))[1].nativeElement.click();
    fixture.detectChanges();
    expect(map.selectedId()).toBe('b');
    expect(fixture.debugElement.query(By.css('.station.selected')).nativeElement.getAttribute('data-number')).toBe('2');

    // Marker am Ort "a" (Stationen 1 und 4): erste Station wird gewählt, die andere am selben Ort wird mit hervorgehoben
    map.markerSelected.emit('a');
    fixture.detectChanges();
    expect(fixture.debugElement.query(By.css('.station.selected')).nativeElement.getAttribute('data-number')).toBe('1');
    expect(fixture.debugElement.query(By.css('.station.at-place')).nativeElement.getAttribute('data-number')).toBe('4');

    // Klick auf eine Zeile im Popup wählt die entsprechende Station
    map.popupAction.emit('station:4');
    fixture.detectChanges();
    expect(fixture.debugElement.query(By.css('.station.selected')).nativeElement.getAttribute('data-number')).toBe('4');
  });

  it('zeigt eine Meldung ohne Stationen', async () => {
    result = () => of({ ...journey, stations: [], withCoordinates: 0, withoutCoordinates: 0 });
    await create();
    expect(fixture.nativeElement.textContent).toContain('keine Ereignisse mit Ortsangabe');
    expect(fixture.debugElement.query(By.directive(GenealogyMapComponent))).toBeNull();
  });

  it('zeigt die Liste, aber keine Karte, wenn keine Station Koordinaten hat', async () => {
    result = () => of({ ...journey, stations: [st(1, 'BIRT', 'Geburt', info('x', 'Irgendwo'))], withCoordinates: 0, withoutCoordinates: 1 });
    await create();
    expect(fixture.debugElement.query(By.directive(GenealogyMapComponent))).toBeNull();
    expect(fixture.debugElement.query(By.directive(LifeStationListComponent))).not.toBeNull();
    expect(fixture.nativeElement.textContent).toContain('Keine der Stationen hat Koordinaten');
  });

  it('meldet API-Fehler und erlaubt einen neuen Versuch', async () => {
    result = () => throwError(() => new Error('down'));
    await create();
    expect(fixture.nativeElement.querySelector('[role=alert]').textContent).toContain('konnten nicht geladen werden');
    result = () => of(journey);
    (fixture.nativeElement.querySelector('[role=alert] button') as HTMLButtonElement).click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(fixture.debugElement.queryAll(By.css('.station'))).toHaveLength(4);
    expect(api.lifeJourney).toHaveBeenCalledTimes(2);
  });
});
