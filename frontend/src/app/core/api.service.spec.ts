import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ApiService } from './api.service';

describe('ApiService', () => {
  let api: ApiService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(ApiService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lässt leere Suchparameter weg', () => {
    api.searchPersons({ treeId: 't1', q: 'Meyer', given: '', birthYearFrom: null, page: 0, size: 25 }).subscribe();
    const req = http.expectOne(r => r.url === '/api/persons');
    expect(req.request.params.get('treeId')).toBe('t1');
    expect(req.request.params.get('q')).toBe('Meyer');
    expect(req.request.params.has('given')).toBe(false);
    expect(req.request.params.has('birthYearFrom')).toBe(false);
    expect(req.request.params.get('page')).toBe('0');
    req.flush({ content: [], page: 0, size: 25, totalElements: 0, totalPages: 0 });
  });

  it('prüft Datumstexte serverseitig', () => {
    api.checkDate('um 1854').subscribe(c => expect(c.status).toBe('OK'));
    const req = http.expectOne(r => r.url === '/api/dates/parse');
    expect(req.request.params.get('text')).toBe('um 1854');
    req.flush({ status: 'OK', gedcom: 'ABT 1854' });
  });
});
