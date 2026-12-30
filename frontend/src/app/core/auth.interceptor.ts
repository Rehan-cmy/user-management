import { HttpInterceptorFn, HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { KeycloakService } from '../services/keycloak.service';
import { from, of, switchMap, catchError, tap, throwError } from 'rxjs';

const FLAG = 'login-redirected';

function redirectToLoginOnce(kc: KeycloakService): void {
  if (sessionStorage.getItem(FLAG)) {
    return;
  }
  sessionStorage.setItem(FLAG, '1');
  kc.login();
}

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const kc = inject(KeycloakService);
  return from(kc.refreshToken()).pipe(
    catchError(() => of(false)),
    switchMap(() => {
      const token = kc.getToken();
      const authReq = token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req;
      return next(authReq).pipe(
        tap((event) => {
          if (event instanceof HttpResponse) {
            sessionStorage.removeItem(FLAG);
          }
        }),
        catchError((err: unknown) => {
          if (err instanceof HttpErrorResponse && err.status === 401) {
            redirectToLoginOnce(kc);
          }
          return throwError(() => err);
        })
      );
    })
  );
};
