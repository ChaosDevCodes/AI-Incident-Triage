import { Routes } from '@angular/router';
import { IncidentDetail } from './incident-detail';
import { IncidentForm } from './incident-form';
import { IncidentImport } from './incident-import';
import { IncidentList } from './incident-list';
import { Insights } from './insights';
import { TriageStatsPage } from './triage-stats';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'incidents' },
  { path: 'incidents', component: IncidentList },
  { path: 'incidents/new', component: IncidentForm }, // must come before :id, or "new" would be read as an id
  { path: 'incidents/import', component: IncidentImport }, // also before :id
  { path: 'insights', component: Insights },
  { path: 'accuracy', component: TriageStatsPage },
  { path: 'incidents/:id', component: IncidentDetail },
  { path: '**', redirectTo: 'incidents' },
];
