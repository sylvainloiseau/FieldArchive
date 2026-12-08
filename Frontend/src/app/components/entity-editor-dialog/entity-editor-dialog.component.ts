import { Component, OnInit, Inject, inject, ChangeDetectorRef } from '@angular/core';
import { CommonModule, KeyValue } from '@angular/common';
import { FormsModule } from '@angular/forms';
import {MatTabsModule} from '@angular/material/tabs';

import {GestionRessourcesService} from '../../services/gestion-ressources.service';
import { MatDialogModule, MatDialogRef, MatDialog, MAT_DIALOG_DATA } from '@angular/material/dialog';

import { Stack } from '../../shared/utils/stack';
import { ConfirmDialogComponent, ConfirmDialogData } from '../../shared/ui/confirm-dialog.component';
import { SourceBadgeComponent } from '../../shared/ui/source-badge.component';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';

import { FileViewerComponent } from '../file-viewer/file-viewer.component';
import { CreateEntityComponent } from '../create-entity/create-entity.component';
import {RicoPropertiesComponent} from '../rico-properties/rico-properties.component';
import { RangeSelectionDialogComponent } from '../range-selection-dialog/range-selection-dialog.component';

import {MatChipsModule} from '@angular/material/chips';
import {MatButtonModule} from '@angular/material/button';
import {MatTooltipModule} from '@angular/material/tooltip';
import {MatProgressSpinnerModule} from '@angular/material/progress-spinner';

import { TypeChip, ontologyNamespaceOfType } from '../../models/type-chip.model';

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
  candidateEntities: any[];
}

/** The entities offered by the drop-down of an object property, loaded once per set of ranges. */
interface RangeCandidates {
  isLoading: boolean;
  candidateGroupsByType: RangeCandidateGroup[];
  allCandidateEntities: any[];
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

  private gestionRessourcesService = inject(GestionRessourcesService);
  private changeDetectorRef = inject(ChangeDetectorRef);
  private matDialog = inject(MatDialog);
  private snackBar = inject(MatSnackBar);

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
  }

  // Save the edited value of a literal property; a blank value is removed rather than saved
  finishLiteralValueEditingAndSave(literalValue: any, propertyOfValue?: any): void {
    literalValue.isBeingEdited = false;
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
      literalValue.isBeingEdited = true;
    }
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
      const labelProperty = (this.displayedEntity?.properties ?? []).find((entityProperty: any) => entityProperty?.predicate === labelPredicateIri);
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

    const typeSelectorDialogRef = this.matDialog.open(CreateEntityComponent, {
      width: '600px',
      data: {
        types: currentTypeChips,
        ontologiesData: this.ontologyCatalog,
        update : true
      }
    });
    typeSelectorDialogRef.afterClosed().subscribe((editedTypeChips: TypeChip[] | undefined) => {
      if (editedTypeChips) {
        console.log('Received from child:', editedTypeChips);
        this.typeChips = editedTypeChips;
        this.saveDisplayedEntityToInternalSource();
      }
    });
  }


  trackRangeCandidateByIri(index: number, rangeCandidate: { iri: string; label: string }): string {
    return rangeCandidate.iri;
  }

  /** A new empty value can be added once every existing value of the property is filled in. */
  canAddEmptyLiteralValue(literalProperty : any) : boolean {
    return !literalProperty.values.some((existingValue: any) => this.isBlankValue(existingValue.value));
  }

  addEmptyLiteralValue(literalProperty: any) {
    literalProperty.values.push({kind : 'literal', lang : null, value : '', source : 'internal', isBeingEdited: true, datatype : "http://www.w3.org/2001/XMLSchema#string"});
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

    this.addLinkedEntityValue(objectProperty, chosenRangeCandidate.iri, chosenRangeCandidate.label);
    this.saveDisplayedEntityToInternalSource();
  }

  /** Adds a link to an entity as a new internal value of an object property. */
  private addLinkedEntityValue(objectProperty: any, linkedEntityIri: string, linkedEntityName: string): void {
    const newLinkedEntityValue = {
      kind: 'iri',
      value: linkedEntityIri,
      name: linkedEntityName,
      datatype: null,
      lang: null,
      source: 'internal',
      datasourceShortName: 'internal'
    };

    // The predicate may already be in the entity (then it is the object on screen)
    const existingPropertyOfEntity = this.displayedEntity.properties.find(
      (entityProperty: any) => entityProperty.predicate === objectProperty.predicate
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
    if (valueText.trim() === '' || (valueToDelete.isBeingEdited && propertyOfValue.kind === 'literal')) {
      propertyOfValue.values = propertyOfValue.values.filter((value: any) => value !== valueToDelete);
      return
    }

    const propertyLabelForConfirmation = propertyOfValue.predicateLocalName ?? propertyOfValue.schema?.label ?? this.localNameOfIri(propertyOfValue.predicate);
    const confirmDialogRef = this.matDialog.open(ConfirmDialogComponent, {
      width: '460px',
      data: {
        title: 'Delete this value?',
        message: 'The value is removed from the internal data source.',
        details: [
          { label: 'Entity', value: this.displayedEntityName },
          { label: 'Property', value: propertyLabelForConfirmation },
          { label: 'Value', value: valueToDelete?.name || valueText }
        ],
        confirmLabel: 'Delete',
        warn: true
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
  const rangeLocalNameOrNames = objectProperty.schema?.rangeLocalNameOrNames ?? objectProperty.rangeLocalNameOrNames;
  const rangeTypeLocalNames: string[] = Array.isArray(rangeLocalNameOrNames) ? rangeLocalNameOrNames : [rangeLocalNameOrNames];

  if (!rangeTypeIris.length || !rangeTypeIris[0]) return;

  // Multiple possible types -> let the user pick one first
  if (rangeTypeIris.length > 1) {
    const rangeTypeChoices = rangeTypeIris.map((rangeTypeIri, index) => ({
      uri: rangeTypeIri,
      localName: rangeTypeLocalNames[index] || this.localNameOfIri(rangeTypeIri)
    }));

    const rangeTypeChoiceDialogRef = this.matDialog.open(RangeSelectionDialogComponent, {
      width: '450px',
      data: { ranges: rangeTypeChoices }
    });

    rangeTypeChoiceDialogRef.afterClosed().subscribe((chosenRangeType: any) => {
      if (chosenRangeType?.uri) {
        this.openTypeSelectorDialogToCreateLinkedEntity(chosenRangeType.uri, objectProperty);
      }
    });
    return;
  }

  // Single possible type -> go straight to entity creation
  this.openTypeSelectorDialogToCreateLinkedEntity(rangeTypeIris[0], objectProperty);
}

private openTypeSelectorDialogToCreateLinkedEntity(rangeTypeIri: string, objectProperty: any): void {
  this.matDialog.open(CreateEntityComponent, {
    width: '600px',
    data: {
      fullType: rangeTypeIri,
      ontologiesData: this.ontologyCatalog
    }
  }).afterClosed().subscribe((createdEntity: any) => {
    // the dialog closes with the created entity (RdfEntityDto) on success
    if (!createdEntity?.iri) return;
    const createdEntityNameProperty = (createdEntity.properties ?? []).find((entityProperty: any) => entityProperty.predicate === this.RICO_NAME_PROPERTY_IRI);
    const createdEntityName = createdEntityNameProperty?.values?.[0]?.value ?? createdEntity.iri;
    this.rangeCandidatesByCacheKey.clear();
    this.addLinkedEntityValue(objectProperty, createdEntity.iri, createdEntityName);
    this.saveDisplayedEntityToInternalSource();
    this.preloadRangeCandidatesOfActiveTab();
  });
}



  navigateToEntity(entityIri : string) {
    if (entityIri) {
      this.entityNavigationHistory.push(this.displayedEntity);
      this.gestionRessourcesService.getEntityDetails(entityIri).subscribe({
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

  }

  localNameOfIri(iri :string ) : string {
    if (iri.includes('#')) return iri.substring(iri.lastIndexOf('#') + 1)
    else if (iri.includes('/')) return iri.substring(iri.lastIndexOf('/') + 1);
    else return iri;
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
          ? ontologyCatalog[ontologyNamespace].name + ":" + this.localNameOfIri(typeIri)
          : this.localNameOfIri(typeIri),
        "iri": typeIri,
        "source": entityType.source,
        "datasourceShortName": entityType.datasourceShortName,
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
      || (predicateIriOrLocalName === 'name' && this.RICO_NAME_PROPERTY_IRI.startsWith(ontologyNamespace));
  }

  /**
   * Local names of the displayed entity's types in one ontology, plus those of their superclasses:
   * a rico:Person gets the main properties configured for rico:Agent.
   */
  private localNamesOfDisplayedEntityTypesAndSuperclassesInOntology(ontologyNamespace: string, ontologyCatalog: any): Set<string> {
    const typeIrisAndSuperclasses = this.typeIrisWithAllSuperclasses(this.typeChips.map(typeChip => typeChip.iri), ontologyCatalog);
    const typeLocalNames = new Set<string>();
    for (const typeIri of typeIrisAndSuperclasses) {
      if (typeIri.startsWith(ontologyNamespace)) typeLocalNames.add(this.localNameOfIri(typeIri));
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

      const configuredMainPropertiesByType = ontologyCatalogEntry?.mainProperties;
      const propertyDefinitionsOfOntology: any[] = ontologyCatalogEntry?.properties?.value || [];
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
        const configuredTypeLocalName = this.localNameOfIri(configuredTypeKey);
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
            definition.uri === configuredPredicateIriOrLocalName ||
            this.localNameOfIri(definition.uri) === configuredPredicateIriOrLocalName
          ) || {};

          const predicateIri = propertyDefinition.uri || configuredPredicateIriOrLocalName;
          if (predicateIrisAlreadyPlaced.has(predicateIri)) {
            continue;
          }
          predicateIrisAlreadyPlaced.add(predicateIri);

          let existingPropertyOfEntity: any = null;
          let existingPropertyIndex = -1;

          for (let index = 0; index < otherPropertiesOfDisplayedEntity.length; index++) {
            const candidateProperty = otherPropertiesOfDisplayedEntity[index];
            const candidatePredicateLocalName = this.localNameOfIri(candidateProperty.predicate);
            if (candidateProperty.predicate === configuredPredicateIriOrLocalName || candidatePredicateLocalName === configuredPredicateIriOrLocalName) {
              existingPropertyOfEntity = candidateProperty;
              existingPropertyIndex = index;
              break;
            }
          }

          if (existingPropertyIndex !== -1) {
            otherPropertiesOfDisplayedEntity.splice(existingPropertyIndex, 1);
          }

          // Derive rangeIriOrIris / rangeLocalNameOrNames from propertyDefinition.ranges — same
          // logic attachOntologyDefinitionsAndBuildMainPropertyRows() already uses for "other properties".
          let rangeIriOrIris: any = null;
          let rangeLocalNameOrNames: any = null;
          if (propertyDefinition.ranges?.length === 1) {
            rangeIriOrIris = propertyDefinition.ranges[0].uri;
            rangeLocalNameOrNames = propertyDefinition.ranges[0].localName;
          } else if (propertyDefinition.ranges?.length > 1) {
            rangeIriOrIris = propertyDefinition.ranges.map((range: any) => range.uri);
            rangeLocalNameOrNames = propertyDefinition.ranges.map((range: any) => range.localName);
          }

          const mainPropertyRowSchema = {
            uri: predicateIri,
            label: propertyDefinition.label,
            cardinality: propertyDefinition.cardinality,
            rangeLocalNameOrNames,
            rangeIriOrIris,
            domainUri: propertyDefinition.domainUri,
            domainLocalName: propertyDefinition.domainLocalName,
            datatypeCategory: propertyDefinition.datatypeCategory,
            datatypeUri: propertyDefinition.datatypeUri,
          };

          if (existingPropertyOfEntity) {
            existingPropertyOfEntity.schema = mainPropertyRowSchema;
            mainPropertyRowsOfThisType.push(existingPropertyOfEntity);
          } else {
            // No existing value yet — a placeholder with a real predicate, so it's tracked from the start.
            mainPropertyRowsOfThisType.push({
              predicate: predicateIri,
              kind: propertyDefinition.kind === 'OBJECT_PROPERTY' ? 'iri' : 'literal',
              values: [],
              schema: mainPropertyRowSchema,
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
              for (const propertyDefinition of ontologyCatalogEntry.properties.value) {

                  if (entityProperty.predicate === propertyDefinition.uri) {

                      entityProperty.predicateLabel = propertyDefinition.label;
                      entityProperty.cardinality = propertyDefinition.cardinality;

                    if (propertyDefinition.ranges?.length === 1) {
                        entityProperty.rangeIriOrIris = [propertyDefinition.ranges[0].uri];
                        entityProperty.rangeLocalNameOrNames = [propertyDefinition.ranges[0].localName];
                    } else if (propertyDefinition.ranges?.length > 1) {
                        entityProperty.rangeIriOrIris = propertyDefinition.ranges.map((range: any) => range.uri);
                        entityProperty.rangeLocalNameOrNames = propertyDefinition.ranges.map((range: any) => range.localName);
                    } else {
                        entityProperty.rangeIriOrIris = null;
                        entityProperty.rangeLocalNameOrNames = null;
                    }

                      entityProperty.domainUri = propertyDefinition.domainUri;
                      entityProperty.domainLocalName = propertyDefinition.domainLocalName;
                      entityProperty.datatypeCategory = propertyDefinition.datatypeCategory;
                      entityProperty.datatypeUri = propertyDefinition.datatypeUri;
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
        if (entityProperty.predicate.startsWith(ontologyNamespace)){
          entityProperty.predicateLocalName = this.localNameOfIri(entityProperty.predicate);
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
      const propertyDefinitionsOfOntology: any[] = ontologyCatalogEntry?.properties?.value || [];

      let ricoNameProperty: any = null;

      // "Other properties" backing array
      const ricoNameIndexInOtherProperties = otherPropertiesOfDisplayedEntity.findIndex(
        (otherProperty: any) => otherProperty?.predicate === this.RICO_NAME_PROPERTY_IRI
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
            if (mainPropertyRowsOfOneType[index]?.predicate === this.RICO_NAME_PROPERTY_IRI) {
              const [ricoNameRemovedFromMainPropertyRows] = mainPropertyRowsOfOneType.splice(index, 1);
              ricoNameProperty = ricoNameProperty || ricoNameRemovedFromMainPropertyRows;
            }
          }
        }
      }

      // Wherever the display lists put it, the entity's own rico:name is the one to show:
      // never create a second, empty rico:name next to an existing one (on save, the
      // empty one would overwrite the real name).
      if (!ricoNameProperty && this.RICO_NAME_PROPERTY_IRI.startsWith(ontologyNamespace)) {
        ricoNameProperty = (this.displayedEntity?.properties || []).find(
          (entityProperty: any) => entityProperty?.predicate === this.RICO_NAME_PROPERTY_IRI
        ) || null;
      }

      // The entity carries no rico:name triple (creation always sets one, but
      // imported entities may lack it) — render an empty, editable field.
      if (!ricoNameProperty && this.RICO_NAME_PROPERTY_IRI.startsWith(ontologyNamespace)) {
        const ricoNamePropertyDefinition = propertyDefinitionsOfOntology.find(
          (definition: any) => definition.uri === this.RICO_NAME_PROPERTY_IRI
        ) || {};

        ricoNameProperty = {
          predicate: this.RICO_NAME_PROPERTY_IRI,
          kind: 'literal',
          predicateLocalName: this.localNameOfIri(this.RICO_NAME_PROPERTY_IRI),
          values: [{
            value: null, // not saved until the user types a name (saveDisplayedEntityToInternalSource drops null values)
            datatype: ricoNamePropertyDefinition.datatypeUri ?? 'http://www.w3.org/2001/XMLSchema#string',
            lang: null,
            name: '',
            source: 'internal',
            isBeingEdited: true,
            datasourceShortName: 'internal'
          }],
          schema: {
            uri: this.RICO_NAME_PROPERTY_IRI,
            label: ricoNamePropertyDefinition.label,
            cardinality: ricoNamePropertyDefinition.cardinality,
            rangeLocalNameOrNames: ricoNamePropertyDefinition.ranges?.length === 1 ? ricoNamePropertyDefinition.ranges[0].localName : null,
            rangeIriOrIris: ricoNamePropertyDefinition.ranges?.length === 1 ? ricoNamePropertyDefinition.ranges[0].uri : null,
            domainUri: ricoNamePropertyDefinition.domainUri,
            domainLocalName: ricoNamePropertyDefinition.domainLocalName,
            datatypeCategory: ricoNamePropertyDefinition.datatypeCategory,
            datatypeUri: ricoNamePropertyDefinition.datatypeUri,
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
      const ontologyHierarchy = ontologyCatalogEntry?.hierarchy?.value;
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
    if (this.initialEntityIri) {
      this.gestionRessourcesService
        .getEntityDetails(this.initialEntityIri)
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

  closeEntityEditor() {
    this.entityEditorDialogRef.close();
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
          { label: 'IRI', value: this.displayedEntity.iri, mono: true }
        ],
        confirmLabel: 'Delete',
        warn: true
      } as ConfirmDialogData
    });

    confirmDialogRef.afterClosed().subscribe((confirmed: boolean) => {
      if (confirmed) {

        this.gestionRessourcesService.deleteEntity(this.displayedEntity.iri).subscribe({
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

  saveDisplayedEntityToInternalSource(): void {
    // One entry per predicate: the backend replaces a predicate's values entry by entry,
    // so two entries for the same predicate would let the last one erase the first.
    const internalValuesByPredicateIri = new Map<string, { predicate: string; kind: string; values: any[] }>();
    for (const entityProperty of (this.displayedEntity.properties || [])) {
      if (!entityProperty || !entityProperty.predicate || !entityProperty.kind) continue; // drop anything malformed/corrupted
      const internalValuesToSave = (entityProperty.values || [])
        .filter((value: any) => value && value.value != null && value.source != 'external')
        .filter((value: any) => entityProperty.kind !== 'literal' || String(value.value).trim() !== '') // no empty literals
        .map((value: any) => ({
          value: value.value,
          datatype: value.datatype ?? null,
          lang: value.lang ?? null
        }));
      const alreadyCollectedProperty = internalValuesByPredicateIri.get(entityProperty.predicate);
      if (alreadyCollectedProperty) {
        for (const valueToSave of internalValuesToSave) {
          if (!alreadyCollectedProperty.values.some(collectedValue => collectedValue.value === valueToSave.value && collectedValue.lang === valueToSave.lang && collectedValue.datatype === valueToSave.datatype)) {
            alreadyCollectedProperty.values.push(valueToSave);
          }
        }
      } else {
        internalValuesByPredicateIri.set(entityProperty.predicate, { predicate: entityProperty.predicate, kind: entityProperty.kind, values: internalValuesToSave });
      }
    }
    const propertiesToSave = [...internalValuesByPredicateIri.values()];

    const updateEntityRequest = {
      types: this.typeChips
        .filter(typeChip => typeChip.source === 'internal')
        .map(typeChip => typeChip.iri),
      properties: propertiesToSave
    };

    console.log("ENTITY TO BE UPDATED : ", updateEntityRequest);

    this.gestionRessourcesService.editEntity(this.displayedEntity.iri, updateEntityRequest).subscribe({
      next: () => {
        this.showSnackbarMessage(`${this.displayedEntityName} updated.`);
      },
      error: (err) => {
        console.error('Edit failed:', err);
        this.showSnackbarMessage(`Could not update ${this.displayedEntityName}.`);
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
    if (ontologyTabContent?.namePropertyOfDisplayedEntity?.predicate) shownPredicateIris.add(ontologyTabContent.namePropertyOfDisplayedEntity.predicate);

    // 1. Predicates already shown in "main properties" for this entity (per type)
    const mainPropertyRowsByType = ontologyTabContent?.mainPropertyRowsOfDisplayedEntityByType;
    if (mainPropertyRowsByType && typeof mainPropertyRowsByType === 'object') {
      for (const mainPropertyRowsOfOneType of Object.values<any>(mainPropertyRowsByType)) {
        if (!Array.isArray(mainPropertyRowsOfOneType)) continue;
        for (const mainPropertyRow of mainPropertyRowsOfOneType) {
          const predicateIri = mainPropertyRow?.predicate || mainPropertyRow?.schema?.uri;
          if (predicateIri) shownPredicateIris.add(predicateIri);
        }
      }
    }

    // 2. Predicates already shown in "other properties"
    const otherPropertiesOfDisplayedEntity = ontologyTabContent?.otherPropertiesOfDisplayedEntity;
    if (Array.isArray(otherPropertiesOfDisplayedEntity)) {
      for (const otherProperty of otherPropertiesOfDisplayedEntity) {
        if (otherProperty?.predicate) shownPredicateIris.add(otherProperty.predicate);
      }
    }

    return shownPredicateIris;
  }

  /** The properties offered by "Add property" depend on the entity's type in that ontology. */
  displayedEntityHasTypeInOntology(ontologyNamespace: string): boolean {
    return !!ontologyNamespace && this.typeChips.some(typeChip => typeChip.iri?.startsWith(ontologyNamespace));
  }

  openPropertySelectorDialogToAddProperty(): void {
    if (!this.displayedEntityHasTypeInOntology(this.activeOntologyTab?.key)) return;
    const displayedEntityTypeIris = this.typeChips.map(typeChip => typeChip.iri);
    const typeIrisWithSuperclasses = this.typeIrisWithAllSuperclasses(displayedEntityTypeIris, this.ontologyCatalog);

    console.log("ENTITY TYPES : ", displayedEntityTypeIris);
    console.log("ENTITY TYPES WITH SUPERCLASSES : ", typeIrisWithSuperclasses);

    const predicateIrisAlreadyShown = this.predicateIrisAlreadyShownInOntologyTab(this.activeOntologyTab.key);

    const addablePropertyDefinitions = this.activeOntologyTab.value.properties.value.filter(
      (propertyDefinition: any) =>
        propertyDefinition.domainUri !== null &&
        typeIrisWithSuperclasses.has(propertyDefinition.domainUri) &&
        !predicateIrisAlreadyShown.has(propertyDefinition.uri)
    );


    const propertySelectorDialogRef = this.matDialog.open(RicoPropertiesComponent, {
      width: '600px',
      maxHeight: '85vh',
      data: {
        predicates: addablePropertyDefinitions,
        predefinedRanges: this.activeOntologyTab.value.mainTypes?.value ?? [],
        removeProperty : this.activeOntologyTab.value.removeProperty,
        hierarchy: this.activeOntologyTab.value.hierarchy

      }
    });

    propertySelectorDialogRef.afterClosed().subscribe((chosenPropertyDefinition: any) => {
      if (chosenPropertyDefinition && chosenPropertyDefinition.uri) {
        this.addEmptyValueForChosenProperty({
          ...chosenPropertyDefinition,
          source: 'internal',
          datasourceShortName: 'internal'
        });
      }
    });
  }

  private addEmptyValueForChosenProperty(chosenPropertyDefinition: any): void {
    if (!this.displayedEntity.properties) {
      this.displayedEntity.properties = [];
    }

    const predicateIri = chosenPropertyDefinition.uri;

    // Don't duplicate the property if it's already on the entity
    let existingPropertyOfEntity = this.displayedEntity.properties.find(
      (entityProperty: any) => entityProperty.predicate === predicateIri
    );

    const propertyKind = chosenPropertyDefinition.kind === 'OBJECT_PROPERTY' ? 'iri' : 'literal';

    if (existingPropertyOfEntity) {
      if (!existingPropertyOfEntity.values || existingPropertyOfEntity.values.length === 0) {
        existingPropertyOfEntity.values = [{
          value: null,
          datatype: chosenPropertyDefinition.datatypeUri ?? null,
          lang: null,
          name: '',
          source: 'internal',
          datasourceShortName: 'internal'
        }];
      } else {
        existingPropertyOfEntity.values.push({
          value: null,
          datatype: chosenPropertyDefinition.datatypeUri ?? null,
          lang: null,
          name: '',
          source: 'internal',
          datasourceShortName: 'internal'
        });
      }
    } else {
      let singleRangeIri = '';
      let singleRangeLocalName = '';
      if(chosenPropertyDefinition.ranges && chosenPropertyDefinition.ranges.length === 1){
        singleRangeIri = chosenPropertyDefinition.ranges[0].uri;
        singleRangeLocalName = chosenPropertyDefinition.ranges[0].localName;
      }
      console.log("RANGE IRI : ", singleRangeIri);

      this.displayedEntity.properties.push({
        predicate: predicateIri,
        kind: propertyKind,
        rangeIriOrIris : singleRangeIri,
        rangeLocalNameOrNames : singleRangeLocalName,
        values: [{
          value: null,
          datatype: chosenPropertyDefinition.datatypeUri ?? null,
          lang: null,
          name: '',
          source: 'internal',
          isBeingEdited : true,
          datasourceShortName: 'internal'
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
    const rangeIriOrIris = objectProperty?.schema?.rangeIriOrIris ?? objectProperty?.rangeIriOrIris;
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
    this.gestionRessourcesService.getAllEntitiesByType(cacheKey.split(' '), true).subscribe({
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
      if (shownProperty?.kind === 'iri') this.loadRangeCandidatesOnce(shownProperty);
    }
  }

  /**
   * Groups range candidates by their own asserted type(s) among those matched by the query
   * (`matchedTypes`, set by the backend), sorted alphabetically by type label. An entity
   * asserted with several matching types appears once per matching group.
   */
  private groupRangeCandidatesByMatchedType(candidateEntities: any[]): RangeCandidateGroup[] {
    const candidateGroupsByTypeIri = new Map<string, RangeCandidateGroup>();

    for (const candidateEntity of candidateEntities) {
      const matchedTypeIris: string[] = candidateEntity.matchedTypes && candidateEntity.matchedTypes.length
        ? candidateEntity.matchedTypes
        : [''];

      for (const typeIri of matchedTypeIris) {
        if (!candidateGroupsByTypeIri.has(typeIri)) {
          candidateGroupsByTypeIri.set(typeIri, {
            typeIri,
            typeLabel: typeIri ? this.localNameOfIri(typeIri) : 'Other',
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
    const isInternalValue = fileLinkValue.source === 'internal';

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
