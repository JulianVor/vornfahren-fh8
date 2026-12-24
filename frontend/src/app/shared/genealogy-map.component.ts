import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, afterNextRender, effect, inject, input, output, signal, untracked, viewChild } from '@angular/core';
import { Router } from '@angular/router';
import * as L from 'leaflet';
import 'leaflet.markercluster';

/**
 * Das Cluster-Plugin ergaenzt Leaflets eigenes Objekt. Im gebauten Paket ist der Namensraum des Moduls nur eine Abschrift
 * davon, der die Ergaenzung fehlt; deshalb wird hier das Objekt selbst gefragt.
 */
const leaflet = (): typeof L => (L as unknown as { default?: typeof L }).default ?? L;

/** Zeile in einem Marker-Popup. routerLink = Sprung zu einer Seite, action = Rückmeldung an die umgebende Komponente. */
export interface MapPopupRow { label?: string; text: string; routerLink?: string[]; action?: string; muted?: boolean; }
export interface MapPopup { title: string; subtitle?: string; rows: MapPopupRow[]; }
export interface MapMarker {
  id: string; lat: number; lon: number;
  /** Beschriftung des Markers (z. B. Nummer der Station oder Anzahl der Ereignisse) */
  label: string;
  /** Zusatzzähler (z. B. weitere Ereignisse am selben Ort) */
  extra?: number;
  title: string;
  popup: MapPopup;
  /** Markergröße relativ (1 = normal) */
  scale?: number;
  /** Anteile für einen mehrfarbigen Ring (z. B. Familienzweige); ohne Angabe ein einfarbiger Punkt */
  segments?: MapSegment[];
  /** Die Stelle steht nur ungefähr für das Bezeichnete (hohle, gestrichelte Markierung) */
  approximate?: boolean;
}
export interface MapSegment { color: string; count: number; }

/** Kreisanteile als CSS-Verlauf; zusammenfassen lassen sich mehrere Marker, indem man gleiche Farben addiert. */
export function ringGradient(segments: MapSegment[]): string {
  const total = segments.reduce((sum, s) => sum + s.count, 0) || 1;
  let from = 0;
  const stops = segments.map(s => {
    const to = from + (360 * s.count) / total;
    const stop = `${s.color} ${from.toFixed(1)}deg ${to.toFixed(1)}deg`;
    from = to;
    return stop;
  });
  return `conic-gradient(${stops.join(', ')})`;
}

function ring(segments: MapSegment[], size: number, label: string, selected: boolean): string {
  return `<span class="gm-ring${selected ? ' selected' : ''}" style="width:${size}px;height:${size}px;background:${ringGradient(segments)}">`
    + `<span class="gm-ring-core">${esc(label)}</span></span>`;
}

/** Gebogener Pfeil von einem Ort zu einem anderen */
export interface MapPath {
  id: string; from: [number, number]; to: [number, number]; color: string; weight: number; title: string;
  dashed?: boolean; faded?: boolean;
  /** Stärke der Krümmung; unterschiedliche Werte halten Pfeile zwischen denselben Orten auseinander */
  bend?: number;
}

/** Punkte eines Bogens. Er weicht in Laufrichtung nach rechts aus, so liegen Hin- und Rückweg nebeneinander. */
export function curve(from: [number, number], to: [number, number], bend = 0.15, steps = 24): [number, number][] {
  const stretch = Math.cos(((from[0] + to[0]) / 2) * Math.PI / 180);
  const [ax, ay, bx, by] = [from[1] * stretch, from[0], to[1] * stretch, to[0]];
  const cx = (ax + bx) / 2 + (by - ay) * bend;
  const cy = (ay + by) / 2 - (bx - ax) * bend;
  return Array.from({ length: steps + 1 }, (_, i) => {
    const t = i / steps;
    const u = 1 - t;
    return [u * u * ay + 2 * u * t * cy + t * t * by, (u * u * ax + 2 * u * t * cx + t * t * bx) / stretch];
  });
}

/** Richtung auf dem Bildschirm in Grad (0 = rechts, 90 = unten); in der Mercator-Karte auf jeder Zoomstufe gleich */
export function heading(from: [number, number], to: [number, number]): number {
  const a = L.CRS.EPSG3857.latLngToPoint(L.latLng(from[0], from[1]), 10);
  const b = L.CRS.EPSG3857.latLngToPoint(L.latLng(to[0], to[1]), 10);
  return Math.atan2(b.y - a.y, b.x - a.x) * 180 / Math.PI;
}

/** Dunkler Rand unter dem Pfeil, damit auch helle Farben auf der Karte zu sehen sind; ausgewählt: breit und rot */
function casingStyle(p: MapPath, selected: boolean): L.PathOptions {
  return {
    color: selected ? '#b3261e' : '#1d1b20', weight: p.weight + (selected ? 6 : 2.5), opacity: selected ? 0.9 : p.faded ? 0.1 : 0.45,
    dashArray: p.dashed ? '7 7' : undefined,
  };
}

/** Fläche zu einem Marker (gleiche id); gestrichelt = nur ungefähre Zuordnung */
export interface MapArea { id: string; points: [number, number][]; title: string; dashed?: boolean; }
export interface MapView { minLon: number; minLat: number; maxLon: number; maxLat: number; zoom: number; }

/** Kartenkacheln: OpenStreetMap-kompatibel; per localStorage ('vornfahren.tileUrl') durch einen eigenen/lokalen Kachelserver ersetzbar. */
export const DEFAULT_TILE_URL = 'https://tile.openstreetmap.org/{z}/{x}/{y}.png';
export const TILE_ATTRIBUTION = '© <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap</a>-Mitwirkende';

function tileUrl(): string {
  try { return localStorage.getItem('vornfahren.tileUrl') || DEFAULT_TILE_URL; } catch { return DEFAULT_TILE_URL; }
}

/** So weit (in Pixeln) müssen Marker mindestens auseinanderliegen, damit jeder lesbar und anklickbar bleibt */
const PIN_GAP = 32;

/** Nächstgelegener freier Platz neben den schon vergebenen: erst die Stelle selbst, dann ringsum, Ring für Ring */
export function freeSpot(wanted: { x: number; y: number }, taken: { x: number; y: number }[]): { x: number; y: number } {
  const free = (x: number, y: number): boolean => taken.every(t => Math.abs(t.x - x) >= PIN_GAP || Math.abs(t.y - y) >= PIN_GAP);
  for (let ring = 0; ; ring++) {
    for (let dy = -ring; dy <= ring; dy++) {
      for (let dx = -ring; dx <= ring; dx++) {
        const x = wanted.x + dx * PIN_GAP;
        const y = wanted.y + dy * PIN_GAP;
        if (Math.max(Math.abs(dx), Math.abs(dy)) === ring && free(x, y)) { return { x, y }; }
      }
    }
  }
}

/** Unterhalb dieser Zoomstufe sind ein Kreis oder ein Ort nur noch ein Fleck */
const OVERVIEW_ZOOM = 8;

function areaStyle(a: MapArea, selected: boolean): L.PathOptions {
  const color = selected ? '#b3261e' : '#6750a4';
  return { color, fillColor: color, weight: selected ? 3.5 : 2.5, opacity: 0.95, fillOpacity: selected ? 0.2 : 0.1, dashArray: a.dashed ? '7 7' : undefined };
}

/** Grobe Größe, damit kleine Flächen über großen liegen und anklickbar bleiben */
function span(a: MapArea): number {
  const b = L.latLngBounds(a.points);
  return (b.getNorth() - b.getSouth()) * (b.getEast() - b.getWest());
}

function esc(s: string): string {
  return s.replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c] as string));
}

/**
 * Wiederverwendbare Leaflet-Karte: Marker (optional geclustert), Flächen, Popups, Verbindungslinien, Auswahl/Hervorhebung,
 * automatische Ausrichtung und Rückmeldung des sichtbaren Ausschnitts. Gibt beim Entfernen alle Leaflet-Ressourcen frei.
 */
@Component({
  selector: 'app-genealogy-map',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="wrap" [style.height]="height()">
      <div #host class="map" role="application" [attr.aria-label]="ariaLabel()"></div>
      @if (keepView() && markers().length > 1) { <button type="button" class="all" (click)="showAll()">Alle zeigen</button> }
      @if (tilesFailed()) {
        <div class="hint">Kartenkacheln konnten nicht geladen werden (keine Internetverbindung?). Die Marker bleiben nutzbar.</div>
      }
    </div>
  `,
  styles: `
    :host { display: block; }
    .wrap { position: relative; border: 1px solid var(--mat-sys-outline-variant); border-radius: 12px; overflow: hidden; background: var(--mat-sys-surface-container); }
    .map { position: absolute; inset: 0; z-index: 0; font-family: inherit; }
    .all { position: absolute; top: 10px; right: 10px; z-index: 500; padding: 5px 10px; border: 1px solid rgba(0, 0, 0, .35); border-radius: 6px;
      background: #fff; color: #1d1b20; font: 500 12px/1.2 inherit; font-family: inherit; cursor: pointer; box-shadow: 0 1px 4px rgba(0, 0, 0, .3); }
    .hint { position: absolute; left: 8px; bottom: 28px; right: 8px; z-index: 500; padding: 6px 10px; border-radius: 8px; font-size: 12px;
      background: var(--mat-sys-tertiary-container); color: var(--mat-sys-on-tertiary-container); }
  `,
})
export class GenealogyMapComponent {
  readonly markers = input<MapMarker[]>([]);
  readonly areas = input<MapArea[]>([]);
  readonly paths = input<MapPath[]>([]);
  readonly selectedPathId = input<string | null>(null);
  readonly pathSelected = output<string>();
  /**
   * Zum Vergleichen mehrerer Orte: Marker verdecken einander nie (nahe rücken zur Seite), bei Auswahlwechsel bleibt der Ausschnitt, solange das Gewählte zu erkennen ist; aus der
   * weiten Übersicht wird herangezoomt, und „Alle zeigen“ führt zurück.
   */
  readonly keepView = input(false);
  /** Verbindungslinien als Koordinatenfolgen [lat, lon] (nur zur Visualisierung der Reihenfolge) */
  readonly lines = input<[number, number][][]>([]);
  readonly cluster = input(false);
  /** Ab welchem Abstand in Pixeln Marker zusammengefasst werden */
  readonly clusterRadius = input(50);
  /** Worauf die Karte ausgerichtet wird; null = auf alle Marker und Flächen */
  readonly focus = input<[number, number][] | null>(null);
  readonly selectedId = input<string | null>(null);
  /** Ändert sich dieser Wert, richtet sich die Karte auf alle Marker aus */
  readonly fitKey = input<unknown>(0);
  readonly height = input('440px');
  readonly ariaLabel = input('Karte');

  readonly markerSelected = output<string>();
  readonly popupAction = output<string>();
  /** Sichtbarer Kartenausschnitt nach Verschieben/Zoomen durch die Nutzer (nicht nach automatischer Ausrichtung) */
  readonly viewChanged = output<MapView>();

  protected readonly tilesFailed = signal(false);
  private readonly host = viewChild.required<ElementRef<HTMLElement>>('host');
  private readonly router = inject(Router);
  private map: L.Map | null = null;
  private layer: L.LayerGroup | L.MarkerClusterGroup | null = null;
  private lineLayer: L.LayerGroup | null = null;
  private areaLayer: L.LayerGroup | null = null;
  private pathLayer: L.LayerGroup | null = null;
  private readonly casings = new Map<string, { casing: L.Polyline; data: MapPath }>();
  private readonly shapes = new Map<string, { shape: L.Polygon; data: MapArea }>();
  /** Ausweichen je Marker in Pixeln, abhängig von der Zoomstufe */
  private readonly offsets = new Map<string, { x: number; y: number }>();
  private readonly byId = new Map<string, { marker: L.Marker; data: MapMarker }>();
  private lastFit: unknown = undefined;
  private needsFit = false;
  private programmatic = false;
  private moveTimer: ReturnType<typeof setTimeout> | undefined;
  private resizeObserver: ResizeObserver | undefined;

  constructor() {
    afterNextRender(() => this.init());
    effect(() => {
      this.markers(); this.areas(); this.paths(); this.lines(); this.cluster(); this.fitKey();
      untracked(() => this.render());
    });
    effect(() => {
      this.selectedId();
      untracked(() => this.applySelection(true));
    });
    effect(() => {
      const selected = this.selectedPathId();
      untracked(() => { for (const [id, c] of this.casings) { c.casing.setStyle(casingStyle(c.data, id === selected)); } });
    });
    inject(DestroyRef).onDestroy(() => this.destroy());
  }

  /** Anzahl der aktuell gezeichneten Marker (für Tests/Anzeige) */
  get markerCount(): number { return this.byId.size; }

  protected showAll(): void { this.fit(); }

  private init(): void {
    const el = this.host().nativeElement;
    this.map = L.map(el, { zoomControl: true, attributionControl: true }).setView([51.1, 10.4], 5);
    const tiles = L.tileLayer(tileUrl(), { attribution: TILE_ATTRIBUTION, maxZoom: 19 });
    tiles.on('tileerror', () => this.tilesFailed.set(true));
    tiles.on('tileload', () => { if (this.tilesFailed()) { this.tilesFailed.set(false); } });
    tiles.addTo(this.map);
    this.map.on('zoomend', () => this.spread());
    this.map.on('moveend', () => {
      if (this.programmatic || !this.map) { return; }
      clearTimeout(this.moveTimer);
      this.moveTimer = setTimeout(() => {
        const b = this.map?.getBounds();
        if (b) { this.viewChanged.emit({ minLon: b.getWest(), minLat: b.getSouth(), maxLon: b.getEast(), maxLat: b.getNorth(), zoom: this.map!.getZoom() }); }
      }, 300);
    });
    if (typeof ResizeObserver !== 'undefined') {
      this.resizeObserver = new ResizeObserver(() => {
        this.map?.invalidateSize();
        if (this.needsFit) { this.fit(); }
      });
      this.resizeObserver.observe(el);
    }
    this.render();
  }

  private render(): void {
    const map = this.map;
    if (!map) { return; }
    this.layer?.clearLayers();
    this.layer?.remove();
    this.lineLayer?.clearLayers();
    this.lineLayer?.remove();
    this.byId.clear();
    this.areaLayer?.clearLayers();
    this.areaLayer?.remove();
    this.shapes.clear();
    this.offsets.clear();
    this.drawPaths(map);

    this.areaLayer = L.layerGroup().addTo(map);
    for (const a of [...this.areas()].sort((x, y) => span(y) - span(x))) {
      const shape = L.polygon(a.points, { ...areaStyle(a, a.id === this.selectedId()), className: 'gm-area' });
      const title = document.createElement('span');
      title.textContent = a.title;
      shape.bindTooltip(title, { sticky: true });
      shape.on('click', () => this.markerSelected.emit(a.id));
      this.areaLayer.addLayer(shape);
      this.shapes.set(a.id, { shape, data: a });
    }

    this.layer = this.cluster()
      ? leaflet().markerClusterGroup({ chunkedLoading: true, showCoverageOnHover: false, maxClusterRadius: this.clusterRadius(),
        iconCreateFunction: c => this.clusterIcon(c) })
      : L.layerGroup();
    const selected = this.selectedId();
    for (const m of this.markers()) {
      const marker = L.marker([m.lat, m.lon], { icon: this.icon(m, m.id === selected), title: m.title, keyboard: true, riseOnHover: true });
      marker.bindPopup(() => this.popupNode(m), { maxWidth: 340, minWidth: 220 });
      marker.on('click', () => this.markerSelected.emit(m.id));
      this.layer.addLayer(marker);
      this.byId.set(m.id, { marker, data: m });
    }
    this.layer.addTo(map);

    this.lineLayer = L.layerGroup();
    for (const line of this.lines()) {
      if (line.length > 1) {
        L.polyline(line, { color: '#6750a4', weight: 3, opacity: 0.55, dashArray: '6 8', interactive: false }).addTo(this.lineLayer);
      }
    }
    this.lineLayer.addTo(map);

    const key = this.fitKey();
    if (this.byId.size > 0 && (this.lastFit === undefined || this.lastFit !== key)) {
      this.lastFit = key;
      this.fit();
    }
    this.spread();
  }

  private drawPaths(map: L.Map): void {
    this.pathLayer?.clearLayers();
    this.pathLayer?.remove();
    this.casings.clear();
    const layer = L.layerGroup().addTo(map);
    this.pathLayer = layer;
    const selected = this.selectedPathId();
    for (const p of this.paths()) {
      const points = curve(p.from, p.to, p.bend);
      const dash = p.dashed ? '7 7' : undefined;
      const casing = L.polyline(points, { ...casingStyle(p, p.id === selected), interactive: false }).addTo(layer);
      L.polyline(points, { color: p.color, weight: p.weight, opacity: p.faded ? 0.3 : 0.95, dashArray: dash, interactive: false, className: 'gm-path' }).addTo(layer);
      // die schmale Linie wäre schwer zu treffen
      const hit = L.polyline(points, { color: '#000', weight: Math.max(14, p.weight + 8), opacity: 0, className: 'gm-path-hit' }).addTo(layer);
      const title = document.createElement('span');
      title.textContent = p.title;
      hit.bindTooltip(title, { sticky: true });
      hit.on('click', () => this.pathSelected.emit(p.id));
      const at = Math.round((points.length - 1) * 0.62);
      const size = Math.max(19, Math.round(p.weight * 2 + 12));
      L.marker(points[at], {
        interactive: false, keyboard: false, zIndexOffset: -10000,
        icon: L.divIcon({
          className: 'gm-icon', iconSize: [size, size], iconAnchor: [size / 2, size / 2],
          // der Rand sitzt auf der Hülle: am zugeschnittenen Element selbst würde er mit abgeschnitten
          html: `<span class="gm-arrow-edge${p.faded ? ' faded' : ''}"><span class="gm-arrow" style="width:${size}px;height:${size}px;`
            + `background:${esc(p.color)};transform:rotate(${heading(points[at - 1], points[at + 1]).toFixed(1)}deg)"></span></span>`,
        }),
      }).addTo(layer);
      this.casings.set(p.id, { casing, data: p });
    }
  }

  private spread(): void {
    const map = this.map;
    if (!map || !this.keepView()) { return; }
    const selected = this.selectedId();
    const taken: { x: number; y: number }[] = [];
    // in der Reihenfolge der Marker: Der erste bleibt an seiner Stelle, spätere weichen aus
    for (const [id, v] of this.byId) {
      const at = map.project(v.marker.getLatLng(), map.getZoom());
      const spot = freeSpot(at, taken);
      taken.push(spot);
      const offset = { x: Math.round(spot.x - at.x), y: Math.round(spot.y - at.y) };
      const before = this.offsets.get(id) ?? { x: 0, y: 0 };
      if (offset.x !== before.x || offset.y !== before.y) {
        this.offsets.set(id, offset);
        v.marker.setIcon(this.icon(v.data, id === selected));
      }
    }
  }

  private fit(): void {
    const map = this.map;
    if (!map || this.byId.size === 0) { return; }
    map.invalidateSize({ animate: false });
    if (map.getSize().x === 0 || map.getSize().y === 0) { this.needsFit = true; return; }   // Container noch ohne Größe: nach dem Layout erneut versuchen
    this.needsFit = false;
    const wanted = untracked(() => this.focus());
    const pts = wanted?.length ? wanted.map(p => L.latLng(p[0], p[1])) : [...this.byId.values()].map(v => L.latLng(v.data.lat, v.data.lon));
    if (!wanted?.length) {
      for (const s of this.shapes.values()) { pts.push(...s.data.points.map(p => L.latLng(p[0], p[1]))); }
    }
    this.programmatic = true;
    try {
      if (pts.length === 1) { map.setView(pts[0], 10, { animate: false }); }
      else { map.fitBounds(L.latLngBounds(pts), { padding: [48, 48], maxZoom: 13, animate: false }); }
    } finally { this.programmatic = false; }
  }

  private applySelection(center: boolean): void {
    const map = this.map;
    if (!map) { return; }
    const selected = this.selectedId();
    for (const [id, v] of this.byId) {
      v.marker.setIcon(this.icon(v.data, id === selected));
      v.marker.setZIndexOffset(id === selected ? 1000 : 0);
    }
    for (const [id, s] of this.shapes) { s.shape.setStyle(areaStyle(s.data, id === selected)); }
    const cur = selected ? this.byId.get(selected) : undefined;
    if (center && cur && this.keepView() && map.getZoom() < OVERVIEW_ZOOM) {
      const shape = this.shapes.get(selected!)?.shape;
      if (shape) { map.fitBounds(shape.getBounds().extend(cur.marker.getLatLng()), { padding: [32, 32], maxZoom: 11 }); }
      else { map.setView(cur.marker.getLatLng(), 10); }
    } else if (center && cur && !(this.keepView() && map.getBounds().contains(cur.marker.getLatLng()))) {
      const show = (): void => {
        // Das Auflösen eines Clusters kann erst nach einem Ansichtswechsel enden.
        if (this.map === map && this.selectedId() === selected && this.byId.get(selected!) === cur) {
          map.panTo(cur.marker.getLatLng(), { animate: true });
        }
      };
      if (this.cluster() && this.layer && 'zoomToShowLayer' in this.layer) {
        (this.layer as L.MarkerClusterGroup).zoomToShowLayer(cur.marker, show);
      } else {
        show();
      }
    }
  }

  private icon(m: MapMarker, selected: boolean): L.DivIcon {
    const size = Math.round(30 * (m.scale ?? 1));
    const { x: dx, y: dy } = this.offsets.get(m.id) ?? { x: 0, y: 0 };
    if (m.segments) {
      const width = Math.round(34 * (m.scale ?? 1));
      return L.divIcon({ className: 'gm-icon', html: ring(m.segments, width, m.label, selected),
        iconSize: [width, width], iconAnchor: [width / 2 - dx, width / 2 - dy], popupAnchor: [dx, dy - width / 2] });
    }
    const extra = m.extra && m.extra > 0 ? `<span class="gm-extra">+${m.extra}</span>` : '';
    return L.divIcon({
      className: 'gm-icon',
      html: `<span class="gm-pin${selected ? ' selected' : ''}${m.approximate ? ' approximate' : ''}" style="width:${size}px;height:${size}px;line-height:${size - 4}px">${esc(m.label)}</span>${extra}`,
      iconSize: [size, size], iconAnchor: [size / 2 - dx, size / 2 - dy], popupAnchor: [dx, dy - size / 2],
    });
  }

  private clusterIcon(c: L.MarkerCluster): L.DivIcon {
    const children = c.getAllChildMarkers().map(mk => [...this.byId.values()].find(v => v.marker === mk)?.data);
    const n = children.reduce((sum, d) => sum + (Number(d?.label) || 1), 0);
    const size = n < 10 ? 38 : n < 100 ? 46 : 56;
    if (children.some(d => d?.segments)) {
      const merged = new Map<string, number>();
      for (const s of children.flatMap(d => d?.segments ?? [])) { merged.set(s.color, (merged.get(s.color) ?? 0) + s.count); }
      return L.divIcon({ className: 'gm-icon', html: ring([...merged].map(([color, count]) => ({ color, count })), size, String(n), false),
        iconSize: [size, size], iconAnchor: [size / 2, size / 2] });
    }
    return L.divIcon({ className: 'gm-icon', html: `<span class="gm-cluster" style="width:${size}px;height:${size}px;line-height:${size - 6}px">${n}</span>`,
      iconSize: [size, size], iconAnchor: [size / 2, size / 2] });
  }

  private popupNode(m: MapMarker): HTMLElement {
    const root = document.createElement('div');
    root.className = 'gm-popup';
    const h = document.createElement('strong');
    h.textContent = m.popup.title;
    root.appendChild(h);
    if (m.popup.subtitle) {
      const s = document.createElement('div');
      s.className = 'gm-muted';
      s.textContent = m.popup.subtitle;
      root.appendChild(s);
    }
    for (const r of m.popup.rows) {
      const row = document.createElement('div');
      row.className = 'gm-row' + (r.muted ? ' gm-muted' : '');
      if (r.label) {
        const l = document.createElement('span');
        l.className = 'gm-label';
        l.textContent = r.label + ': ';
        row.appendChild(l);
      }
      if (r.routerLink || r.action) {
        const a = document.createElement('a');
        a.href = r.routerLink ? this.router.serializeUrl(this.router.createUrlTree(r.routerLink)) : '#';
        a.textContent = r.text;
        a.addEventListener('click', ev => {
          ev.preventDefault();
          if (r.routerLink) { void this.router.navigate(r.routerLink); }
          if (r.action) { this.popupAction.emit(r.action); }
        });
        row.appendChild(a);
      } else {
        row.appendChild(document.createTextNode(r.text));
      }
      root.appendChild(row);
    }
    return root;
  }

  private destroy(): void {
    clearTimeout(this.moveTimer);
    this.resizeObserver?.disconnect();
    this.layer?.clearLayers();
    this.lineLayer?.clearLayers();
    this.areaLayer?.clearLayers();
    this.pathLayer?.clearLayers();
    this.casings.clear();
    this.byId.clear();
    this.shapes.clear();
    this.map?.off();
    this.map?.remove();
    this.map = null;
    this.layer = null;
    this.lineLayer = null;
    this.areaLayer = null;
    this.pathLayer = null;
  }
}
