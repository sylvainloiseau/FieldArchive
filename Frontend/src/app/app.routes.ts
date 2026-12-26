import { Route } from '@angular/router';
import { ProjectsPageComponent } from './components/projects-page/projects-page.component';
import { DataSourcesPageComponent } from './components/data-sources-page/data-sources-page.component';
import { EntitiesPageComponent } from './components/entities-page/entities-page.component';
import { SparqlPageComponent } from './components/sparql-page/sparql-page.component';
import { SavedQueriesPageComponent } from './components/saved-queries-page/saved-queries-page.component';
import { DataMatchingPageComponent } from './components/data-matching/data-matching-page.component';
import { MatchingSettingsPageComponent } from './components/matching-settings/matching-settings-page.component';
import type { FilesSettingsPageComponent } from './components/files-settings/files-settings-page.component';

export const appRoutes: Route[] = [
  {
    path: '',
    redirectTo: '/projects',
    pathMatch: 'full'
  },
  {
    path: 'projects',
    component: ProjectsPageComponent,
  },
  {
    path: 'data-sources',
    component: DataSourcesPageComponent,
  },
  {
    path: 'entities',
    component: EntitiesPageComponent,
  },
  {
    path: 'sparql',
    component: SparqlPageComponent,
  },
  {
    path: 'sparql/saved-queries',
    component: SavedQueriesPageComponent,
  },
  {
    path: 'data-matching',
    component: DataMatchingPageComponent,
  },
  {
    path: 'data-matching/settings',
    component: MatchingSettingsPageComponent,
    canDeactivate: [(component: MatchingSettingsPageComponent) => component.canLeave()],
  },
  // loaded when they are opened, which keeps them out of the initial bundle
  {
    path: 'files',
    loadComponent: () => import('./components/files/files-page/files-page.component').then(filesPageModule => filesPageModule.FilesPageComponent),
  },
  {
    path: 'files/settings',
    loadComponent: () => import('./components/files-settings/files-settings-page.component').then(filesSettingsPageModule => filesSettingsPageModule.FilesSettingsPageComponent),
    canDeactivate: [(component: FilesSettingsPageComponent) => component.canLeave()],
  },
];
