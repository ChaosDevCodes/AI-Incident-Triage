import { ComponentFixture } from '@angular/core/testing';
import { Incident, SimilarIncident, TriageResult } from './models';

/** Small helpers shared by the component specs. */

export function incident(over: Partial<Incident> = {}): Incident {
  return {
    id: 'inc-1',
    service: 'orders-api',
    severity: 'HIGH',
    title: 'Checkout failing: connection pool exhausted',
    logText: 'ERROR HikariPool-1 - Connection is not available',
    stackTrace: null,
    normalizedText: 'normalized',
    status: 'OPEN',
    createdAt: '2026-12-09T20:00:00Z',
    rootCause: null,
    fix: null,
    resolvedAt: null,
    ...over,
  };
}

export function similar(over: Partial<SimilarIncident> = {}): SimilarIncident {
  return {
    incidentId: 'inc-2',
    service: 'inventory-service',
    severity: 'MEDIUM',
    title: 'Stock lookups timing out waiting for a database connection',
    status: 'RESOLVED',
    score: 0.9096,
    ...over,
  };
}

export function triageResult(over: Partial<TriageResult> = {}): TriageResult {
  return {
    likelyRootCause: 'A slow query held every connection in the pool.',
    suggestedFixes: ['Add a statement timeout', 'Move reports to a read replica'],
    confidence: 'MEDIUM',
    references: [
      { incidentId: 'inc-2', snippet: 'Stock lookups timing out' },
      { runbookId: 'rb-1', snippet: 'Symptoms: requests fail with Connection is not available' },
    ],
    ...over,
  };
}

/** Types into an input/textarea (or picks a select option) and fires the event Angular listens for. */
export function setValue(fixture: ComponentFixture<unknown>, selector: string, value: string): void {
  const el = fixture.nativeElement.querySelector(selector) as HTMLInputElement | HTMLSelectElement;
  if (!el) throw new Error(`No element matches ${selector}`);
  el.value = value;
  el.dispatchEvent(new Event(el instanceof HTMLSelectElement ? 'change' : 'input'));
}

export function text(fixture: ComponentFixture<unknown>, selector: string): string {
  return (fixture.nativeElement.querySelector(selector) as HTMLElement | null)?.textContent?.trim() ?? '';
}

export function all(fixture: ComponentFixture<unknown>, selector: string): HTMLElement[] {
  return Array.from(fixture.nativeElement.querySelectorAll(selector));
}
