import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { describeError } from './api-error';
import { IncidentApi } from './incident-api';
import { ImportResult } from './models';

/** Same as the backend's upload limit (spring.servlet.multipart.max-file-size). */
const MAX_FILE_BYTES = 1_048_576;

@Component({
  selector: 'app-incident-import',
  imports: [RouterLink],
  template: `
    <h1>Import incidents</h1>

    <section class="import-note card">
      <p>
        Upload a <strong>.csv</strong> or <strong>.json</strong> file of past incidents. The only required column is
        <code>title</code>. Optional: <code>logText</code>, <code>stackTrace</code>, <code>rootCause</code>,
        <code>fix</code>, and <code>service</code> and <code>severity</code> (LOW, MEDIUM, HIGH or CRITICAL). If your
        logs do not say which service or how severe, leave those out and set them on each incident after the import.
        Give <code>rootCause</code> and <code>fix</code> together to import an incident that is already resolved: that
        is what triage learns from.
      </p>
      <p>
        Limits: a file up to 1 MB with at most 1,000 rows, and each log or stack trace up to 50,000 characters. Paste
        only the lines that matter: rows with longer text are skipped, not cut.
      </p>
      <p>
        Start with <em>Check file</em>. It validates everything and saves nothing. Importing the same file twice does
        not create duplicates.
      </p>
    </section>

    <div class="picker">
      <label>File
        <input type="file" accept=".csv,.json" (change)="onFileChosen($event)" />
      </label>
      @if (file(); as chosen) {
        <p class="file-name">{{ chosen.name }} ({{ fileSize() }})</p>
      }
    </div>

    @if (fileError(); as message) {
      <p class="error" role="alert">{{ message }}</p>
    }

    <div class="actions">
      <button type="button" class="check secondary" (click)="run(true)" [disabled]="!canRun()">Check file (dry run)</button>
      <button type="button" class="import" (click)="run(false)" [disabled]="!canRun()">Import</button>
    </div>

    @if (running() === 'check') {
      <p class="loading">Checking the file…</p>
    } @else if (running() === 'import') {
      <p class="loading">Importing… every incident is embedded, so a large file takes a while.</p>
    }

    @if (error(); as message) {
      <p class="error" role="alert">{{ message }}</p>
    }

    @if (result(); as r) {
      <section class="result card">
        <h2>{{ r.dryRun ? 'Check result' : 'Import result' }}</h2>
        @if (r.dryRun) {
          <p class="insufficient" role="status">Nothing was saved. This only checked the file.</p>
        }
        <ul class="counts">
          <li class="rows">Rows in the file: <strong>{{ r.totalRows }}</strong></li>
          <li class="imported">{{ r.dryRun ? 'Would import' : 'Imported' }}: <strong>{{ r.imported }}</strong></li>
          <li class="resolved">Of those, already resolved: <strong>{{ r.resolved }}</strong></li>
          <li class="duplicates">Already present or repeated (skipped): <strong>{{ r.duplicates }}</strong></li>
          <li class="skipped">Invalid rows (skipped): <strong>{{ r.skipped }}</strong></li>
        </ul>

        @if (r.notIndexed > 0) {
          <p class="error not-indexed" role="alert">
            {{ r.notIndexed }} incident(s) were saved but could not be embedded, so similarity search cannot find them
            yet. Once Ollama is running, call POST /api/admin/reindex.
          </p>
        }

        @if (r.errors.length > 0) {
          <h3>Problems</h3>
          <table class="errors">
            <thead><tr><th>Row</th><th>Problem</th></tr></thead>
            <tbody>
              @for (e of r.errors; track e.row + e.message) {
                <tr><td>{{ e.row }}</td><td>{{ e.message }}</td></tr>
              }
            </tbody>
          </table>
          @if (r.skipped > r.errors.length) {
            <p class="muted">Showing the first {{ r.errors.length }} of {{ r.skipped }} problems.</p>
          }
          <p class="hint">Row 1 is the first line after the header.</p>
        }

        @if (!r.dryRun && r.imported > 0) {
          <p><a class="view-incidents" routerLink="/incidents">View incidents →</a></p>
        }
      </section>
    }
  `,
})
export class IncidentImport {
  private readonly api = inject(IncidentApi);

  protected readonly file = signal<File | null>(null);
  protected readonly fileError = signal<string | null>(null);
  protected readonly running = signal<'check' | 'import' | null>(null);
  protected readonly result = signal<ImportResult | null>(null);
  protected readonly error = signal<string | null>(null);

  protected readonly canRun = computed(() => this.file() !== null && this.running() === null);
  protected readonly fileSize = computed(() => {
    const bytes = this.file()?.size ?? 0;
    return bytes < 1024 ? `${bytes} bytes` : `${Math.ceil(bytes / 1024).toLocaleString('en-US')} KB`;
  });

  protected onFileChosen(event: Event): void {
    const chosen = (event.target as HTMLInputElement).files?.[0] ?? null;
    this.result.set(null);
    this.error.set(null);
    this.fileError.set(null);
    this.file.set(null);
    if (!chosen) return;

    // Check what we can in the browser, so an obviously wrong file is not uploaded just to be refused.
    const name = chosen.name.toLowerCase();
    if (!name.endsWith('.csv') && !name.endsWith('.json')) {
      this.fileError.set('Choose a .csv or .json file.');
    } else if (chosen.size > MAX_FILE_BYTES) {
      this.fileError.set('This file is larger than 1 MB. Split it into smaller files.');
    } else {
      this.file.set(chosen);
    }
  }

  protected run(dryRun: boolean): void {
    const chosen = this.file();
    if (!chosen || this.running() !== null) return; // also blocks a double click while a request is running
    this.running.set(dryRun ? 'check' : 'import');
    this.result.set(null);
    this.error.set(null);
    this.api.importFile(chosen, dryRun).subscribe({
      next: (report) => {
        this.result.set(report);
        this.running.set(null);
      },
      error: (err) => {
        let message = describeError(err);
        if (err instanceof HttpErrorResponse && err.status === 503) {
          // A real import needs the embedding model; checking a file does not.
          message += " Start Ollama and try again, or use 'Check file', which needs no model.";
        }
        this.error.set(message);
        this.running.set(null);
      },
    });
  }
}
