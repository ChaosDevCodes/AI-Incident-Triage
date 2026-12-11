import { PercentPipe } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { describeError } from './api-error';
import { IncidentApi } from './incident-api';
import { TriageStats } from './models';

/** How often triage was right, from engineers' verdicts and from comparison with real root causes. */
@Component({
  selector: 'app-triage-stats',
  imports: [PercentPipe],
  template: `
    <h1>Triage accuracy</h1>
    <p class="hint">
      Built from the verdicts you give after a triage ("Was this answer right?") and from comparing each suggestion
      with the root cause recorded at resolution.
    </p>
    @if (loading()) {
      <p class="loading">Loading…</p>
    }
    @if (error(); as message) {
      <p class="error" role="alert">{{ message }}</p>
    }
    @if (stats(); as s) {
      @if (s.totalRuns === 0) {
        <p class="empty">No triage has been run yet. Run triage on an incident and rate the answer.</p>
      } @else {
        <section class="card summary">
          <dl>
            <div><dt>Triage runs</dt><dd class="total">{{ s.totalRuns }}</dd></div>
            <div>
              <dt>Accuracy (rated)</dt>
              <dd class="accuracy">{{ s.accuracy === null ? 'not rated yet' : (s.accuracy | percent: '1.0-0') }}</dd>
            </div>
            <div><dt>Rated</dt><dd class="rated">{{ s.rated }} ({{ s.correct }} right, {{ s.partial }} partly, {{ s.incorrect }} wrong)</dd></div>
            <div>
              <dt>"Insufficient data" rate</dt>
              <dd class="insufficient-rate">{{ s.insufficientDataRate === null ? '–' : (s.insufficientDataRate | percent: '1.0-0') }}</dd>
            </div>
            <div>
              <dt>Overlap with real root cause</dt>
              <dd class="overlap">
                {{ s.averageOverlap === null ? 'no resolved incident yet' : (s.averageOverlap | percent: '1.0-0') }}
                @if (s.comparedWithResolution > 0) { <span class="muted">({{ s.comparedWithResolution }} compared)</span> }
              </dd>
            </div>
          </dl>
          <p class="hint">Overlap compares words, not meaning, so read it as a trend, not as proof.</p>
        </section>
        @if (s.byService.length > 0) {
          <section class="card">
            <h2>By service</h2>
            <table class="by-service">
              <thead><tr><th>Service</th><th>Answers</th><th>Rated</th><th>Accuracy</th></tr></thead>
              <tbody>
                @for (row of s.byService; track row.service) {
                  <tr>
                    <td>{{ row.service }}</td>
                    <td>{{ row.runs }}</td>
                    <td>{{ row.rated }}</td>
                    <td>{{ row.accuracy === null ? '–' : (row.accuracy | percent: '1.0-0') }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </section>
        }
      }
    }
  `,
})
export class TriageStatsPage implements OnInit {
  private readonly api = inject(IncidentApi);
  protected readonly stats = signal<TriageStats | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): void {
    this.api.triageStats().subscribe({
      next: (stats) => {
        this.stats.set(stats);
        this.loading.set(false);
      },
      error: (err) => {
        this.error.set(describeError(err));
        this.loading.set(false);
      },
    });
  }
}
