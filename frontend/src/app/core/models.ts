// Datenmodelle der REST-Schnittstelle (spiegeln die DTOs des Backends; keine Entitäten).

export type Sex = 'MALE' | 'FEMALE' | 'OTHER' | 'UNKNOWN';
export type NameType = 'BIRTH' | 'MARRIED' | 'AKA' | 'RELIGIOUS' | 'IMMIGRANT' | 'OTHER';
export type ChildRelation = 'BIRTH' | 'ADOPTED' | 'STEP' | 'FOSTER' | 'SEALING' | 'UNKNOWN';
export type PartnershipType = 'MARRIAGE' | 'PARTNERSHIP' | 'UNKNOWN';
export type FamilyStatus = 'UNKNOWN' | 'ACTIVE' | 'SEPARATED' | 'DIVORCED' | 'WIDOWED';
export type Certainty = 'CERTAIN' | 'POSSIBLE' | 'UNKNOWN';
export type DisplayMode = 'historic' | 'modern';

export interface PageDto<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface TreeStats { persons: number; families: number; events: number; sources: number; places: number; media: number; }
/** Gespiegeltes Family-Historian-Projekt; version ändert sich mit dem Inhalt */
export interface FhMirror {
  treeId: string; treeName: string; project: string; sourcePath: string; syncedAt: string; fileModified?: string;
  persons: number; families: number; events: number; version: string;
}
export interface FhSyncResult { changed: boolean; mirror: FhMirror; }
/** Einmalige Übernahme der GOV-Zuordnungen aus der bisherigen Anwendung */
export interface GovTakeoverResult { linked: number; confirmed: number; automatic: number; open: number; conflicts: number; placesAdded?: number; }
export interface GovTakeoverPreview extends GovTakeoverResult { available: boolean; hint?: string; }
export interface TreeDto { id: string; name: string; description?: string; createdAt: string; stats?: TreeStats; rootPersonId?: string; rootPersonName?: string; role?: Role; }

/** OWNER: synchronisieren, Orte zuordnen, einladen. MEMBER: ansehen und auswerten. */
export type Role = 'OWNER' | 'MEMBER';
export interface Account { email: string; name: string; }
export interface AuthStatus { setupRequired: boolean; recovery: boolean; local: boolean; account: Account | null; }
export interface InvitationInfo { treeName: string; name: string; invitedBy: string; }
export interface Member { accountId: string; name: string; email: string; role: Role; since: string; self: boolean; }
export interface OpenInvitation { id: string; name: string; createdAt: string; expiresAt: string; }
export interface NewInvitation { id: string; name: string; token: string; expiresAt: string; }
export interface ConnectRequest { code: string; name: string; approved: boolean; allowed: boolean; }
export interface PluginKey { id: string; name: string; createdAt: string; lastUsedAt?: string | null; }

export interface PersonSummary {
  id: string; treeId: string; displayName: string; sex: Sex;
  birthDate?: string; birthYear?: number; birthPlace?: string;
  deathDate?: string; deathYear?: number; deathPlace?: string;
}

export interface NameDto {
  id: string; type: NameType; typeLabel: string; given?: string; surname?: string; prefix?: string; suffix?: string;
  nickname?: string; originalText?: string; primary: boolean; note?: string;
}

export interface DateDto {
  original: string; qualifier: string; calendar: string; earliest?: string; latest?: string; parsed: boolean; gedcom?: string;
}

export interface PlaceRef {
  placeId?: string; original?: string; historicalLabel?: string; modernLabel?: string;
  certainty: Certainty; hasHistoricalData: boolean; notes: string[];
}

export interface EventDto {
  id: string; personId?: string; familyId?: string; type: string; typeLabel: string; attribute: boolean; customType?: string;
  date?: DateDto; place?: PlaceRef; description?: string; notes?: string; sortOrder: number;
}

export interface ParentFamily { familyId: string; relation: ChildRelation; relationLabel: string; parents: PersonSummary[]; }
export interface ChildLinkDto { person: PersonSummary; relation: ChildRelation; relationLabel: string; }
export interface PartnerFamily {
  familyId: string; partner?: PersonSummary; partnershipType: PartnershipType; status: FamilyStatus; statusLabel: string;
  marriage?: EventDto; divorce?: EventDto; children: ChildLinkDto[];
}
export interface Sibling { person: PersonSummary; type: 'FULL' | 'HALF' | 'STEP'; }
export interface Relatives {
  parentFamilies: ParentFamily[]; partnerFamilies: PartnerFamily[]; siblings: Sibling[]; stepParents: PersonSummary[];
}

export interface TimelineItem {
  kind: string; label: string; dateOriginal?: string; sortDate?: string; relatedPersonId?: string; event?: EventDto;
}
export interface Citation {
  id: string; sourceId: string; sourceTitle?: string; personId?: string; familyId?: string; eventId?: string;
  page?: string; quality?: number; dataText?: string; notes?: string; media: MediaDto[];
}
export interface MediaDto {
  id: string; title?: string; contentType?: string; fileSize?: number; hasFile: boolean; originalFileRef?: string;
  primary: boolean; image: boolean; url?: string;
}

export interface PersonDetail {
  summary: PersonSummary; notes?: string; version: number; names: NameDto[]; events: EventDto[]; relatives: Relatives;
  timeline: TimelineItem[]; citations: Citation[]; media: MediaDto[];
}

// ---- Stammbaum-Graph
export interface GraphPerson {
  id: string; displayName: string; sex: Sex; birthDate?: string; birthYear?: number; birthPlace?: string;
  deathDate?: string; deathYear?: number; deathPlace?: string; hasMoreAncestors: boolean; hasMoreDescendants: boolean; hasPhoto: boolean;
  /** Zahl aller Kinder, auch wenn sie (noch) nicht geladen sind */
  childCount?: number;
}
export interface GraphChild { personId: string; relation: ChildRelation; }
export interface GraphFamily {
  id: string; partnerIds: string[]; children: GraphChild[]; partnershipType: PartnershipType; status: FamilyStatus;
  marriageDate?: string; marriagePlace?: string;
}
export interface TreeGraph {
  rootPersonId: string; mode: string; generations: number; truncated: boolean; persons: GraphPerson[]; families: GraphFamily[];
}

// ---- Orte
export interface PlaceType { code: string; label: string; rank: number; }
export interface PeriodDto { from?: string; to?: string; }
export interface PlaceNameDto {
  id: string; name: string; language?: string; type: string; validity: 'DATED' | 'UNDATED'; period: PeriodDto; origin: string;
  confidence: string; note?: string;
}
export interface AffiliationDto {
  id: string; parentPlaceId: string; parentName?: string; kind: string; kindLabel: string; validity: 'DATED' | 'UNDATED';
  period: PeriodDto; origin: string; confidence: string; note?: string;
}
export interface PlaceHistoryDto {
  id: string; eventType: string; eventLabel: string; date?: string; description?: string; relatedPlaceId?: string;
  relatedPlaceName?: string; origin: string;
}
export interface PlaceExternalId { id: string; system: string; identifier: string; uri?: string; }
export interface PlaceSourceDto { id: string; targetType: string; targetId?: string; sourceId?: string; reference?: string; url?: string; attribution?: string; }
export interface PlaceDto {
  id: string; treeId: string; typeCode?: string; typeLabel?: string; latitude?: number; longitude?: number; notes?: string;
  origin: string; modernLabel: string; names: PlaceNameDto[]; affiliations: AffiliationDto[]; history: PlaceHistoryDto[];
  externalIds: PlaceExternalId[]; sources: PlaceSourceDto[];
}
export interface ContextLink { placeId: string; name: string; typeCode?: string; kind: string; evidence: string; confidence: string; }
export interface HistoricalContext {
  placeId?: string; requestedDate?: string; historicalName?: string; nameEvidence?: string; historicalLabel?: string;
  historicalChain: ContextLink[]; modernName: string; modernLabel: string; hasHistoricalData: boolean; certainty: Certainty;
  conflicts: { placeId: string; kind: string; parentNames: string[]; message: string }[]; notes: string[];
}
export interface GovCandidate { govId: string; name: string; typeCode?: string; modernLabel?: string; matchedParents: number; latitude?: number; longitude?: number; }
/** Lage eines GOV-Objekts für die Karte. PARENT: nur die Lage dessen, wozu es gehört, ist bekannt. */
export interface GovExtent {
  govId: string; basis: 'OWN' | 'MEMBERS' | 'PARENT' | 'UNKNOWN'; latitude?: number; longitude?: number;
  /** ungefähre Fläche als [Breite, Länge]; leer, wenn es keine gibt */
  outline: [number, number][]; places: number; areaName?: string; areaType?: string; complete: boolean;
}
export interface GovMatch { status: 'MATCHED' | 'AMBIGUOUS' | 'NOT_FOUND'; govId?: string; candidates: GovCandidate[]; reason?: string; }
export type GovBulkMode = 'NEW' | 'RETRY_NOT_FOUND' | 'RECHECK_OPEN' | 'AUDIT';
export interface GovBulkJob {
  id: string; treeId: string; mode: GovBulkMode; state: 'RUNNING' | 'DONE' | 'FAILED' | 'CANCELLED'; message?: string; total: number;
  processed: number; matched: number; ambiguous: number; notFound: number; failed: number; namesAdded: number; affiliationsAdded: number;
  startedAt: string; finishedAt?: string;
}

// ---- Arbeitsliste "Orte zuordnen" und Ortsliste
export type ReviewStatus = 'UNCHECKED' | 'AMBIGUOUS' | 'NOT_FOUND' | 'AUTO_MATCHED' | 'CONFIRMED' | 'NO_GOV' | 'NOT_A_PLACE' | 'DEFERRED';
export type ReviewTab = 'AMBIGUOUS' | 'NOT_FOUND' | 'UNCHECKED' | 'CONTROL' | 'DEFERRED' | 'DONE';
export type ReviewAction = 'LINK' | 'CONFIRM' | 'UNLINK' | 'NO_GOV' | 'NOT_A_PLACE' | 'DEFER' | 'REOPEN';
export interface ReviewItem {
  placeId: string; name: string; path: string; originalTexts: string[]; eventCount: number; status: ReviewStatus; tab: ReviewTab;
  flagged: boolean; reason?: string; linkedGovId?: string; linkedLabel?: string; candidates: GovCandidate[]; canUndo: boolean;
}
export interface ReviewSummary { totalPlaces: number; done: number; openEvents: number; flagged: number; counts: Record<ReviewTab, number>; }
export interface PlaceOverviewItem {
  id: string; typeCode?: string; typeLabel?: string; modernLabel: string; origin: 'MANUAL' | 'GOV' | 'GEDCOM_IMPORT' | 'SAMPLE';
  eventCount: number; govLinked: boolean; hasHistoricalData: boolean;
}

export interface GovStatus { enabled: boolean; attribution: string; }
export interface GovSearchResponse {
  hits: { govId: string; name: string }[]; enabled: boolean; available: boolean; message?: string; fromStaleCache: boolean; attribution: string;
}

// ---- Quellen
export interface SourceDto {
  id: string; treeId: string; title: string; author?: string; publication?: string; repository?: string; url?: string;
  notes?: string; citationCount: number;
}

export interface LinkFolderResult {
  withoutFile: number; linked: number; notFound: number; unsupportedType: number; ambiguousNames: number; notFoundExamples: string[];
}

// ---- Datum
export interface DateCheck {
  status: 'EMPTY' | 'OK' | 'PHRASE' | 'INVALID'; message?: string; original?: string; qualifier?: string; gedcom?: string;
  earliest?: string; latest?: string;
}

// ---- Familienzweige auf der Karte ----
export interface Branch { key: string; founders: { personId: string; name: string }[]; personCount: number; }
export interface BranchSpot {
  placeId: string; name: string; historicalName?: string; latitude: number; longitude: number; eventType: string; eventLabel: string;
  dateOriginal?: string; eventYear?: number;
}
export interface UnlocatedPlace { placeId?: string; name: string; eventLabel: string; }
export interface BranchPerson {
  id: string; name: string; branches: string[]; generation: number; birthYear?: number; deathYear?: number; year?: number;
  /** was die Person für die Ausgangsperson ist; fehlt bei dieser selbst und solange ein älteres Backend läuft */
  relation?: string;
  /** fehlt, wenn die Person nicht darstellbar ist */
  spot?: BranchSpot;
  unlocated: UnlocatedPlace[];
  /** aussagekräftigerer Ort, der mangels Koordinaten übergangen wurde */
  passedOver?: UnlocatedPlace;
  /** Eltern, soweit mitgeliefert */
  parents: string[];
}
export interface Wedding { dateOriginal?: string; year?: number; placeId?: string; place?: string; historicalName?: string; }
/** Vater und Mutter einer Person zwischen Zweigbeginn und Ausgangsperson */
export interface Couple { childId: string; fatherId: string; motherId: string; wedding?: Wedding; }
/** region = Bundesland laut Ortstext, nur wenn die Entfernung unbekannt ist */
export interface Mention { placeId?: string; place: string; region?: string; eventLabel: string; dateOriginal?: string; }
export interface LifeCheck { personId: string; rule: 'BIRTH_BAPTISM' | 'DEATH_BURIAL' | 'SAME_DAY'; first: Mention; second: Mention; km?: number; }
export interface BranchMap {
  rootId: string; rootName: string; depth: number; branches: Branch[]; persons: BranchPerson[]; connecting: number;
  /** Ausgangsperson und die Personen darüber bis zum Zweigbeginn; branches = die dort zusammenlaufenden Zweige */
  junctions: BranchPerson[];
  /** fehlen, solange ein älteres Backend läuft */
  couples?: Couple[];
  checks?: LifeCheck[];
}

// ---- Karten (Lebensstationen, Familienlandkarte) ----
export interface MapPlaceInfo {
  placeId: string; name: string; original?: string; latitude?: number; longitude?: number;
  historicalName?: string; historicalLabel?: string; modernLabel: string; nameEvidence?: string; certainty: Certainty;
  hasHistoricalData: boolean; notes: string[]; origin?: 'MANUAL' | 'GOV' | 'GEDCOM_IMPORT' | 'SAMPLE'; sources: string[];
  /** Koordinaten ersatzweise aus dem GOV, weil der Ort selbst keine hat */
  positionFromGov?: boolean;
}
export interface Station {
  number: number; eventId: string; familyId?: string; eventType: string; typeLabel: string; label: string;
  dateOriginal?: string; dateQualifier?: string; dateEarliest?: string; dateLatest?: string; dateKnown: boolean; dateApproximate: boolean;
  sortYear?: number; withPartner?: string; placeOriginal?: string; place?: MapPlaceInfo; hasCoordinates: boolean; conflict?: string;
}
export interface LifeJourney {
  personId: string; personName: string; stations: Station[]; withCoordinates: number; withoutCoordinates: number; withoutPlace: number;
}
export interface MapEvent {
  eventId: string; type: string; typeLabel: string; dateOriginal?: string; sortYear?: number; personIds: string[]; personNames?: string;
  historicalName?: string; historicalLabel?: string; certainty: Certainty;
}
export interface MapPlace {
  placeId: string; name: string; latitude: number; longitude: number; modernLabel: string; historicalLabels: string[];
  eventCount: number; personCount: number; events: MapEvent[]; moreEvents: boolean; positionFromGov?: boolean;
}
export interface MapEvents {
  treeId: string; places: MapPlace[]; eventCount: number; personCount: number; withoutCoordinates: number; truncated: boolean;
}
export type MapScope = 'ALL' | 'PERSON' | 'ANCESTORS' | 'DESCENDANTS';
export interface MapQuery {
  scope: MapScope; personId?: string; fromYear?: number; toYear?: number; eventTypes?: string[]; bbox?: string;
}

// ---- Verwandtschaft und Nachnamen
export interface PersonRef { id: string; name: string; sex: Sex; birthYear?: number; deathYear?: number; }
export interface KinshipLine {
  ancestors: PersonRef[]; term: string; reverseTerm: string; generationsA: number; generationsB: number; half: boolean;
  pathA: PersonRef[]; pathB: PersonRef[];
}
export interface Relationship {
  from: PersonRef; to: PersonRef; kind: 'SAME' | 'BLOOD' | 'NON_BIOLOGICAL' | 'SPOUSE' | 'IN_LAW' | 'CONNECTED' | 'GODPARENT' | 'NONE';
  /** Verbindung über Patenschaften (keine Verwandtschaft) */
  godparent: { text: string; persons: PersonRef[] }[];
  summary: string; reverseSummary?: string; lines: KinshipLine[]; moreLines: number; /** type: Richtung vom Vorgänger aus; fehlt beim ersten Schritt */
  connection: { person: PersonRef; link?: string; type?: 'PARENT' | 'CHILD' | 'PARTNER' }[]; notes: string[];
}
export interface SurnameVariant { surname: string; persons: number; firstBirthYear?: number; lastBirthYear?: number; reasons: string[]; }
export interface SurnameGroup { name: string; persons: number; variants: SurnameVariant[]; }
export interface SurnameSuggestion { a: string; personsA: number; b: string; personsB: number; reason: string; }
export interface SurnameReport {
  personsTotal: number; personsWithSurname: number; spellings: number; groupCount: number; groups: SurnameGroup[];
  suggestions: SurnameSuggestion[]; decisions: { a: string; b: string; same: boolean }[]; godparentOnly: number; includeGodparents: boolean;
}

// ---- Paten und Zeugen
export interface Participant { personId: string; name: string; role?: 'GODPARENT' | 'WITNESS' | 'OTHER'; roleLabel?: string; }
export interface Participation {
  eventId: string; eventType: string; eventLabel: string; role: 'GODPARENT' | 'WITNESS' | 'OTHER'; roleLabel: string;
  owners: Participant[]; date?: string; place?: string;
}
export interface Associations { participations: Participation[]; onOwnEvents: { eventId: string; participants: Participant[] }[]; }
