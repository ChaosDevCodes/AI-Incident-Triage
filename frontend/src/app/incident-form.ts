import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { describeError } from './api-error';
import { IncidentApi } from './incident-api';
import { CreateIncidentRequest, SEVERITIES, Severity } from './models';
import { notBlank } from './validators';

/** Same as the backend limit for logText and stackTrace (IncidentLimits.java). */
const TEXT_MAX = 50_000;

@Component({
  selector: 'app-incident-form',
  imports: [ReactiveFormsModule],
  template: `
    <h1>Submit an incident</h1>
    <form class="incident-form" [formGroup]="form" (ngSubmit)="submit()">
      <label>Service *
        <input id="service" type="text" formControlName="service" placeholder="e.g. orders-api" />
      </label>
      <label>Severity *
        <select id="severity" formControlName="severity">
          @for (s of severities; track s) {
            <option [value]="s">{{ s }}</option>
          }
        </select>
      </label>
      <label>Title *
        <input id="title" type="text" formControlName="title" placeholder="One line: what is broken?" />
      </label>
      <p class="hint log-note">
        Paste only the lines that matter (the error and a few lines around it). Logs or stack traces longer than
        {{ textLimit }} characters are rejected.
      </p>
      <label>Log text
        <textarea id="logText" formControlName="logText" rows="6" placeholder="Paste the relevant log lines"></textarea>
      </label>
      <label>Stack trace
        <textarea id="stackTrace" formControlName="stackTrace" rows="6" placeholder="Paste the stack trace"></textarea>
      </label>

      @if (form.controls.logText.errors?.['maxlength']) {
        <p class="error too-long" role="alert">
          Log text is too long ({{ form.controls.logText.value.length }} characters, maximum {{ textLimit }}). Paste only the relevant lines.
        </p>
      }
      @if (form.controls.stackTrace.errors?.['maxlength']) {
        <p class="error too-long" role="alert">
          Stack trace is too long ({{ form.controls.stackTrace.value.length }} characters, maximum {{ textLimit }}). Paste only the relevant lines.
        </p>
      }
      @if (error(); as message) {
        <p class="error" role="alert">{{ message }}</p>
      }
      <button type="submit" [disabled]="form.invalid || submitting()">
        {{ submitting() ? 'Submitting…' : 'Submit incident' }}
      </button>
    </form>
  `,
})
export class IncidentForm {
  private readonly api = inject(IncidentApi);
  private readonly router = inject(Router);

  protected readonly severities = SEVERITIES;
  protected readonly textLimit = TEXT_MAX.toLocaleString('en-US'); // "50,000"
  protected readonly submitting = signal(false);
  protected readonly error = signal<string | null>(null);

  // The limits mirror the backend's Bean Validation annotations (CreateIncidentRequest.java).
  protected readonly form = inject(FormBuilder).nonNullable.group({
    service: ['', [Validators.required, notBlank, Validators.maxLength(100)]],
    severity: ['MEDIUM' as Severity, Validators.required],
    title: ['', [Validators.required, notBlank, Validators.maxLength(300)]],
    logText: ['', Validators.maxLength(TEXT_MAX)],
    stackTrace: ['', Validators.maxLength(TEXT_MAX)],
  });

  protected submit(): void {
    if (this.form.invalid || this.submitting()) return; // also blocks a double submit while a request is running
    const v = this.form.getRawValue();
    const body: CreateIncidentRequest = {
      service: v.service.trim(),
      severity: v.severity,
      title: v.title.trim(),
      logText: v.logText.trim() || undefined,
      stackTrace: v.stackTrace.trim() || undefined,
    };
    this.submitting.set(true);
    this.error.set(null);
    this.api.create(body).subscribe({
      next: (created) => this.router.navigate(['/incidents', created.id]),
      error: (err) => {
        this.error.set(describeError(err));
        this.submitting.set(false);
      },
    });
  }
}
