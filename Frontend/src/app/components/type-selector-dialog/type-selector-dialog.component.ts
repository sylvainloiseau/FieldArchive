import { Component, OnInit, inject } from '@angular/core';
import { FormsModule, ReactiveFormsModule, FormBuilder, FormGroup, Validators } from '@angular/forms';
import { CommonModule, KeyValue } from '@angular/common';
import { TypeChip, ontologyNamespaceOfType } from '../../models/type-chip.model';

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

/**
 * The data of the TypeSelectorDialog. It creates an entity (with a preselected type, a fixed
 * type, or types chosen in the dialog) or edits the types of an existing entity.
 */
export interface TypeSelectorDialogData {
  /** The ontology catalog (GET /ontologies/catalog). */
  ontologyCatalog: any;
  /** Edition of the types of an existing entity: its type chips. */
  typeChipsToEdit?: TypeChip[];
  /** true when editing the types of an existing entity (nothing is created). */
  isEditingTypesOfExistingEntity?: boolean;
  /** Creation from "Create" next to a property: the type chosen among the property's range, not editable. */
  fixedTypeIriOfNewEntity?: string;
  /** Creation from the entity list: the type chosen in the TypeNavigator, a removable chip. */
  preselectedTypeIriOfNewEntity?: string;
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

  /** The fixed or preselected type of the new entity, shown read-only. */
  givenTypeIrisOfNewEntity: string[] = [];

  chosenTypeChips : TypeChip[] = [];

  public injectedDialogData: TypeSelectorDialogData | null = inject(MAT_DIALOG_DATA, { optional: true });
  private dialogRef: MatDialogRef<TypeSelectorDialogComponent> | null = inject(MatDialogRef, { optional: true });

  public typeSelectorDialogData: any;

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

  localNameOfIri(iri :string ) : string {
    if (iri.includes('#')) return iri.substring(iri.lastIndexOf('#') + 1)
    else if (iri.includes('/')) return iri.substring(iri.lastIndexOf('/') + 1);
    else return iri;
  }

  removeTypeChipByLabel(typeChipLabel: string) {
    this.chosenTypeChips = this.chosenTypeChips.filter(typeChip => typeChip.label !== typeChipLabel);
    this.chooseOntology(this.chosenOntologyCatalogEntry);
  }

  /** Create is possible once the entity has a name and a type. */
  get canCreateEntity(): boolean {
    const newEntityName = this.typeAndNameForm.get('newEntityName')?.value;
    const hasName = newEntityName != null && String(newEntityName).trim() !== '';
    return hasName && (!!this.typeSelectorDialogData?.fixedTypeIriOfNewEntity || this.chosenTypeChips.length > 0);
  }

  ontologyNameOf(ontologyCatalogKeyValue: any): string {
    return ontologyCatalogKeyValue?.value?.name;
  }

  hasTypeChipOfOntology(ontologyName : string) : boolean {
    return (this.chosenTypeChips.some(typeChip => typeChip.label.startsWith(ontologyName+':')));
  }

  ngOnInit(): void {

    console.log("Ontology catalog received: ", this.injectedDialogData?.ontologyCatalog);

    this.typeAndNameForm.get('chosenTypeIri')?.valueChanges
    .subscribe(chosenTypeIri => {
      console.log('Selected type:', chosenTypeIri);

      if (chosenTypeIri && !this.typeAndNameForm.get('chosenTypeIri')?.disabled){
        this.chosenTypeChips.push(
          {
            label: this.chosenOntologyNameOrCustom+':'+this.localNameOfIri(chosenTypeIri),
            iri: chosenTypeIri,
            // Newly picked types are always created in the internal source: without this,
            // entity-editor-dialog's saveDisplayedEntityToInternalSource() (which keeps only dataSourceKind === 'INTERNAL' types)
            // silently drops the new type when saving.
            dataSourceKind: 'INTERNAL',
            dataSourceShortName: 'internal',
            // same rule as the entity editor's own chips (buildTypeChips)
            ontologyNamespace: ontologyNamespaceOfType(chosenTypeIri, this.typeSelectorDialogData?.ontologyCatalog)
          }
        );
        this.typeAndNameForm.get('chosenTypeIri')?.disable();
      }

    });


    if (this.injectedDialogData) {

      this.typeSelectorDialogData = this.injectedDialogData;

      console.log("RECEIVED DATA : ", this.typeSelectorDialogData);

      if(this.typeSelectorDialogData?.typeChipsToEdit){
        this.chosenTypeChips =  this.typeSelectorDialogData?.typeChipsToEdit
      }
      else if (this.typeSelectorDialogData?.preselectedTypeIriOfNewEntity){
        this.givenTypeIrisOfNewEntity = [this.typeSelectorDialogData.preselectedTypeIriOfNewEntity]
      }
      else if (this.typeSelectorDialogData?.fixedTypeIriOfNewEntity){
        this.givenTypeIrisOfNewEntity = [this.typeSelectorDialogData.fixedTypeIriOfNewEntity]
      }
      else this.givenTypeIrisOfNewEntity = [];
    }

    if (this.typeSelectorDialogData) {
      this.typeAndNameForm.get('chosenTypeIri')?.patchValue(this.typeSelectorDialogData?.preselectedTypeIriOfNewEntity, { emitEvent: true });
    }

  }


  // ─── Ontology helpers ───────────────────────────────────────────────────────

  chooseOntology(ontologyCatalogEntryOrNullForCustom : any ){
    console.log("Selected ontology" ,ontologyCatalogEntryOrNullForCustom);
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

  ricoFirstThenByNameComparator = (
      firstOntology: KeyValue<string, any>,
      secondOntology: KeyValue<string, any>
    ): number => {
      const ricoNamespaceKey = 'https://www.ica.org/standards/RiC/ontology';

      if (firstOntology.key === ricoNamespaceKey) return -1;
      if (secondOntology.key === ricoNamespaceKey) return 1;

      return firstOntology.value.name.localeCompare(secondOntology.value.name);
  };

  // ─── Form actions ────────────────────────────────────────────────────────────
  cancelAndClose() {
    this.typeAndNameForm.reset();
    this.dialogRef?.close();
  }

  createEntityOrResetFormAfterTypeEdit() {

    let typesOfNewEntity: any[]
    if (this.typeSelectorDialogData.fixedTypeIriOfNewEntity) {
      typesOfNewEntity = [
        {
          iri: this.typeSelectorDialogData.fixedTypeIriOfNewEntity,
          dataSourceKind: 'INTERNAL',
          dataSourceShortName: 'internal'
        }
      ];
    } else {
      typesOfNewEntity = this.chosenTypeChips.map(typeChip => ({
        iri: typeChip.iri,
        dataSourceKind: 'INTERNAL',
        dataSourceShortName: 'internal'
      }));
    }

    const namePropertyOfNewEntity: any = {
      predicateIri: "https://www.ica.org/standards/RiC/ontology#name",
      valueKind: 'LITERAL',
      values: [
        {
          value: this.typeAndNameForm.get('newEntityName')?.value,
          datatype: null,
          languageTag: null
        }
      ]
    };

    const newEntityPayload = {
      types: typesOfNewEntity,
      properties: [namePropertyOfNewEntity]
    };

    console.log('Final payload:', newEntityPayload);

    if (!this.typeSelectorDialogData.isEditingTypesOfExistingEntity) {
      this.entityHttpService.createEntityInInternalSource(newEntityPayload).subscribe({
        next: (createdEntity) => {
          console.log('✅ Entity created:', createdEntity);

          this.snackBar.open('Entity created.', 'Close', { duration: 4000 });

          // Only close/reset once the entity is actually created: closing
          // eagerly (before the request settles) closed the dialog even on
          // failure, hiding the error snackbar behind an already-dismissed
          // window and discarding what the user had typed.
          this.typeAndNameForm.reset();
          this.dialogRef?.close(createdEntity);
        },
        error: () => {
          this.snackBar.open('Could not create the entity.', 'Close', { duration: 4000 });
        }
      });
    } else {
      // type edit mode: the caller (closeWithEditedTypeChips()) already closed the dialog
      // and will read the returned types itself, this just resets the form.
      this.typeAndNameForm.reset();
    }

  }

  closeWithEditedTypeChips() {
    const editedTypeChips = this.chosenTypeChips;
    this.dialogRef?.close(editedTypeChips);
    this.createEntityOrResetFormAfterTypeEdit();
  }

}
