import { Component, Input, Output, EventEmitter, OnChanges, SimpleChanges } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { TypeSelectorDialogComponent, TypeSelectorDialogData } from '../type-selector-dialog/type-selector-dialog.component';
import { MatDialogModule, MatDialog } from '@angular/material/dialog';
import { EntitySummary } from '../../models/entity-summary.model';

/** A column of the entity list that can be sorted. */
export type EntitySortColumn = 'label' | 'createdAt' | 'modifiedAt';

/** The list of the entity summaries of the type chosen in the TypeNavigator (part of the Entities page). */
@Component({
  selector: 'app-entity-list',
  imports: [
    CommonModule,
    FormsModule,
    MatDialogModule
  ],
  standalone : true,
  templateUrl: './entity-list.component.html',
})
export class EntityListComponent implements OnChanges {

  @Input() entitySummaries: EntitySummary[] = [];
  @Input() ontologyCatalog: any;
  /** Chosen in the TypeNavigator; null for the untyped entities. Never written here. */
  @Input() typeIriSelectedInNavigator: string | null = null;
  @Input() areEntitySummariesLoading: boolean = false;

  @Output() entityOpenRequested = new EventEmitter<EntitySummary>();
  @Output() entityCreated = new EventEmitter<any>();

  entitySearchText: string = '';

  entitySortColumn: EntitySortColumn | null = null;
  isEntitySortAscending: boolean = true;

  /** The entity summaries matching the search text, in the chosen order: what the list shows. */
  entitySummariesShown: EntitySummary[] = [];

  private readonly labelCollator = new Intl.Collator(undefined, { sensitivity: 'base', numeric: true });

  constructor(private matDialog: MatDialog) {}

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['entitySummaries']) this.applyEntitySearchAndSort();
  }

  openTypeSelectorDialogToCreateEntityOfSelectedType() {
    if (!this.typeIriSelectedInNavigator) return;
    this.openTypeSelectorDialogToCreate({
      preselectedTypeIriOfNewEntity: this.typeIriSelectedInNavigator,
      ontologyCatalog: this.ontologyCatalog
    });
  }

  openTypeSelectorDialogToCreateEntity() {
    this.openTypeSelectorDialogToCreate({ ontologyCatalog: this.ontologyCatalog });
  }

  private openTypeSelectorDialogToCreate(typeSelectorDialogData: TypeSelectorDialogData) {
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

  trackEntitySummary(index: number, entitySummary: EntitySummary): string {
    return entitySummary.iri;
  }

  requestOpeningEntity(entitySummary: EntitySummary) {
    this.entityOpenRequested.emit(entitySummary);
  }

  clearEntitySearchText() {
    this.entitySearchText = '';
    this.applyEntitySearchAndSort();
  }

  /** Filters the entity summaries by the search text (in the label, ignoring case and accents), then sorts them. */
  applyEntitySearchAndSort() {
    const searchedText = this.foldedForSearch(this.entitySearchText.trim());
    const matching = searchedText
      ? this.entitySummaries.filter(entitySummary => this.foldedForSearch(entitySummary.label ?? '').includes(searchedText))
      : [...this.entitySummaries];

    const sortColumn = this.entitySortColumn;
    if (sortColumn) {
      const direction = this.isEntitySortAscending ? 1 : -1;
      matching.sort((first, second) => {
        if (sortColumn === 'label') return direction * this.labelCollator.compare(first.label ?? '', second.label ?? '');
        const firstDate = first[sortColumn];
        const secondDate = second[sortColumn];
        // Entities without the date come last, whatever the direction.
        if (!firstDate || !secondDate) return firstDate ? -1 : secondDate ? 1 : 0;
        return direction * firstDate.localeCompare(secondDate);
      });
    }
    this.entitySummariesShown = matching;
  }

  private foldedForSearch(text: string): string {
    return text.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase();
  }

  sortEntitySummariesBy(column: EntitySortColumn) {
    if (this.entitySortColumn === column) {
      this.isEntitySortAscending = !this.isEntitySortAscending;
    } else {
      this.entitySortColumn = column;
      this.isEntitySortAscending = true;
    }
    this.applyEntitySearchAndSort();
  }

  /** The sort-order button: reverses the order, sorting by label when no column was chosen. */
  toggleEntitySortOrder() {
    if (!this.entitySortColumn) {
      this.entitySortColumn = 'label';
      this.isEntitySortAscending = true;
    } else {
      this.isEntitySortAscending = !this.isEntitySortAscending;
    }
    this.applyEntitySearchAndSort();
  }

  localNameOfIri(iri : any ) : string {
    if (iri === null ) return "" ;
    if (iri.includes('#')) return iri.substring(iri.lastIndexOf('#') + 1)
    else if (iri.includes('/')) return iri.substring(iri.lastIndexOf('/') + 1);
    else return iri;
  }
}
