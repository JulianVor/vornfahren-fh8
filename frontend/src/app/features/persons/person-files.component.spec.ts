import { TestBed } from '@angular/core/testing';
import { expect, it } from 'vitest';
import { PersonFile } from '../../core/models';
import { PersonFilesComponent } from './person-files.component';

const file = (id: string, media: Partial<PersonFile['media']>, contexts: string[] = []): PersonFile => ({
  media: { id, hasFile: true, primary: false, image: false, url: `/api/media/${id}/file`, ...media }, contexts,
});

it('zeigt Bilder als Vorschau, Dokumente als Liste und zählt Fehlendes', async () => {
  const fixture = TestBed.createComponent(PersonFilesComponent);
  fixture.componentRef.setInput('files', [
    file('1', { image: true, thumbnailUrl: '/api/media/1/thumbnail', originalFileRef: 'Media\\Fotos\\anna.jpg' }),
    file('2', { contentType: 'application/pdf', title: 'Geburtsurkunde', fileSize: 2 * 1024 * 1024 }, ['Geburt 1901 · Kirchenbuch']),
    file('3', { hasFile: false, url: undefined, originalFileRef: 'Media\\fehlt.pdf' }),
  ]);
  await fixture.whenStable();
  const page: HTMLElement = fixture.nativeElement;

  const picture = page.querySelector('.picture img') as HTMLImageElement;
  expect(picture.getAttribute('src')).toBe('/api/media/1/thumbnail');
  expect(page.querySelector('.picture .title')?.textContent).toBe('anna.jpg');
  const documents = page.querySelectorAll('.documents li');
  expect(documents.length).toBe(1);
  expect(documents[0].textContent).toContain('Geburtsurkunde');
  expect(documents[0].textContent).toContain('PDF · 2 MB');
  expect(documents[0].textContent).toContain('Geburt 1901 · Kirchenbuch');
  expect(page.querySelector('summary')?.textContent).toContain('1 Datei ist noch nicht übertragen');

  // ohne Vorschau zeigt die Kachel das Original
  picture.dispatchEvent(new Event('error'));
  expect(picture.getAttribute('src')).toContain('/api/media/1/file');
});
