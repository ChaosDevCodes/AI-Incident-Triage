import { DatePipe, DecimalPipe, PercentPipe } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { describeError } from './api-error';
import { IncidentApi } from './incident-api';
import { IncidentCluster, RunbookDraft, RunbookGap, TrendReport } from './models';

/** Three views over all incidents: outages (clusters), trends, and runbook gaps. Each loads and fails on its own. */
@Component({
  selector: 'app-insights',
  imports: [RouterLink, DatePipe, DecimalPipe, PercentPipe],
  template: `
    <h1>Insights</h1>

    <section class="card clusters">
      <h2>Likely the same outage</h2>
      <p class="hint">Open incidents from the last day that look alike, grouped so one outage reads as one item.</p>
      @if (clusterError(); as message) {
        <p class="error" role="alert">{{ message }}</p>
      } @else if (clusters() === null) {
        <p class="loading">Loading…</p>
      } @else if (clusters()!.length === 0) {
        <p class="empty">No groups of similar open incidents right now.</p>
      } @else {
        @for (c of clusters(); track $index) {
          <div class="cluster">
            <h3>{{ c.size }} incidents @if (c.services.length) { <span class="muted">({{ c.services.join(', ') }})</span> }
              <span class="muted">strongest link {{ c.strongestLink | percent: '1.0-0' }}</span></h3>
            <ul>
              @for (m of c.members; track m.incidentId) {
                <li><a [routerLink]="['/incidents', m.incidentId]">{{ m.title }}</a>
                  <span class="muted">{{ m.createdAt | date: 'short' }}</span></li>
              }
            </ul>
          </div>
        }
      }
    </section>

    <section class="card trends">
      <h2>Trends</h2>
      @if (trendError(); as message) {
        <p class="error" role="alert">{{ message }}</p>
      } @else if (trends(); as t) {
        <p class="trend-summary">
          Last {{ t.days }} days: <strong>{{ t.total }}</strong> incidents, {{ t.open }} open, {{ t.resolved }} resolved.
          @if (t.averageResolutionHours !== null) {
            Average time to resolve: <strong class="mttr">{{ t.averageResolutionHours | number: '1.0-1' }} h</strong>.
          }
        </p>
        @if (t.weekly.length) {
          <h3>By week</h3>
          <table class="weekly">
            <thead><tr><th>Week of</th><th>Created</th><th>Resolved</th><th>Avg hours to resolve</th></tr></thead>
            <tbody>
              @for (w of t.weekly; track w.weekStart) {
                <tr>
                  <td>{{ w.weekStart }}</td><td>{{ w.created }}</td><td>{{ w.resolved }}</td>
                  <td>{{ w.averageResolutionHours === null ? '–' : (w.averageResolutionHours | number: '1.0-1') }}</td>
                </tr>
              }
            </tbody>
          </table>
        }
        @if (t.byService.length) {
          <h3>By service</h3>
          <table class="by-service">
            <tbody>
              @for (s of t.byService; track s.service) {
                <tr><td>{{ s.service }}</td><td>{{ s.incidents }}</td></tr>
              }
            </tbody>
          </table>
        }
        <h3>Problems that keep coming back</h3>
        @if (t.recurringCauses.length === 0) {
          <p class="empty">No root cause has been recorded twice yet.</p>
        } @else {
          <ul class="recurring">
            @for (r of t.recurringCauses; track r.rootCause) {
              <li><strong>{{ r.occurrences }}×</strong> {{ r.rootCause }} <span class="muted">({{ r.services.join(', ') }})</span></li>
            }
          </ul>
        }
      } @else {
        <p class="loading">Loading…</p>
      }
    </section>

    <section class="card gaps">
      <h2>Runbook gaps</h2>
      <p class="hint">Incidents where triage found nothing to go on. A runbook for these would help the next one.</p>
      @if (gapError(); as message) {
        <p class="error" role="alert">{{ message }}</p>
      } @else if (gaps(); as g) {
        @if (g.total === 0) {
          <p class="empty">No uncovered incidents.</p>
        } @else {
          <ul class="gap-list">
            @for (e of g.incidents; track e.incidentId) {
              <li>
                <a [routerLink]="['/incidents', e.incidentId]">{{ e.title }}</a>
                <span class="muted">{{ e.service ?? '(unclassified)' }} · {{ e.status }}</span>
                <button type="button" class="draft" (click)="draft(e.incidentId)" [disabled]="drafting() === e.incidentId">
                  {{ drafting() === e.incidentId ? 'Drafting…' : 'Draft runbook' }}
                </button>
              </li>
            }
          </ul>
        }
      } @else {
        <p class="loading">Loading…</p>
      }
      @if (draftError(); as message) {
        <p class="error draft-error" role="alert">{{ message }}</p>
      }
      @if (draftResult(); as d) {
        <h3>Draft (review before use)</h3>
        <pre class="draft-text">{{ d.markdown }}</pre>
        <p class="hint">Save it as a .md file and upload it with the runbook upload to make it searchable.</p>
      }
    </section>
  `,
})
export class Insights implements OnInit {
  private readonly api = inject(IncidentApi);

  protected readonly clusters = signal<IncidentCluster[] | null>(null);
  protected readonly clusterError = signal<string | null>(null);
  protected readonly trends = signal<TrendReport | null>(null);
  protected readonly trendError = signal<string | null>(null);
  protected readonly gaps = signal<RunbookGap | null>(null);
  protected readonly gapError = signal<string | null>(null);
  protected readonly drafting = signal<string | null>(null);
  protected readonly draftResult = signal<RunbookDraft | null>(null);
  protected readonly draftError = signal<string | null>(null);

  ngOnInit(): void {
    this.api.clusters().subscribe({
      next: (c) => this.clusters.set(c),
      error: (e) => this.clusterError.set(describeError(e)),
    });
    this.api.trends(30).subscribe({
      next: (t) => this.trends.set(t),
      error: (e) => this.trendError.set(describeError(e)),
    });
    this.api.runbookGaps().subscribe({
      next: (g) => this.gaps.set(g),
      error: (e) => this.gapError.set(describeError(e)),
    });
  }

  protected draft(incidentId: string): void {
    if (this.drafting()) return;
    this.drafting.set(incidentId);
    this.draftError.set(null);
    this.draftResult.set(null);
    this.api.runbookDraft(incidentId).subscribe({
      next: (d) => {
        this.draftResult.set(d);
        this.drafting.set(null);
      },
      error: (e) => {
        this.draftError.set(describeError(e));
        this.drafting.set(null);
      },
    });
  }
}
