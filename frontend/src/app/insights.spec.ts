import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { API_BASE_URL } from './api-config';
import { Insights } from './insights';
import { IncidentCluster, RunbookGap, TrendReport } from './models';
import { all, text } from './testing';

const cluster: IncidentCluster = {
  size: 2,
  strongestLink: 0.93,
  services: ['orders-api'],
  members: [
    { incidentId: 'a', title: 'Pool exhausted', service: 'orders-api', createdAt: '2026-12-10T10:00:00Z' },
    { incidentId: 'b', title: 'Pool exhausted again', service: 'orders-api', createdAt: '2026-12-10T10:05:00Z' },
  ],
};
const trends: TrendReport = {
  days: 30,
  total: 5,
  open: 2,
  resolved: 3,
  averageResolutionHours: 2.5,
  byService: [{ service: 'orders-api', incidents: 4 }],
  weekly: [{ weekStart: '2026-12-07', created: 5, resolved: 3, averageResolutionHours: 2.5 }],
  recurringCauses: [{ rootCause: 'Pool exhausted', occurrences: 2, services: ['orders-api'] }],
};
const gaps: RunbookGap = {
  total: 1,
  byService: [{ service: 'orders-api', gaps: 1 }],
  incidents: [{ incidentId: 'g1', title: 'Mystery outage', service: 'orders-api', status: 'OPEN', detectedAt: '2026-12-10T10:00:00Z' }],
};

describe('Insights', () => {
  let fixture: ComponentFixture<Insights>;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [Insights],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: API_BASE_URL, useValue: '/api' }],
    });
    fixture = TestBed.createComponent(Insights);
    http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  const settle = async () => {
    await fixture.whenStable();
    fixture.detectChanges();
  };

  it('shows clusters, trends and gaps', async () => {
    http.expectOne('/api/insights/clusters').flush([cluster]);
    http.expectOne((r) => r.url === '/api/insights/trends' && r.params.get('days') === '30').flush(trends);
    http.expectOne('/api/insights/runbook-gaps').flush(gaps);
    await settle();

    expect(text(fixture, '.clusters .cluster h3')).toContain('2 incidents');
    expect(all(fixture, '.clusters .cluster li').length).toBe(2);
    expect(text(fixture, '.trend-summary')).toContain('5');
    expect(text(fixture, '.mttr')).toContain('2.5');
    expect(text(fixture, '.recurring')).toContain('Pool exhausted');
    expect(text(fixture, '.gap-list')).toContain('Mystery outage');
  });

  it('keeps working when one section fails', async () => {
    http.expectOne('/api/insights/clusters').flush({ message: 'boom' }, { status: 500, statusText: 'x' });
    http.expectOne((r) => r.url === '/api/insights/trends').flush(trends);
    http.expectOne('/api/insights/runbook-gaps').flush({ total: 0, byService: [], incidents: [] });
    await settle();

    expect(text(fixture, '.clusters .error')).toContain('boom');
    expect(text(fixture, '.trend-summary')).toContain('5');
    expect(text(fixture, '.gaps .empty')).toContain('No uncovered');
  });

  it('drafts a runbook for a gap and shows it', async () => {
    http.expectOne('/api/insights/clusters').flush([]);
    http.expectOne((r) => r.url === '/api/insights/trends').flush(trends);
    http.expectOne('/api/insights/runbook-gaps').flush(gaps);
    await settle();

    (fixture.nativeElement.querySelector('button.draft') as HTMLButtonElement).click();
    const req = http.expectOne('/api/incidents/g1/runbook-draft');
    expect(req.request.method).toBe('POST');
    req.flush({ markdown: '# Pool exhausted\n## Symptoms', basedOnIncidents: ['g1'] });
    await settle();

    expect(text(fixture, '.draft-text')).toContain('# Pool exhausted');
  });

  it('shows why a draft could not be made', async () => {
    http.expectOne('/api/insights/clusters').flush([]);
    http.expectOne((r) => r.url === '/api/insights/trends').flush(trends);
    http.expectOne('/api/insights/runbook-gaps').flush(gaps);
    await settle();

    (fixture.nativeElement.querySelector('button.draft') as HTMLButtonElement).click();
    http.expectOne('/api/incidents/g1/runbook-draft').flush({ message: 'nothing resolved yet' }, { status: 400, statusText: 'Bad' });
    await settle();

    expect(text(fixture, '.draft-error')).toContain('nothing resolved yet');
  });
});
