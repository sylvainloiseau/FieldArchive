import { Injectable } from '@angular/core';
import { MatDialog, MatDialogRef } from '@angular/material/dialog';
import { Observable, map } from 'rxjs';
import {
  EntityEditorDialogComponent,
  EntityEditorDialogData
} from '../components/entity-editor-dialog/entity-editor-dialog.component';
import { OntologyHttpService } from './ontology-http.service';
import { OntologyCatalog } from '../models/ontology-catalog.model';

/**
 * Opens the entity editor dialog. Shared by the entities page, the question dialog and the
 * SPARQL page, so the size and data options live in one place.
 */
@Injectable({
  providedIn: 'root'
})
export class EntityEditorDialogService {

  constructor(private matDialog: MatDialog, private ontologyHttpService: OntologyHttpService) {}

  /** Opens the entity editor on initialEntityIri. */
  openEntityEditor(ontologyCatalog: OntologyCatalog, initialEntityIri: string): MatDialogRef<EntityEditorDialogComponent> {
    const entityEditorDialogData: EntityEditorDialogData = {
      ontologyCatalog: ontologyCatalog,
      initialEntityIri: initialEntityIri
    };
    return this.matDialog.open(EntityEditorDialogComponent, {
      width: '95vw',
      maxWidth: '100vw',
      maxHeight: '80vh',
      height: '80vh',
      data: entityEditorDialogData
    });
  }

  /** Loads the ontology catalog first, for callers that don't have it (outside the entities page). */
  loadOntologyCatalogThenOpenEntityEditor(initialEntityIri: string): Observable<MatDialogRef<EntityEditorDialogComponent>> {
    return this.ontologyHttpService.getOntologyCatalog()
      .pipe(map(ontologyCatalog => this.openEntityEditor(ontologyCatalog, initialEntityIri)));
  }
}
