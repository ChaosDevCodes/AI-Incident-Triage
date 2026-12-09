import { TestBed, ComponentFixture } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { IncidentList } from './incident-list';
import { API_BASE_URL } from './api-config';
import { all, incident, setValue, text } from './testing';

describe('IncidentList', () => {
  let fixture: ComponentFixture<IncidentList>;
  let http: HttpTestingController;

  const listRequests = () => http.match((r) => r.url === '/api/incidents');

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [IncidentList],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: API_BASE_URL, useValue: '/api' }],
    });
    fixture = TestBed.createComponent(IncidentList);
    http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('shows a loading state, then one row per incident linking to its detail page', async () => {
    expect(text(fixture, '.loading')).toContain('Loading');
    listRequests()[0].flush([incident(), incident({ id: 'inc-9', title: 'Second incident', status: 'RESOLVED' })]);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.loading')).toBeNull();
    const rows = all(fixture, 'table.incidents tbody tr');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('Checkout failing');
    expect(rows[0].textContent).toContain('orders-api');
    expect(rows[1].textContent).toContain('RESOLVED');
    expect((rows[1].querySelector('a') as HTMLAnchorElement).getAttribute('href')).toBe('/incidents/inc-9');
  });

  it('shows "not set" for incidents imported without service or severity', async () => {
    listRequests()[0].flush([incident({ service: null, severity: null })]);
    await fixture.whenStable();
    fixture.detectChanges();
    const row = all(fixture, 'table.incidents tbody tr')[0];
    expect(row.textContent).toContain('not set');
    expect(row.textContent).not.toContain('null');
  });

  it('says so when there are no incidents', async () => {
    listRequests()[0].flush([]);
    await fixture.whenStable();
    fixture.detectChanges();
    expect(text(fixture, '.empty')).toContain('No incidents');
  });

  it('reloads with the chosen severity as soon as a filter select changes', async () => {
    listRequests()[0].flush([]);
    setValue(fixture, '#filter-severity', 'HIGH');
    const req = listRequests();
    expect(req.length).toBe(1);
    expect(req[0].request.params.get('severity')).toBe('HIGH');
    req[0].flush([]);
  });

  it('applies the service filter when the filter form is submitted', async () => {
    listRequests()[0].flush([]);
    setValue(fixture, '#filter-service', 'orders-api');
    (fixture.nativeElement.querySelector('form.filters') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = listRequests();
    expect(req[0].request.params.get('service')).toBe('orders-api');
    req[0].flush([]);
  });

  it('shows a readable error when the API cannot be reached', async () => {
    listRequests()[0].error(new ProgressEvent('error'), { status: 0 });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(text(fixture, '.error')).toContain('Cannot reach the API');
    expect(fixture.nativeElement.querySelector('table.incidents')).toBeNull();
  });
});
