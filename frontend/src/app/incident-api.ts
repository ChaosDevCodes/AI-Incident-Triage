import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API_BASE_URL } from './api-config';
import {
  CreateIncidentRequest,
  Incident,
  IncidentCreated,
  ClassifyIncidentRequest,
  ImportResult,
  LogHints,
  IncidentFilters,
  ResolveIncidentRequest,
  SimilarIncident,
  TriageFeedbackRequest,
  TriageResult,
  TriageStats,
} from './models';

/** The only place that knows the URLs of the backend. Components call these methods and never build URLs. */
@Injectable({ providedIn: 'root' })
export class IncidentApi {
  private readonly http = inject(HttpClient);
  private readonly base = inject(API_BASE_URL);

  list(filters: IncidentFilters = {}): Observable<Incident[]> {
    let params = new HttpParams();
    const service = filters.service?.trim();
    if (service) params = params.set('service', service);
    if (filters.severity) params = params.set('severity', filters.severity);
    if (filters.status) params = params.set('status', filters.status);
    return this.http.get<Incident[]>(`${this.base}/incidents`, { params });
  }

  get(id: string): Observable<Incident> {
    return this.http.get<Incident>(`${this.base}/incidents/${id}`);
  }

  similar(id: string): Observable<SimilarIncident[]> {
    return this.http.get<SimilarIncident[]>(`${this.base}/incidents/${id}/similar`);
  }

  create(request: CreateIncidentRequest): Observable<IncidentCreated> {
    return this.http.post<IncidentCreated>(`${this.base}/incidents`, request);
  }

  triage(id: string): Observable<TriageResult> {
    return this.http.post<TriageResult>(`${this.base}/incidents/${id}/triage`, null);
  }

  /** Rates the latest triage answer of the incident. */
  triageFeedback(id: string, request: TriageFeedbackRequest): Observable<void> {
    return this.http.post<void>(`${this.base}/incidents/${id}/triage/feedback`, request);
  }

  triageStats(): Observable<TriageStats> {
    return this.http.get<TriageStats>(`${this.base}/stats/triage`);
  }

  /** What could be read from the incident's logs (service, severity) with the evidence. Saves nothing. */
  suggestions(id: string): Observable<LogHints> {
    return this.http.get<LogHints>(`${this.base}/incidents/${id}/suggestions`);
  }

  /** Sets service and/or severity afterwards (for incidents imported without them). */
  classify(id: string, request: ClassifyIncidentRequest): Observable<Incident> {
    return this.http.patch<Incident>(`${this.base}/incidents/${id}`, request);
  }

  resolve(id: string, request: ResolveIncidentRequest): Observable<Incident> {
    return this.http.post<Incident>(`${this.base}/incidents/${id}/resolution`, request);
  }

  /**
   * Uploads a CSV or JSON file of incidents. With dryRun=true the server only validates it and saves nothing.
   * The body is multipart form data; the browser sets the Content-Type (with its boundary) itself.
   */
  importFile(file: File, dryRun: boolean): Observable<ImportResult> {
    const body = new FormData();
    body.append('file', file, file.name);
    return this.http.post<ImportResult>(`${this.base}/incidents/import`, body, {
      params: new HttpParams().set('dryRun', dryRun),
    });
  }
}
