import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { Injector, inject } from '@angular/core';
import { MatSnackBar } from '@angular/material/snack-bar';
import { catchError, throwError } from 'rxjs';
import { StateService } from './state.service';

/** Wandelt Fehlerantworten (RFC 9457) in verständliche deutsche Meldungen um. */
export function errorMessage(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    if (e.status === 0) {
      return 'Der Server ist nicht erreichbar. Läuft das Backend?';
    }
    const body = e.error as { detail?: string; fieldErrors?: Record<string, string> } | null;
    if (body?.fieldErrors) {
      return Object.values(body.fieldErrors).join(' ');
    }
    if (body?.detail) {
      return body.detail;
    }
    return `Fehler ${e.status}`;
  }
  return e instanceof Error ? e.message : 'Unbekannter Fehler';
}

export const errorInterceptor: HttpInterceptorFn = (req, next) => {
  const snack = inject(MatSnackBar);
  const injector = inject(Injector);
  return next(req).pipe(
    catchError(err => {
      // Anmeldeformulare zeigen ihre Fehler selbst
      if (req.url.startsWith('/api/auth/')) { return throwError(() => err); }
      if (err instanceof HttpErrorResponse && err.status === 401) {
        injector.get(StateService).signedOut();
        return throwError(() => err);
      }
      // Live-Prüfungen und Ortsvorschläge melden Fehler selbst im Formular, nicht per Hinweisleiste;
      // die Lage für die Karte ist Beiwerk und wird beim Kandidaten selbst vermerkt; die Vorschau der GOV-Übernahme ist nur ein Angebot
      const quiet = req.method === 'GET' && req.url.includes('/api/fh/gov-takeover');
      // die Seite zum Verbinden des Plugins zeigt ihre Fehler selbst
      if (!quiet && !req.url.startsWith('/api/fh/connect') && !req.url.includes('/api/dates/parse') && !req.url.includes('/api/places/search') && !req.url.endsWith('/extent')) {
        snack.open(errorMessage(err), 'OK', { duration: 8000 });
      }
      return throwError(() => err);
    }),
  );
};
