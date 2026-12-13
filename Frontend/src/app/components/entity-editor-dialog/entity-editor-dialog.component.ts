import { Component, OnInit, Inject, inject, ChangeDetectorRef } from '@angular/core';
import { filter } from 'rxjs/operators';
import { CommonModule, KeyValue } from '@angular/common';
import { FormsModule } from '@angular/forms';
import {MatTabsModule} from '@angular/material/tabs';

import { EntityHttpService } from '../../services/entity-http.service';
import { MatDialogModule, MatDialogRef, MatDialog, MAT_DIALOG_DATA } from '@angular/material/dialog';

import { Stack } from '../../shared/utils/stack';
import { ConfirmDialogComponent, ConfirmDialogData } from '../../shared/ui/confirm-dialog.component';
import { SourceBadgeComponent } from '../../shared/ui/source-badge.component';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';

import { FileViewerComponent } from '../file-viewer/file-viewer.component';
import { TypeSelectorDialogComponent, TypeSelectorDialogData } from '../type-selector-dialog/type-selector-dialog.component';
import { PropertySelectorDialogComponent, PropertySelectorDialogData } from '../property-selector-dialog/property-selector-dialog.component';
import { RangeTypeChoiceDialogComponent, RangeTypeChoiceDialogData } from '../range-type-choice-dialog/range-type-choice-dialog.component';

import {MatChipsModule} from '@angular/material/chips';
import {MatButtonModule} from '@angular/material/button';
import {MatTooltipModule} from '@angular/material/tooltip';
import {MatProgressSpinnerModule} from '@angular/material/progress-spinner';

import { TypeChip } from '../../models/type-chip.model';
import { EntityProperty } from '../../models/entity.model';
import { EntitySummary } from '../../models/entity-summary.model';
import { ontologyNamespaceOfType } from '../../shared/utils/ontology-catalog';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';
import {
  RDFS_LITERAL_IRI, RDF_LANG_STRING_IRI, datatypeIriOfChoice, isLiteralDatatypeChoiceId, isUntypedDatatypeIri, problemOfLiteralValue
} from '../../shared/utils/literal-datatypes';
import { LiteralChange, LiteralValueInputComponent } from './literal-value-input/literal-value-input.component';
import { isIriInNamespace, localNameOfIri } from '../../shared/utils/iri-names';
import { DataSourceHttpService } from '../../services/data-source-http.service';

/** What EntityEditorDialogService passes to the entity editor. */
export interface EntityEditorDialogData {
  /** The ontology catalog (GET /ontology/types), keyed by ontology namespace. */
  ontologyCatalog: any;
  /** The IRI of the entity the editor is opened on (not updated when navigating). */
  initialEntityIri: string;
}

/** The range candidates of one type, under their own heading of the drop-down. */
interface RangeCandidateGroup {
  typeIri: string;
  typeLabel: string;
  candidateEntities: EntitySummary[];
}

/** The entities offered by the drop-down of an object property, loaded once per set of ranges. */
interface RangeCandidates {
  isLoading: boolean;
  candidateGroupsByType: RangeCandidateGroup[];
  allCandidateEntities: EntitySummary[];
}

/**
 * What one ontology tab shows for the displayed entity. Kept by the component, keyed by
 * ontology namespace: the ontology catalog it receives is only read, never written.
 */
interface OntologyTabContent {
  /** rico:name, shown in the name field (RiC-O tab only), or null. */
  namePropertyOfDisplayedEntity: any | null;
  /** The main property rows, keyed by the local name of the configured type. */
  mainPropertyRowsOfDisplayedEntityByType: Record<string, any[]>;
  /** The entity's other properties in this ontology. */
  otherPropertiesOfDisplayedEntity: any[];
}

@Component({
  selector: 'app-entity-editor-dialog',
  standalone: true,
  imports: [
    CommonModule,
    LiteralValueInputComponent,
    FormsModule,
    MatTabsModule,
    MatDialogModule,
    MatSnackBarModule,
    MatChipsModule,
    MatButtonModule,
    MatTooltipModule,
    MatProgressSpinnerModule,
    SourceBadgeComponent
  ],
  templateUrl: './entity-editor-dialog.component.html',
  styleUrl: './entity-editor-dialog.component.scss'
})
export class EntityEditorDialogComponent implements OnInit {

  private readonly RICO_NAME_PROPERTY_IRI = 'https://www.ica.org/standards/RiC/ontology#name';

  /** The IRI the editor was opened on; navigation changes displayedEntity, not this. */
  readonly initialEntityIri: string;
  /** The ontology catalog (GET /ontology/types), keyed by namespace: only read. */
  readonly ontologyCatalog: Record<string, any>;

  /** The content of each ontology tab for the displayed entity (see distributeEntityPropertiesIntoOntologyTabs). */
  ontologyTabContentByNamespace: Record<string, OntologyTabContent> = {};

  entityNavigationHistory = new Stack<any>();

  displayedEntity : any = null ;

  typeChips : TypeChip[] = [];

  private entityHttpService = inject(EntityHttpService);
  private changeDetectorRef = inject(ChangeDetectorRef);
  private matDialog = inject(MatDialog);
  private snackBar = inject(MatSnackBar);
  private dataSourceHttpService = inject(DataSourceHttpService);
  /** The short name of the internal data source, given to the values and types added here (loaded at open). */
  internalDataSourceShortName: string | null = null;

  /** Range candidates of the object properties' drop-downs, keyed by their sorted range IRIs (see rangeCandidatesCacheKey). */
  private rangeCandidatesByCacheKey = new Map<string, RangeCandidates>();

  ontologyTabsInDisplayOrder: { key: string; value: any }[] = [];
  activeOntologyTab : {key : string , value : any} = {key : "" , value : null} ;


  constructor(
    @Inject(MAT_DIALOG_DATA) public dialogData: EntityEditorDialogData,
    private entityEditorDialogRef: MatDialogRef<EntityEditorDialogComponent>
  ) {
    this.ontologyCatalog = dialogData.ontologyCatalog;
    this.initialEntityIri = dialogData.initialEntityIri;
    // Escape and a click outside go through closeEntityEditor() too, so that pending edits are saved first
    this.entityEditorDialogRef.disableClose = true;
    this.entityEditorDialogRef.backdropClick().subscribe(() => this.closeEntityEditor());
    this.entityEditorDialogRef.keydownEvents()
      .pipe(filter(keyboardEvent => keyboardEvent.key === 'Escape' && !keyboardEvent.defaultPrevented))
      .subscribe(() => this.closeEntityEditor());
  }

  // Save the edited value of a literal property; a blank value is removed rather than saved
  finishLiteralValueEditingAndSave(literalValue: any, propertyOfValue?: any): void {
    literalValue.isBeingEdited = false;
    delete literalValue.savedLiteral;
    if (propertyOfValue && this.isBlankValue(literalValue.value)) {
      propertyOfValue.values = propertyOfValue.values.filter((value: any) => value !== literalValue);
    }
    this.saveDisplayedEntityToInternalSource();
  }

  // Toggle the editing state of a literal property
  toggleLiteralValueEditing(literalValue: any, propertyOfValue?: any): void {
    if (literalValue.isBeingEdited) {
      this.finishLiteralValueEditingAndSave(literalValue, propertyOfValue);
    } else {
      // what Escape, or discarding the change on leaving, restores
      literalValue.savedLiteral = { value: literalValue.value, datatype: literalValue.datatype ?? null, languageTag: literalValue.languageTag ?? null };
      literalValue.isBeingEdited = true;
    }
  }

  /** Escape in a value: back to its saved text, datatype and language tag (a new value is emptied). */
  cancelLiteralValueEditing(literalValue: any): void {
    if (literalValue.savedLiteral) {
      literalValue.value = literalValue.savedLiteral.value;
      literalValue.datatype = literalValue.savedLiteral.datatype;
      literalValue.languageTag = literalValue.savedLiteral.languageTag;
    } else {
      literalValue.value = '';
    }
    delete literalValue.savedLiteral;
    literalValue.isBeingEdited = false;
  }

  /** The literal values still in edit mode whose text, datatype or language tag differs from what is saved. */
  private changedLiteralValuesBeingEdited(): { literalValue: any; propertyOfValue: any }[] {
    const changedLiteralValues: { literalValue: any; propertyOfValue: any }[] = [];
    for (const entityProperty of (this.displayedEntity?.properties ?? [])) {
      if (entityProperty?.valueKind !== 'LITERAL') continue;
      for (const literalValue of (entityProperty.values ?? [])) {
        if (!literalValue?.isBeingEdited || literalValue.dataSourceKind === 'EXTERNAL') continue;
        const savedLiteral = literalValue.savedLiteral;
        const isChanged = savedLiteral
          ? savedLiteral.value !== literalValue.value || savedLiteral.datatype !== (literalValue.datatype ?? null)
            || savedLiteral.languageTag !== (literalValue.languageTag ?? null)
          : !this.isBlankValue(literalValue.value);
        if (isChanged) changedLiteralValues.push({ literalValue, propertyOfValue: entityProperty });
      }
    }
    return changedLiteralValues;
  }

  /**
   * Before the displayed entity is left (the editor closed, another entity shown): saves the literal values still in
   * edit mode, as their ✓ would, then calls `continueLeaving`, once the backend has accepted them (on a failure the
   * editor stays, with the backend's reason). A value that cannot be saved as it is (it does not fit its datatype)
   * is first shown in a confirmation: cancel keeps the editor open on it; confirm discards its change and saves the others.
   */
  private savePendingLiteralEditsThen(continueLeaving: () => void): void {
    const changedLiteralValues = this.changedLiteralValuesBeingEdited();
    const unsavableLiteralValues = changedLiteralValues.filter(changed => this.literalProblemOf(changed.literalValue) !== null);
    const savableLiteralValues = changedLiteralValues.filter(changed => !unsavableLiteralValues.includes(changed));

    const saveSavableValuesThenContinue = () => {
      if (savableLiteralValues.length === 0) {
        continueLeaving();
        return;
      }
      for (const { literalValue, propertyOfValue } of savableLiteralValues) {
        literalValue.isBeingEdited = false;
        delete literalValue.savedLiteral;
        if (this.isBlankValue(literalValue.value)) {
          propertyOfValue.values = propertyOfValue.values.filter((value: any) => value !== literalValue);
        }
      }
      this.saveDisplayedEntityToInternalSource(continueLeaving);
    };

    if (unsavableLiteralValues.length === 0) {
      saveSavableValuesThenContinue();
      return;
    }
    const confirmDialogData: ConfirmDialogData = {
      title: 'Discard the values that cannot be saved?',
      message: savableLiteralValues.length
        ? 'These values do not fit their datatype. Your other changes will be saved.'
        : 'These values do not fit their datatype.',
      details: unsavableLiteralValues.map(({ literalValue, propertyOfValue }) => ({
        label: propertyOfValue.propertyDefinition?.label ?? localNameOfIri(propertyOfValue.predicateIri),
        value: `${literalValue.value} — ${this.literalProblemOf(literalValue)}`
      })),
      confirmLabel: 'Discard them',
      isDestructive: true
    };
    this.matDialog.open(ConfirmDialogComponent, { width: '480px', data: confirmDialogData })
      .afterClosed().subscribe(isConfirmed => {
        if (!isConfirmed) return;
        for (const { literalValue } of unsavableLiteralValues) this.cancelLiteralValueEditing(literalValue);
        saveSavableValuesThenContinue();
      });
  }

  // ── Literal datatypes ────────────────────────────────────────────────────────

  /** Applies what the literal input sends (the text, the datatype, the language tag) to the value. */
  applyLiteralChange(literalValue: any, literalChange: LiteralChange): void {
    literalValue.value = literalChange.value;
    literalValue.datatype = literalChange.datatypeIri;
    literalValue.languageTag = literalChange.languageTag;
  }

  /** Why a literal value cannot be saved as it is (its Save button is then disabled); null when it can. */
  literalProblemOf(literalValue: any): string | null {
    return problemOfLiteralValue(literalValue?.value, literalValue?.datatype, literalValue?.languageTag);
  }

  /**
   * The datatype that the property's range requires, or null when the range leaves it free (rdfs:Literal, or no
   * datatype known). xsd:string and rdf:langString are fixed too: plain text, a language string.
   */
  fixedDatatypeIriOf(property: any, propertyDefinition?: any): string | null {
    const rangeDatatypeIri = (propertyDefinition ?? property?.propertyDefinition)?.datatypeIri ?? property?.datatypeIri ?? null;
    return !rangeDatatypeIri || rangeDatatypeIri === RDFS_LITERAL_IRI ? null : rangeDatatypeIri;
  }

  /**
   * The datatype of a new literal value of a property: the one the ontology requires; else the datatype of the
   * property's other values; else the datatype hint of configuration.json (e.g. a date); else none.
   */
  private datatypeOfNewLiteralValue(property: any, propertyDefinition?: any): string | null {
    const fixedDatatypeIri = this.fixedDatatypeIriOf(property, propertyDefinition);
    if (fixedDatatypeIri) return isUntypedDatatypeIri(fixedDatatypeIri) || fixedDatatypeIri === RDF_LANG_STRING_IRI ? null : fixedDatatypeIri;
    const siblingDatatypeIri = (property?.values ?? [])
      .map((value: any) => value?.datatype)
      .find((datatypeIri: string | null) => !isUntypedDatatypeIri(datatypeIri) && datatypeIri !== RDF_LANG_STRING_IRI);
    if (siblingDatatypeIri) return siblingDatatypeIri;
    const hintedDatatypeChoiceId = this.hintedDatatypeChoiceIdOf(property?.predicateIri);
    return hintedDatatypeChoiceId ? datatypeIriOfChoice(hintedDatatypeChoiceId, '') : null;
  }

  /** The datatype hint of configuration.json for a property (by its namespace and local name), if any. */
  private hintedDatatypeChoiceIdOf(predicateIri: string | null | undefined) {
    if (!predicateIri) return null;
    const ontologyNamespace = ontologyNamespaceOfType(predicateIri, this.ontologyCatalog);
    const hintedChoice = ontologyNamespace
      ? this.ontologyCatalog?.[ontologyNamespace]?.datatypeChoiceByPropertyLocalName?.[localNameOfIri(predicateIri)]
      : null;
    return isLiteralDatatypeChoiceId(hintedChoice) ? hintedChoice : null;
  }

  /**
   * The value as sent to the backend: a language string has its tag and no datatype; a typed literal is trimmed
   * (XSD ignores the spaces around it); a plain literal has no datatype (never rdfs:Literal).
   */
  private literalPartsToSave(valueKind: string, value: any): { value: string; datatype: string | null; languageTag: string | null } {
    if (valueKind !== 'LITERAL') return { value: value.value, datatype: value.datatype ?? null, languageTag: value.languageTag ?? null };
    if (value.languageTag) return { value: value.value, datatype: null, languageTag: String(value.languageTag).trim() };
    if (isUntypedDatatypeIri(value.datatype) || value.datatype === RDF_LANG_STRING_IRI) return { value: value.value, datatype: null, languageTag: null };
    return { value: String(value.value).trim(), datatype: value.datatype, languageTag: null };
  }

  private isBlankValue(value: any): boolean {
    return value == null || String(value).trim() === '';
  }

  /**
   * The displayed entity's name, for the title and the messages: its rico:name, else another of its
   * label properties, else its IRI.
   */
  get displayedEntityName(): string {
    for (const ontologyTabContent of Object.values(this.ontologyTabContentByNamespace)) {
      const nameValue = (ontologyTabContent.namePropertyOfDisplayedEntity?.values ?? []).find((value: any) => !this.isBlankValue(value?.value));
      if (nameValue) return nameValue.value;
    }
    const FALLBACK_LABEL_PREDICATE_IRIS = [
      'http://www.w3.org/2000/01/rdf-schema#label',
      'http://purl.org/dc/terms/title',
      'http://xmlns.com/foaf/0.1/name'
    ];
    for (const labelPredicateIri of FALLBACK_LABEL_PREDICATE_IRIS) {
      const labelProperty = (this.displayedEntity?.properties ?? []).find((entityProperty: any) => entityProperty?.predicateIri === labelPredicateIri);
      const labelValue = (labelProperty?.values ?? []).find((value: any) => !this.isBlankValue(value?.value));
      if (labelValue) return labelValue.value;
    }
    return this.displayedEntity?.iri ?? '';
  }

  /** Number of the displayed entity's properties with a value in one ontology tab (shown in the tab label). */
  countPropertiesWithValueInOntologyTab(ontologyNamespace: string): number {
    const ontologyTabContent = this.ontologyTabContentByNamespace[ontologyNamespace];
    const propertyHasNonBlankValue = (property: any) => (property?.values ?? []).some((value: any) => !this.isBlankValue(value?.value));
    let propertiesWithValueCount = (ontologyTabContent?.otherPropertiesOfDisplayedEntity ?? []).filter(propertyHasNonBlankValue).length;
    for (const mainPropertyRowsOfOneType of Object.values<any>(ontologyTabContent?.mainPropertyRowsOfDisplayedEntityByType ?? {})) {
      if (Array.isArray(mainPropertyRowsOfOneType)) propertiesWithValueCount += mainPropertyRowsOfOneType.filter(propertyHasNonBlankValue).length;
    }
    if (propertyHasNonBlankValue(ontologyTabContent?.namePropertyOfDisplayedEntity)) propertiesWithValueCount++;
    return propertiesWithValueCount;
  }

  private showSnackbarMessage(message: string): void {
    this.snackBar.open(message, 'Close', { duration: 4000 });
  }

  hasMainPropertyRows(mainPropertyRowsByType: any): boolean {
    return mainPropertyRowsByType && Object.keys(mainPropertyRowsByType).length > 0;
  }

  copyEntityIriToClipboard(entityIri: string | undefined) {
    if (entityIri && navigator.clipboard) {
      navigator.clipboard.writeText(entityIri).then(() => {
        this.showSnackbarMessage('IRI copied.');
      }).catch(err => {
        console.error('Failed to copy:', err);
        this.showSnackbarMessage('Could not copy the IRI: ' + err);
      });
    }
  }


  openTypeSelectorDialogToEditTypes() {

    const currentTypeChips = this.typeChips;

    const typeSelectorDialogRef = this.matDialog.open(TypeSelectorDialogComponent, {
      width: '600px',
      data: {
        typeChipsToEdit: currentTypeChips,
        ontologyCatalog: this.ontologyCatalog,
        internalDataSourceShortName: this.internalDataSourceShortName
      } as TypeSelectorDialogData
    });
    typeSelectorDialogRef.afterClosed().subscribe((editedTypeChips: TypeChip[] | undefined) => {
      if (editedTypeChips) {
        console.log('Received from child:', editedTypeChips);
        this.typeChips = editedTypeChips;
        this.saveDisplayedEntityToInternalSource();
      }
    });
  }


  trackRangeCandidateByIri(index: number, rangeCandidate: EntitySummary): string {
    return rangeCandidate.iri;
  }

  /** A new empty value can be added once every existing value of the property is filled in. */
  canAddEmptyLiteralValue(literalProperty : any) : boolean {
    return !literalProperty.values.some((existingValue: any) => this.isBlankValue(existingValue.value));
  }

  addEmptyLiteralValue(literalProperty: any) {
    literalProperty.values.push({valueKind : 'LITERAL', languageTag : null, value : '', dataSourceKind : 'INTERNAL', isBeingEdited: true, datatype : this.datatypeOfNewLiteralValue(literalProperty)});
    // An empty main property row is a placeholder built by buildMainPropertyRowsOfDisplayedEntity(), absent
    // from displayedEntity.properties: adopt it, otherwise saveDisplayedEntityToInternalSource() (which
    // serializes displayedEntity.properties) never saves the value typed in it. Same as addLinkedEntityValue().
    if (!this.displayedEntity.properties.includes(literalProperty)) {
      this.displayedEntity.properties.push(literalProperty);
    }
    console.log("Add an empty literal value: ", literalProperty);
  }

  onRangeCandidateChosen(selectChangeEvent: Event, objectProperty: any): void {
    const chosenEntityIri = (selectChangeEvent.target as HTMLSelectElement).value;
    if (!chosenEntityIri) return;

    const chosenRangeCandidate = this.rangeCandidatesOf(objectProperty)?.allCandidateEntities.find(candidateEntity => candidateEntity.iri === chosenEntityIri);
    (selectChangeEvent.target as HTMLSelectElement).value = '';
    if (!chosenRangeCandidate) return;

    this.addLinkedEntityValue(objectProperty, chosenRangeCandidate.iri, chosenRangeCandidate.displayName);
    this.saveDisplayedEntityToInternalSource();
  }

  /** Adds a link to an entity as a new internal value of an object property. */
  private addLinkedEntityValue(objectProperty: any, linkedEntityIri: string, linkedEntityName: string): void {
    const newLinkedEntityValue = {
      valueKind: 'IRI',
      value: linkedEntityIri,
      linkedEntityName: linkedEntityName,
      datatype: null,
      languageTag: null,
      dataSourceKind: 'INTERNAL',
      dataSourceShortName: this.internalDataSourceShortName
    };

    // The predicate may already be in the entity (then it is the object on screen)
    const existingPropertyOfEntity = this.displayedEntity.properties.find(
      (entityProperty: any) => entityProperty.predicateIri === objectProperty.predicateIri
    );

    if (existingPropertyOfEntity) {
      // no duplicate value
      const isAlreadyLinked = existingPropertyOfEntity.values.some(
        (value: any) => value.value === newLinkedEntityValue.value
      );

      if (!isAlreadyLinked) {
        existingPropertyOfEntity.values.push(newLinkedEntityValue);
      }
    } else {
      // An empty main property row is a placeholder built by buildMainPropertyRowsOfDisplayedEntity(): adopt it,
      // so that the object on screen is the one saved by saveDisplayedEntityToInternalSource() and later rebuilds keep it.
      objectProperty.values = [...(objectProperty.values ?? []), newLinkedEntityValue];
      this.displayedEntity.properties.push(objectProperty);
    }
    this.changeDetectorRef.markForCheck();
  }

  confirmAndDeleteValue(valueToDelete: any, propertyOfValue: any): void {

    const valueText: string = valueToDelete?.value ?? '';

    // a value that was never saved (empty, or being typed) is just dropped
    if (valueText.trim() === '' || (valueToDelete.isBeingEdited && propertyOfValue.valueKind === 'LITERAL')) {
      propertyOfValue.values = propertyOfValue.values.filter((value: any) => value !== valueToDelete);
      return
    }

    const propertyLabelForConfirmation = propertyOfValue.predicateLocalName ?? propertyOfValue.propertyDefinition?.label ?? localNameOfIri(propertyOfValue.predicateIri);
    const confirmDialogRef = this.matDialog.open(ConfirmDialogComponent, {
      width: '460px',
      data: {
        title: 'Delete this value?',
        message: 'The value is removed from the internal data source.',
        details: [
          { label: 'Entity', value: this.displayedEntityName },
          { label: 'Property', value: propertyLabelForConfirmation },
          { label: 'Value', value: valueToDelete?.linkedEntityName || valueText }
        ],
        confirmLabel: 'Delete',
        isDestructive: true
      } as ConfirmDialogData
    });

    confirmDialogRef.afterClosed().subscribe((confirmed: boolean) => {
      if (confirmed) {
        propertyOfValue.values = propertyOfValue.values.filter((value: any) => value !== valueToDelete);

        console.log("Values after deleting this value:", valueText, propertyOfValue.values);

        this.saveDisplayedEntityToInternalSource();


      }
    });


  }

  /** "Create" next to an object property's drop-down: creates an entity of its range and links it. */
  createEntityOfRangeAndLinkIt(objectProperty: any): void {
  const rangeTypeIris: string[] = this.rangeTypeIrisOf(objectProperty);
  const rangeLocalNameOrNames = objectProperty.propertyDefinition?.rangeLocalNameOrNames ?? objectProperty.rangeLocalNameOrNames;
  const rangeTypeLocalNames: string[] = Array.isArray(rangeLocalNameOrNames) ? rangeLocalNameOrNames : [rangeLocalNameOrNames];

  if (!rangeTypeIris.length || !rangeTypeIris[0]) return;

  // Multiple possible types -> let the user pick one first
  if (rangeTypeIris.length > 1) {
    const rangeTypeChoices = rangeTypeIris.map((rangeTypeIri, index) => ({
      iri: rangeTypeIri,
      localName: rangeTypeLocalNames[index] || localNameOfIri(rangeTypeIri)
    }));

    const rangeTypeChoiceDialogRef = this.matDialog.open(RangeTypeChoiceDialogComponent, {
      width: '450px',
      data: { rangeTypeChoices: rangeTypeChoices } as RangeTypeChoiceDialogData
    });

    rangeTypeChoiceDialogRef.afterClosed().subscribe((chosenRangeType: any) => {
      if (chosenRangeType?.iri) {
        this.openTypeSelectorDialogToCreateLinkedEntity(chosenRangeType.iri, objectProperty);
      }
    });
    return;
  }

  // Single possible type -> go straight to entity creation
  this.openTypeSelectorDialogToCreateLinkedEntity(rangeTypeIris[0], objectProperty);
}

private openTypeSelectorDialogToCreateLinkedEntity(rangeTypeIri: string, objectProperty: any): void {
  this.matDialog.open(TypeSelectorDialogComponent, {
    width: '600px',
    data: {
      typeIriOfNewEntity: rangeTypeIri,
      ontologyCatalog: this.ontologyCatalog,
      internalDataSourceShortName: this.internalDataSourceShortName
    } as TypeSelectorDialogData
  }).afterClosed().subscribe((createdEntity: any) => {
    // the dialog closes with the created entity (RdfEntityDto) on success
    if (!createdEntity?.iri) return;
    const createdEntityNameProperty = (createdEntity.properties ?? []).find((entityProperty: any) => entityProperty.predicateIri === this.RICO_NAME_PROPERTY_IRI);
    const createdEntityName = createdEntityNameProperty?.values?.[0]?.value ?? createdEntity.iri;
    this.rangeCandidatesByCacheKey.clear();
    this.addLinkedEntityValue(objectProperty, createdEntity.iri, createdEntityName);
    this.saveDisplayedEntityToInternalSource();
    this.preloadRangeCandidatesOfActiveTab();
  });
}



  navigateToEntity(entityIri : string) {
    if (entityIri) this.savePendingLiteralEditsThen(() => this.showLinkedEntity(entityIri));
  }

  private showLinkedEntity(entityIri : string) {
    this.entityNavigationHistory.push(this.displayedEntity);
    this.entityHttpService.getEntity(entityIri).subscribe({
      next: (loadedEntity) => {
        console.log("DATA:", loadedEntity);
        this.displayedEntity = loadedEntity;
        this.distributeEntityPropertiesIntoOntologyTabs(this.displayedEntity.properties, this.ontologyCatalog);
        this.buildTypeChips(loadedEntity.types, this.ontologyCatalog);
        this.attachOntologyDefinitionsAndBuildMainPropertyRows(this.ontologyCatalog, this.displayedEntity);
        this.moveRicoNamePropertyToNameField(this.ontologyCatalog);
        this.rangeCandidatesByCacheKey.clear();
        this.preloadRangeCandidatesOfActiveTab();
        this.changeDetectorRef.markForCheck();
      },
      error: (err) => console.error("ERROR:", err)
    });
  }

  // Type chips
  buildTypeChips(entityTypes: any[], ontologyCatalog: any): void {

    this.typeChips = []; // Clear existing chips

    // One chip per type, also for types outside the configured ontologies: saveDisplayedEntityToInternalSource()
    // sends the internal chips back as the complete list of the entity's internal types.
    for (let entityType of entityTypes) {
      const typeIri = entityType.iri; // was: type (plain string) before

      const ontologyNamespace = ontologyNamespaceOfType(typeIri, ontologyCatalog);
      const typeChip: TypeChip = {
        "label": ontologyNamespace !== null
          ? ontologyCatalog[ontologyNamespace].name + ":" + localNameOfIri(typeIri)
          : localNameOfIri(typeIri),
        "iri": typeIri,
        "dataSourceKind": entityType.dataSourceKind,
        "dataSourceShortName": entityType.dataSourceShortName,
        "ontologyNamespace": ontologyNamespace
      };
      this.typeChips.push(typeChip);
    }
  }

  removeInternalType(typeIri: string) {
    this.typeChips = this.typeChips.filter(typeChip => typeChip.iri !== typeIri);
    this.saveDisplayedEntityToInternalSource();
  }

  /**
   * rico:name is special: it is always rendered in the dedicated name field at the top
   * of the form, whether or not configuration.json lists it among the main properties.
   */
  private isRicoNameProperty(predicateIriOrLocalName: string, ontologyNamespace: string): boolean {
    return predicateIriOrLocalName === this.RICO_NAME_PROPERTY_IRI
      || (predicateIriOrLocalName === 'name' && isIriInNamespace(this.RICO_NAME_PROPERTY_IRI, ontologyNamespace));
  }

  /**
   * Local names of the displayed entity's types in one ontology, plus those of their superclasses:
   * a rico:Person gets the main properties configured for rico:Agent.
   */
  private localNamesOfDisplayedEntityTypesAndSuperclassesInOntology(ontologyNamespace: string, ontologyCatalog: any): Set<string> {
    const typeIrisAndSuperclasses = this.typeIrisWithAllSuperclasses(this.typeChips.map(typeChip => typeChip.iri), ontologyCatalog);
    const typeLocalNames = new Set<string>();
    for (const typeIri of typeIrisAndSuperclasses) {
      if (isIriInNamespace(typeIri, ontologyNamespace)) typeLocalNames.add(localNameOfIri(typeIri));
    }
    return typeLocalNames;
  }

  /**
   * Builds, for the displayed entity, `mainPropertyRowsOfDisplayedEntityByType` (the "Main properties" block):
   * for each configured type that the entity has — directly or through a superclass — the
   * configured properties, each either the entity's own property (moved out of the "Other
   * properties" list) or an empty placeholder. The configuration itself (`mainProperties`)
   * is only read, never modified, so nothing carries over from one entity to the next.
   * rico:name is never placed here: it has its own field (see moveRicoNamePropertyToNameField).
   */
  buildMainPropertyRowsOfDisplayedEntity(ontologyCatalog: any) {

    for (const [ontologyNamespace, ontologyCatalogEntry] of Object.entries<any>(ontologyCatalog)) {

      const configuredMainPropertiesByType = ontologyCatalogEntry?.mainPropertiesByTypeLocalName;
      const propertyDefinitionsOfOntology: any[] = ontologyCatalogEntry?.propertyDefinitions || [];
      const ontologyTabContent = this.ontologyTabContentOf(ontologyNamespace);
      const otherPropertiesOfDisplayedEntity: any[] = ontologyTabContent.otherPropertiesOfDisplayedEntity;

      ontologyTabContent.mainPropertyRowsOfDisplayedEntityByType = {};

      if (!configuredMainPropertiesByType || typeof configuredMainPropertiesByType !== 'object') {
        continue;
      }

      const applicableTypeLocalNames = this.localNamesOfDisplayedEntityTypesAndSuperclassesInOntology(ontologyNamespace, ontologyCatalog);
      // a property configured for both a type and its superclass is shown once
      const predicateIrisAlreadyPlaced = new Set<string>();

      for (const [configuredTypeKey, configuredPropertyIdentifiers] of Object.entries<any>(configuredMainPropertiesByType)) {

        if (!Array.isArray(configuredPropertyIdentifiers)) {
          continue;
        }
        const configuredTypeLocalName = localNameOfIri(configuredTypeKey);
        if (!applicableTypeLocalNames.has(configuredTypeLocalName)) {
          continue;
        }

        const mainPropertyRowsOfThisType: any[] = [];
        for (const configuredPropertyIdentifier of configuredPropertyIdentifiers) {

          // Reduce to a plain string — a predicate IRI or local name — whether the
          // config gave us a string or an object.
          const configuredPredicateIriOrLocalName = (typeof configuredPropertyIdentifier === 'object' && configuredPropertyIdentifier !== null)
            ? (configuredPropertyIdentifier.predicate || configuredPropertyIdentifier.uri)
            : configuredPropertyIdentifier;

          if (!configuredPredicateIriOrLocalName || this.isRicoNameProperty(configuredPredicateIriOrLocalName, ontologyNamespace)) {
            continue; // rico:name has its own field at the top of the form
          }

          const propertyDefinition = propertyDefinitionsOfOntology.find((definition: any) =>
            definition.iri === configuredPredicateIriOrLocalName ||
            localNameOfIri(definition.iri) === configuredPredicateIriOrLocalName
          ) || {};

          const predicateIri = propertyDefinition.iri || configuredPredicateIriOrLocalName;
          if (predicateIrisAlreadyPlaced.has(predicateIri)) {
            continue;
          }
          predicateIrisAlreadyPlaced.add(predicateIri);

          let existingPropertyOfEntity: any = null;
          let existingPropertyIndex = -1;

          for (let index = 0; index < otherPropertiesOfDisplayedEntity.length; index++) {
            const candidateProperty = otherPropertiesOfDisplayedEntity[index];
            const candidatePredicateLocalName = localNameOfIri(candidateProperty.predicateIri);
            if (candidateProperty.predicateIri === configuredPredicateIriOrLocalName || candidatePredicateLocalName === configuredPredicateIriOrLocalName) {
              existingPropertyOfEntity = candidateProperty;
              existingPropertyIndex = index;
              break;
            }
          }

          if (existingPropertyIndex !== -1) {
            otherPropertiesOfDisplayedEntity.splice(existingPropertyIndex, 1);
          }

          // Derive rangeIriOrIris / rangeLocalNameOrNames from propertyDefinition.rangeTypes — same
          // logic attachOntologyDefinitionsAndBuildMainPropertyRows() already uses for "other properties".
          let rangeIriOrIris: any = null;
          let rangeLocalNameOrNames: any = null;
          if (propertyDefinition.rangeTypes?.length === 1) {
            rangeIriOrIris = propertyDefinition.rangeTypes[0].iri;
            rangeLocalNameOrNames = propertyDefinition.rangeTypes[0].localName;
          } else if (propertyDefinition.rangeTypes?.length > 1) {
            rangeIriOrIris = propertyDefinition.rangeTypes.map((range: any) => range.iri);
            rangeLocalNameOrNames = propertyDefinition.rangeTypes.map((range: any) => range.localName);
          }

          const mainPropertyRowSchema = {
            iri: predicateIri,
            label: propertyDefinition.label,
            cardinality: propertyDefinition.cardinality,
            rangeLocalNameOrNames,
            rangeIriOrIris,
            domainIri: propertyDefinition.domainIri,
            domainLocalName: propertyDefinition.domainLocalName,
            datatypeCategory: propertyDefinition.datatypeCategory,
            datatypeIri: propertyDefinition.datatypeIri,
          };

          if (existingPropertyOfEntity) {
            existingPropertyOfEntity.propertyDefinition = mainPropertyRowSchema;
            mainPropertyRowsOfThisType.push(existingPropertyOfEntity);
          } else {
            // No existing value yet — a placeholder with a real predicate, so it's tracked from the start.
            mainPropertyRowsOfThisType.push({
              predicateIri: predicateIri,
              valueKind: propertyDefinition.kind === 'OBJECT_PROPERTY' ? 'IRI' : 'LITERAL',
              values: [],
              propertyDefinition: mainPropertyRowSchema,
            });
          }
        }

        if (mainPropertyRowsOfThisType.length) {
          ontologyTabContent.mainPropertyRowsOfDisplayedEntityByType[configuredTypeLocalName] = [
            ...(ontologyTabContent.mainPropertyRowsOfDisplayedEntityByType[configuredTypeLocalName] || []),
            ...mainPropertyRowsOfThisType
          ];
        }
      }
    }
  }

  attachOntologyDefinitionsAndBuildMainPropertyRows(ontologyCatalog: any, displayedEntity: any) {
      for (const entityProperty of displayedEntity.properties) {
          for (const ontologyCatalogEntry of Object.values(ontologyCatalog) as any[]) {
              for (const propertyDefinition of ontologyCatalogEntry.propertyDefinitions) {

                  if (entityProperty.predicateIri === propertyDefinition.iri) {

                      entityProperty.predicateLabel = propertyDefinition.label;
                      entityProperty.cardinality = propertyDefinition.cardinality;

                    if (propertyDefinition.rangeTypes?.length === 1) {
                        entityProperty.rangeIriOrIris = [propertyDefinition.rangeTypes[0].iri];
                        entityProperty.rangeLocalNameOrNames = [propertyDefinition.rangeTypes[0].localName];
                    } else if (propertyDefinition.rangeTypes?.length > 1) {
                        entityProperty.rangeIriOrIris = propertyDefinition.rangeTypes.map((range: any) => range.iri);
                        entityProperty.rangeLocalNameOrNames = propertyDefinition.rangeTypes.map((range: any) => range.localName);
                    } else {
                        entityProperty.rangeIriOrIris = null;
                        entityProperty.rangeLocalNameOrNames = null;
                    }

                      entityProperty.domainIri = propertyDefinition.domainIri;
                      entityProperty.domainLocalName = propertyDefinition.domainLocalName;
                      entityProperty.datatypeCategory = propertyDefinition.datatypeCategory;
                      entityProperty.datatypeIri = propertyDefinition.datatypeIri;
                  }
              }
          }
      }

      this.buildMainPropertyRowsOfDisplayedEntity(ontologyCatalog);

      console.log("DISPLAYED ENTITY WITH ONTOLOGY DEFINITIONS :", displayedEntity);
      console.log("ONTOLOGY TABS WITH MAIN PROPERTY ROWS :", this.ontologyTabContentByNamespace);
  }

  distributeEntityPropertiesIntoOntologyTabs(entityProperties : any[], ontologyCatalog : any) : void {

    this.ontologyTabContentByNamespace = {};
    for (const ontologyNamespace of Object.keys(ontologyCatalog)) {
      this.ontologyTabContentByNamespace[ontologyNamespace] = this.emptyOntologyTabContent();
    }


    for (const entityProperty of entityProperties) {

      for(const ontologyNamespace of Object.keys(ontologyCatalog)){
        if (isIriInNamespace(entityProperty.predicateIri, ontologyNamespace)){
          entityProperty.predicateLocalName = localNameOfIri(entityProperty.predicateIri);
          this.ontologyTabContentByNamespace[ontologyNamespace].otherPropertiesOfDisplayedEntity.push(entityProperty);
        }

      }
    }

    console.log("ONTOLOGY TABS WITH THE ENTITY'S PROPERTIES :" ,this.ontologyTabContentByNamespace);
  }

  /**
   * Pull rico:name out of the regular property lists so it can be rendered as
   * its own name field at the top of the form. The predicate's namespace
   * only ever matches the RiC-O entry filled by distributeEntityPropertiesIntoOntologyTabs(), so this
   * naturally shows up on the RiC-O tab only.
   */
  moveRicoNamePropertyToNameField(ontologyCatalog: any): void {

    for (const [ontologyNamespace, ontologyCatalogEntry] of Object.entries<any>(ontologyCatalog)) {

      const ontologyTabContent = this.ontologyTabContentOf(ontologyNamespace);
      const otherPropertiesOfDisplayedEntity: any[] = ontologyTabContent.otherPropertiesOfDisplayedEntity;
      const propertyDefinitionsOfOntology: any[] = ontologyCatalogEntry?.propertyDefinitions || [];

      let ricoNameProperty: any = null;

      // "Other properties" backing array
      const ricoNameIndexInOtherProperties = otherPropertiesOfDisplayedEntity.findIndex(
        (otherProperty: any) => otherProperty?.predicateIri === this.RICO_NAME_PROPERTY_IRI
      );
      if (ricoNameIndexInOtherProperties !== -1) {
        ricoNameProperty = otherPropertiesOfDisplayedEntity.splice(ricoNameIndexInOtherProperties, 1)[0];
      }

      // Defensive: if configuration.json ever lists `name` under mainProperties,
      // splice it out of there too so it is never rendered twice.
      const mainPropertyRowsByType = ontologyTabContent.mainPropertyRowsOfDisplayedEntityByType;
      if (mainPropertyRowsByType && typeof mainPropertyRowsByType === 'object') {
        for (const mainPropertyRowsOfOneType of Object.values<any>(mainPropertyRowsByType)) {
          if (!Array.isArray(mainPropertyRowsOfOneType)) {
            continue;
          }
          for (let index = mainPropertyRowsOfOneType.length - 1; index >= 0; index--) {
            if (mainPropertyRowsOfOneType[index]?.predicateIri === this.RICO_NAME_PROPERTY_IRI) {
              const [ricoNameRemovedFromMainPropertyRows] = mainPropertyRowsOfOneType.splice(index, 1);
              ricoNameProperty = ricoNameProperty || ricoNameRemovedFromMainPropertyRows;
            }
          }
        }
      }

      // Wherever the display lists put it, the entity's own rico:name is the one to show:
      // never create a second, empty rico:name next to an existing one (on save, the
      // empty one would overwrite the real name).
      if (!ricoNameProperty && isIriInNamespace(this.RICO_NAME_PROPERTY_IRI, ontologyNamespace)) {
        ricoNameProperty = (this.displayedEntity?.properties || []).find(
          (entityProperty: any) => entityProperty?.predicateIri === this.RICO_NAME_PROPERTY_IRI
        ) || null;
      }

      // The entity carries no rico:name triple (creation always sets one, but
      // imported entities may lack it) — render an empty, editable field.
      if (!ricoNameProperty && isIriInNamespace(this.RICO_NAME_PROPERTY_IRI, ontologyNamespace)) {
        const ricoNamePropertyDefinition = propertyDefinitionsOfOntology.find(
          (definition: any) => definition.iri === this.RICO_NAME_PROPERTY_IRI
        ) || {};

        ricoNameProperty = {
          predicateIri: this.RICO_NAME_PROPERTY_IRI,
          valueKind: 'LITERAL',
          predicateLocalName: localNameOfIri(this.RICO_NAME_PROPERTY_IRI),
          values: [{
            value: null, // not saved until the user types a name (saveDisplayedEntityToInternalSource drops null values)
            datatype: this.datatypeOfNewLiteralValue({ predicateIri: this.RICO_NAME_PROPERTY_IRI, values: [] }, ricoNamePropertyDefinition),
            languageTag: null,
            linkedEntityName: '',
            dataSourceKind: 'INTERNAL',
            isBeingEdited: true,
            dataSourceShortName: this.internalDataSourceShortName
          }],
          propertyDefinition: {
            iri: this.RICO_NAME_PROPERTY_IRI,
            label: ricoNamePropertyDefinition.label,
            cardinality: ricoNamePropertyDefinition.cardinality,
            rangeLocalNameOrNames: ricoNamePropertyDefinition.rangeTypes?.length === 1 ? ricoNamePropertyDefinition.rangeTypes[0].localName : null,
            rangeIriOrIris: ricoNamePropertyDefinition.rangeTypes?.length === 1 ? ricoNamePropertyDefinition.rangeTypes[0].iri : null,
            domainIri: ricoNamePropertyDefinition.domainIri,
            domainLocalName: ricoNamePropertyDefinition.domainLocalName,
            datatypeCategory: ricoNamePropertyDefinition.datatypeCategory,
            datatypeIri: ricoNamePropertyDefinition.datatypeIri,
          },
        };

        // Track it on the entity itself, otherwise saveDisplayedEntityToInternalSource() — which
        // serializes displayedEntity.properties — would not persist the name.
        if (this.displayedEntity?.properties) {
          this.displayedEntity.properties.push(ricoNameProperty);
        }
      }

      ontologyTabContent.namePropertyOfDisplayedEntity = ricoNameProperty;
    }
  }

  compareOntologiesRicoFirstThenByName = (
    firstOntology: KeyValue<string, any>,
    secondOntology: KeyValue<string, any>
  ): number => {
    const ricoNamespaceWithoutHash = 'https://www.ica.org/standards/RiC/ontology';

    if (firstOntology.key === ricoNamespaceWithoutHash) return -1;
    if (secondOntology.key === ricoNamespaceWithoutHash) return 1;

    return firstOntology.value.name.localeCompare(secondOntology.value.name);
  };


  private typeIrisWithAllSuperclasses(typeIris: Iterable<string>, ontologyCatalog: any): Set<string> {
    const directSuperclassesByTypeIri: Record<string, string[]> = {};
    for (const ontologyCatalogEntry of Object.values<any>(ontologyCatalog)) {
      const ontologyHierarchy = ontologyCatalogEntry?.superclassIrisByClassIri;
      if (ontologyHierarchy && typeof ontologyHierarchy === 'object') {
        Object.assign(directSuperclassesByTypeIri, ontologyHierarchy);
      }
    }

    const typeIrisAndSuperclasses = new Set<string>(typeIris);
    const typeIrisToVisit: string[] = [...typeIrisAndSuperclasses];

    while (typeIrisToVisit.length) {
      const visitedTypeIri = typeIrisToVisit.pop()!;
      const directSuperclassIris = directSuperclassesByTypeIri[visitedTypeIri];
      if (!directSuperclassIris) continue;

      for (const superclassIri of directSuperclassIris) {
        if (!typeIrisAndSuperclasses.has(superclassIri)) {
          typeIrisAndSuperclasses.add(superclassIri);
          typeIrisToVisit.push(superclassIri);
        }
      }
    }

    return typeIrisAndSuperclasses;
  }


  private emptyOntologyTabContent(): OntologyTabContent {
    return { namePropertyOfDisplayedEntity: null, mainPropertyRowsOfDisplayedEntityByType: {}, otherPropertiesOfDisplayedEntity: [] };
  }

  /** The content of one ontology tab, created empty if the tabs were not distributed yet. */
  private ontologyTabContentOf(ontologyNamespace: string): OntologyTabContent {
    return this.ontologyTabContentByNamespace[ontologyNamespace]
      ??= this.emptyOntologyTabContent();
  }

  ngOnInit(): void {
    console.log("Dialog data:", this.dialogData);
    this.dataSourceHttpService.findInternalDataSourceShortName().subscribe({
      next: internalDataSourceShortName => this.internalDataSourceShortName = internalDataSourceShortName,
      error: () => this.internalDataSourceShortName = null
    });
    if (this.initialEntityIri) {
      this.entityHttpService
        .getEntity(this.initialEntityIri)
        .subscribe({
          next: (loadedEntity) => {
            this.displayedEntity = loadedEntity;

            this.distributeEntityPropertiesIntoOntologyTabs(loadedEntity.properties, this.ontologyCatalog);
            this.buildTypeChips(loadedEntity.types, this.ontologyCatalog);

            // enrich the properties and build the displayed entity's main property rows
            this.attachOntologyDefinitionsAndBuildMainPropertyRows(this.ontologyCatalog, this.displayedEntity);

            // FINALLY pull rico:name out into its own name field
            this.moveRicoNamePropertyToNameField(this.ontologyCatalog);

            this.preloadRangeCandidatesOfActiveTab();
            this.changeDetectorRef.detectChanges();
          },
          error: (err) => console.error("ERROR:", err)
        });
    }

    this.ontologyTabsInDisplayOrder = Object.entries(this.ontologyCatalog)
    .map(([key, value]) => ({ key, value }))
    .sort(this.compareOntologiesRicoFirstThenByName);

    this.onOntologyTabSelected(0); // Select the first tab (Rico) by default
  }



  navigateBackInEntityHistory() {
    if (!this.entityNavigationHistory.isEmpty()) this.savePendingLiteralEditsThen(() => this.showPreviousEntityOfHistory());
  }

  private showPreviousEntityOfHistory() {
    if (!this.entityNavigationHistory.isEmpty()) {
      const previousDisplayedEntity = this.entityNavigationHistory.pop();
      this.redisplayEntityFromHistory(previousDisplayedEntity);
    }
  }

  redisplayEntityFromHistory(previousDisplayedEntity: any) {
    this.displayedEntity = previousDisplayedEntity;
    this.distributeEntityPropertiesIntoOntologyTabs(this.displayedEntity.properties, this.ontologyCatalog);
    this.buildTypeChips(this.displayedEntity.types, this.ontologyCatalog);
    this.attachOntologyDefinitionsAndBuildMainPropertyRows(this.ontologyCatalog, this.displayedEntity);
    this.moveRicoNamePropertyToNameField(this.ontologyCatalog);
    this.rangeCandidatesByCacheKey.clear();
    this.preloadRangeCandidatesOfActiveTab();
    this.changeDetectorRef.markForCheck();
  }

  /** Closes the editor, after saving the literal values still in edit mode (see savePendingLiteralEditsThen). */
  closeEntityEditor() {
    this.savePendingLiteralEditsThen(() => this.entityEditorDialogRef.close());
  }

  confirmAndDeleteDisplayedEntity() {
    if (!this.displayedEntity) return;

    const deletedEntityName = this.displayedEntityName;
    const confirmDialogRef = this.matDialog.open(ConfirmDialogComponent, {
      width: '460px',
      data: {
        title: 'Delete this entity?',
        message: 'Its statements in the internal data source are deleted. This cannot be undone.',
        details: [
          { label: 'Name', value: deletedEntityName },
          { label: 'IRI', value: this.displayedEntity.iri, isMonospace: true }
        ],
        confirmLabel: 'Delete',
        isDestructive: true
      } as ConfirmDialogData
    });

    confirmDialogRef.afterClosed().subscribe((confirmed: boolean) => {
      if (confirmed) {

        this.entityHttpService.deleteEntityFromInternalDataSource(this.displayedEntity.iri).subscribe({
          next: () => {
            this.showSnackbarMessage(`${deletedEntityName} deleted.`);
            this.closeEntityEditor();
          },
          error: (err : any) => {
            console.error('Delete failed:', err)
            this.showSnackbarMessage(`Could not delete ${deletedEntityName}.`);
          }
        });
      }
    });
  }

  /** Saves the internal part of the displayed entity; `onSaved` runs once the backend has accepted it. */
  saveDisplayedEntityToInternalSource(onSaved?: () => void): void {
    // One entry per predicate: the backend replaces a predicate's values entry by entry,
    // so two entries for the same predicate would let the last one erase the first.
    const internalValuesByPredicateIri = new Map<string, EntityProperty>();
    for (const entityProperty of (this.displayedEntity.properties || [])) {
      if (!entityProperty || !entityProperty.predicateIri || !entityProperty.valueKind) continue; // drop anything malformed/corrupted
      const internalValuesToSave = (entityProperty.values || [])
        .filter((value: any) => value && value.value != null && value.dataSourceKind != 'EXTERNAL')
        .filter((value: any) => entityProperty.valueKind !== 'LITERAL' || String(value.value).trim() !== '') // no empty literals
        .map((value: any) => this.literalPartsToSave(entityProperty.valueKind, value));
      const alreadyCollectedProperty = internalValuesByPredicateIri.get(entityProperty.predicateIri);
      if (alreadyCollectedProperty) {
        for (const valueToSave of internalValuesToSave) {
          if (!alreadyCollectedProperty.values.some(collectedValue => collectedValue.value === valueToSave.value && collectedValue.languageTag === valueToSave.languageTag && collectedValue.datatype === valueToSave.datatype)) {
            alreadyCollectedProperty.values.push(valueToSave);
          }
        }
      } else {
        internalValuesByPredicateIri.set(entityProperty.predicateIri, { predicateIri: entityProperty.predicateIri, valueKind: entityProperty.valueKind, values: internalValuesToSave });
      }
    }
    const propertiesToSave = [...internalValuesByPredicateIri.values()];

    const updateEntityRequest = {
      typeIris: this.typeChips
        .filter(typeChip => typeChip.dataSourceKind === 'INTERNAL')
        .map(typeChip => typeChip.iri),
      properties: propertiesToSave
    };

    console.log("ENTITY TO BE UPDATED : ", updateEntityRequest);

    this.entityHttpService.replaceInternalPartOfEntity(this.displayedEntity.iri, updateEntityRequest).subscribe({
      next: () => {
        this.showSnackbarMessage(`${this.displayedEntityName} updated.`);
        onSaved?.();
      },
      error: (err) => {
        console.error('Edit failed:', err);
        // the backend says why (e.g. a value that does not fit its datatype)
        this.showSnackbarMessage(backendErrorMessageOf(err, `Could not update ${this.displayedEntityName}.`));
      }
    });
  }


  onOntologyTabSelected(tabIndex: number) {
    const selectedOntologyTab = this.ontologyTabsInDisplayOrder[tabIndex];
    if (!selectedOntologyTab) {
      console.warn('Ontology not ready yet', tabIndex, this.ontologyTabsInDisplayOrder);
      return;
    }
    this.activeOntologyTab = selectedOntologyTab ;
    this.preloadRangeCandidatesOfActiveTab();
  }


  private predicateIrisAlreadyShownInOntologyTab(ontologyNamespace: string): Set<string> {
    const shownPredicateIris = new Set<string>();
    const ontologyTabContent = this.ontologyTabContentByNamespace[ontologyNamespace];

    // 0. rico:name, shown in its own field at the top
    if (ontologyTabContent?.namePropertyOfDisplayedEntity?.predicateIri) shownPredicateIris.add(ontologyTabContent.namePropertyOfDisplayedEntity.predicateIri);

    // 1. Predicates already shown in "main properties" for this entity (per type)
    const mainPropertyRowsByType = ontologyTabContent?.mainPropertyRowsOfDisplayedEntityByType;
    if (mainPropertyRowsByType && typeof mainPropertyRowsByType === 'object') {
      for (const mainPropertyRowsOfOneType of Object.values<any>(mainPropertyRowsByType)) {
        if (!Array.isArray(mainPropertyRowsOfOneType)) continue;
        for (const mainPropertyRow of mainPropertyRowsOfOneType) {
          const predicateIri = mainPropertyRow?.predicateIri || mainPropertyRow?.propertyDefinition?.iri;
          if (predicateIri) shownPredicateIris.add(predicateIri);
        }
      }
    }

    // 2. Predicates already shown in "other properties"
    const otherPropertiesOfDisplayedEntity = ontologyTabContent?.otherPropertiesOfDisplayedEntity;
    if (Array.isArray(otherPropertiesOfDisplayedEntity)) {
      for (const otherProperty of otherPropertiesOfDisplayedEntity) {
        if (otherProperty?.predicateIri) shownPredicateIris.add(otherProperty.predicateIri);
      }
    }

    return shownPredicateIris;
  }

  /** The properties offered by "Add property" depend on the entity's type in that ontology. */
  displayedEntityHasTypeInOntology(ontologyNamespace: string): boolean {
    return !!ontologyNamespace && this.typeChips.some(typeChip => !!typeChip.iri && isIriInNamespace(typeChip.iri, ontologyNamespace));
  }

  openPropertySelectorDialogToAddProperty(): void {
    if (!this.displayedEntityHasTypeInOntology(this.activeOntologyTab?.key)) return;
    const displayedEntityTypeIris = this.typeChips.map(typeChip => typeChip.iri);
    const typeIrisWithSuperclasses = this.typeIrisWithAllSuperclasses(displayedEntityTypeIris, this.ontologyCatalog);

    console.log("ENTITY TYPES : ", displayedEntityTypeIris);
    console.log("ENTITY TYPES WITH SUPERCLASSES : ", typeIrisWithSuperclasses);

    const predicateIrisAlreadyShown = this.predicateIrisAlreadyShownInOntologyTab(this.activeOntologyTab.key);

    const addablePropertyDefinitions = this.activeOntologyTab.value.propertyDefinitions.filter(
      (propertyDefinition: any) =>
        propertyDefinition.domainIri !== null &&
        typeIrisWithSuperclasses.has(propertyDefinition.domainIri) &&
        !predicateIrisAlreadyShown.has(propertyDefinition.iri)
    );


    const propertySelectorDialogRef = this.matDialog.open(PropertySelectorDialogComponent, {
      width: '600px',
      maxHeight: '85vh',
      data: {
        addablePropertyDefinitions: addablePropertyDefinitions,
        mainTypeIrisOfOntology: this.activeOntologyTab.value.mainTypeIris ?? [],
        hiddenPropertyLocalNames: this.activeOntologyTab.value.hiddenPropertyLocalNames
      } as PropertySelectorDialogData
    });

    propertySelectorDialogRef.afterClosed().subscribe((chosenPropertyDefinition: any) => {
      if (chosenPropertyDefinition && chosenPropertyDefinition.iri) {
        this.addEmptyValueForChosenProperty({
          ...chosenPropertyDefinition,
          dataSourceKind: 'INTERNAL',
          dataSourceShortName: this.internalDataSourceShortName
        });
      }
    });
  }

  private addEmptyValueForChosenProperty(chosenPropertyDefinition: any): void {
    if (!this.displayedEntity.properties) {
      this.displayedEntity.properties = [];
    }

    const predicateIri = chosenPropertyDefinition.iri;

    // Don't duplicate the property if it's already on the entity
    let existingPropertyOfEntity = this.displayedEntity.properties.find(
      (entityProperty: any) => entityProperty.predicateIri === predicateIri
    );

    const propertyKind = chosenPropertyDefinition.kind === 'OBJECT_PROPERTY' ? 'IRI' : 'LITERAL';

    if (existingPropertyOfEntity) {
      if (!existingPropertyOfEntity.values || existingPropertyOfEntity.values.length === 0) {
        existingPropertyOfEntity.values = [{
          value: null,
          datatype: propertyKind === 'LITERAL' ? this.datatypeOfNewLiteralValue(existingPropertyOfEntity ?? { predicateIri, values: [] }, chosenPropertyDefinition) : null,
          languageTag: null,
          linkedEntityName: '',
          dataSourceKind: 'INTERNAL',
          dataSourceShortName: this.internalDataSourceShortName
        }];
      } else {
        existingPropertyOfEntity.values.push({
          value: null,
          datatype: propertyKind === 'LITERAL' ? this.datatypeOfNewLiteralValue(existingPropertyOfEntity ?? { predicateIri, values: [] }, chosenPropertyDefinition) : null,
          languageTag: null,
          linkedEntityName: '',
          dataSourceKind: 'INTERNAL',
          dataSourceShortName: this.internalDataSourceShortName
        });
      }
    } else {
      let singleRangeIri = '';
      let singleRangeLocalName = '';
      if(chosenPropertyDefinition.rangeTypes && chosenPropertyDefinition.rangeTypes.length === 1){
        singleRangeIri = chosenPropertyDefinition.rangeTypes[0].iri;
        singleRangeLocalName = chosenPropertyDefinition.rangeTypes[0].localName;
      }
      console.log("RANGE IRI : ", singleRangeIri);

      this.displayedEntity.properties.push({
        predicateIri: predicateIri,
        valueKind: propertyKind,
        rangeIriOrIris : singleRangeIri,
        rangeLocalNameOrNames : singleRangeLocalName,
        values: [{
          value: null,
          datatype: propertyKind === 'LITERAL' ? this.datatypeOfNewLiteralValue(existingPropertyOfEntity ?? { predicateIri, values: [] }, chosenPropertyDefinition) : null,
          languageTag: null,
          linkedEntityName: '',
          dataSourceKind: 'INTERNAL',
          isBeingEdited : true,
          dataSourceShortName: this.internalDataSourceShortName
        }]
      });
    }

    // Rebuild derived views so the new property shows up correctly
    // (either among the main property rows of its type, or in the ontology's other properties)
    this.distributeEntityPropertiesIntoOntologyTabs(this.displayedEntity.properties, this.ontologyCatalog);
    this.attachOntologyDefinitionsAndBuildMainPropertyRows(this.ontologyCatalog, this.displayedEntity);
    this.moveRicoNamePropertyToNameField(this.ontologyCatalog);

    this.changeDetectorRef.markForCheck();
  }

  /** The range type IRIs of an object property (main property rows keep them in `schema`). */
  rangeTypeIrisOf(objectProperty: any): string[] {
    const rangeIriOrIris = objectProperty?.propertyDefinition?.rangeIriOrIris ?? objectProperty?.rangeIriOrIris;
    return (Array.isArray(rangeIriOrIris) ? rangeIriOrIris : [rangeIriOrIris]).filter((rangeTypeIri: any) => !!rangeTypeIri);
  }

  private rangeCandidatesCacheKey(objectProperty: any): string {
    return [...new Set(this.rangeTypeIrisOf(objectProperty))].sort().join(' ');
  }

  /** The range candidates of a property's drop-down, or undefined while never requested. */
  rangeCandidatesOf(objectProperty: any): RangeCandidates | undefined {
    return this.rangeCandidatesByCacheKey.get(this.rangeCandidatesCacheKey(objectProperty));
  }

  /** Loads a property's range candidates once per set of ranges. */
  loadRangeCandidatesOnce(objectProperty: any): void {
    const cacheKey = this.rangeCandidatesCacheKey(objectProperty);
    if (!cacheKey || this.rangeCandidatesByCacheKey.has(cacheKey)) return;
    const rangeCandidates: RangeCandidates = { isLoading: true, candidateGroupsByType: [], allCandidateEntities: [] };
    this.rangeCandidatesByCacheKey.set(cacheKey, rangeCandidates);
    this.entityHttpService.getEntitySummariesOfTypes(cacheKey.split(' '), true).subscribe({
      next: (candidateEntities) => {
        rangeCandidates.allCandidateEntities = candidateEntities;
        rangeCandidates.candidateGroupsByType = this.groupRangeCandidatesByMatchedType(candidateEntities);
        rangeCandidates.isLoading = false;
        this.changeDetectorRef.markForCheck();
      },
      error: (err) => {
        console.error("Error fetching the range candidates: ", err);
        rangeCandidates.isLoading = false;
        this.rangeCandidatesByCacheKey.delete(cacheKey); // retried on the next focus
      }
    });
  }

  /** Loads in advance the range candidates of the object properties of the active tab. */
  private preloadRangeCandidatesOfActiveTab(): void {
    if (!this.activeOntologyTab?.value || !this.displayedEntity) return;
    const activeOntologyTabContent = this.ontologyTabContentByNamespace[this.activeOntologyTab.key];
    const propertiesShownInActiveTab: any[] = [...(activeOntologyTabContent?.otherPropertiesOfDisplayedEntity ?? [])];
    for (const mainPropertyRowsOfOneType of Object.values<any>(activeOntologyTabContent?.mainPropertyRowsOfDisplayedEntityByType ?? {})) {
      if (Array.isArray(mainPropertyRowsOfOneType)) propertiesShownInActiveTab.push(...mainPropertyRowsOfOneType);
    }
    for (const shownProperty of propertiesShownInActiveTab) {
      if (shownProperty?.valueKind === 'IRI') this.loadRangeCandidatesOnce(shownProperty);
    }
  }

  /**
   * Groups range candidates by their own asserted type(s) among those matched by the query
   * (`matchedTypeIris`, set by the backend), sorted alphabetically by type label. An entity
   * asserted with several matching types appears once per matching group.
   */
  private groupRangeCandidatesByMatchedType(candidateEntities: EntitySummary[]): RangeCandidateGroup[] {
    const candidateGroupsByTypeIri = new Map<string, RangeCandidateGroup>();

    for (const candidateEntity of candidateEntities) {
      const matchedTypeIris: string[] = candidateEntity.matchedTypeIris && candidateEntity.matchedTypeIris.length
        ? candidateEntity.matchedTypeIris
        : [''];

      for (const typeIri of matchedTypeIris) {
        if (!candidateGroupsByTypeIri.has(typeIri)) {
          candidateGroupsByTypeIri.set(typeIri, {
            typeIri,
            typeLabel: typeIri ? localNameOfIri(typeIri) : 'Other',
            candidateEntities: []
          });
        }
        candidateGroupsByTypeIri.get(typeIri)!.candidateEntities.push(candidateEntity);
      }
    }

    return Array.from(candidateGroupsByTypeIri.values()).sort((firstGroup, secondGroup) => firstGroup.typeLabel.localeCompare(secondGroup.typeLabel));
  }

  looksLikeLocalFilePath(text: string): boolean {

    if (!text) return false;

    const windowsDrivePathPattern = /^[a-zA-Z]:\\.*$/;             // C:\...
    const windowsUncPathPattern = /^\\\\[^\\]+\\[^\\]+/;           // \\Server\Share
    const unixPathPattern = /^\/(Users|home|tmp|var|etc|opt)/;     // /Users/... or /home/...
    const fileUrlPattern = /^file:\/\/\/.+/;                       // file:///...

    return (
      windowsDrivePathPattern.test(text) ||
      windowsUncPathPattern.test(text) ||
      unixPathPattern.test(text) ||
      fileUrlPattern.test(text)
    );
  }

  /** Previews the file a file link points to; for an internal value, the chosen file replaces it. */
  openFileViewerForFileLink(fileLinkValue: any, filePath: string) {
    if (!filePath ) return ;
    const isInternalValue = fileLinkValue.dataSourceKind === 'INTERNAL';

    const fileViewerDialogRef = this.matDialog.open(FileViewerComponent, {
      width: '1000px',
      maxWidth: '95vw',
      data: { path: filePath, readOnly: !isInternalValue }
    });

    fileViewerDialogRef.afterClosed().subscribe((chosenFilePath) => {
      if (isInternalValue && chosenFilePath && chosenFilePath !== fileLinkValue.value) {
        fileLinkValue.value = chosenFilePath;
        this.saveDisplayedEntityToInternalSource();
        this.changeDetectorRef.markForCheck();
      }
    });
  }

}
