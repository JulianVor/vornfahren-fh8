import { Certainty, DisplayMode, PersonSummary, PlaceRef, Sex } from './models';

/** Lebensdaten als kurzer Text, z. B. "1854 – 1921" oder "* 1854". */
export function lifespan(p: { birthYear?: number; deathYear?: number; birthDate?: string; deathDate?: string }): string {
  const b = p.birthYear ?? yearOf(p.birthDate);
  const d = p.deathYear ?? yearOf(p.deathDate);
  if (b && d) { return `${b} – ${d}`; }
  if (b) { return `* ${b}`; }
  if (d) { return `† ${d}`; }
  return '';
}

function yearOf(text?: string): number | undefined {
  const m = text?.match(/\d{3,4}/);
  return m ? Number(m[0]) : undefined;
}

/**
 * Ortsanzeige je Anzeigeart. Historisch: Zugehörigkeit zum Ereignisdatum (nur belegte Daten), sonst der Originaltext.
 * Heute: heutige Bezeichnung des bestätigten Ortes, sonst der Originaltext.
 */
export function placeLabel(place: PlaceRef | undefined, mode: DisplayMode): string {
  if (!place) { return ''; }
  if (mode === 'historic') {
    return place.historicalLabel ?? place.original ?? place.modernLabel ?? '';
  }
  return place.modernLabel ?? place.original ?? '';
}

export function placeLabelOther(place: PlaceRef | undefined, mode: DisplayMode): string {
  return placeLabel(place, mode === 'historic' ? 'modern' : 'historic');
}

export const CERTAINTY_LABEL: Record<Certainty, string> = {
  CERTAIN: 'belegt',
  POSSIBLE: 'möglich (unscharfe Zeitangaben)',
  UNKNOWN: 'historisch nicht belegt',
};

export const SEX_LABEL: Record<Sex, string> = { MALE: 'männlich', FEMALE: 'weiblich', OTHER: 'divers', UNKNOWN: 'unbekannt' };
export const SEX_ICON: Record<Sex, string> = { MALE: 'male', FEMALE: 'female', OTHER: 'transgender', UNKNOWN: 'person' };

export function personTitle(p: PersonSummary | { displayName: string }): string {
  return p.displayName || 'Unbekannt';
}

export function debounced<T extends unknown[]>(fn: (...args: T) => void, ms: number): (...args: T) => void {
  let t: ReturnType<typeof setTimeout> | undefined;
  return (...args: T) => {
    if (t) { clearTimeout(t); }
    t = setTimeout(() => fn(...args), ms);
  };
}

export function formatBytes(n: number): string {
  if (n < 1024) { return `${n} B`; }
  if (n < 1024 * 1024) { return `${(n / 1024).toFixed(1)} KB`; }
  return `${(n / 1024 / 1024).toFixed(1)} MB`;
}

/** Titel aus Family Historian, sonst der Dateiname. */
export function fileName(m: { title?: string; originalFileRef?: string }): string {
  return m.title || m.originalFileRef?.split(/[\\/]/).pop() || 'Datei';
}

const FILE_KINDS: [string, string][] = [['pdf', 'PDF'], ['wordprocessing', 'Word'], ['msword', 'Word'], ['rtf', 'Text'],
  ['spreadsheet', 'Tabelle'], ['ms-excel', 'Tabelle'], ['presentation', 'Präsentation'], ['powerpoint', 'Präsentation'],
  ['djvu', 'DjVu'], ['text/', 'Text']];

export function fileKind(contentType?: string): string {
  return FILE_KINDS.find(([part]) => contentType?.includes(part))?.[1] ?? 'Datei';
}

export function fileSize(bytes?: number): string {
  if (!bytes) { return ''; }
  return bytes >= 1024 * 1024 ? (bytes / 1024 / 1024).toLocaleString('de-DE', { maximumFractionDigits: 1 }) + ' MB'
    : Math.ceil(bytes / 1024) + ' KB';
}
