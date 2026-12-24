import { describe, expect, it } from 'vitest';
import { PlaceRef } from './models';
import { formatBytes, lifespan, placeLabel, placeLabelOther } from './util';

const neugraben: PlaceRef = {
  placeId: 'p1', original: 'Neugraben', historicalLabel: 'Neugraben, Königreich Hannover', modernLabel: 'Neugraben, Hamburg, Deutschland',
  certainty: 'CERTAIN', hasHistoricalData: true, notes: [],
};

describe('Ortsanzeige', () => {
  it('zeigt in der historischen Ansicht die Zugehörigkeit zum Ereignisdatum', () => {
    expect(placeLabel(neugraben, 'historic')).toBe('Neugraben, Königreich Hannover');
  });

  it('zeigt in der heutigen Ansicht die heutige Bezeichnung', () => {
    expect(placeLabel(neugraben, 'modern')).toBe('Neugraben, Hamburg, Deutschland');
    expect(placeLabelOther(neugraben, 'modern')).toBe('Neugraben, Königreich Hannover');
  });

  it('fällt ohne bestätigten Ort auf den Originaltext zurück (nichts wird erfunden)', () => {
    const unlinked: PlaceRef = { original: 'Harburg', certainty: 'UNKNOWN', hasHistoricalData: false, notes: [] };
    expect(placeLabel(unlinked, 'historic')).toBe('Harburg');
    expect(placeLabel(unlinked, 'modern')).toBe('Harburg');
    expect(placeLabel(undefined, 'historic')).toBe('');
  });

  it('nutzt ohne Ereignisdatum die heutige Bezeichnung als Rückfall', () => {
    const noDate: PlaceRef = { placeId: 'p', modernLabel: 'Neugraben, Hamburg, Deutschland', certainty: 'UNKNOWN', hasHistoricalData: true, notes: [] };
    expect(placeLabel(noDate, 'historic')).toBe('Neugraben, Hamburg, Deutschland');
  });
});

describe('Lebensdaten', () => {
  it('formatiert Jahre', () => {
    expect(lifespan({ birthYear: 1854, deathYear: 1921 })).toBe('1854 – 1921');
    expect(lifespan({ birthYear: 1950 })).toBe('* 1950');
    expect(lifespan({ deathYear: 1900 })).toBe('† 1900');
    expect(lifespan({})).toBe('');
  });

  it('liest das Jahr aus ungenauen Datumstexten', () => {
    expect(lifespan({ birthDate: 'um 1854', deathDate: 'BET 1920 AND 1925' })).toBe('1854 – 1920');
  });
});

describe('Dateigrößen', () => {
  it('formatiert Bytes', () => {
    expect(formatBytes(512)).toBe('512 B');
    expect(formatBytes(2048)).toBe('2.0 KB');
    expect(formatBytes(3 * 1024 * 1024)).toBe('3.0 MB');
  });
});
