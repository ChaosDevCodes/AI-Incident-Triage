import { TestBed, ComponentFixture } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { IncidentForm } from './incident-form';
import { API_BASE_URL } from './api-config';
import { incident, setValue, text } from './testing';

describe('IncidentForm', () => {
  let fixture: ComponentFixture<IncidentForm>;
  let http: HttpTestingController;
  let router: Router;

  const submitButton = () => fixture.nativeElement.querySelector('button[type=submit]') as HTMLButtonElement;
  const submit = () => (fixture.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [IncidentForm],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: API_BASE_URL, useValue: '/api' }],
    });
    fixture = TestBed.createComponent(IncidentForm);
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    spyOn(router, 'navigate').and.resolveTo(true);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('cannot be submitted until service and title are filled in', () => {
    expect(submitButton().disabled).toBeTrue();
    setValue(fixture, '#service', 'orders-api');
    fixture.detectChanges();
    expect(submitButton().disabled).toBeTrue();
    setValue(fixture, '#title', 'Pool exhausted');
    fixture.detectChanges();
    expect(submitButton().disabled).toBeFalse();
  });

  it('does not call the API when submitted while invalid', () => {
    submit();
    http.expectNone('/api/incidents');
  });

  it('posts the incident and opens its detail page', () => {
    setValue(fixture, '#service', 'orders-api');
    setValue(fixture, '#severity', 'CRITICAL');
    setValue(fixture, '#title', 'Pool exhausted');
    setValue(fixture, '#logText', 'ERROR timed out after 30000ms');
    setValue(fixture, '#stackTrace', 'java.sql.SQLTransientConnectionException');
    fixture.detectChanges();
    submit();

    const req = http.expectOne('/api/incidents');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      service: 'orders-api',
      severity: 'CRITICAL',
      title: 'Pool exhausted',
      logText: 'ERROR timed out after 30000ms',
      stackTrace: 'java.sql.SQLTransientConnectionException',
    });
    req.flush({ ...incident({ id: 'new-1' }), similarIncidents: [], indexed: true });
    expect(router.navigate).toHaveBeenCalledWith(['/incidents', 'new-1']);
  });

  it('leaves out the optional fields when they are blank', () => {
    setValue(fixture, '#service', 'orders-api');
    setValue(fixture, '#title', 'Pool exhausted');
    fixture.detectChanges();
    submit();
    const req = http.expectOne('/api/incidents');
    expect(req.request.body.logText).toBeUndefined();
    expect(req.request.body.stackTrace).toBeUndefined();
    expect(req.request.body.severity).toBe('MEDIUM');
    req.flush({ ...incident(), similarIncidents: [], indexed: true });
  });

  it('shows the server error, keeps what was typed and allows another try', async () => {
    setValue(fixture, '#service', 'orders-api');
    setValue(fixture, '#title', 'Pool exhausted');
    fixture.detectChanges();
    submit();
    http.expectOne('/api/incidents').flush(
      { status: 400, message: 'Validation failed', requestId: 'r-7', fieldErrors: { title: 'size must be at most 300' } },
      { status: 400, statusText: 'Bad Request' },
    );
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text(fixture, '.error')).toContain('Validation failed');
    expect(text(fixture, '.error')).toContain('title: size must be at most 300');
    expect((fixture.nativeElement.querySelector('#title') as HTMLInputElement).value).toBe('Pool exhausted');
    expect(submitButton().disabled).toBeFalse();
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('disables the button while the request is in flight so it cannot be sent twice', () => {
    setValue(fixture, '#service', 'orders-api');
    setValue(fixture, '#title', 'Pool exhausted');
    fixture.detectChanges();
    submit();
    fixture.detectChanges();
    expect(submitButton().disabled).toBeTrue();
    submit();
    http.expectOne('/api/incidents').flush({ ...incident(), similarIncidents: [], indexed: true });
  });

  it('tells the user to paste only the relevant log lines, because over-long input is rejected', () => {
    const note = fixture.nativeElement.querySelector('form .log-note') as HTMLElement;
    expect(note).not.toBeNull();
    expect(note.textContent).toContain('only the lines');
    expect(note.textContent).toContain('rejected');
    expect(note.textContent).toContain('50,000');
  });

  it('shows why the button is disabled when the log is over the limit', () => {
    setValue(fixture, '#service', 'orders-api');
    setValue(fixture, '#title', 'Pool exhausted');
    setValue(fixture, '#logText', 'x'.repeat(50_001));
    fixture.detectChanges();
    expect(submitButton().disabled).toBeTrue();
    expect(text(fixture, '.too-long')).toContain('Log text is too long');
  });
});
