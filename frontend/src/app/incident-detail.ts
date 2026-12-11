import { DatePipe, DecimalPipe } from '@angular/common';
import { toSignal } from '@angular/core/rxjs-interop';
import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { describeError } from './api-error';
import { IncidentApi } from './incident-api';
import { ClassifyIncidentRequest, INSUFFICIENT_DATA, Incident, LogHints, SEVERITIES, Severity, SimilarIncident, TriageResult, TriageVerdict } from './models';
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
        @if (inc.service) {
          <span class="badge">{{ inc.service }}</span>
        } @else {
          <span class="badge unset">service not set</span>
        }
        @if (inc.severity) {
          <span [class]="'badge sev-' + inc.severity">{{ inc.severity }}</span>
        } @else {
          <span class="badge unset">severity not set</span>
        }
        <span [class]="'badge st-' + inc.status">{{ inc.status }}</span>
        <span class="muted">opened {{ inc.createdAt | date: 'medium' }}</span>
      </p>
      @if (!inc.service || !inc.severity) {
        <form class="classify-form card" [formGroup]="classifyForm" (ngSubmit)="classify()">
          <p class="hint">
            This incident has no {{ !inc.service && !inc.severity ? 'service or severity' : !inc.service ? 'service' : 'severity' }}
            yet (for example because it was imported from logs). Set what you know:
          </p>
          @if (hints(); as h) {
            @if ((!inc.service && h.service) || (!inc.severity && h.severity)) {
              <div class="suggestions">
                <p class="hint">Detected in the logs. Nothing is saved until you press Save:</p>
                <ul>
                  @if (!inc.service && h.service; as s) {
                    <li>
                      Service <strong>{{ s.value }}</strong> <span class="muted">(from {{ s.basis }})</span>
                      <button type="button" class="use-service secondary" (click)="useService(s.value)">Use</button>
                    </li>
                  }
                  @if (!inc.severity && h.severity; as s) {
                    <li>
                      Severity <strong>{{ s.value }}</strong> <span class="muted">({{ s.basis }})</span>
                      <button type="button" class="use-severity secondary" (click)="useSeverity(s.value)">Use</button>
                    </li>
                  }
                </ul>
              </div>
            }
          }
          <label>Service
            <input id="classify-service" type="text" formControlName="service" placeholder="e.g. orders-api" />
          </label>
          <label>Severity
            <select id="classify-severity" formControlName="severity">
              <option value="">(not set)</option>
              @for (s of severities; track s) {
                <option [value]="s">{{ s }}</option>
              }
            </select>
          </label>
          @if (classifyError(); as message) {
            <p class="error" role="alert">{{ message }}</p>
          }
          <button type="submit" [disabled]="!canClassify() || classifying()">
            {{ classifying() ? 'Saving…' : 'Save' }}
          </button>
        </form>
      }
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
                    <td>{{ s.service ?? 'not set' }}</td>
                    <td>
                      @if (s.severity) {
                        <span [class]="'badge sev-' + s.severity">{{ s.severity }}</span>
                      } @else {
                        <span class="muted">not set</span>
                      }
                    </td>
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
        <button type="button" class="run-live" (click)="runLive()" [disabled]="triaging()">Run live</button>
        @if (liveStatus(); as step) {
          <p class="live-status" role="status">{{ step }}…</p>
        }
        @if (liveText(); as raw) {
          <pre class="live-text">{{ raw }}</pre>
        }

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
            <div class="feedback">
              @if (feedbackSent(); as sent) {
                <p class="feedback-thanks" role="status">Thanks, recorded as {{ sent.toLowerCase() }}.</p>
              } @else {
                <span>Was this answer right?</span>
                <button type="button" class="fb-correct" (click)="sendFeedback('CORRECT')" [disabled]="feedbackSending()">Yes</button>
                <button type="button" class="fb-partial" (click)="sendFeedback('PARTIAL')" [disabled]="feedbackSending()">Partly</button>
                <button type="button" class="fb-incorrect" (click)="sendFeedback('INCORRECT')" [disabled]="feedbackSending()">No</button>
              }
              @if (feedbackError(); as message) {
                <p class="error" role="alert">{{ message }}</p>
              }
            </div>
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
  protected readonly liveStatus = signal<string | null>(null);
  protected readonly liveText = signal('');
  protected readonly feedbackSent = signal<TriageVerdict | null>(null);
  protected readonly feedbackSending = signal(false);
  protected readonly feedbackError = signal<string | null>(null);

  protected readonly severities = SEVERITIES;
  protected readonly hints = signal<LogHints | null>(null);
  protected readonly classifying = signal(false);
  protected readonly classifyError = signal<string | null>(null);
  // Limit mirrors ClassifyIncidentRequest.java; both fields are optional, but one must be given.
  protected readonly classifyForm = inject(FormBuilder).nonNullable.group({
    service: ['', Validators.maxLength(100)],
    severity: ['' as Severity | ''],
  });
  private readonly classifyValue = toSignal(this.classifyForm.valueChanges, { initialValue: this.classifyForm.getRawValue() });
  protected readonly canClassify = computed(() => {
    const v = this.classifyValue();
    return this.classifyForm.valid && (!!v.service?.trim() || !!v.severity);
  });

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
    this.resetFeedback();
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

  /** Same triage, shown as it is produced: steps, then the model's reply piece by piece, then the validated answer. */
  protected runLive(): void {
    if (this.triaging()) return;
    this.triage.set(null);
    this.triageError.set(null);
    this.resetFeedback();
    this.liveText.set('');
    this.liveStatus.set('starting');
    this.triaging.set(true);
    this.triageRequest = this.api.triageStream(this.id()).subscribe({
      next: (e) => {
        if (e.event === 'status') this.liveStatus.set(e.data.step);
        else if (e.event === 'token') this.liveText.update((t) => t + e.data.text);
        else if (e.event === 'result') this.triage.set(e.data);
        else this.triageError.set(e.data.message);
      },
      error: (err) => this.finishLive(describeError(err)),
      complete: () => this.finishLive(null),
    });
  }

  private finishLive(error: string | null): void {
    if (error) this.triageError.set(error);
    this.liveStatus.set(null);
    this.liveText.set('');
    this.triaging.set(false);
  }

  protected sendFeedback(verdict: TriageVerdict): void {
    if (this.feedbackSending()) return;
    this.feedbackSending.set(true);
    this.feedbackError.set(null);
    this.api.triageFeedback(this.id(), { verdict }).subscribe({
      next: () => {
        this.feedbackSent.set(verdict);
        this.feedbackSending.set(false);
      },
      error: (err) => {
        this.feedbackError.set(describeError(err));
        this.feedbackSending.set(false);
      },
    });
  }

  private resetFeedback(): void {
    this.feedbackSent.set(null);
    this.feedbackSending.set(false);
    this.feedbackError.set(null);
  }

  /** Copies a detected value into the form. The user still has to press Save. */
  protected useService(value: string): void {
    this.classifyForm.controls.service.setValue(value);
  }

  protected useSeverity(value: string): void {
    this.classifyForm.controls.severity.setValue(value as Severity);
  }

  protected classify(): void {
    if (!this.canClassify() || this.classifying()) return;
    const { service, severity } = this.classifyForm.getRawValue();
    const request: ClassifyIncidentRequest = {};
    if (service.trim()) request.service = service.trim();
    if (severity) request.severity = severity;
    this.classifying.set(true);
    this.classifyError.set(null);
    this.api.classify(this.id(), request).subscribe({
      next: (updated) => {
        this.incident.set(updated);
        this.classifyForm.reset();
        this.classifying.set(false);
      },
      error: (err) => {
        this.classifyError.set(describeError(err));
        this.classifying.set(false);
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

  /** Best effort: a failed suggestions request must not get in the way, the user can still type the values. */
  private loadSuggestions(id: string): void {
    this.requests.add(
      this.api.suggestions(id).subscribe({
        next: (found) => this.hints.set(found),
        error: () => this.hints.set(null),
      }),
    );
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
    this.liveStatus.set(null);
    this.liveText.set('');
    this.resetFeedback();
    this.resolveError.set(null);
    this.resolutionForm.reset();
    this.classifyForm.reset();
    this.classifyError.set(null);
    this.hints.set(null);

    // The two calls are independent: a failed similarity search (e.g. Ollama down) must not hide the incident itself.
    this.requests.add(
      this.api.get(id).subscribe({
        next: (incident) => {
          this.incident.set(incident);
          this.incidentLoading.set(false);
          if (!incident.service || !incident.severity) this.loadSuggestions(id);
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
