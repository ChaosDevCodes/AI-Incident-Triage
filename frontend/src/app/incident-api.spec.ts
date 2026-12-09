import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { IncidentApi } from './incident-api';
import { API_BASE_URL } from './api-config';

describe('IncidentApi', () => {
  let api: IncidentApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), { provide: API_BASE_URL, useValue: '/api' }],
    });
    api = TestBed.inject(IncidentApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('sends only the filters that have a value', () => {
    api.list({ service: 'orders-api', severity: '', status: 'OPEN' }).subscribe();
    const req = http.expectOne((r) => r.url === '/api/incidents');
    expect(req.request.params.get('service')).toBe('orders-api');
    expect(req.request.params.get('status')).toBe('OPEN');
    expect(req.request.params.has('severity')).toBeFalse();
    req.flush([]);
  });

  it('trims the service filter and ignores a blank one', () => {
    api.list({ service: '   ' }).subscribe();
    const req = http.expectOne((r) => r.url === '/api/incidents');
    expect(req.request.params.has('service')).toBeFalse();
    req.flush([]);
  });

  it('calls the triage endpoint with POST and no body', () => {
    api.triage('abc').subscribe();
    const req = http.expectOne('/api/incidents/abc/triage');
    expect(req.request.method).toBe('POST');
    req.flush({ likelyRootCause: 'x', suggestedFixes: [], confidence: 'LOW', references: [] });
  });

  it('posts the resolution as JSON', () => {
    api.resolve('abc', { rootCause: 'leak', fix: 'close it' }).subscribe();
    const req = http.expectOne('/api/incidents/abc/resolution');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ rootCause: 'leak', fix: 'close it' });
    req.flush({});
  });

  it('loads similar incidents', () => {
    api.similar('abc').subscribe();
    http.expectOne('/api/incidents/abc/similar').flush([]);
  });

  it('uploads the file as multipart form data with the dryRun flag', () => {
    const file = new File(['service,severity,title\na,HIGH,t\n'], 'incidents.csv', { type: 'text/csv' });
    api.importFile(file, true).subscribe();
    const req = http.expectOne((r) => r.url === '/api/incidents/import');
    expect(req.request.method).toBe('POST');
    expect(req.request.params.get('dryRun')).toBe('true');
    expect(req.request.body instanceof FormData).toBeTrue();
    expect((req.request.body as FormData).get('file')).toEqual(jasmine.any(File));
    expect(((req.request.body as FormData).get('file') as File).name).toBe('incidents.csv');
    req.flush({});
  });

  it('asks for suggestions read from the logs of one incident', () => {
    api.suggestions('inc-1').subscribe();
    const req = http.expectOne('/api/incidents/inc-1/suggestions');
    expect(req.request.method).toBe('GET');
    req.flush({ service: null, severity: null });
  });

  it('sends only the fields given when classifying an incident', () => {
    api.classify('inc-1', { service: 'orders-api' }).subscribe();
    const req = http.expectOne('/api/incidents/inc-1');
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ service: 'orders-api' });
    req.flush({});
  });

  it('sends dryRun=false for a real import', () => {
    api.importFile(new File(['x'], 'a.json'), false).subscribe();
    const req = http.expectOne((r) => r.url === '/api/incidents/import');
    expect(req.request.params.get('dryRun')).toBe('false');
    req.flush({});
  });
});
