import { Component, OnInit, inject } from '@angular/core';
import { FormsModule, ReactiveFormsModule, FormBuilder, FormGroup, Validators } from '@angular/forms';
import { CommonModule } from '@angular/common';
import { TypeChip } from '../../models/type-chip.model';
import { ontologyNamespaceOfType, ricoFirstThenByOntologyName } from '../../shared/utils/ontology-catalog';
import { localNameOfIri } from '../../shared/utils/iri-names';

import { EntityHttpService } from '../../services/entity-http.service';
import {MatButtonModule} from '@angular/material/button';
import {MatFormFieldModule} from '@angular/material/form-field';
import {MatInputModule} from '@angular/material/input';
import {MatTooltipModule} from '@angular/material/tooltip';
import {MatDialogModule} from '@angular/material/dialog';
import { SourceBadgeComponent } from '../../shared/ui/source-badge.component';

import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';

import {MAT_DIALOG_DATA, MatDialogRef} from '@angular/material/dialog';
import {MatChipsModule} from '@angular/material/chips';
import { CreateEntityRequest } from '../../models/entity.model';

/**
 * The data of the TypeSelectorDialog. It creates an entity (with types chosen in the dialog, or
 * the type given by the caller) or, with typeChipsToEdit, edits the types of an existing entity.
 */
export interface TypeSelectorDialogData {
  /** The ontology catalog (GET /ontologies/catalog). */
  ontologyCatalog: any;
  /** Edition of the types of an existing entity: its type chips (nothing is created). */
  typeChipsToEdit?: TypeChip[];
  /**
   * Creation with a type given by the caller, shown read-only: the type chosen in the
   * TypeNavigator (entity list), or among a property's range ("Create" in the entity editor).
   */
  typeIriOfNewEntity?: string;
  /** The short name of the internal data source, given to the new type chips (null or absent: unknown). */
  internalDataSourceShortName?: string | null;
}

@Component({
  selector: 'app-type-selector-dialog',
  imports: [FormsModule,
    ReactiveFormsModule,
    CommonModule,
    MatSnackBarModule,
    MatChipsModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatTooltipModule,
    MatDialogModule,
    SourceBadgeComponent
  ],

  templateUrl: './type-selector-dialog.component.html',
  standalone: true
})
export class TypeSelectorDialogComponent implements OnInit {

  typeAndNameForm: FormGroup;

  /** The name of the ontology picked in the dialog, or "custom": the prefix of the chip labels. */
  chosenOntologyNameOrCustom: string ="";
  chosenOntologyCatalogEntry : any = null;

  chosenTypeChips : TypeChip[] = [];

  readonly typeSelectorDialogData: TypeSelectorDialogData = inject(MAT_DIALOG_DATA);
  private dialogRef: MatDialogRef<TypeSelectorDialogComponent> = inject(MatDialogRef);

  readonly ricoFirstThenByOntologyName = ricoFirstThenByOntologyName;
  readonly localNameOfIri = localNameOfIri;

  constructor(
    private formBuilder: FormBuilder,
    private entityHttpService: EntityHttpService,
    private snackBar : MatSnackBar
  ) {
    this.typeAndNameForm = this.formBuilder.group({
      chosenTypeIri: ['',Validators.required],
      newEntityName: ['',Validators.required]
    });
  }

  get isEditingTypesOfExistingEntity(): boolean {
    return !!this.typeSelectorDialogData.typeChipsToEdit;
  }

  removeTypeChipByLabel(typeChipLabel: string) {
    this.chosenTypeChips = this.chosenTypeChips.filter(typeChip => typeChip.label !== typeChipLabel);
    this.chooseOntology(this.chosenOntologyCatalogEntry);
  }

  /** Create is possible once the entity has a name and a type. */
  get canCreateEntity(): boolean {
    const newEntityName = this.typeAndNameForm.get('newEntityName')?.value;
    const hasName = newEntityName != null && String(newEntityName).trim() !== '';
    return hasName && this.chosenTypeChips.length > 0;
  }

  ontologyNameOf(ontologyCatalogKeyValue: any): string {
    return ontologyCatalogKeyValue?.value?.name;
  }

  hasTypeChipOfOntology(ontologyName : string) : boolean {
    return (this.chosenTypeChips.some(typeChip => typeChip.label.startsWith(ontologyName+':')));
  }

  /** A chip for a type given to the new entity, or added to an entity: always in the internal source. */
  private newInternalTypeChip(typeIri: string, ontologyName: string): TypeChip {
    return {
      label: ontologyName + ':' + localNameOfIri(typeIri),
      iri: typeIri,
      // without INTERNAL, the entity editor's saveDisplayedEntityToInternalSource()
      // (which keeps only the internal types) would silently drop the new type
      dataSourceKind: 'INTERNAL',
      dataSourceShortName: this.typeSelectorDialogData.internalDataSourceShortName ?? null,
      // same rule as the entity editor's own chips (buildTypeChips)
      ontologyNamespace: ontologyNamespaceOfType(typeIri, this.typeSelectorDialogData.ontologyCatalog)
    };
  }

  ngOnInit(): void {
    // A type chosen in the select becomes a chip; the select is then disabled for that ontology.
    this.typeAndNameForm.get('chosenTypeIri')?.valueChanges.subscribe(chosenTypeIri => {
      if (chosenTypeIri && !this.typeAndNameForm.get('chosenTypeIri')?.disabled) {
        this.chosenTypeChips.push(this.newInternalTypeChip(chosenTypeIri, this.chosenOntologyNameOrCustom));
        this.typeAndNameForm.get('chosenTypeIri')?.disable();
      }
    });

    if (this.typeSelectorDialogData.typeChipsToEdit) {
      this.chosenTypeChips = [...this.typeSelectorDialogData.typeChipsToEdit];
    } else if (this.typeSelectorDialogData.typeIriOfNewEntity) {
      const typeIri = this.typeSelectorDialogData.typeIriOfNewEntity;
      const ontologyNamespace = ontologyNamespaceOfType(typeIri, this.typeSelectorDialogData.ontologyCatalog);
      const ontologyName = ontologyNamespace ? this.typeSelectorDialogData.ontologyCatalog[ontologyNamespace]?.name : null;
      this.chosenTypeChips = [this.newInternalTypeChip(typeIri, ontologyName ?? '')];
    }
  }

  // ─── Ontology helpers ───────────────────────────────────────────────────────

  chooseOntology(ontologyCatalogEntryOrNullForCustom : any ){
    this.chosenOntologyCatalogEntry = ontologyCatalogEntryOrNullForCustom;
    if (ontologyCatalogEntryOrNullForCustom === null ) {
      this.setChosenOntologyNameAndResetTypeControls("custom");
      return ;
    }
    else this.setChosenOntologyNameAndResetTypeControls(ontologyCatalogEntryOrNullForCustom.name);

    if (this.hasTypeChipOfOntology(ontologyCatalogEntryOrNullForCustom.name)) {
      this.typeAndNameForm?.get('chosenTypeIri')?.disable();
    }
    else this.typeAndNameForm?.get('chosenTypeIri')?.enable();
  }

  setChosenOntologyNameAndResetTypeControls(ontologyNameOrCustom: string) {
    this.chosenOntologyNameOrCustom = ontologyNameOrCustom;
    this.typeAndNameForm.get('chosenTypeIri')?.reset();
  }

  // ─── Form actions ────────────────────────────────────────────────────────────
  cancelAndClose() {
    this.dialogRef.close();
  }

  /** Creates the entity in the internal source with the chosen types and its name, then closes with it. */
  createEntityAndClose() {
    const newEntityPayload: CreateEntityRequest = {
      types: this.chosenTypeChips.map(typeChip => ({
        iri: typeChip.iri
      })),
      properties: [{
        predicateIri: "https://www.ica.org/standards/RiC/ontology#name",
        valueKind: 'LITERAL',
        values: [{ value: this.typeAndNameForm.get('newEntityName')?.value, datatype: null, languageTag: null }]
      }]
    };

    this.entityHttpService.createEntityInInternalDataSource(newEntityPayload).subscribe({
      next: (createdEntity) => {
        this.snackBar.open('Entity created.', 'Close', { duration: 4000 });
        // Closed only once the entity is created, so that an error keeps what the user typed.
        this.dialogRef.close(createdEntity);
      },
      error: () => {
        this.snackBar.open('Could not create the entity.', 'Close', { duration: 4000 });
      }
    });
  }

  /** Type edition: closes with the edited chips; the entity editor saves them. */
  closeWithEditedTypeChips() {
    this.dialogRef.close(this.chosenTypeChips);
  }

}
