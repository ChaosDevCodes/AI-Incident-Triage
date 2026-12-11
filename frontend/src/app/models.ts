/** Types that mirror the JSON of the backend API (see the web/ DTO records in the Spring project). */

export type Severity = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
export type IncidentStatus = 'OPEN' | 'RESOLVED';
export type Confidence = 'NONE' | 'LOW' | 'MEDIUM' | 'HIGH';

export const SEVERITIES: Severity[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];
export const STATUSES: IncidentStatus[] = ['OPEN', 'RESOLVED'];

export interface Incident {
  id: string;
  /** null for incidents imported from raw logs, until set with PATCH /api/incidents/{id} */
  service: string | null;
  severity: Severity | null;
  title: string;
  logText: string | null;
  stackTrace: string | null;
  normalizedText: string;
  status: IncidentStatus;
  createdAt: string;
  rootCause: string | null;
  fix: string | null;
  resolvedAt: string | null;
}

/** POST /api/incidents answers with the incident plus its closest past incidents. */
export interface IncidentCreated extends Incident {
  similarIncidents: SimilarIncident[];
  /** false when the incident was stored but could not be embedded (Ollama down); it is not searchable yet. */
  indexed: boolean;
}

export interface SimilarIncident {
  incidentId: string;
  service: string | null;
  severity: Severity | null;
  title: string;
  status: IncidentStatus;
  /** cosine similarity, 0..1 */
  score: number;
}

export interface TriageReference {
  /** exactly one of incidentId / runbookId is set */
  incidentId?: string;
  runbookId?: string;
  snippet: string;
}

export interface TriageResult {
  likelyRootCause: string;
  suggestedFixes: string[];
  confidence: Confidence;
  references: TriageReference[];
}

/** The backend returns this exact value (not an error) when retrieval found nothing relevant. */
export const INSUFFICIENT_DATA = 'insufficient data';

export interface IncidentFilters {
  service?: string;
  severity?: Severity | '';
  status?: IncidentStatus | '';
}

/** A value read from the logs plus the evidence it came from. Only a suggestion until the user saves it. */
export interface Hint {
  value: string;
  basis: string;
}

/** GET /api/incidents/{id}/suggestions: a null field means the logs gave no clear signal. */
export interface LogHints {
  service: Hint | null;
  severity: Hint | null;
}

/** Body of PATCH /api/incidents/{id}: a field that is left out stays as it was; at least one is required. */
export interface ClassifyIncidentRequest {
  service?: string;
  severity?: Severity;
}

export interface CreateIncidentRequest {
  service: string;
  severity: Severity;
  title: string;
  logText?: string;
  stackTrace?: string;
}

export interface ResolveIncidentRequest {
  rootCause: string;
  fix: string;
}

/** Report returned by POST /api/incidents/import. imported + duplicates + skipped = totalRows. */
export interface ImportResult {
  dryRun: boolean;
  totalRows: number;
  /** stored (or, for a dry run, would be stored) */
  imported: number;
  /** of those, rows that carried a root cause and fix */
  resolved: number;
  /** already in the database or repeated in the file */
  duplicates: number;
  skipped: number;
  /** saved but not embedded because the embedding model failed mid-import */
  notIndexed: number;
  errors: ImportRowError[];
}

export interface ImportRowError {
  /** 1-based data row, the header line is not counted */
  row: number;
  message: string;
}

export type TriageVerdict = 'CORRECT' | 'PARTIAL' | 'INCORRECT';

export interface TriageFeedbackRequest {
  verdict: TriageVerdict;
  comment?: string;
}

export interface ServiceStats {
  service: string;
  runs: number;
  rated: number;
  /** 0..1, null until at least one answer for the service is rated */
  accuracy: number | null;
}

/** GET /api/stats/triage */
export interface TriageStats {
  totalRuns: number;
  insufficientData: number;
  insufficientDataRate: number | null;
  rated: number;
  correct: number;
  partial: number;
  incorrect: number;
  /** (correct + 0.5 * partial) / rated; null before any rating */
  accuracy: number | null;
  comparedWithResolution: number;
  /** mean word overlap between the suggestion and the real root cause, 0..1 */
  averageOverlap: number | null;
  byService: ServiceStats[];
}

/** One event of the live triage stream (POST /api/incidents/{id}/triage/stream). */
export type TriageStreamEvent =
  | { event: 'status'; data: { step: 'retrieving' | 'generating' | 'retrying' } }
  | { event: 'token'; data: { text: string } }
  | { event: 'result'; data: TriageResult }
  | { event: 'error'; data: { message: string } };

export interface ClusterMember {
  incidentId: string;
  title: string;
  service: string | null;
  createdAt: string;
}

/** Open incidents that look like one outage. */
export interface IncidentCluster {
  size: number;
  strongestLink: number;
  services: string[];
  members: ClusterMember[];
}

export interface TrendReport {
  days: number;
  total: number;
  open: number;
  resolved: number;
  averageResolutionHours: number | null;
  byService: { service: string; incidents: number }[];
  weekly: { weekStart: string; created: number; resolved: number; averageResolutionHours: number | null }[];
  recurringCauses: { rootCause: string; occurrences: number; services: string[] }[];
}

export interface RunbookGap {
  total: number;
  byService: { service: string; gaps: number }[];
  incidents: { incidentId: string; title: string; service: string | null; status: IncidentStatus; detectedAt: string }[];
}

export interface RunbookDraft {
  markdown: string;
  basedOnIncidents: string[];
}
