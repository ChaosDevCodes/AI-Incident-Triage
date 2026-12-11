import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { API_BASE_URL } from './api-config';
import { TriageStats } from './models';
import { all, text } from './testing';
import { TriageStatsPage } from './triage-stats';

const stats = (over: Partial<TriageStats> = {}): TriageStats => ({
  totalRuns: 10,
  insufficientData: 2,
  insufficientDataRate: 0.2,
  rated: 4,
  correct: 2,
  partial: 1,
  incorrect: 1,
  accuracy: 0.625,
  comparedWithResolution: 3,
  averageOverlap: 0.4,
  byService: [{ service: 'orders-api', runs: 6, rated: 3, accuracy: 0.5 }],
  ...over,
});

describe('TriageStatsPage', () => {
  let fixture: ComponentFixture<TriageStatsPage>;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TriageStatsPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), { provide: API_BASE_URL, useValue: '/api' }],
    });
    fixture = TestBed.createComponent(TriageStatsPage);
    http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('shows the summary and a per-service table', async () => {
    expect(text(fixture, '.loading')).toContain('Loading');
    http.expectOne('/api/stats/triage').flush(stats());
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text(fixture, '.total')).toBe('10');
    expect(text(fixture, '.accuracy')).toBe('63%');
    expect(text(fixture, '.rated')).toContain('2 right, 1 partly, 1 wrong');
    expect(text(fixture, '.insufficient-rate')).toBe('20%');
    expect(text(fixture, '.overlap')).toContain('40%');
    expect(all(fixture, 'table.by-service tbody tr').length).toBe(1);
  });

  it('explains an empty state when nothing was triaged', async () => {
    http.expectOne('/api/stats/triage').flush(
      stats({ totalRuns: 0, rated: 0, accuracy: null, averageOverlap: null, insufficientDataRate: null, byService: [] }),
    );
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text(fixture, '.empty')).toContain('No triage has been run yet');
  });

  it('shows the backend error', async () => {
    http.expectOne('/api/stats/triage').flush({ message: 'boom' }, { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text(fixture, '.error')).toContain('boom');
  });
});
