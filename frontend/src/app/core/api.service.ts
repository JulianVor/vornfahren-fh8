import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  Account, AuthStatus, InvitationInfo, Member, NewInvitation, OpenInvitation,
  Associations, BranchMap, Citation, DateCheck, FhMirror, FhSyncResult, GovBulkJob, GovBulkMode, GovExtent, GovMatch,
  GovSearchResponse, GovStatus, GovTakeoverPreview, GovTakeoverResult, HistoricalContext, LifeJourney, LinkFolderResult,
  MapEvents, MapQuery, PageDto, PersonDetail, PersonSummary, PlaceDto, PlaceOverviewItem, PlaceType, Relationship,
  ReviewAction, ReviewItem, ReviewSummary, ReviewTab, SourceDto, SurnameReport, TreeDto, TreeGraph, ConnectRequest, PluginKey
} from './models';

type Params = Record<string, string | number | boolean | undefined | null>;

function params(p: Params): HttpParams {
  let hp = new HttpParams();
  for (const [k, v] of Object.entries(p)) {
    if (v !== undefined && v !== null && v !== '') {
      hp = hp.set(k, String(v));
    }
  }
  return hp;
}

/** Zentrale REST-Schnittstelle (relative URLs; im Entwicklungsbetrieb per Proxy an das Backend). */
@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);

  // ---- Anmeldung und Zugang
  authStatus(): Observable<AuthStatus> { return this.http.get<AuthStatus>('/api/auth/status'); }
  setup(body: { email: string; name: string; password: string; code?: string }): Observable<Account> { return this.http.post<Account>('/api/auth/setup', body); }
  login(email: string, password: string): Observable<Account> { return this.http.post<Account>('/api/auth/login', { email, password }); }
  logout(): Observable<void> { return this.http.post<void>('/api/auth/logout', null); }
  changePassword(current: string, password: string): Observable<void> { return this.http.post<void>('/api/auth/password', { current, password }); }
  invitationInfo(token: string): Observable<InvitationInfo> { return this.http.post<InvitationInfo>('/api/auth/invitation', { token }); }
  acceptInvitation(body: { token: string; email?: string; name?: string; password?: string }): Observable<Account> {
    return this.http.post<Account>('/api/auth/invitation/accept', body);
  }
  members(treeId: string): Observable<Member[]> { return this.http.get<Member[]>(`/api/trees/${treeId}/members`); }
  removeMember(treeId: string, accountId: string): Observable<void> { return this.http.delete<void>(`/api/trees/${treeId}/members/${accountId}`); }
  invitations(treeId: string): Observable<OpenInvitation[]> { return this.http.get<OpenInvitation[]>(`/api/trees/${treeId}/invitations`); }
  invite(treeId: string, name: string): Observable<NewInvitation> { return this.http.post<NewInvitation>(`/api/trees/${treeId}/invitations`, { name }); }
  revokeInvitation(treeId: string, id: string): Observable<void> { return this.http.delete<void>(`/api/trees/${treeId}/invitations/${id}`); }
  connectRequest(code: string): Observable<ConnectRequest> { return this.http.get<ConnectRequest>(`/api/fh/connect/${encodeURIComponent(code)}`); }
  approveConnect(code: string): Observable<void> { return this.http.post<void>(`/api/fh/connect/${encodeURIComponent(code)}/approve`, null); }
  pluginKeys(): Observable<PluginKey[]> { return this.http.get<PluginKey[]>('/api/fh/keys'); }
  removePluginKey(id: string): Observable<void> { return this.http.delete<void>(`/api/fh/keys/${id}`); }

  // ---- Stammbäume
  trees(): Observable<TreeDto[]> { return this.http.get<TreeDto[]>('/api/trees'); }
  tree(id: string): Observable<TreeDto> { return this.http.get<TreeDto>(`/api/trees/${id}`); }
  updateTree(id: string, name: string, description?: string): Observable<TreeDto> { return this.http.put<TreeDto>(`/api/trees/${id}`, { name, description }); }
  deleteTree(id: string): Observable<void> { return this.http.delete<void>(`/api/trees/${id}`); }
  fhMirrors(): Observable<FhMirror[]> { return this.http.get<FhMirror[]>('/api/fh/mirrors'); }
  fhSyncFile(path: string): Observable<FhSyncResult> { return this.http.post<FhSyncResult>('/api/fh/sync-file', { path }); }
  govTakeoverPreview(treeId: string): Observable<GovTakeoverPreview> { return this.http.get<GovTakeoverPreview>('/api/fh/gov-takeover', { params: params({ treeId }) }); }
  govTakeover(treeId: string): Observable<GovTakeoverResult> { return this.http.post<GovTakeoverResult>('/api/fh/gov-takeover', { treeId }); }
  ancestors(treeId: string, personId: string, generations: number): Observable<TreeGraph> {
    return this.http.get<TreeGraph>(`/api/trees/${treeId}/ancestors`, { params: params({ personId, generations }) });
  }
  descendants(treeId: string, personId: string, generations: number): Observable<TreeGraph> {
    return this.http.get<TreeGraph>(`/api/trees/${treeId}/descendants`, { params: params({ personId, generations }) });
  }
  /** Genau diese Personen samt ihren Eltern (Verwandtschaftsweg). */
  selectionGraph(treeId: string, personIds: string[]): Observable<TreeGraph> {
    return this.http.get<TreeGraph>(`/api/trees/${treeId}/selection`, { params: params({ persons: personIds.join(',') }) });
  }
  familyView(treeId: string, personId: string): Observable<TreeGraph> {
    return this.http.get<TreeGraph>(`/api/trees/${treeId}/family`, { params: params({ personId }) });
  }

  // ---- Personen
  searchPersons(q: Params): Observable<PageDto<PersonSummary>> { return this.http.get<PageDto<PersonSummary>>('/api/persons', { params: params(q) }); }
  recentPersons(treeId: string): Observable<PersonSummary[]> { return this.http.get<PersonSummary[]>('/api/persons/recent', { params: params({ treeId }) }); }
  person(id: string): Observable<PersonDetail> { return this.http.get<PersonDetail>(`/api/persons/${id}`); }

  // ---- Ereignisse
  checkDate(text: string): Observable<DateCheck> { return this.http.get<DateCheck>('/api/dates/parse', { params: params({ text }) }); }

  // ---- Orte
  place(id: string): Observable<PlaceDto> { return this.http.get<PlaceDto>(`/api/places/${id}`); }
  placeTypes(): Observable<PlaceType[]> { return this.http.get<PlaceType[]>('/api/places/types'); }
  placeContext(id: string, date?: string): Observable<HistoricalContext> {
    return this.http.get<HistoricalContext>(`/api/places/${id}/historical-context`, { params: params({ date }) });
  }
  govStatus(): Observable<GovStatus> { return this.http.get<GovStatus>('/api/gov/status'); }
  govMatchPlace(placeId: string): Observable<GovMatch> { return this.http.post<GovMatch>(`/api/gov/places/${placeId}/match`, {}); }
  govApplyPlace(placeId: string, govId: string): Observable<PlaceDto> { return this.http.post<PlaceDto>(`/api/gov/places/${placeId}/apply`, { govId }); }
  govBulkStart(treeId: string, mode: GovBulkMode = 'NEW'): Observable<GovBulkJob> { return this.http.post<GovBulkJob>('/api/gov/bulk', { treeId, mode }); }
  reviewSummary(treeId: string): Observable<ReviewSummary> { return this.http.get<ReviewSummary>('/api/gov/review/summary', { params: params({ treeId }) }); }
  reviewList(treeId: string, tab: ReviewTab, q: string | undefined, page: number, size: number): Observable<PageDto<ReviewItem>> {
    return this.http.get<PageDto<ReviewItem>>('/api/gov/review', { params: params({ treeId, tab, q, page, size }) });
  }
  govExtent(govId: string): Observable<GovExtent> { return this.http.get<GovExtent>(`/api/gov/objects/${encodeURIComponent(govId)}/extent`); }
  reviewCandidates(placeId: string, name?: string): Observable<GovMatch> { return this.http.get<GovMatch>(`/api/gov/review/${placeId}/candidates`, { params: params({ name }) }); }
  reviewDecide(placeId: string, action: ReviewAction, govId?: string): Observable<ReviewItem> { return this.http.post<ReviewItem>(`/api/gov/review/${placeId}/decision`, { action, govId }); }
  reviewUnlinkFlagged(treeId: string): Observable<{ unlinked: number }> { return this.http.post<{ unlinked: number }>('/api/gov/review/unlink-flagged', {}, { params: params({ treeId }) }); }
  placeOverview(treeId: string, q: string | undefined, includeGovLevels: boolean, page: number, size: number): Observable<PageDto<PlaceOverviewItem>> {
    return this.http.get<PageDto<PlaceOverviewItem>>('/api/places/overview', { params: params({ treeId, q, includeGovLevels, page, size }) });
  }
  govBulkGet(id: string): Observable<GovBulkJob> { return this.http.get<GovBulkJob>(`/api/gov/bulk/${id}`); }
  govBulkLatest(treeId: string): Observable<GovBulkJob | null> { return this.http.get<GovBulkJob | null>('/api/gov/bulk/latest', { params: params({ treeId }) }); }
  govUnlink(treeId: string, placeId?: string): Observable<{ placesUnlinked: number; namesRemoved: number; affiliationsRemoved: number; orphanPlacesRemoved: number }> {
    return this.http.post<{ placesUnlinked: number; namesRemoved: number; affiliationsRemoved: number; orphanPlacesRemoved: number }>('/api/gov/unlink', { treeId, placeId });
  }
  setRootPerson(treeId: string, personId: string | null): Observable<TreeDto> { return this.http.put<TreeDto>(`/api/trees/${treeId}/root-person`, { personId }); }
  relationship(treeId: string, from: string, to: string): Observable<Relationship> {
    return this.http.get<Relationship>(`/api/trees/${treeId}/relationship`, { params: params({ from, to }) });
  }
  surnames(treeId: string, limit: number, includeGodparents = false): Observable<SurnameReport> {
    return this.http.get<SurnameReport>(`/api/trees/${treeId}/surnames`, { params: params({ limit, includeGodparents }) });
  }
  associations(personId: string): Observable<Associations> { return this.http.get<Associations>(`/api/persons/${personId}/associations`); }
  surnameDecide(treeId: string, name: string, others: string[], same: boolean): Observable<void> {
    return this.http.post<void>(`/api/trees/${treeId}/surnames/decisions`, { name, others, same });
  }
  surnameUndo(treeId: string, a: string, b: string): Observable<void> { return this.http.delete<void>(`/api/trees/${treeId}/surnames/decisions`, { params: params({ a, b }) }); }
  lifeJourney(personId: string): Observable<LifeJourney> { return this.http.get<LifeJourney>(`/api/persons/${personId}/life-journey`); }
  branchMap(treeId: string, rootId: string, depth: number): Observable<BranchMap> {
    return this.http.get<BranchMap>(`/api/trees/${treeId}/map/branches`, { params: params({ rootId, depth }) });
  }
  mapEvents(treeId: string, q: MapQuery): Observable<MapEvents> {
    return this.http.get<MapEvents>(`/api/trees/${treeId}/map/events`, { params: params({
      scope: q.scope, personId: q.personId, fromYear: q.fromYear, toYear: q.toYear, eventTypes: q.eventTypes?.join(','), bbox: q.bbox }) });
  }
  govBulkCancel(id: string): Observable<GovBulkJob> { return this.http.post<GovBulkJob>(`/api/gov/bulk/${id}/cancel`, {}); }
  govSearch(q: string): Observable<GovSearchResponse> { return this.http.get<GovSearchResponse>('/api/gov/search', { params: params({ q }) }); }

  // ---- Quellen
  sources(treeId: string, q: string | undefined, page: number, size: number): Observable<PageDto<SourceDto>> {
    return this.http.get<PageDto<SourceDto>>('/api/sources', { params: params({ treeId, q, page, size }) });
  }
  sourceCitations(id: string): Observable<Citation[]> { return this.http.get<Citation[]>(`/api/sources/${id}/citations`); }

  // ---- Medien
  linkMediaFolder(treeId: string, folder: string, copy: boolean): Observable<LinkFolderResult> {
    return this.http.post<LinkFolderResult>('/api/media/link-folder', { treeId, folder, copy });
  }
}
