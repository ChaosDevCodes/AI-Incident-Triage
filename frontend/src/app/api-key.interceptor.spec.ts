import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { API_KEY_STORAGE, apiKeyInterceptor } from './api-key.interceptor';

describe('apiKeyInterceptor', () => {
  let http: HttpClient;
  let ctrl: HttpTestingController;

  beforeEach(() => {
    localStorage.removeItem(API_KEY_STORAGE);
    TestBed.configureTestingModule({
      providers: [provideHttpClient(withInterceptors([apiKeyInterceptor])), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpClient);
    ctrl = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    localStorage.removeItem(API_KEY_STORAGE);
    ctrl.verify();
  });

  it('sends no header when no key is stored', () => {
    http.get('/api/x').subscribe();
    expect(ctrl.expectOne('/api/x').request.headers.has('X-API-Key')).toBeFalse();
  });

  it('sends the stored key', () => {
    localStorage.setItem(API_KEY_STORAGE, 'secret');
    http.get('/api/x').subscribe();
    expect(ctrl.expectOne('/api/x').request.headers.get('X-API-Key')).toBe('secret');
  });
});
