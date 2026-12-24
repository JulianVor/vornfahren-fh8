import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { MatPaginatorIntl } from '@angular/material/paginator';
import { errorInterceptor } from './core/error.interceptor';
import { routes } from './app.routes';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes, withComponentInputBinding()),
    provideHttpClient(withInterceptors([errorInterceptor])),
    { provide: MatPaginatorIntl, useFactory: () => {
      const labels = new MatPaginatorIntl();
      const number = new Intl.NumberFormat('de-DE');
      labels.itemsPerPageLabel = 'Einträge pro Seite';
      labels.firstPageLabel = 'Erste Seite';
      labels.previousPageLabel = 'Vorherige Seite';
      labels.nextPageLabel = 'Nächste Seite';
      labels.lastPageLabel = 'Letzte Seite';
      labels.getRangeLabel = (page, size, total) => {
        if (!total || !size) { return '0 von ' + number.format(total); }
        const start = page * size;
        return number.format(start + 1) + '–' + number.format(Math.min(start + size, total)) + ' von ' + number.format(total);
      };
      return labels;
    } },
  ],
};
