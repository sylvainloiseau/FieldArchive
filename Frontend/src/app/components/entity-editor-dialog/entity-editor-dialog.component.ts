import { Component, OnInit, Inject, inject, ChangeDetectorRef } from '@angular/core';
import { Subscription } from 'rxjs';
import { filter } from 'rxjs/operators';
import { CommonModule, KeyValue } from '@angular/common';
import { Router } from '@angular/router';
import { MatTabsModule } from '@angular/material/tabs';
import { MatDialogModule, MatDialogRef, MatDialog, MAT_DIALOG_DATA } from '@angular/material/dialog';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { MatChipsModule } from '@angular/material/chips';
import { MatButtonModule } from '@angular/material/button';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';

import { EntityHttpService } from '../../services/entity-http.service';
import { DataSourceHttpService } from '../../services/data-source-http.service';
import { Stack } from '../../shared/utils/stack';
import { ConfirmDialogComponent, ConfirmDialogData } from '../../shared/ui/confirm-dialog.component';
import { SourceBadgeComponent } from '../../shared/ui/source-badge.component';
import { TypeSelectorDialogComponent, TypeSelectorDialogData } from '../type-selector-dialog/type-selector-dialog.component';
import { PropertySelectorDialogComponent, PropertySelectorDialogData, PropertySelectorDialogResult } from '../property-selector-dialog/property-selector-dialog.component';
import { RelationClass } from '../../models/ontology-catalog.model';
import {
  RELATION_HAS_SOURCE_IRI, RELATION_HAS_TARGET_IRI, isEntirelyInternal, relationClassOfDirectProperty, relationClassOfEntityTypes, relationClassesOfferedForTypes,
  relationDisplayNameOf, relationValuedPropertyIrisOfCatalog
} from '../../shared/utils/relation-classes';
import { TypeChip } from '../../models/type-chip.model';
import { ontologyNamespaceOfType } from '../../shared/utils/ontology-catalog';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';
import { fileNameOf } from '../../shared/utils/file-paths';
import { isIriInNamespace, localNameOfIri } from '../../shared/utils/iri-names';
import { ChangedLiteralValue, EditableEntity, literalProblemOf } from './editable-entity';
import {
  PropertySheet, PropertySheetOptions, UNKNOWN_ONTOLOGIES_TAB_KEY, addablePropertyDefinitionsOf, allRowsOfPropertySheet, buildPropertySheets,
  datatypeOfNewLiteralValue, emptyPropertySheet, hasMainPropertyRows, isBlankValue, predicateIrisOfRows, typeIrisWithAllSuperclasses,
  unknownOntologyNamespaceOf, unknownOntologyPropertyLabelOf, valueKindOfNewValuesOf
} from './property-sheet';
import {
  INCOMING_STATEMENT_PAGE_SIZE, IncomingPropertyRow, buildIncomingPropertyRowsByTab, incomingStatementsOfDeletedEntity, withNextIncomingStatementPage
} from './incoming-statement-rows';
import { EntityFile } from '../../models/folder-item.model';
import { EntityFilesBlockComponent } from './entity-files-block/entity-files-block.component';
import { IncomingPropertyRowComponent } from './incoming-property-row/incoming-property-row.component';
import { DirectLinkConversionRequest, PropertyRowComponent, cancelLiteralValueEditing } from './property-row/property-row.component';
import {
  RelationBullet, RelationRow, RelationRowsOfTab, allRelationRowsOfTab, buildRelationRows, emptyRelationRowsOfTab, relationEntitySheetOptions
} from './relation-rows';
import { RelationRowComponent } from './relation-row/relation-row.component';
import { RangeCandidatesService } from './range-candidates.service';

/** What EntityEditorDialogService passes to the entity editor. */
export interface EntityEditorDialogData {
  /** The ontology catalog (GET /ontologies/catalog), keyed by ontology namespace. */
  ontologyCatalog: any;
  /** The IRI of the entity the editor is opened on (not updated when navigating). */
  initialEntityIri: string;
}

/** A changed literal value being edited, and the entity it belongs to (saved before leaving). */
interface PendingLiteralEdit extends ChangedLiteralValue {
  editableEntity: EditableEntity;
}

@Component({
  selector: 'app-entity-editor-dialog',
  standalone: true,
  imports: [
    CommonModule,
    MatTabsModule,
    MatDialogModule,
    MatSnackBarModule,
    MatChipsModule,
    MatButtonModule,
    MatTooltipModule,
    MatProgressSpinnerModule,
    SourceBadgeComponent,
    PropertyRowComponent,
    RelationRowComponent,
    EntityFilesBlockComponent, IncomingPropertyRowComponent
  ],
  providers: [RangeCandidatesService],
  templateUrl: './entity-editor-dialog.component.html',
  styleUrl: './entity-editor-dialog.component.scss'
})
export class EntityEditorDialogComponent implements OnInit {

  /** The IRI the editor was opened on; navigation changes displayedEntity, not this. */
  readonly initialEntityIri: string;
  /** The ontology catalog (GET /ontologies/catalog), keyed by namespace: only read. */
  readonly ontologyCatalog: Record<string, any>;

  /** The property sheet of the displayed entity in each ontology tab (see property-sheet.ts). */
  propertySheetByNamespace: Record<string, PropertySheet> = {};
  /** The relation rows of the displayed entity in each ontology tab (see relation-rows.ts). */
  relationRowsByNamespace: Record<string, RelationRowsOfTab> = {};
  /** The relation class of the displayed entity when it is a relation entity, else null. */
  displayedRelationClass: RelationClass | null = null;
  /** Relation classes chosen in the property selector for the displayed entity: a row with a new-relation bullet. */
  private relationClassIrisChosenForDisplayedEntity = new Set<string>();

  entityNavigationHistory = new Stack<any>();

  displayedEntity: any = null;
  /** The displayed entity as its rows edit it. */
  displayedEditableEntity: EditableEntity | null = null;

  typeChips: TypeChip[] = [];

  private entityHttpService = inject(EntityHttpService);
  private changeDetectorRef = inject(ChangeDetectorRef);
  private matDialog = inject(MatDialog);
  private snackBar = inject(MatSnackBar);
  private dataSourceHttpService = inject(DataSourceHttpService);
  private router = inject(Router);
  private rangeCandidatesService = inject(RangeCandidatesService);
  /** The short name of the internal data source, given to the values and types added here (loaded at open). */
  internalDataSourceShortName: string | null = null;

  ontologyTabsInDisplayOrder: { key: string; value: any }[] = [];
  /** The tabs shown: the ontology tabs, then the unknown-ontologies tab when the displayed entity has properties of no defined ontology. */
  editorTabsInDisplayOrder: { key: string; value: any }[] = [];
  private readonly unknownOntologiesTab = { key: UNKNOWN_ONTOLOGIES_TAB_KEY, value: { name: 'Unknown ontologies' } };
  activeOntologyTab: { key: string; value: any } = { key: '', value: null };
  readonly UNKNOWN_ONTOLOGIES_TAB_KEY = UNKNOWN_ONTOLOGIES_TAB_KEY;
  readonly unknownOntologyPropertyLabelOf = unknownOntologyPropertyLabelOf;
  readonly unknownOntologyNamespaceOf = unknownOntologyNamespaceOf;

  /** The incoming statements of the displayed entity, one row per predicate, by tab (see incoming-statement-rows.ts). */
  incomingPropertyRowsByTab: Record<string, IncomingPropertyRow[]> = {};
  /** Whether the incoming statements of the displayed entity are loading, loaded, or could not be loaded. */
  incomingStatementsLoadState: 'LOADING' | 'LOADED' | 'FAILED' = 'LOADING';
  incomingStatementsErrorMessage = '';
  /** The rows whose next page is being loaded, by predicate IRI. */
  predicateIrisLoadingNextIncomingPage = new Set<string>();
  private incomingStatementsSubscription: Subscription | null = null;

  readonly hasMainPropertyRows = hasMainPropertyRows;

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

  ngOnInit(): void {
    this.dataSourceHttpService.findInternalDataSourceShortName().subscribe({
      next: internalDataSourceShortName => this.internalDataSourceShortName = internalDataSourceShortName,
      error: () => this.internalDataSourceShortName = null
    });
    this.ontologyTabsInDisplayOrder = Object.entries(this.ontologyCatalog)
      .map(([key, value]) => ({ key, value }))
      .sort(this.compareOntologiesRicoFirstThenByName);
    this.editorTabsInDisplayOrder = this.ontologyTabsInDisplayOrder;
    this.onOntologyTabSelected(0); // the first tab (RiC-O)

    if (this.initialEntityIri) {
      this.entityHttpService.getEntity(this.initialEntityIri).subscribe({
        next: (loadedEntity) => {
          this.displayEntity(loadedEntity);
          this.changeDetectorRef.detectChanges();
        },
        error: (err) => console.error('ERROR:', err)
      });
    }
  }

  /** Shows an entity: its type chips, its property sheets, the range candidates of the active tab. */
  private displayEntity(entity: any): void {
    if (entity?.iri !== this.displayedEntity?.iri) this.relationClassIrisChosenForDisplayedEntity = new Set();
    this.displayedEntity = entity;
    this.displayedEditableEntity = new EditableEntity(entity);
    this.buildTypeChips(entity.types ?? []);
    this.rebuildPropertySheets();
    this.loadIncomingStatementsOfDisplayedEntity();
    this.rangeCandidatesService.forgetAll();
    this.preloadRangeCandidatesOfActiveTab();
    this.changeDetectorRef.markForCheck();
  }

  /**
   * Builds the property sheets and the relation rows of the displayed entity, after its properties or types changed.
   * A relation entity has no name field, and its source and target (or connected entities) then the configured main
   * properties of its class as main properties.
   */
  private rebuildPropertySheets(): void {
    const typeIris = this.typeChips.map(typeChip => typeChip.iri);
    this.displayedRelationClass = relationClassOfEntityTypes(typeIris, this.ontologyCatalog);
    const propertySheetOptions: PropertySheetOptions = this.displayedRelationClass
      ? relationEntitySheetOptions(this.displayedRelationClass, this.ontologyCatalog, true, this.internalDataSourceShortName)
      : { internalDataSourceShortName: this.internalDataSourceShortName, hiddenPredicateIris: relationValuedPropertyIrisOfCatalog(this.ontologyCatalog) };
    this.propertySheetByNamespace = buildPropertySheets(this.displayedEntity, typeIris, this.ontologyCatalog,
      { ...propertySheetOptions, hasUnknownOntologiesSheet: true });

    const mainPropertyPredicateIrisByNamespace: Record<string, Set<string>> = {};
    for (const [ontologyNamespace, propertySheet] of Object.entries(this.propertySheetByNamespace)) {
      mainPropertyPredicateIrisByNamespace[ontologyNamespace] = predicateIrisOfRows(Object.values(propertySheet.mainPropertyRowsByType).flat());
    }
    this.relationRowsByNamespace = buildRelationRows(this.displayedEntity, typeIrisWithAllSuperclasses(typeIris, this.ontologyCatalog), this.ontologyCatalog,
      mainPropertyPredicateIrisByNamespace, this.relationClassIrisChosenForDisplayedEntity, this.internalDataSourceShortName);
    this.refreshEditorTabs();
  }

  /** Shows the unknown-ontologies tab when the displayed entity has outgoing or incoming statements of no defined ontology. */
  private refreshEditorTabs(): void {
    const hasUnknownOntologiesTab = !!this.propertySheetByNamespace[UNKNOWN_ONTOLOGIES_TAB_KEY]?.otherProperties.length
      || !!this.incomingPropertyRowsByTab[UNKNOWN_ONTOLOGIES_TAB_KEY]?.length;
    const isUnknownOntologiesTabShown = this.editorTabsInDisplayOrder.includes(this.unknownOntologiesTab);
    if (hasUnknownOntologiesTab === isUnknownOntologiesTabShown) return;
    this.editorTabsInDisplayOrder = hasUnknownOntologiesTab ? [...this.ontologyTabsInDisplayOrder, this.unknownOntologiesTab] : this.ontologyTabsInDisplayOrder;
  }

  // ── Incoming statements ────────────────────────────────────────────────────

  /** Loads the incoming statements of the displayed entity (a response for an entity no longer displayed is dropped). */
  private loadIncomingStatementsOfDisplayedEntity(): void {
    const displayedEntityIri: string | undefined = this.displayedEntity?.iri;
    this.incomingStatementsSubscription?.unsubscribe();
    this.incomingPropertyRowsByTab = {};
    this.predicateIrisLoadingNextIncomingPage = new Set();
    this.incomingStatementsErrorMessage = '';
    if (!displayedEntityIri) return;
    this.incomingStatementsLoadState = 'LOADING';
    this.incomingStatementsSubscription = this.entityHttpService.getIncomingStatementsOfEntity(displayedEntityIri).subscribe({
      next: (incomingStatements) => {
        if (this.displayedEntity?.iri !== displayedEntityIri) return;
        this.incomingPropertyRowsByTab = buildIncomingPropertyRowsByTab(incomingStatements, this.ontologyCatalog);
        this.incomingStatementsLoadState = 'LOADED';
        this.refreshEditorTabs();
        this.changeDetectorRef.markForCheck();
      },
      error: (err) => {
        if (this.displayedEntity?.iri !== displayedEntityIri) return;
        this.incomingStatementsLoadState = 'FAILED';
        this.incomingStatementsErrorMessage = backendErrorMessageOf(err, 'Could not load the triples having the entity as object.');
        this.changeDetectorRef.markForCheck();
      }
    });
  }

  incomingPropertyRowsOf(tabKey: string): IncomingPropertyRow[] {
    return this.incomingPropertyRowsByTab[tabKey] ?? [];
  }

  /**
   * The properties pointing to the displayed entity in a tab (shown after ← in the tab label): its incoming property
   * rows and its target-side relation rows that have a relation; counted like the outgoing properties, one per row.
   */
  countIncomingPropertiesInTab(tabKey: string): number {
    return this.incomingPropertyRowsOf(tabKey).length
      + this.relationRowsOf(tabKey).targetRelationRows.filter(relationRow => relationRow.bullets.length > 0).length;
  }

  /** The triples having the displayed entity as object in a tab: its incoming statements and its target-side relations. */
  countIncomingTriplesInTab(tabKey: string): number {
    return this.incomingPropertyRowsOf(tabKey).reduce((count, incomingPropertyRow) => count + incomingPropertyRow.statementCount, 0)
      + this.relationRowsOf(tabKey).targetRelationRows.reduce((count, relationRow) => count + relationRow.bullets.length, 0);
  }

  /** "2 properties · 12 triples" (the incoming statements section heading and the ← tooltip). */
  incomingCountsTextOfTab(tabKey: string): string {
    const incomingPropertyCount = this.countIncomingPropertiesInTab(tabKey);
    const incomingTripleCount = this.countIncomingTriplesInTab(tabKey);
    return `${incomingPropertyCount} ${incomingPropertyCount === 1 ? 'property' : 'properties'} · ${incomingTripleCount} ${incomingTripleCount === 1 ? 'triple' : 'triples'}`;
  }

  /** "Show more" on a row: its next page is appended. */
  loadNextIncomingStatementPage(incomingPropertyRow: IncomingPropertyRow): void {
    const displayedEntityIri: string | undefined = this.displayedEntity?.iri;
    if (!displayedEntityIri || this.predicateIrisLoadingNextIncomingPage.has(incomingPropertyRow.predicateIri)) return;
    this.predicateIrisLoadingNextIncomingPage.add(incomingPropertyRow.predicateIri);
    this.entityHttpService.getIncomingStatementsOfEntity(displayedEntityIri, {
      predicateIri: incomingPropertyRow.predicateIri, offset: incomingPropertyRow.statements.length, limit: INCOMING_STATEMENT_PAGE_SIZE
    }).subscribe({
      next: (incomingStatements) => {
        this.predicateIrisLoadingNextIncomingPage.delete(incomingPropertyRow.predicateIri);
        const nextPage = incomingStatements.incomingProperties.find(incomingProperty => incomingProperty.predicateIri === incomingPropertyRow.predicateIri);
        if (this.displayedEntity?.iri !== displayedEntityIri || !nextPage) return;
        for (const [tabKey, incomingPropertyRows] of Object.entries(this.incomingPropertyRowsByTab)) {
          this.incomingPropertyRowsByTab[tabKey] = incomingPropertyRows.map(shownRow =>
            shownRow.predicateIri === incomingPropertyRow.predicateIri ? withNextIncomingStatementPage(shownRow, nextPage) : shownRow);
        }
        this.changeDetectorRef.markForCheck();
      },
      error: (err) => {
        this.predicateIrisLoadingNextIncomingPage.delete(incomingPropertyRow.predicateIri);
        this.showSnackbarMessage(backendErrorMessageOf(err, 'Could not load more triples.'));
      }
    });
  }

  trackIncomingPropertyRow(_index: number, incomingPropertyRow: IncomingPropertyRow): string {
    return incomingPropertyRow.predicateIri;
  }

  /** A value deleted in the unknown-ontologies tab: the entity is saved, then read again (the save rewrites dcterms:modified). */
  saveDisplayedEntityAndReloadIt(): void {
    this.saveDisplayedEntityToInternalSource(() => this.reloadDisplayedEntity());
  }

  propertySheetOf(ontologyNamespace: string): PropertySheet {
    return this.propertySheetByNamespace[ontologyNamespace] ?? emptyPropertySheet();
  }

  relationRowsOf(ontologyNamespace: string): RelationRowsOfTab {
    return this.relationRowsByNamespace[ontologyNamespace] ?? emptyRelationRowsOfTab();
  }

  /** The main relation rows shown right after the main property row of this predicate (its equivalent property). */
  mainRelationRowsAfterProperty(ontologyNamespace: string, predicateIri: string): RelationRow[] {
    return this.relationRowsOf(ontologyNamespace).mainRelationRowsByEquivalentPropertyIri[predicateIri] ?? [];
  }

  /** Whether the "Main properties" block has something to show (property rows or main relations). */
  hasMainRows(ontologyNamespace: string): boolean {
    const relationRowsOfTab = this.relationRowsOf(ontologyNamespace);
    return hasMainPropertyRows(this.propertySheetOf(ontologyNamespace).mainPropertyRowsByType) || relationRowsOfTab.unplacedMainRelationRows.length > 0;
  }

  /** Reads the displayed entity again (after a relation was created, deleted or converted), staying on it. */
  private reloadDisplayedEntity(): void {
    if (!this.displayedEntity?.iri) return;
    this.entityHttpService.getEntity(this.displayedEntity.iri).subscribe({
      next: (reloadedEntity) => this.displayEntity(reloadedEntity),
      error: (err) => console.error('ERROR:', err)
    });
  }

  /** A relation was created, deleted or turned into direct links: the pending edits are saved, then the entity read again. */
  onRelationsChanged(): void {
    this.savePendingLiteralEditsThen(() => this.reloadDisplayedEntity());
  }

  /** The values of a relation entity changed in its sub-form: it is saved (the displayed entity is not). */
  saveRelationEntity(relationBullet: RelationBullet): void {
    const editableRelationEntity = relationBullet.editableRelationEntity;
    this.saveEntityToInternalSource(editableRelationEntity, editableRelationEntity.internalTypeIris, relationBullet.relationClassLabel);
  }

  // ── Direct links and relations ────────────────────────────────────────────

  /** On a directed relation entity's own page, its source or target row: choosing replaces, the last value stays. */
  isWiringLineOfDisplayedRelation(property: any): boolean {
    return this.displayedRelationClass?.shape === 'DIRECTED'
      && (property?.predicateIri === RELATION_HAS_SOURCE_IRI || property?.predicateIri === RELATION_HAS_TARGET_IRI);
  }

  /** The label of the relation the direct links of a row can turn into (⇄), or null when its property is no direct property. */
  relationLabelOfDirectLinksOf(property: any): string | null {
    if (valueKindOfNewValuesOf(property) !== 'IRI' || !property?.predicateIri) return null;
    return relationClassOfDirectProperty(property.predicateIri, this.ontologyCatalog)?.relationClass.label ?? null;
  }

  /** ⇄ on a direct link: it is replaced by a relation entity of its class (the backend works out the source and target). */
  turnDirectLinkIntoRelation(directLinkConversionRequest: DirectLinkConversionRequest): void {
    const propertyIri = directLinkConversionRequest.property.predicateIri;
    const relationOfDirectProperty = relationClassOfDirectProperty(propertyIri, this.ontologyCatalog);
    if (!relationOfDirectProperty) return;
    this.savePendingLiteralEditsThen(() => {
      this.entityHttpService.turnDirectLinkIntoRelation({
        subjectIri: this.displayedEntity.iri, propertyIri, objectIri: directLinkConversionRequest.linkedEntityValue.value
      }).subscribe({
        next: () => {
          const relationLabel = relationOfDirectProperty.relationClass.label;
          this.showSnackbarMessage(relationOfDirectProperty.direction === 'INVERSE'
            ? `Turned into a ${relationLabel}, of which ${this.displayedEntityName} is the target. ↗ opens it to describe it.`
            : `Turned into a ${relationLabel}.`);
          this.reloadDisplayedEntity();
        },
        error: (err) => this.showSnackbarMessage(backendErrorMessageOf(err, 'Could not turn the link into a relation.'))
      });
    });
  }

  // ── Saving, and leaving the displayed entity ──────────────────────────────

  /** The internal types of the displayed entity: its internal type chips. */
  private internalTypeIrisOfDisplayedEntity(): string[] {
    return this.typeChips.filter(typeChip => typeChip.dataSourceKind === 'INTERNAL').map(typeChip => typeChip.iri);
  }

  /** Saves the internal part of the displayed entity; `onSaved` runs once the backend has accepted it. */
  saveDisplayedEntityToInternalSource(onSaved?: () => void): void {
    if (!this.displayedEditableEntity) return;
    this.saveEntityToInternalSource(this.displayedEditableEntity, this.internalTypeIrisOfDisplayedEntity(), this.displayedEntityName, onSaved);
  }

  /** Saves the internal part of an entity (the displayed one, or a relation entity); `onSaved` runs on success. */
  saveEntityToInternalSource(editableEntity: EditableEntity, internalTypeIris: string[], entityName: string, onSaved?: () => void): void {
    const request = editableEntity.replaceInternalPartRequest(internalTypeIris, relationValuedPropertyIrisOfCatalog(this.ontologyCatalog));
    this.entityHttpService.replaceInternalPartOfEntity(editableEntity.iri, request).subscribe({
      next: () => {
        this.showSnackbarMessage(`${entityName} updated.`);
        onSaved?.();
      },
      error: (err) => {
        console.error('Edit failed:', err);
        // the backend says why (e.g. a value that does not fit its datatype)
        this.showSnackbarMessage(backendErrorMessageOf(err, `Could not update ${entityName}.`));
      }
    });
  }

  /** The entities whose pending literal edits are saved before leaving: the displayed entity (and its relation entities). */
  protected editableEntitiesWithPendingEdits(): { editableEntity: EditableEntity; internalTypeIris: string[]; entityName: string }[] {
    if (!this.displayedEditableEntity) return [];
    const relationEntities = Object.values(this.relationRowsByNamespace)
      .flatMap(relationRowsOfTab => allRelationRowsOfTab(relationRowsOfTab))
      .filter(relationRow => !relationRow.isReadOnly)
      .flatMap(relationRow => relationRow.bullets)
      .map(relationBullet => ({
        editableEntity: relationBullet.editableRelationEntity,
        internalTypeIris: relationBullet.editableRelationEntity.internalTypeIris,
        entityName: relationBullet.displayName
      }));
    return [
      { editableEntity: this.displayedEditableEntity, internalTypeIris: this.internalTypeIrisOfDisplayedEntity(), entityName: this.displayedEntityName },
      ...relationEntities
    ];
  }

  /**
   * Before the displayed entity is left (the editor closed, another entity shown): saves the literal values still in
   * edit mode, as their ✓ would, then calls `continueLeaving`, once the backend has accepted them (on a failure the
   * editor stays, with the backend's reason). A value that cannot be saved as it is (it does not fit its datatype)
   * is first shown in a confirmation: cancel keeps the editor open on it; confirm discards its change and saves the others.
   */
  savePendingLiteralEditsThen(continueLeaving: () => void): void {
    const entitiesWithPendingEdits = this.editableEntitiesWithPendingEdits();
    const pendingLiteralEdits: PendingLiteralEdit[] = entitiesWithPendingEdits.flatMap(({ editableEntity }) =>
      editableEntity.changedLiteralValuesBeingEdited().map(changedLiteralValue => ({ ...changedLiteralValue, editableEntity })));
    const unsavableLiteralEdits = pendingLiteralEdits.filter(pendingEdit => literalProblemOf(pendingEdit.literalValue) !== null);
    const savableLiteralEdits = pendingLiteralEdits.filter(pendingEdit => !unsavableLiteralEdits.includes(pendingEdit));

    const saveSavableEditsThenContinue = () => {
      if (savableLiteralEdits.length === 0) {
        continueLeaving();
        return;
      }
      for (const { literalValue, propertyOfValue } of savableLiteralEdits) {
        literalValue.isBeingEdited = false;
        delete literalValue.savedLiteral;
        if (isBlankValue(literalValue.value)) {
          propertyOfValue.values = propertyOfValue.values.filter((value: any) => value !== literalValue);
        }
      }
      // each changed entity is saved; the editor is left once all of them are
      const changedEntities = entitiesWithPendingEdits.filter(({ editableEntity }) =>
        savableLiteralEdits.some(pendingEdit => pendingEdit.editableEntity === editableEntity));
      let entitiesLeftToSave = changedEntities.length;
      for (const { editableEntity, internalTypeIris, entityName } of changedEntities) {
        this.saveEntityToInternalSource(editableEntity, internalTypeIris, entityName, () => {
          if (--entitiesLeftToSave === 0) continueLeaving();
        });
      }
    };

    if (unsavableLiteralEdits.length === 0) {
      saveSavableEditsThenContinue();
      return;
    }
    const confirmDialogData: ConfirmDialogData = {
      title: 'Discard the values that cannot be saved?',
      message: savableLiteralEdits.length
        ? 'These values do not fit their datatype. Your other changes will be saved.'
        : 'These values do not fit their datatype.',
      details: unsavableLiteralEdits.map(({ literalValue, propertyOfValue }) => ({
        label: propertyOfValue.propertyDefinition?.label ?? localNameOfIri(propertyOfValue.predicateIri),
        value: `${literalValue.value} — ${literalProblemOf(literalValue)}`
      })),
      confirmLabel: 'Discard them',
      isDestructive: true
    };
    this.matDialog.open(ConfirmDialogComponent, { width: '480px', data: confirmDialogData })
      .afterClosed().subscribe(isConfirmed => {
        if (!isConfirmed) return;
        for (const { literalValue } of unsavableLiteralEdits) cancelLiteralValueEditing(literalValue);
        saveSavableEditsThenContinue();
      });
  }

  /** Closes the editor, after saving the literal values still in edit mode (see savePendingLiteralEditsThen). */
  closeEntityEditor() {
    this.savePendingLiteralEditsThen(() => this.entityEditorDialogRef.close());
  }

  /** Closes the editor and shows a file or folder of the entity on the Files page. */
  showInFilesPage(entityFile: EntityFile): void {
    this.savePendingLiteralEditsThen(() => {
      this.entityEditorDialogRef.close();
      this.router.navigate(['/files'], {
        queryParams: { folder: entityFile.definedFolderIri, tab: 'all', view: 'LIST', name: entityFile.relativePath ? fileNameOf(entityFile.relativePath) : null }
      });
    });
  }

  // ── Header ─────────────────────────────────────────────────────────────────

  /**
   * The displayed entity's name, for the title and the messages: its rico:name, else another of its
   * label properties, else its IRI.
   */
  get displayedEntityName(): string {
    if (this.displayedRelationClass) return relationDisplayNameOf(this.displayedEntity) ?? this.displayedRelationClass.label;
    for (const propertySheet of Object.values(this.propertySheetByNamespace)) {
      const nameValue = (propertySheet.nameProperty?.values ?? []).find((value: any) => !isBlankValue(value?.value));
      if (nameValue) return nameValue.value;
    }
    const FALLBACK_LABEL_PREDICATE_IRIS = [
      'https://www.ica.org/standards/RiC/ontology#title',
      'http://www.w3.org/2000/01/rdf-schema#label',
      'http://purl.org/dc/terms/title',
      'http://xmlns.com/foaf/0.1/name',
      'http://www.loc.gov/premis/rdf/v3/originalName',
      'http://www.w3.org/1999/02/22-rdf-syntax-ns#value' // the path of a storage location
    ];
    for (const labelPredicateIri of FALLBACK_LABEL_PREDICATE_IRIS) {
      const labelProperty = (this.displayedEntity?.properties ?? []).find((entityProperty: any) => entityProperty?.predicateIri === labelPredicateIri);
      const labelValue = (labelProperty?.values ?? []).find((value: any) => !isBlankValue(value?.value));
      if (labelValue) return labelValue.value;
    }
    return this.displayedEntity?.iri ?? '';
  }

  /**
   * Number of the displayed entity's properties with a value in one tab (shown after → in the tab label and in the
   * heading of its card): the rows of its property sheet, not its relations nor its incoming statements.
   */
  countPropertiesWithValueInOntologyTab(ontologyNamespace: string): number {
    const propertyHasNonBlankValue = (property: any) => (property?.values ?? []).some((value: any) => !isBlankValue(value?.value));
    return allRowsOfPropertySheet(this.propertySheetByNamespace[ontologyNamespace]).filter(propertyHasNonBlankValue).length;
  }

  /** The triples having the displayed entity as subject in a tab: one per value of its property rows that is not blank. */
  countOutgoingTriplesInTab(ontologyNamespace: string): number {
    return allRowsOfPropertySheet(this.propertySheetByNamespace[ontologyNamespace])
      .reduce((count, property) => count + (property?.valueCount ?? (property?.values ?? []).filter((value: any) => !isBlankValue(value?.value)).length), 0);
  }

  /**
   * The relations of which the displayed entity is the source or a connected entity, in a tab. Counted apart from the
   * triples: they are stored from the relation (`<relation> rico:relationHasSource <entity>`), the entity being the object.
   */
  countOutgoingRelationsInTab(ontologyNamespace: string): number {
    return allRelationRowsOfTab(this.relationRowsByNamespace[ontologyNamespace])
      .filter(relationRow => !relationRow.isReadOnly)
      .reduce((count, relationRow) => count + relationRow.bullets.length, 0);
  }

  /** "5 properties · 9 triples · 2 relations" (the heading of a tab's card and the → tooltip); no relation part without relation. */
  outgoingCountsTextOfTab(ontologyNamespace: string): string {
    const propertyCount = this.countPropertiesWithValueInOntologyTab(ontologyNamespace);
    const tripleCount = this.countOutgoingTriplesInTab(ontologyNamespace);
    const relationCount = this.countOutgoingRelationsInTab(ontologyNamespace);
    return `${propertyCount} ${propertyCount === 1 ? 'property' : 'properties'} · ${tripleCount} ${tripleCount === 1 ? 'triple' : 'triples'}`
      + (relationCount ? ` · ${relationCount} ${relationCount === 1 ? 'relation' : 'relations'}` : '');
  }

  /** Whether a tab's card has something to count (a property with a value, or a relation). */
  hasOutgoingCountsInTab(ontologyNamespace: string): boolean {
    return this.countPropertiesWithValueInOntologyTab(ontologyNamespace) > 0 || this.countOutgoingRelationsInTab(ontologyNamespace) > 0;
  }

  private showSnackbarMessage(message: string): void {
    this.snackBar.open(message, 'Close', { duration: 4000 });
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

  // ── Types ──────────────────────────────────────────────────────────────────

  buildTypeChips(entityTypes: any[]): void {
    // One chip per type, also for types outside the configured ontologies: saving sends the internal chips back as
    // the complete list of the entity's internal types.
    this.typeChips = entityTypes.map(entityType => {
      const ontologyNamespace = ontologyNamespaceOfType(entityType.iri, this.ontologyCatalog);
      return {
        label: ontologyNamespace !== null ? this.ontologyCatalog[ontologyNamespace].name + ':' + localNameOfIri(entityType.iri) : localNameOfIri(entityType.iri),
        iri: entityType.iri,
        dataSourceKind: entityType.dataSourceKind,
        dataSourceShortName: entityType.dataSourceShortName,
        ontologyNamespace: ontologyNamespace
      } as TypeChip;
    });
  }

  openTypeSelectorDialogToEditTypes() {
    this.matDialog.open(TypeSelectorDialogComponent, {
      width: '600px',
      data: {
        typeChipsToEdit: this.typeChips,
        ontologyCatalog: this.ontologyCatalog,
        internalDataSourceShortName: this.internalDataSourceShortName
      } as TypeSelectorDialogData
    }).afterClosed().subscribe((editedTypeChips: TypeChip[] | undefined) => {
      if (editedTypeChips) {
        this.typeChips = editedTypeChips;
        this.saveDisplayedEntityToInternalSource();
      }
    });
  }

  removeInternalType(typeIri: string) {
    this.typeChips = this.typeChips.filter(typeChip => typeChip.iri !== typeIri);
    this.saveDisplayedEntityToInternalSource();
  }

  // ── Navigation ─────────────────────────────────────────────────────────────

  navigateToEntity(entityIri: string) {
    if (entityIri) this.savePendingLiteralEditsThen(() => this.showLinkedEntity(entityIri));
  }

  private showLinkedEntity(entityIri: string) {
    this.entityNavigationHistory.push(this.displayedEntity);
    this.entityHttpService.getEntity(entityIri).subscribe({
      next: (loadedEntity) => this.displayEntity(loadedEntity),
      error: (err) => console.error('ERROR:', err)
    });
  }

  navigateBackInEntityHistory() {
    if (!this.entityNavigationHistory.isEmpty()) this.savePendingLiteralEditsThen(() => this.showPreviousEntityOfHistory());
  }

  private showPreviousEntityOfHistory() {
    if (!this.entityNavigationHistory.isEmpty()) this.displayEntity(this.entityNavigationHistory.pop());
  }

  compareOntologiesRicoFirstThenByName = (firstOntology: KeyValue<string, any>, secondOntology: KeyValue<string, any>): number => {
    const ricoNamespaceWithoutHash = 'https://www.ica.org/standards/RiC/ontology';
    if (firstOntology.key === ricoNamespaceWithoutHash) return -1;
    if (secondOntology.key === ricoNamespaceWithoutHash) return 1;
    return firstOntology.value.name.localeCompare(secondOntology.value.name);
  };

  onOntologyTabSelected(tabIndex: number) {
    const selectedOntologyTab = this.editorTabsInDisplayOrder[tabIndex];
    if (!selectedOntologyTab) {
      console.warn('Ontology not ready yet', tabIndex, this.editorTabsInDisplayOrder);
      return;
    }
    this.activeOntologyTab = selectedOntologyTab;
    this.preloadRangeCandidatesOfActiveTab();
  }

  /** Loads in advance the range candidates of the object properties of the active tab. */
  protected preloadRangeCandidatesOfActiveTab(): void {
    if (!this.activeOntologyTab?.value || !this.displayedEntity || this.activeOntologyTab.key === UNKNOWN_ONTOLOGIES_TAB_KEY) return;
    const relationRowsOfActiveTab = allRelationRowsOfTab(this.relationRowsByNamespace[this.activeOntologyTab.key]).filter(relationRow => !relationRow.isReadOnly);
    const shownProperties = [
      ...allRowsOfPropertySheet(this.propertySheetByNamespace[this.activeOntologyTab.key]),
      ...relationRowsOfActiveTab.flatMap(relationRow => relationRow.bullets.flatMap(relationBullet => relationBullet.subFormRows))
    ];
    for (const shownProperty of shownProperties) {
      if (valueKindOfNewValuesOf(shownProperty) === 'IRI') this.rangeCandidatesService.loadRangeCandidatesOnce(shownProperty);
    }
  }

  // ── Deleting the entity ────────────────────────────────────────────────────

  confirmAndDeleteDisplayedEntity() {
    if (!this.displayedEntity) return;
    const deletedEntityName = this.displayedEntityName;
    const deletedRelations = (this.displayedEntity.relations ?? []).filter((relationOfEntity: any) => isEntirelyInternal(relationOfEntity.relationEntity));
    const deletedRelationCount = deletedRelations.length;
    const hasConnectingRelation = deletedRelations.some((relationOfEntity: any) => relationOfEntity.sideOfEntity === 'CONNECTED');
    this.matDialog.open(ConfirmDialogComponent, {
      width: '460px',
      data: {
        title: 'Delete this entity?',
        message: 'Its statements in the internal data source are deleted'
          + (deletedRelationCount ? `, and its ${deletedRelationCount === 1 ? 'relation' : deletedRelationCount + ' relations'}` : '')
          + (hasConnectingRelation ? ' (a relation that still connects two other entities is kept, without it)' : '')
          + '.' + this.incomingAndExternalStatementsMessageOfDeletion()
          + ' This cannot be undone.',
        details: [
          { label: 'Name', value: deletedEntityName },
          { label: 'IRI', value: this.displayedEntity.iri, isMonospace: true },
          ...this.internalSubjectsDetailOfDeletion()
        ],
        confirmLabel: 'Delete',
        isDestructive: true
      } as ConfirmDialogData
    }).afterClosed().subscribe((isConfirmed: boolean) => {
      if (!isConfirmed) return;
      this.entityHttpService.deleteEntityFromInternalDataSource(this.displayedEntity.iri).subscribe({
        next: () => {
          this.showSnackbarMessage(`${deletedEntityName} deleted.`);
          this.closeEntityEditor();
        },
        error: (err: any) => {
          console.error('Delete failed:', err);
          this.showSnackbarMessage(`Could not delete ${deletedEntityName}.`);
        }
      });
    });
  }

  /**
   * What deleting the displayed entity does to the statements of other entities pointing to it and to its statements
   * in external data sources (deleting only ever removes the internal part); nothing when the incoming statements are
   * not loaded, rather than a wrong count.
   */
  private incomingAndExternalStatementsMessageOfDeletion(): string {
    const messageParts: string[] = [];
    if (this.incomingStatementsLoadState === 'LOADED') {
      const incomingStatements = incomingStatementsOfDeletedEntity(this.incomingPropertyRowsByTab);
      if (incomingStatements.internalStatementCount) {
        messageParts.push(incomingStatements.internalStatementCount === 1
          ? '1 statement of another entity pointing to it in the internal data source is deleted with it.'
          : `${incomingStatements.internalStatementCount} statements of other entities pointing to it in the internal data source are deleted with it.`);
      }
      if (incomingStatements.externalStatementCount) {
        const externalSourcesText = incomingStatements.externalDataSourceShortNames.length ? ` (${incomingStatements.externalDataSourceShortNames.join(', ')})` : '';
        messageParts.push(incomingStatements.externalStatementCount === 1
          ? `1 statement of the external data sources${externalSourcesText} still points to it: it is not changed.`
          : `${incomingStatements.externalStatementCount} statements of the external data sources${externalSourcesText} still point to it: they are not changed.`);
      }
    }
    const externalDataSourceShortNamesOfEntity = [...new Set([
      ...(this.displayedEntity?.types ?? []), ...(this.displayedEntity?.properties ?? []).flatMap((entityProperty: any) => entityProperty.values ?? [])
    ].filter((typeOrValue: any) => typeOrValue?.dataSourceKind === 'EXTERNAL').map((typeOrValue: any) => typeOrValue.dataSourceShortName ?? 'external'))].sort();
    if (externalDataSourceShortNamesOfEntity.length) {
      messageParts.push(`Its statements in the external data sources (${externalDataSourceShortNamesOfEntity.join(', ')}) are kept.`);
    }
    return messageParts.length ? ' ' + messageParts.join(' ') : '';
  }

  /** The subjects of the internal statements pointing to the displayed entity, for the deletion confirmation (five at most). */
  private internalSubjectsDetailOfDeletion(): { label: string; value: string }[] {
    if (this.incomingStatementsLoadState !== 'LOADED') return [];
    const incomingStatements = incomingStatementsOfDeletedEntity(this.incomingPropertyRowsByTab);
    if (!incomingStatements.internalStatementCount) return [];
    const shownSubjectNames = incomingStatements.internalSubjectNames.slice(0, 5);
    const notShownCount = incomingStatements.internalStatementCount - shownSubjectNames.length;
    return [{ label: 'Pointing to it', value: shownSubjectNames.join(', ') + (notShownCount > 0 ? `, and ${notShownCount} more` : '') }];
  }

  // ── Adding a property ──────────────────────────────────────────────────────

  private predicateIrisAlreadyShownInOntologyTab(ontologyNamespace: string): Set<string> {
    return new Set(allRowsOfPropertySheet(this.propertySheetByNamespace[ontologyNamespace])
      .map(shownProperty => shownProperty?.predicateIri || shownProperty?.propertyDefinition?.iri)
      .filter(predicateIri => !!predicateIri));
  }

  /** The properties offered by "Add property" depend on the entity's type in that ontology. */
  displayedEntityHasTypeInOntology(ontologyNamespace: string): boolean {
    return !!ontologyNamespace && this.typeChips.some(typeChip => !!typeChip.iri && isIriInNamespace(typeChip.iri, ontologyNamespace));
  }

  /**
   * "+ Add property" in a tab: the entity has a type of its ontology, or the ontology's properties apply to any type
   * (`arePropertiesApplicableToAnyType`, Dublin Core).
   */
  canAddPropertyInOntologyTab(ontologyNamespace: string): boolean {
    if (!ontologyNamespace || ontologyNamespace === UNKNOWN_ONTOLOGIES_TAB_KEY) return false;
    return this.displayedEntityHasTypeInOntology(ontologyNamespace) || !!this.ontologyCatalog?.[ontologyNamespace]?.arePropertiesApplicableToAnyType;
  }

  openPropertySelectorDialogToAddProperty(): void {
    if (!this.canAddPropertyInOntologyTab(this.activeOntologyTab?.key)) return;
    const typeIrisWithSuperclasses = typeIrisWithAllSuperclasses(this.typeChips.map(typeChip => typeChip.iri), this.ontologyCatalog);
    const predicateIrisAlreadyShown = this.predicateIrisAlreadyShownInOntologyTab(this.activeOntologyTab.key);
    const addablePropertyDefinitions = addablePropertyDefinitionsOf(this.activeOntologyTab.value, typeIrisWithSuperclasses, predicateIrisAlreadyShown,
      relationValuedPropertyIrisOfCatalog(this.ontologyCatalog));
    // relation classes the entity can be the source (or a connected entity) of, not shown yet (main relations always are)
    const relationClassIrisAlreadyShown = new Set(allRelationRowsOfTab(this.relationRowsByNamespace[this.activeOntologyTab.key])
      .filter(relationRow => !relationRow.isReadOnly).map(relationRow => relationRow.relationClass.iri));
    const addableRelationClasses = this.displayedRelationClass ? [] : relationClassesOfferedForTypes(typeIrisWithSuperclasses,
      (this.activeOntologyTab.value.relationClasses ?? []) as RelationClass[]).filter(relationClass => !relationClassIrisAlreadyShown.has(relationClass.iri));

    this.matDialog.open(PropertySelectorDialogComponent, {
      width: '600px',
      maxHeight: '85vh',
      data: {
        addablePropertyDefinitions: addablePropertyDefinitions,
        addableRelationClasses: addableRelationClasses,
        mainTypeIrisOfOntology: this.activeOntologyTab.value.mainTypeIris ?? [],
        hiddenPropertyLocalNames: this.activeOntologyTab.value.hiddenPropertyLocalNames
      } as PropertySelectorDialogData
    }).afterClosed().subscribe((propertySelectorResult: PropertySelectorDialogResult | undefined) => {
      if (!propertySelectorResult) return;
      if ('chosenRelationClass' in propertySelectorResult) {
        // its row, with a new-relation bullet, in "Other properties"
        this.relationClassIrisChosenForDisplayedEntity.add(propertySelectorResult.chosenRelationClass.iri);
        this.rebuildPropertySheets();
      } else if (propertySelectorResult.chosenPropertyDefinition?.iri) {
        this.addEmptyValueForChosenProperty(propertySelectorResult.chosenPropertyDefinition);
      }
    });
  }

  private addEmptyValueForChosenProperty(chosenPropertyDefinition: any): void {
    if (!this.displayedEditableEntity) return;
    const existingPropertyOfEntity = this.displayedEntity.properties.find((entityProperty: any) => entityProperty.predicateIri === chosenPropertyDefinition.iri);
    const literalDatatypeIri = datatypeOfNewLiteralValue(existingPropertyOfEntity ?? { predicateIri: chosenPropertyDefinition.iri, values: [] },
      this.ontologyCatalog, chosenPropertyDefinition);
    this.displayedEditableEntity.addEmptyValueOfChosenProperty(chosenPropertyDefinition, literalDatatypeIri, this.internalDataSourceShortName);
    // the new property shows up among the main property rows of its type, or in the ontology's other properties
    this.rebuildPropertySheets();
    this.changeDetectorRef.markForCheck();
  }
}
