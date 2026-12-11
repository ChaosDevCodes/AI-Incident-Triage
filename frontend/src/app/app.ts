import { Component } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  template: `
    <header>
      <a class="brand" routerLink="/incidents">AI Incident Triage</a>
      <nav>
        <a routerLink="/incidents" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }">Incidents</a>
        <a routerLink="/incidents/new" routerLinkActive="active">New incident</a>
        <a routerLink="/incidents/import" routerLinkActive="active">Import</a>
        <a routerLink="/insights" routerLinkActive="active">Insights</a>
        <a routerLink="/accuracy" routerLinkActive="active">Accuracy</a>
      </nav>
    </header>
    <main>
      <router-outlet />
    </main>
  `,
})
export class App {}
