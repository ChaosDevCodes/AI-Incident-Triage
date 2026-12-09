/** Types that mirror the JSON of the backend API (see the web/ DTO records in the Spring project). */

export type Severity = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
export type IncidentStatus = 'OPEN' | 'RESOLVED';
export type Confidence = 'NONE' | 'LOW' | 'MEDIUM' | 'HIGH';

export const SEVERITIES: Severity[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];
export const STATUSES: IncidentStatus[] = ['OPEN', 'RESOLVED'];

export interface Incident {
  id: string;
  service: string;
  severity: Severity;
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
  service: string;
  severity: Severity;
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
