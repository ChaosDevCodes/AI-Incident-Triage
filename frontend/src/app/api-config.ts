import { InjectionToken } from '@angular/core';

/**
 * Base URL of the backend REST API. It is an injection token (not a hard-coded string in the service) so tests and
 * other environments can provide a different value. The backend allows http://localhost:4200 through CORS.
 */
export const API_BASE_URL = new InjectionToken<string>('API_BASE_URL', {
  providedIn: 'root',
  factory: () => 'http://localhost:8080/api',
});
