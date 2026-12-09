import { Component, Input, Output, EventEmitter } from '@angular/core';
import { CommonModule } from '@angular/common';
import { TypeSelectorDialogComponent, TypeSelectorDialogData } from '../type-selector-dialog/type-selector-dialog.component';
import { MatDialogModule, MatDialog } from '@angular/material/dialog';
import { EntitySummary } from '../../models/entity-summary.model';

/** The list of the entity summaries of the type chosen in the TypeNavigator (part of the Entities page). */
@Component({
  selector: 'app-entity-list',
  imports: [
    CommonModule,
    MatDialogModule
  ],
  standalone : true,
  templateUrl: './entity-list.component.html',
  styleUrl: './entity-list.component.scss'
})
export class EntityListComponent {

  @Input() entitySummaries: EntitySummary[] = [];
  @Input() ontologyCatalog: any;
  @Input() typeIriSelectedInNavigator: string | null = '';
  @Input() areEntitySummariesLoading: boolean = false;

  @Output() entityOpenRequested = new EventEmitter<EntitySummary>();
  @Output() entityCreated = new EventEmitter<any>();


  entitySearchText: string = '';

  // Sorting
  entitySortColumn: 'titre' | 'date' | 'source' | null = null;
  isEntitySortAscending: boolean = true;

  constructor(private matDialog: MatDialog) {}

  openTypeSelectorDialogToCreateEntityOfSelectedType() {
    if (!this.typeIriSelectedInNavigator) return;

    console.log("this.typeIriSelectedInNavigator : ", this.typeIriSelectedInNavigator);

    const typeSelectorDialogData: TypeSelectorDialogData = {
      preselectedTypeIriOfNewEntity: this.typeIriSelectedInNavigator,
      ontologyCatalog: this.ontologyCatalog
    };
    const typeSelectorDialogRef = this.matDialog.open(TypeSelectorDialogComponent, {
      width: '600px',
      data: typeSelectorDialogData
    });

    typeSelectorDialogRef.afterClosed().subscribe(createdEntity => {
      if (createdEntity) {
        this.entityCreated.emit(createdEntity);
      }
    });
  }

  openTypeSelectorDialogToCreateEntity() {
    const typeSelectorDialogData: TypeSelectorDialogData = {
      ontologyCatalog: this.ontologyCatalog
    };
    const typeSelectorDialogRef = this.matDialog.open(TypeSelectorDialogComponent, {
      width: '600px',
      data: typeSelectorDialogData
    });

    typeSelectorDialogRef.afterClosed().subscribe(createdEntity => {
      if (createdEntity) {
        this.entityCreated.emit(createdEntity);
      }
    });
  }

  /** Hides the type badge (the list itself keeps the entities of that type). */
  clearTypeShownInList() {
    this.typeIriSelectedInNavigator = null;
    this.applyEntitySearchAndSort();
  }

  /** Meant to clear the type and the search text; does nothing today. */
  clearTypeAndSearchFilters() {
  }

  // TrackBy function for performance (entity summaries have no `id`)
  trackEntitySummary(index: number, entitySummary: EntitySummary): string {
    return (entitySummary as any).id;
  }

  requestOpeningEntity(entitySummary: EntitySummary) {
    this.entityOpenRequested.emit(entitySummary);
  }

  onEntitySearchTextChanged() {
    this.applyEntitySearchAndSort();
  }

  clearEntitySearchText() {
    this.entitySearchText = '';
    this.applyEntitySearchAndSort();
  }

  /** Meant to filter the list by the search text and sort it; does nothing today. */
  applyEntitySearchAndSort() {

  }

  sortEntitySummariesBy(column: 'titre' | 'date' | 'source') {
    if (this.entitySortColumn === column) {
      this.isEntitySortAscending = !this.isEntitySortAscending;
    } else {
      this.entitySortColumn = column;
      this.isEntitySortAscending = true;
    }
    this.applyEntitySearchAndSort();
  }

  toggleEntitySortOrder() {
    this.isEntitySortAscending = !this.isEntitySortAscending;
    if (this.entitySortColumn) {
      this.applyEntitySearchAndSort();
    }
  }

  localNameOfIri(iri : any ) : string {
    if (iri === null ) return "" ;
    if (iri.includes('#')) return iri.substring(iri.lastIndexOf('#') + 1)
    else if (iri.includes('/')) return iri.substring(iri.lastIndexOf('/') + 1);
    else return iri;
  }
}
