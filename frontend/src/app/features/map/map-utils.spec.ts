import { describe, expect, it } from 'vitest';
import { MapPlace, MapPlaceInfo, Station } from '../../core/models';
import { DEFAULT_FILTER, bboxText, buildJourneyLine, buildPlaceMarkers, buildStationMarkers, filterToQuery, isFilterComplete, stationLine, stationPlaceText } from './map-utils';

function place(id: string, name: string, lat: number | undefined, extra: Partial<MapPlaceInfo> = {}): MapPlaceInfo {
  return { placeId: id, name, latitude: lat, longitude: lat === undefined ? undefined : lat / 5, modernLabel: name + ', Hamburg, Deutschland', certainty: 'CERTAIN',
    hasHistoricalData: true, notes: [], sources: [], origin: 'GEDCOM_IMPORT', ...extra };
}

function station(n: number, type: string, label: string, p: MapPlaceInfo | undefined, extra: Partial<Station> = {}): Station {
  return { number: n, eventId: 'e' + n, eventType: type, typeLabel: label, label, dateOriginal: String(1850 + n), dateKnown: true, dateApproximate: false, sortYear: 1850 + n,
    place: p, hasCoordinates: p?.latitude !== undefined, ...extra };
}

const neugraben = place('p1', 'Neugraben', 53.4, { historicalLabel: 'Neugraben, Königreich Hannover' });
const harburg = place('p2', 'Harburg', 53.5);
const kein = place('p3', 'Ohne Koordinaten', undefined);

describe('Lebensstationen auf der Karte', () => {
  it('fasst mehrere Ereignisse am selben Ort zu einem Marker zusammen', () => {
    const markers = buildStationMarkers([station(1, 'BIRT', 'Geburt', neugraben), station(2, 'MARR', 'Heirat', harburg), station(3, 'DEAT', 'Tod', neugraben)], 'historic');
    expect(markers).toHaveLength(2);
    const n = markers.find(m => m.id === 'p1')!;
    expect(n.label).toBe('1');
    expect(n.extra).toBe(1);
    expect(n.popup.rows.filter(r => r.action)).toHaveLength(2);
  });

  it('erzeugt keinen Marker für Orte ohne Koordinaten', () => {
    expect(buildStationMarkers([station(1, 'BIRT', 'Geburt', kein), station(2, 'DEAT', 'Tod', undefined, { placeOriginal: 'Irgendwo' })], 'historic')).toEqual([]);
  });

  it('zeigt im Popup die historische Angabe nur, wenn sie belegt ist', () => {
    const [m] = buildStationMarkers([station(1, 'BIRT', 'Geburt', neugraben)], 'historic');
    expect(m.popup.rows.find(r => r.label === 'Historisch')!.text).toBe('Neugraben, Königreich Hannover');
    expect(m.popup.rows.find(r => r.label === 'Heute')!.text).toBe('Neugraben, Hamburg, Deutschland');
    expect(m.popup.rows.find(r => r.label === 'Quelle')!.text).toContain('GEDCOM');

    const [u] = buildStationMarkers([station(1, 'RESI', 'Wohnort', harburg, { dateKnown: false, dateOriginal: undefined, sortYear: undefined })], 'historic');
    expect(u.popup.rows.find(r => r.label === 'Historisch')!.text).toContain('Ereignisdatum unbekannt');
  });

  it('wählt Orttext nach Anzeigeart und erfindet keine historische Zuordnung', () => {
    const s = station(1, 'BIRT', 'Geburt', neugraben);
    expect(stationPlaceText(s, 'historic')).toBe('Neugraben, Königreich Hannover');
    expect(stationPlaceText(s, 'modern')).toBe('Neugraben, Hamburg, Deutschland');
    const ohne = station(2, 'BIRT', 'Geburt', harburg, { placeOriginal: 'Harburg (Elbe)' });
    expect(stationPlaceText(ohne, 'historic')).toBe('Harburg (Elbe)');
    expect(stationLine(s, 'historic')).toBe('1851 – Geburt – Neugraben, Königreich Hannover');
    expect(stationLine(station(3, 'DEAT', 'Tod', undefined, { dateKnown: false, dateOriginal: undefined }), 'historic')).toBe('Datum unbekannt – Tod – ohne Ortsangabe');
    expect(stationLine(station(4, 'RESI', 'Wohnort', harburg, { dateOriginal: 'um 1855', dateApproximate: true }), 'modern')).toContain('um 1855');
  });

  it('verbindet nur bekannte, datierte Stationen mit Koordinaten in zeitlicher Reihenfolge', () => {
    const stations = [
      station(1, 'BIRT', 'Geburt', neugraben), station(2, 'RESI', 'Wohnort', neugraben), station(3, 'MARR', 'Heirat', harburg),
      station(4, 'RESI', 'Wohnort', kein), station(5, 'RESI', 'Wohnort', place('p4', 'Undatiert', 54), { dateKnown: false, sortYear: undefined }),
      station(6, 'DEAT', 'Tod', neugraben),
    ];
    const lines = buildJourneyLine(stations);
    expect(lines).toHaveLength(1);
    expect(lines[0]).toEqual([[53.4, 53.4 / 5], [53.5, 53.5 / 5], [53.4, 53.4 / 5]]);
    expect(buildJourneyLine([station(1, 'BIRT', 'Geburt', neugraben)])).toEqual([]);
  });
});

describe('Familienlandkarte', () => {
  const mp: MapPlace = {
    placeId: 'p1', name: 'Neugraben', latitude: 53.4, longitude: 9.8, modernLabel: 'Neugraben, Hamburg, Deutschland', historicalLabels: ['Neugraben, Königreich Hannover'],
    eventCount: 3, personCount: 2, moreEvents: false,
    events: [{ eventId: 'e1', type: 'BIRT', typeLabel: 'Geburt', dateOriginal: '1854', personIds: ['a'], personNames: 'Johann', certainty: 'CERTAIN', historicalLabel: 'Neugraben, Königreich Hannover' }],
  };

  it('bildet je Ort einen Marker mit Anzahl und Verknüpfung zur Person', () => {
    const [m] = buildPlaceMarkers([mp], 'historic');
    expect(m.label).toBe('3');
    expect(m.popup.rows.some(r => r.text.includes('3 Ereignisse') && r.text.includes('2 Personen'))).toBe(true);
    expect(m.popup.rows.find(r => r.routerLink)!.routerLink).toEqual(['/personen', 'a']);
  });

  it('übersetzt Filter in eine API-Anfrage', () => {
    expect(filterToQuery(DEFAULT_FILTER)).toEqual({ scope: 'ALL', personId: undefined, fromYear: undefined, toYear: undefined, eventTypes: undefined, bbox: undefined });
    const q = filterToQuery({ scope: 'ANCESTORS', personId: 'x', groups: ['birth', 'burial'], fromYear: 1800, toYear: 1850 }, '1,2,3,4');
    expect(q).toEqual({ scope: 'ANCESTORS', personId: 'x', fromYear: 1800, toYear: 1850, eventTypes: ['BIRT', 'BURI', 'CREM'], bbox: '1,2,3,4' });
    expect(isFilterComplete({ ...DEFAULT_FILTER, scope: 'PERSON' })).toBe(false);
    expect(isFilterComplete({ ...DEFAULT_FILTER, scope: 'PERSON', personId: 'x' })).toBe(true);
  });

  it('erweitert den Kartenausschnitt leicht und begrenzt ihn auf gültige Längen', () => {
    expect(bboxText({ minLon: 0, minLat: 10, maxLon: 10, maxLat: 20, zoom: 5 } as never)).toBe('-1.00000,9.00000,11.00000,21.00000');
    expect(bboxText({ minLon: -190, minLat: 0, maxLon: 200, maxLat: 1 })).toMatch(/^-180\.00000,.*,180\.00000,/);
    expect(bboxText({ minLon: 0, minLat: -85, maxLon: 10, maxLat: 89 })).toMatch(/,-90\.00000,.*,90\.00000$/);
  });
});
