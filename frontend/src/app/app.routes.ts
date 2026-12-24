import { Routes } from '@angular/router';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
  { path: 'dashboard', title: 'Dashboard', loadComponent: () => import('./features/dashboard/dashboard.component').then(m => m.DashboardComponent) },
  { path: 'personen', title: 'Personen', loadComponent: () => import('./features/persons/person-list.component').then(m => m.PersonListComponent) },
  { path: 'personen/:id', data: { onTreeChange: '/personen' }, title: 'Person',
    loadComponent: () => import('./features/persons/person-detail.component').then(m => m.PersonDetailComponent) },
  { path: 'stammbaum', data: { onTreeChange: '/stammbaum' }, title: 'Stammbaum', loadComponent: () => import('./features/tree/tree-view.component').then(m => m.TreeViewComponent) },
  { path: 'stammbaum/:id', data: { onTreeChange: '/stammbaum' }, title: 'Stammbaum', loadComponent: () => import('./features/tree/tree-view.component').then(m => m.TreeViewComponent) },
  { path: 'karte', data: { onTreeChange: '/karte' }, title: 'Familienlandkarte', loadComponent: () => import('./features/map/family-map.component').then(m => m.FamilyMapComponent) },
  { path: 'herkunft', data: { onTreeChange: '/herkunft' }, title: 'Herkunft der Familienzweige', loadComponent: () => import('./features/map/branch-map.component').then(m => m.BranchMapComponent) },
  { path: 'orte', title: 'Orte', loadComponent: () => import('./features/places/place-list.component').then(m => m.PlaceListComponent) },
  { path: 'verwandtschaft', data: { onTreeChange: '/verwandtschaft' }, title: 'Verwandtschaft', loadComponent: () => import('./features/kinship/relationship.component').then(m => m.RelationshipComponent) },
  { path: 'nachnamen', title: 'Nachnamen', loadComponent: () => import('./features/names/surnames.component').then(m => m.SurnamesComponent) },
  { path: 'orte/zuordnen', title: 'Orte zuordnen', loadComponent: () => import('./features/places/place-review.component').then(m => m.PlaceReviewComponent) },
  { path: 'orte/:id', data: { onTreeChange: '/orte' }, title: 'Ort',
    loadComponent: () => import('./features/places/place-detail.component').then(m => m.PlaceDetailComponent) },
  { path: 'quellen', title: 'Quellen', loadComponent: () => import('./features/sources/source-list.component').then(m => m.SourceListComponent) },
  { path: 'einstellungen', title: 'Einstellungen', loadComponent: () => import('./features/settings/settings.component').then(m => m.SettingsComponent) },
  { path: 'einladung', title: 'Einladung', loadComponent: () => import('./features/auth/invitation.component').then(m => m.InvitationComponent) },
  { path: 'verbinden', title: 'Family Historian verbinden', loadComponent: () => import('./features/auth/connect.component').then(m => m.ConnectComponent) },
  { path: '**', redirectTo: 'dashboard' },
];
