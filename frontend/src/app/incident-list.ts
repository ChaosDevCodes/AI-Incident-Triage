import { DatePipe } from '@angular/common';
import { Component, OnDestroy, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { describeError } from './api-error';
import { IncidentApi } from './incident-api';
import { Incident, IncidentFilters, IncidentStatus, SEVERITIES, STATUSES, Severity } from './models';

@Component({
  selector: 'app-incident-list',
  imports: [RouterLink, DatePipe],
  template: `
    <h1>Incidents</h1>

    <form class="filters" (submit)="applyService($event, svc.value)">
      <label>Service
        <input id="filter-service" #svc type="text" placeholder="e.g. orders-api" />
      </label>
      <label>Severity
        <select id="filter-severity" #sev (change)="setSeverity(sev.value)">
          <option value="">All</option>
          @for (s of severities; track s) {
            <option [value]="s">{{ s }}</option>
          }
        </select>
      </label>
      <label>Status
        <select id="filter-status" #sta (change)="setStatus(sta.value)">
          <option value="">All</option>
          @for (s of statuses; track s) {
            <option [value]="s">{{ s }}</option>
          }
        </select>
      </label>
      <button type="submit">Apply</button>
    </form>

    @if (loading()) {
      <p class="loading">Loading incidents…</p>
    } @else if (error(); as message) {
      <p class="error" role="alert">{{ message }}</p>
    } @else if (incidents().length === 0) {
      <p class="empty">No incidents match these filters. Submit one, or load the demo data with POST /api/admin/seed.</p>
    } @else {
      <table class="incidents">
        <thead>
          <tr><th>Title</th><th>Service</th><th>Severity</th><th>Status</th><th>Created</th></tr>
        </thead>
        <tbody>
          @for (i of incidents(); track i.id) {
            <tr>
              <td><a [routerLink]="['/incidents', i.id]">{{ i.title }}</a></td>
              <td>{{ i.service ?? 'not set' }}</td>
              <td>
                @if (i.severity) {
                  <span [class]="'badge sev-' + i.severity">{{ i.severity }}</span>
                } @else {
                  <span class="muted">not set</span>
                }
              </td>
              <td><span [class]="'badge st-' + i.status">{{ i.status }}</span></td>
              <td>{{ i.createdAt | date: 'medium' }}</td>
            </tr>
          }
        </tbody>
      </table>
    }
  `,
})
export class IncidentList implements OnDestroy {
  private readonly api = inject(IncidentApi);
  private request?: Subscription;
  private filters: IncidentFilters = {};

  protected readonly severities = SEVERITIES;
  protected readonly statuses = STATUSES;
  protected readonly incidents = signal<Incident[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.load();
  }

  ngOnDestroy(): void {
    this.request?.unsubscribe();
  }

  protected applyService(event: Event, service: string): void {
    event.preventDefault(); // a native form submit would reload the whole page
    this.filters = { ...this.filters, service };
    this.load();
  }

  protected setSeverity(value: string): void {
    this.filters = { ...this.filters, severity: value as Severity | '' };
    this.load();
  }

  protected setStatus(value: string): void {
    this.filters = { ...this.filters, status: value as IncidentStatus | '' };
    this.load();
  }

  private load(): void {
    // Cancel the previous request: if the user changes a filter quickly, an old slow answer must not overwrite a new one.
    this.request?.unsubscribe();
    this.loading.set(true);
    this.error.set(null);
    this.request = this.api.list(this.filters).subscribe({
      next: (list) => {
        this.incidents.set(list);
        this.loading.set(false);
      },
      error: (err) => {
        this.error.set(describeError(err));
        this.loading.set(false);
      },
    });
  }
}
