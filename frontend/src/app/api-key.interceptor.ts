import { HttpInterceptorFn } from '@angular/common/http';

export const API_KEY_STORAGE = 'triageApiKey';

/**
 * Adds the X-API-Key header when the backend is protected. The key is read from localStorage
 * (set it once in the browser console: localStorage.setItem('triageApiKey', '...')). No key, no header.
 */
export const apiKeyInterceptor: HttpInterceptorFn = (req, next) => {
  const key = typeof localStorage === 'undefined' ? null : localStorage.getItem(API_KEY_STORAGE);
  return key ? next(req.clone({ setHeaders: { 'X-API-Key': key } })) : next(req);
};
