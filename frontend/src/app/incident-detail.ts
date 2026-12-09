import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, effect, inject, input, signal, untracked } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { describeError } from './api-error';
import { IncidentApi } from './incident-api';
import { INSUFFICIENT_DATA, Incident, SimilarIncident, TriageResult } from './models';
import { notBlank } from './validators';

@Component({
  selector: 'app-incident-detail',
  imports: [RouterLink, ReactiveFormsModule, DatePipe, DecimalPipe],
  template: `
    <a routerLink="/incidents" class="back">← All incidents</a>

    @if (incidentLoading()) {
      <p class="loading">Loading incident…</p>
    } @else if (incidentError(); as message) {
      <p class="error incident-error" role="alert">{{ message }}</p>
    } @else if (incident(); as inc) {
      <h1 class="title">{{ inc.title }}</h1>
      <p class="meta">
        <span class="badge">{{ inc.service }}</span>
        <span [class]="'badge sev-' + inc.severity">{{ inc.severity }}</span>
        <span [class]="'badge st-' + inc.status">{{ inc.status }}</span>
        <span class="muted">opened {{ inc.createdAt | date: 'medium' }}</span>
      </p>
      @if (inc.logText) {
        <h2>Log</h2>
        <pre class="log">{{ inc.logText }}</pre>
      }
      @if (inc.stackTrace) {
        <h2>Stack trace</h2>
        <pre class="stack">{{ inc.stackTrace }}</pre>
      }

      <section class="similar card">
        <h2>Similar past incidents</h2>
        @if (similarLoading()) {
          <p class="loading">Searching…</p>
        } @else if (similarError(); as message) {
          <p class="error" role="alert">{{ message }}</p>
        } @else if (similarList(); as list) {
          @if (list.length === 0) {
            <p class="empty">No similar past incidents found.</p>
          } @else {
            <table>
              <thead><tr><th>Score</th><th>Title</th><th>Service</th><th>Severity</th><th>Status</th></tr></thead>
              <tbody>
                @for (s of list; track s.incidentId) {
                  <tr>
                    <td class="score">
                      {{ s.score | number: '1.2-2' }}
                      <span class="bar"><span [style.width.%]="s.score * 100"></span></span>
                    </td>
                    <td><a [routerLink]="['/incidents', s.incidentId]">{{ s.title }}</a></td>
                    <td>{{ s.service }}</td>
                    <td><span [class]="'badge sev-' + s.severity">{{ s.severity }}</span></td>
                    <td><span [class]="'badge st-' + s.status">{{ s.status }}</span></td>
                  </tr>
                }
              </tbody>
            </table>
          }
        }
      </section>

      <section class="triage card">
        <h2>Triage</h2>
        <p class="hint">Asks the local model for a likely root cause, grounded in similar resolved incidents and runbooks.</p>
        <button type="button" class="run-triage" (click)="runTriage()" [disabled]="triaging()">
          {{ triage() ? 'Run triage again' : 'Run triage' }}
        </button>

        @if (triaging()) {
          <p class="loading">Running triage… a local model can take several seconds.</p>
        }
        @if (triageError(); as message) {
          <p class="error" role="alert">{{ message }}</p>
        }
        @if (triage(); as t) {
          @if (isInsufficient(t)) {
            <p class="insufficient" role="status">
              Not enough data to suggest a cause. Nothing relevant was found in resolved past incidents or runbooks, so no
              guess was made. Recording the resolution of this incident will help the next one.
            </p>
          } @else {
            <h3>Likely root cause</h3>
            <p class="root-cause">{{ t.likelyRootCause }}</p>
            <h3>Suggested fixes</h3>
            <ol class="fixes">
              @for (fix of t.suggestedFixes; track $index) {
                <li>{{ fix }}</li>
              }
            </ol>
            <p>Confidence: <span [class]="'badge confidence conf-' + t.confidence">{{ t.confidence }}</span></p>
            <h3>References</h3>
            <ul class="references">
              @for (ref of t.references; track $index) {
                <li>
                  @if (ref.incidentId) {
                    <a [routerLink]="['/incidents', ref.incidentId]">Past incident</a>
                  } @else {
                    <span class="tag">Runbook</span>
                  }
                  <span class="snippet">{{ ref.snippet }}</span>
                </li>
              }
            </ul>
          }
        }
      </section>

      <section class="resolution card">
        <h2>Resolution</h2>
        @if (inc.status === 'RESOLVED') {
          <div class="resolution-record">
            <h3>Root cause</h3>
            <p>{{ inc.rootCause }}</p>
            <h3>Fix</h3>
            <p>{{ inc.fix }}</p>
            @if (inc.resolvedAt) {
              <p class="muted">resolved {{ inc.resolvedAt | date: 'medium' }}</p>
            }
          </div>
        } @else {
          <p class="hint">When this is fixed, record what really happened. It becomes knowledge for future triage.</p>
          <form class="resolution-form" [formGroup]="resolutionForm" (ngSubmit)="resolve()">
            <label>Actual root cause *
              <textarea id="rootCause" formControlName="rootCause" rows="3"></textarea>
            </label>
            <label>Fix that worked *
              <textarea id="fix" formControlName="fix" rows="3"></textarea>
            </label>
            @if (resolveError(); as message) {
              <p class="error" role="alert">{{ message }}</p>
            }
            <button type="submit" [disabled]="resolutionForm.invalid || resolving()">
              {{ resolving() ? 'Saving…' : 'Mark as resolved' }}
            </button>
          </form>
        }
      </section>
    }
  `,
})
export class IncidentDetail {
  private readonly api = inject(IncidentApi);

  /** Bound from the route parameter :id (withComponentInputBinding in app.config.ts). */
  readonly id = input.required<string>();

  protected readonly incident = signal<Incident | null>(null);
  protected readonly incidentLoading = signal(true);
  protected readonly incidentError = signal<string | null>(null);

  protected readonly similarList = signal<SimilarIncident[] | null>(null);
  protected readonly similarLoading = signal(true);
  protected readonly similarError = signal<string | null>(null);

  protected readonly triage = signal<TriageResult | null>(null);
  protected readonly triaging = signal(false);
  protected readonly triageError = signal<string | null>(null);

  protected readonly resolving = signal(false);
  protected readonly resolveError = signal<string | null>(null);
  // Limits mirror ResolveIncidentRequest.java.
  protected readonly resolutionForm = inject(FormBuilder).nonNullable.group({
    rootCause: ['', [Validators.required, notBlank, Validators.maxLength(5000)]],
    fix: ['', [Validators.required, notBlank, Validators.maxLength(5000)]],
  });

  private requests = new Subscription();
  private triageRequest?: Subscription;

  constructor() {
    // Runs again whenever the id changes, e.g. when the user follows a link to another incident (same component reused).
    effect(() => {
      const id = this.id();
      untracked(() => this.load(id));
    });
  }

  protected isInsufficient(result: TriageResult): boolean {
    return result.likelyRootCause.trim().toLowerCase() === INSUFFICIENT_DATA;
  }

  protected runTriage(): void {
    if (this.triaging()) return;
    this.triage.set(null);
    this.triageError.set(null);
    this.triaging.set(true);
    this.triageRequest = this.api.triage(this.id()).subscribe({
      next: (result) => {
        this.triage.set(result);
        this.triaging.set(false);
      },
      error: (err) => {
        this.triageError.set(describeError(err));
        this.triaging.set(false);
      },
    });
  }

  protected resolve(): void {
    if (this.resolutionForm.invalid || this.resolving()) return;
    const { rootCause, fix } = this.resolutionForm.getRawValue();
    this.resolving.set(true);
    this.resolveError.set(null);
    this.api.resolve(this.id(), { rootCause: rootCause.trim(), fix: fix.trim() }).subscribe({
      next: (updated) => {
        this.incident.set(updated);
        this.resolving.set(false);
      },
      error: (err) => {
        this.resolveError.set(describeError(err));
        this.resolving.set(false);
      },
    });
  }

  private load(id: string): void {
    // Drop everything from the previously shown incident, including requests still in flight.
    this.requests.unsubscribe();
    this.triageRequest?.unsubscribe();
    this.requests = new Subscription();
    this.incident.set(null);
    this.incidentError.set(null);
    this.incidentLoading.set(true);
    this.similarList.set(null);
    this.similarError.set(null);
    this.similarLoading.set(true);
    this.triage.set(null);
    this.triageError.set(null);
    this.triaging.set(false);
    this.resolveError.set(null);
    this.resolutionForm.reset();

    // The two calls are independent: a failed similarity search (e.g. Ollama down) must not hide the incident itself.
    this.requests.add(
      this.api.get(id).subscribe({
        next: (incident) => {
          this.incident.set(incident);
          this.incidentLoading.set(false);
        },
        error: (err) => {
          this.incidentError.set(describeError(err));
          this.incidentLoading.set(false);
        },
      }),
    );
    this.requests.add(
      this.api.similar(id).subscribe({
        next: (list) => {
          this.similarList.set(list);
          this.similarLoading.set(false);
        },
        error: (err) => {
          this.similarError.set(describeError(err));
          this.similarLoading.set(false);
        },
      }),
    );
  }
}
