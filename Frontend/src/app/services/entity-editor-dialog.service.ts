import { Injectable } from '@angular/core';
import { MatDialog, MatDialogRef } from '@angular/material/dialog';
import { Observable, map } from 'rxjs';
import {
  EntityEditorDialogComponent,
  EntityEditorDialogData
} from '../components/entity-editor-dialog/entity-editor-dialog.component';
import { GestionRessourcesService } from './gestion-ressources.service';

/**
 * Opens the entity editor dialog. Shared by the entities page, the question dialog and the
 * SPARQL page, so the size and data options live in one place.
 */
@Injectable({
  providedIn: 'root'
})
export class EntityEditorDialogService {

  constructor(private dialog: MatDialog, private gestionRessourcesService: GestionRessourcesService) {}

  open(ontologyCatalog: any, entityIri: string): MatDialogRef<EntityEditorDialogComponent> {
    const dialogData: EntityEditorDialogData = {
      ontologyCatalog: ontologyCatalog,
      initialEntityIri: entityIri
    };
    return this.dialog.open(EntityEditorDialogComponent, {
      width: '95vw',
      maxWidth: '100vw',
      maxHeight: '80vh',
      height: '80vh',
      data: dialogData
    });
  }

  /** Loads the ontology catalog first, for callers that don't have it (outside the entities page). */
  openLoadingOntologyCatalog(entityIri: string): Observable<MatDialogRef<EntityEditorDialogComponent>> {
    return this.gestionRessourcesService.getTypes()
      .pipe(map(ontologyCatalog => this.open(ontologyCatalog, entityIri)));
  }
}
