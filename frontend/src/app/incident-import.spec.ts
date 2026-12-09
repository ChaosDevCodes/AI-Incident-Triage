import { TestBed, ComponentFixture } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { IncidentImport } from './incident-import';
import { API_BASE_URL } from './api-config';
import { all, chooseFile, importResult, text } from './testing';

describe('IncidentImport', () => {
  let fixture: ComponentFixture<IncidentImport>;
  let http: HttpTestingController;

  const checkButton = () => fixture.nativeElement.querySelector('button.check') as HTMLButtonElement;
  const importButton = () => fixture.nativeElement.querySelector('button.import') as HTMLButtonElement;
  const csv = () => new File(['service,severity,title\na,HIGH,t\n'], 'incidents.csv', { type: 'text/csv' });
  const importRequest = () => http.expectOne((r) => r.url === '/api/incidents/import');

  async function settle() {
    await fixture.whenStable();
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [IncidentImport],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: API_BASE_URL, useValue: '/api' }],
    });
    fixture = TestBed.createComponent(IncidentImport);
    http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('explains the file format and the limits before the user picks anything', () => {
    const note = text(fixture, '.import-note');
    expect(note).toContain('title');
    expect(note).toContain('service');
    expect(note).toContain('severity');
    expect(note).toContain('after the import');
    expect(note).toContain('1 MB');
    expect(note).toContain('only the lines');
  });

  it('keeps both buttons disabled until a file is chosen', () => {
    expect(checkButton().disabled).toBeTrue();
    expect(importButton().disabled).toBeTrue();
    chooseFile(fixture, csv());
    fixture.detectChanges();
    expect(checkButton().disabled).toBeFalse();
    expect(importButton().disabled).toBeFalse();
    expect(text(fixture, '.file-name')).toContain('incidents.csv');
  });

  it('rejects a file of the wrong type before uploading anything', () => {
    chooseFile(fixture, new File(['x'], 'incidents.xlsx'));
    fixture.detectChanges();
    expect(text(fixture, '.error')).toContain('.csv or .json');
    expect(checkButton().disabled).toBeTrue();
  });

  it('rejects a file larger than 1 MB before uploading anything', () => {
    chooseFile(fixture, new File([new Uint8Array(1_048_577)], 'big.csv'));
    fixture.detectChanges();
    expect(text(fixture, '.error')).toContain('1 MB');
    expect(importButton().disabled).toBeTrue();
  });

  describe('check file (dry run)', () => {
    it('uploads with dryRun=true, shows the report and says nothing was saved', async () => {
      chooseFile(fixture, csv());
      fixture.detectChanges();
      checkButton().click();
      fixture.detectChanges();
      expect(text(fixture, '.loading')).toContain('Checking');
      expect(checkButton().disabled).toBeTrue();

      const req = importRequest();
      expect(req.request.params.get('dryRun')).toBe('true');
      req.flush(importResult({ dryRun: true, totalRows: 3, imported: 2, resolved: 1, duplicates: 1 }));
      await settle();

      expect(text(fixture, '.result')).toContain('Nothing was saved');
      expect(text(fixture, '.result .imported')).toContain('2');
      expect(text(fixture, '.result .resolved')).toContain('1');
      expect(text(fixture, '.result .duplicates')).toContain('1');
      expect(fixture.nativeElement.querySelector('a.view-incidents')).toBeNull();
    });
  });

  describe('import', () => {
    it('uploads with dryRun=false and links to the incident list', async () => {
      chooseFile(fixture, csv());
      fixture.detectChanges();
      importButton().click();
      fixture.detectChanges();
      expect(text(fixture, '.loading')).toContain('Importing');

      const req = importRequest();
      expect(req.request.params.get('dryRun')).toBe('false');
      req.flush(importResult());
      await settle();

      expect(text(fixture, '.result')).toContain('Imported');
      expect(text(fixture, '.result')).not.toContain('Nothing was saved');
      expect((fixture.nativeElement.querySelector('a.view-incidents') as HTMLAnchorElement).getAttribute('href')).toBe('/incidents');
    });

    it('sends only one request when the button is clicked twice while the upload is running', () => {
      chooseFile(fixture, csv());
      fixture.detectChanges();
      importButton().click();
      fixture.detectChanges();
      expect(importButton().disabled).toBeTrue();
      importButton().click();
      checkButton().click();
      importRequest().flush(importResult()); // expectOne fails if a second request was sent
    });

    it('lists skipped rows with their row numbers and reasons', async () => {
      chooseFile(fixture, csv());
      fixture.detectChanges();
      importButton().click();
      importRequest().flush(
        importResult({
          totalRows: 3,
          imported: 1,
          skipped: 2,
          errors: [
            { row: 2, message: "severity 'urgent' is not valid; use one of LOW, MEDIUM, HIGH, CRITICAL" },
            { row: 3, message: 'title is required' },
          ],
        }),
      );
      await settle();

      const rows = all(fixture, '.result table.errors tbody tr');
      expect(rows.length).toBe(2);
      expect(rows[0].textContent).toContain('2');
      expect(rows[0].textContent).toContain("severity 'urgent'");
      expect(rows[1].textContent).toContain('title is required');
      expect(text(fixture, '.result .skipped')).toContain('2');
    });

    it('tells the user to run a reindex when some incidents were saved without being embedded', async () => {
      chooseFile(fixture, csv());
      fixture.detectChanges();
      importButton().click();
      importRequest().flush(importResult({ notIndexed: 2 }));
      await settle();
      expect(text(fixture, '.not-indexed')).toContain('2');
      expect(text(fixture, '.not-indexed')).toContain('reindex');
    });

    it('shows the server message for an unusable file and allows another try', async () => {
      chooseFile(fixture, csv());
      fixture.detectChanges();
      importButton().click();
      importRequest().flush(
        { status: 400, message: 'Missing required column: title', requestId: 'r-9' },
        { status: 400, statusText: 'Bad Request' },
      );
      await settle();
      expect(text(fixture, '.error')).toContain('Missing required column: title');
      expect(text(fixture, '.error')).toContain('r-9');
      expect(fixture.nativeElement.querySelector('.result')).toBeNull();
      expect(importButton().disabled).toBeFalse();
    });

    it('explains that the model is unavailable and that checking the file still works', async () => {
      chooseFile(fixture, csv());
      fixture.detectChanges();
      importButton().click();
      importRequest().flush(
        { status: 503, message: 'The language model is unavailable; try again shortly' },
        { status: 503, statusText: 'Service Unavailable' },
      );
      await settle();
      expect(text(fixture, '.error')).toContain('unavailable');
      expect(text(fixture, '.error')).toContain('Check file');
      expect(text(fixture, '.error')).toContain('Ollama');
    });

    it('clears the previous report when another file is chosen', async () => {
      chooseFile(fixture, csv());
      fixture.detectChanges();
      importButton().click();
      importRequest().flush(importResult());
      await settle();
      expect(fixture.nativeElement.querySelector('.result')).not.toBeNull();

      chooseFile(fixture, new File(['[]'], 'other.json'));
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.result')).toBeNull();
    });
  });
});
