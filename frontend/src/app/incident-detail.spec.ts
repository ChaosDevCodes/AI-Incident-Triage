import { TestBed, ComponentFixture } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { IncidentDetail } from './incident-detail';
import { Subject } from 'rxjs';
import { IncidentApi } from './incident-api';
import { LogHints, TriageStreamEvent } from './models';
import { API_BASE_URL } from './api-config';
import { all, incident, setValue, similar, text, triageResult } from './testing';

describe('IncidentDetail', () => {
  let fixture: ComponentFixture<IncidentDetail>;
  let http: HttpTestingController;

  async function settle() {
    await fixture.whenStable();
    fixture.detectChanges();
  }

  /** Opens the page for inc-1 and answers the two requests it makes on load. */
  async function open(inc = incident(), similarList = [similar()], hints: LogHints | 'fail' = { service: null, severity: null }) {
    fixture.componentRef.setInput('id', 'inc-1');
    fixture.detectChanges();
    http.expectOne('/api/incidents/inc-1').flush(inc);
    http.expectOne('/api/incidents/inc-1/similar').flush(similarList);
    await settle();
    // Suggestions are only requested for an incident that lacks a service or severity.
    if (!inc.service || !inc.severity) {
      const req = http.expectOne('/api/incidents/inc-1/suggestions');
      if (hints === 'fail') req.flush('boom', { status: 500, statusText: 'Server Error' });
      else req.flush(hints);
      await settle();
    }
  }

  const clickTriage = async () => {
    (fixture.nativeElement.querySelector('button.run-triage') as HTMLButtonElement).click();
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [IncidentDetail],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: API_BASE_URL, useValue: '/api' }],
    });
    fixture = TestBed.createComponent(IncidentDetail);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  describe('the incident and its similar past incidents', () => {
    it('shows the incident details', async () => {
      await open();
      expect(text(fixture, 'h1.title')).toContain('Checkout failing');
      expect(text(fixture, '.meta')).toContain('orders-api');
      expect(text(fixture, '.meta')).toContain('HIGH');
      expect(text(fixture, 'pre.log')).toContain('HikariPool-1');
    });

    it('lists similar incidents with their similarity score and a link to each', async () => {
      await open();
      const rows = all(fixture, '.similar tbody tr');
      expect(rows.length).toBe(1);
      expect(rows[0].textContent).toContain('Stock lookups timing out');
      expect(rows[0].textContent).toContain('0.91');
      expect(rows[0].textContent).toContain('RESOLVED');
      expect((rows[0].querySelector('a') as HTMLAnchorElement).getAttribute('href')).toBe('/incidents/inc-2');
    });

    it('says so when nothing similar was found', async () => {
      await open(incident(), []);
      expect(text(fixture, '.similar .empty')).toContain('No similar past incidents');
    });

    it('keeps showing the incident when only the similarity search fails', async () => {
      fixture.componentRef.setInput('id', 'inc-1');
      fixture.detectChanges();
      http.expectOne('/api/incidents/inc-1').flush(incident());
      http.expectOne('/api/incidents/inc-1/similar').flush(
        { status: 503, message: 'The language model is unavailable; try again shortly' },
        { status: 503, statusText: 'Service Unavailable' },
      );
      await settle();
      expect(text(fixture, 'h1.title')).toContain('Checkout failing');
      expect(text(fixture, '.similar .error')).toContain('unavailable');
    });

    it('shows an error and no actions when the incident does not exist', async () => {
      fixture.componentRef.setInput('id', 'nope');
      fixture.detectChanges();
      http.expectOne('/api/incidents/nope').flush({ status: 404, message: 'Incident not found: nope' }, { status: 404, statusText: 'Not Found' });
      http.expectOne('/api/incidents/nope/similar').flush([]);
      await settle();
      expect(text(fixture, '.incident-error')).toContain('Incident not found');
      expect(fixture.nativeElement.querySelector('button.run-triage')).toBeNull();
    });
  });

  describe('triage', () => {
    it('shows a running state while the model works, then root cause, fixes, confidence and references', async () => {
      await open();
      await clickTriage();
      expect(text(fixture, '.triage .loading')).toContain('Running triage');
      expect((fixture.nativeElement.querySelector('button.run-triage') as HTMLButtonElement).disabled).toBeTrue();

      const req = http.expectOne('/api/incidents/inc-1/triage');
      expect(req.request.method).toBe('POST');
      req.flush(triageResult());
      await settle();

      expect(text(fixture, '.triage .root-cause')).toContain('A slow query held every connection');
      expect(all(fixture, '.triage .fixes li').map((li) => li.textContent?.trim())).toEqual([
        'Add a statement timeout',
        'Move reports to a read replica',
      ]);
      expect(text(fixture, '.triage .confidence')).toContain('MEDIUM');
    });

    it('shows live progress while streaming and then the validated answer', async () => {
      await open();
      const api = TestBed.inject(IncidentApi);
      const stream = new Subject<TriageStreamEvent>();
      spyOn(api, 'triageStream').and.returnValue(stream);

      (fixture.nativeElement.querySelector('button.run-live') as HTMLButtonElement).click();
      stream.next({ event: 'status', data: { step: 'generating' } });
      stream.next({ event: 'token', data: { text: '{"likely' } });
      await settle();
      expect(text(fixture, '.live-status')).toContain('generating');
      expect(text(fixture, '.live-text')).toContain('{"likely');

      stream.next({ event: 'result', data: triageResult() });
      stream.complete();
      await settle();

      expect(fixture.nativeElement.querySelector('.live-text')).toBeNull();
      expect(text(fixture, '.triage .root-cause')).toContain('A slow query held every connection');
    });

    it('shows an error event from the stream', async () => {
      await open();
      const api = TestBed.inject(IncidentApi);
      const stream = new Subject<TriageStreamEvent>();
      spyOn(api, 'triageStream').and.returnValue(stream);

      (fixture.nativeElement.querySelector('button.run-live') as HTMLButtonElement).click();
      stream.next({ event: 'error', data: { message: 'model is down' } });
      stream.complete();
      await settle();

      expect(text(fixture, '.triage .error')).toContain('model is down');
    });

    it('lets the engineer rate the answer and confirms it', async () => {
      await open();
      await clickTriage();
      http.expectOne('/api/incidents/inc-1/triage').flush(triageResult());
      await settle();

      (fixture.nativeElement.querySelector('.feedback .fb-partial') as HTMLButtonElement).click();
      const req = http.expectOne('/api/incidents/inc-1/triage/feedback');
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ verdict: 'PARTIAL' });
      req.flush(null);
      await settle();

      expect(text(fixture, '.feedback-thanks')).toContain('partial');
      expect(fixture.nativeElement.querySelector('.feedback .fb-correct')).toBeNull();
    });

    it('shows the error and keeps the buttons when rating fails', async () => {
      await open();
      await clickTriage();
      http.expectOne('/api/incidents/inc-1/triage').flush(triageResult());
      await settle();

      (fixture.nativeElement.querySelector('.feedback .fb-incorrect') as HTMLButtonElement).click();
      http.expectOne('/api/incidents/inc-1/triage/feedback').flush({ message: 'nope' }, { status: 409, statusText: 'Conflict' });
      await settle();

      expect(text(fixture, '.feedback .error')).toContain('nope');
      expect(fixture.nativeElement.querySelector('.feedback .fb-incorrect')).not.toBeNull();
    });

    it('does not ask for a rating when there was not enough data to answer', async () => {
      await open();
      await clickTriage();
      http.expectOne('/api/incidents/inc-1/triage').flush(
        triageResult({ likelyRootCause: 'insufficient data', suggestedFixes: [], confidence: 'NONE', references: [] }),
      );
      await settle();

      expect(fixture.nativeElement.querySelector('.feedback')).toBeNull();
    });

    it('makes incident references clickable and shows runbook references as plain labelled text', async () => {
      await open();
      await clickTriage();
      http.expectOne('/api/incidents/inc-1/triage').flush(triageResult());
      await settle();

      const refs = all(fixture, '.triage .references li');
      expect(refs.length).toBe(2);
      const link = refs[0].querySelector('a') as HTMLAnchorElement;
      expect(link.getAttribute('href')).toBe('/incidents/inc-2');
      expect(refs[0].textContent).toContain('Stock lookups timing out');
      expect(refs[1].querySelector('a')).toBeNull();
      expect(refs[1].textContent).toContain('Runbook');
      expect(refs[1].textContent).toContain('Connection is not available');
    });

    it('explains "insufficient data" instead of showing an empty answer', async () => {
      await open(incident(), []);
      await clickTriage();
      http.expectOne('/api/incidents/inc-1/triage').flush({
        likelyRootCause: 'insufficient data',
        suggestedFixes: [],
        confidence: 'NONE',
        references: [],
      });
      await settle();

      expect(text(fixture, '.triage .insufficient')).toContain('Not enough data');
      expect(fixture.nativeElement.querySelector('.triage .root-cause')).toBeNull();
      expect(fixture.nativeElement.querySelector('.triage .fixes')).toBeNull();
    });

    it('shows the failure when the model returns invalid output, and lets the user try again', async () => {
      await open();
      await clickTriage();
      http.expectOne('/api/incidents/inc-1/triage').flush(
        { status: 502, message: 'The language model did not return a valid triage answer after 2 attempts', requestId: 'r-1' },
        { status: 502, statusText: 'Bad Gateway' },
      );
      await settle();

      expect(text(fixture, '.triage .error')).toContain('did not return a valid triage answer');
      expect(text(fixture, '.triage .error')).toContain('r-1');
      expect((fixture.nativeElement.querySelector('button.run-triage') as HTMLButtonElement).disabled).toBeFalse();
    });

    it('clears the previous answer when the user opens another incident', async () => {
      await open();
      await clickTriage();
      http.expectOne('/api/incidents/inc-1/triage').flush(triageResult());
      await settle();
      expect(fixture.nativeElement.querySelector('.triage .root-cause')).not.toBeNull();

      fixture.componentRef.setInput('id', 'inc-2');
      fixture.detectChanges();
      http.expectOne('/api/incidents/inc-2').flush(incident({ id: 'inc-2', title: 'Other incident' }));
      http.expectOne('/api/incidents/inc-2/similar').flush([]);
      await settle();
      expect(fixture.nativeElement.querySelector('.triage .root-cause')).toBeNull();
      expect(text(fixture, 'h1.title')).toContain('Other incident');
    });
  });

  describe('resolution', () => {
    it('lets the user record the real root cause and fix of an open incident', async () => {
      await open();
      const submitBtn = () => fixture.nativeElement.querySelector('form.resolution-form button[type=submit]') as HTMLButtonElement;
      expect(submitBtn().disabled).toBeTrue();

      setValue(fixture, '#rootCause', 'A report query held connections for minutes');
      setValue(fixture, '#fix', 'Added a statement timeout');
      fixture.detectChanges();
      expect(submitBtn().disabled).toBeFalse();
      (fixture.nativeElement.querySelector('form.resolution-form') as HTMLFormElement).dispatchEvent(new Event('submit'));

      const req = http.expectOne('/api/incidents/inc-1/resolution');
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({ rootCause: 'A report query held connections for minutes', fix: 'Added a statement timeout' });
      req.flush(incident({ status: 'RESOLVED', rootCause: 'A report query held connections for minutes', fix: 'Added a statement timeout', resolvedAt: '2026-12-09T21:00:00Z' }));
      await settle();

      expect(fixture.nativeElement.querySelector('form.resolution-form')).toBeNull();
      expect(text(fixture, '.resolution-record')).toContain('A report query held connections for minutes');
      expect(text(fixture, '.resolution-record')).toContain('Added a statement timeout');
      expect(text(fixture, '.meta')).toContain('RESOLVED');
    });

    it('shows the recorded resolution, and no form, for an incident that is already resolved', async () => {
      await open(incident({ status: 'RESOLVED', rootCause: 'Leaked connection', fix: 'Closed it', resolvedAt: '2026-12-09T21:00:00Z' }));
      expect(text(fixture, '.resolution-record')).toContain('Leaked connection');
      expect(fixture.nativeElement.querySelector('form.resolution-form')).toBeNull();
    });

    it('shows the error when the incident was resolved by someone else in the meantime', async () => {
      await open();
      setValue(fixture, '#rootCause', 'x');
      setValue(fixture, '#fix', 'y');
      fixture.detectChanges();
      (fixture.nativeElement.querySelector('form.resolution-form') as HTMLFormElement).dispatchEvent(new Event('submit'));
      http.expectOne('/api/incidents/inc-1/resolution').flush(
        { status: 409, message: 'Incident inc-1 is already resolved' },
        { status: 409, statusText: 'Conflict' },
      );
      await settle();
      expect(text(fixture, '.resolution .error')).toContain('already resolved');
      expect(fixture.nativeElement.querySelector('form.resolution-form')).not.toBeNull();
    });
  });

  describe('an incident imported without service and severity', () => {
    const unclassified = () => incident({ service: null, severity: null });
    const form = () => fixture.nativeElement.querySelector('form.classify-form') as HTMLFormElement | null;
    const saveButton = () => fixture.nativeElement.querySelector('form.classify-form button[type=submit]') as HTMLButtonElement;

    const detected: LogHints = {
      service: { value: 'orders-api', basis: 'service=orders-api' },
      severity: { value: 'HIGH', basis: 'highest log level in the logs: ERROR' },
    };

    it('shows what was detected in the logs together with the evidence', async () => {
      await open(unclassified(), [], detected);
      const box = text(fixture, '.suggestions');
      expect(box).toContain('orders-api');
      expect(box).toContain('service=orders-api');
      expect(box).toContain('HIGH');
      expect(box).toContain('highest log level in the logs: ERROR');
    });

    it('fills the form when Use is clicked but saves nothing until the user confirms', async () => {
      await open(unclassified(), [], detected);
      (fixture.nativeElement.querySelector('button.use-service') as HTMLButtonElement).click();
      (fixture.nativeElement.querySelector('button.use-severity') as HTMLButtonElement).click();
      fixture.detectChanges();
      expect((fixture.nativeElement.querySelector('#classify-service') as HTMLInputElement).value).toBe('orders-api');
      expect((fixture.nativeElement.querySelector('#classify-severity') as HTMLSelectElement).value).toBe('HIGH');
      http.expectNone((r) => r.method === 'PATCH'); // nothing was sent yet

      saveButton().click();
      const req = http.expectOne('/api/incidents/inc-1');
      expect(req.request.body).toEqual({ service: 'orders-api', severity: 'HIGH' });
      req.flush(incident());
      await settle();
      expect(form()).toBeNull();
    });

    it('shows only the detected part and no box at all when nothing was detected', async () => {
      await open(unclassified(), [], { service: null, severity: detected.severity });
      expect(text(fixture, '.suggestions')).toContain('HIGH');
      expect(fixture.nativeElement.querySelector('button.use-service')).toBeNull();
    });

    it('shows no suggestion box when the logs gave no clear signal', async () => {
      await open(unclassified());
      expect(fixture.nativeElement.querySelector('.suggestions')).toBeNull();
      expect(form()).not.toBeNull();
    });

    it('still lets the user fill the form by hand when the suggestions request fails', async () => {
      await open(unclassified(), [], 'fail');
      expect(fixture.nativeElement.querySelector('.suggestions')).toBeNull();
      expect(fixture.nativeElement.querySelector('.error')).toBeNull();
      expect(form()).not.toBeNull();
    });

    it('says that service and severity are not set instead of printing null', async () => {
      await open(unclassified());
      const meta = text(fixture, '.meta');
      expect(meta).toContain('service not set');
      expect(meta).toContain('severity not set');
      expect(meta).not.toContain('null');
    });

    it('does not show the form when both are already set', async () => {
      await open();
      expect(form()).toBeNull();
    });

    it('keeps Save disabled until something is entered', async () => {
      await open(unclassified());
      expect(form()).not.toBeNull();
      expect(saveButton().disabled).toBeTrue();
      setValue(fixture, '#classify-service', '   ');
      fixture.detectChanges();
      expect(saveButton().disabled).toBeTrue();
      setValue(fixture, '#classify-service', 'orders-api');
      fixture.detectChanges();
      expect(saveButton().disabled).toBeFalse();
    });

    it('sends what was entered, then shows the saved values and hides the form', async () => {
      await open(unclassified());
      setValue(fixture, '#classify-service', ' orders-api ');
      setValue(fixture, '#classify-severity', 'HIGH');
      fixture.detectChanges();
      saveButton().click();
      fixture.detectChanges();
      expect(saveButton().disabled).toBeTrue();

      const req = http.expectOne('/api/incidents/inc-1');
      expect(req.request.method).toBe('PATCH');
      expect(req.request.body).toEqual({ service: 'orders-api', severity: 'HIGH' });
      req.flush(incident());
      await settle();

      expect(text(fixture, '.meta')).toContain('orders-api');
      expect(text(fixture, '.meta')).toContain('HIGH');
      expect(form()).toBeNull();
    });

    it('can set just one of them and keeps the form for the other', async () => {
      await open(unclassified());
      setValue(fixture, '#classify-severity', 'LOW');
      fixture.detectChanges();
      saveButton().click();
      const req = http.expectOne('/api/incidents/inc-1');
      expect(req.request.body).toEqual({ severity: 'LOW' });
      req.flush(incident({ service: null, severity: 'LOW' }));
      await settle();
      expect(form()).not.toBeNull();
      expect(text(fixture, '.meta')).toContain('service not set');
    });

    it('shows the server message when saving fails and lets the user try again', async () => {
      await open(unclassified());
      setValue(fixture, '#classify-service', 'orders-api');
      fixture.detectChanges();
      saveButton().click();
      http.expectOne('/api/incidents/inc-1').flush(
        { status: 400, message: 'service must not be blank', requestId: 'r-3' },
        { status: 400, statusText: 'Bad Request' },
      );
      await settle();
      expect(text(fixture, 'form.classify-form .error')).toContain('service must not be blank');
      expect(saveButton().disabled).toBeFalse();
    });
  });
});
