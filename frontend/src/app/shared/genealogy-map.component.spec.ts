import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { GenealogyMapComponent, MapArea, MapMarker, MapPath, curve, freeSpot, heading } from './genealogy-map.component';

function marker(id: string, lat: number, lon: number, label = '1'): MapMarker {
  return { id, lat, lon, label, title: id, popup: { title: 'Ort ' + id, rows: [{ label: 'Heute', text: 'Deutschland' }] } };
}

@Component({
  imports: [GenealogyMapComponent],
  template: `<app-genealogy-map [markers]="markers()" [paths]="paths()" (pathSelected)="clickedPath = $event" [areas]="areas()" [lines]="lines()" [cluster]="cluster()" [selectedId]="selected()" (markerSelected)="clicked = $event" height="300px" />`,
})
class HostComponent {
  markers = signal<MapMarker[]>([marker('a', 53.4, 9.8), marker('b', 53.6, 10.0, '2')]);
  lines = signal<[number, number][][]>([[[53.4, 9.8], [53.6, 10.0]]]);
  cluster = signal(false);
  areas = signal<MapArea[]>([]);
  paths = signal<MapPath[]>([]);
  clickedPath = '';
  selected = signal<string | null>(null);
  clicked = '';
}

async function render() {
  TestBed.configureTestingModule({ imports: [HostComponent], providers: [provideRouter([])] });
  const fixture = TestBed.createComponent(HostComponent);
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
  return fixture;
}

describe('GenealogyMapComponent', () => {
  it('zeichnet Marker, Linie und Popup-Inhalt', async () => {
    const fixture = await render();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('.leaflet-container')).not.toBeNull();
    expect(el.querySelectorAll('.gm-pin')).toHaveLength(2);
    expect(el.querySelectorAll('path.leaflet-interactive, .leaflet-overlay-pane path').length).toBe(1);
    (el.querySelector('.gm-pin') as HTMLElement).click();
    fixture.detectChanges();
    expect(fixture.componentInstance.clicked).toBe('a');
    expect(el.querySelector('.gm-popup')?.textContent).toContain('Ort a');
  });

  it('aktualisiert Marker bei geänderten Eingaben und hebt die Auswahl hervor', async () => {
    const fixture = await render();
    const el: HTMLElement = fixture.nativeElement;
    fixture.componentInstance.markers.set([marker('c', 50, 8)]);
    fixture.componentInstance.lines.set([]);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el.querySelectorAll('.gm-pin')).toHaveLength(1);
    expect(el.querySelectorAll('.leaflet-overlay-pane path')).toHaveLength(0);
    fixture.componentInstance.selected.set('c');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el.querySelector('.gm-pin.selected')).not.toBeNull();
  });

  it('zeichnet Flächen, wählt sie per Klick und entfernt sie wieder', async () => {
    const fixture = await render();
    const el: HTMLElement = fixture.nativeElement;
    fixture.componentInstance.lines.set([]);
    fixture.componentInstance.areas.set([{ id: 'b', title: 'Kreis', dashed: true, points: [[53.2, 9.6], [53.8, 9.6], [53.8, 10.3], [53.2, 10.3]] }]);
    fixture.detectChanges();
    await fixture.whenStable();
    const area = el.querySelector('path.gm-area') as SVGPathElement;
    expect(area.getAttribute('stroke-dasharray')).toBe('7 7');
    area.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    expect(fixture.componentInstance.clicked).toBe('b');
    fixture.componentInstance.areas.set([]);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el.querySelector('path.gm-area')).toBeNull();
  });

  it('findet für nahe beieinander liegende Marker Plätze, an denen keiner einen anderen verdeckt', () => {
    const taken: { x: number; y: number }[] = [];
    // wie bei Unterau: drei Treffer innerhalb weniger Pixel, dazu viele an derselben Stelle
    for (const wanted of [{ x: 100, y: 100 }, { x: 95, y: 118 }, { x: 90, y: 125 }, ...Array.from({ length: 9 }, () => ({ x: 100, y: 100 }))]) {
      taken.push(freeSpot(wanted, taken));
    }
    expect(taken[0]).toEqual({ x: 100, y: 100 });
    for (let i = 0; i < taken.length; i++) {
      for (let j = i + 1; j < taken.length; j++) {
        expect(Math.max(Math.abs(taken[i].x - taken[j].x), Math.abs(taken[i].y - taken[j].y))).toBeGreaterThanOrEqual(32);
      }
    }
    // sie bleiben dicht an ihrer Stelle, statt eine lange Reihe zu bilden
    expect(Math.max(...taken.map(t => Math.hypot(t.x - 100, t.y - 100)))).toBeLessThan(110);
  });

  it('biegt Pfeile in Laufrichtung nach rechts, sodass Hin- und Rückweg getrennt liegen', () => {
    const there = curve([53, 10], [53, 12]);
    const back = curve([53, 12], [53, 10]);
    expect(there[0]).toEqual([53, 10]);
    expect(there[there.length - 1][1]).toBeCloseTo(12, 6);
    expect(there[12][0]).toBeLessThan(53);      // ostwärts: Bogen nach Süden
    expect(back[12][0]).toBeGreaterThan(53);    // westwärts: Bogen nach Norden
    expect(heading([53, 10], [53, 12])).toBeCloseTo(0, 3);
    expect(heading([53, 10], [52, 10])).toBeCloseTo(90, 3);
  });

  it('zeichnet Wege mit Pfeilspitze, gestrichelt wenn unsicher, und meldet den Klick', async () => {
    const fixture = await render();
    const el: HTMLElement = fixture.nativeElement;
    fixture.componentInstance.lines.set([]);
    fixture.componentInstance.paths.set([{ id: 'w1', from: [53.4, 9.8], to: [53.6, 10.0], color: '#123456', weight: 4, title: 'A → B', dashed: true }]);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el.querySelector('path.gm-path')!.getAttribute('stroke-dasharray')).toBe('7 7');
    expect(el.querySelectorAll('.gm-arrow')).toHaveLength(1);
    el.querySelector('path.gm-path-hit')!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    expect(fixture.componentInstance.clickedPath).toBe('w1');
    fixture.componentInstance.paths.set([]);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el.querySelector('path.gm-path')).toBeNull();
    expect(el.querySelector('.gm-arrow')).toBeNull();
  });

  it('funktioniert ohne Marker und gibt beim Entfernen alle Leaflet-Ressourcen frei', async () => {
    const fixture = await render();
    fixture.componentInstance.markers.set([]);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.nativeElement.querySelectorAll('.gm-pin')).toHaveLength(0);
    const container = fixture.nativeElement.querySelector('.leaflet-container') as HTMLElement;
    fixture.destroy();
    expect(container.querySelector('.leaflet-pane')).toBeNull();
    expect(() => TestBed.resetTestingModule()).not.toThrow();
  });
});
