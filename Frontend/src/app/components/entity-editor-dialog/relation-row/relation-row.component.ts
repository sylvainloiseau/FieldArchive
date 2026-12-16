import { Component, EventEmitter, Input, OnChanges, Output, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTooltipModule } from '@angular/material/tooltip';

import { CreateRelationRequest, RelationToDirectLinksResult } from '../../../models/entity.model';
import { EntityHttpService } from '../../../services/entity-http.service';
import { ConfirmDialogComponent, ConfirmDialogData } from '../../../shared/ui/confirm-dialog.component';
import { SourceBadgeComponent } from '../../../shared/ui/source-badge.component';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { localNameOfIri } from '../../../shared/utils/iri-names';
import { ontologyNamespaceOfType } from '../../../shared/utils/ontology-catalog';
import {
  RELATION_CONNECTS_IRI, RELATION_HAS_SOURCE_IRI, RELATION_HAS_TARGET_IRI, equivalentPropertyLabelOf, relationValuedPropertyIrisOfCatalog
} from '../../../shared/utils/relation-classes';
import { PropertySelectorDialogComponent, PropertySelectorDialogData, PropertySelectorDialogResult } from '../../property-selector-dialog/property-selector-dialog.component';
import { EditableEntity } from '../editable-entity';
import { PropertyRowComponent } from '../property-row/property-row.component';
import { addablePropertyDefinitionsOf, datatypeOfNewLiteralValue, isBlankValue, predicateIrisOfRows, typeIrisWithAllSuperclasses } from '../property-sheet';
import { RelationBullet, RelationRow, buildRelationBullet, targetLinePredicateIriOf } from '../relation-rows';

/**
 * The row of one relation class on the displayed entity's page (relation-entities.md §3): the class label, one bullet per
 * relation entity with its sub-form (the target line, the relation's properties, "+ Add property"), and a bullet with
 * only the target drop-down that creates a relation. On the target side, a read-only list of the relations' sources.
 * It creates, deletes and converts relations itself (then `relationsChanged`: the editor reloads the entity); a change
 * of a relation's values is saved by the editor (`relationEntityChanged`).
 */
@Component({
  selector: 'app-relation-row',
  standalone: true,
  imports: [CommonModule, MatButtonModule, MatDialogModule, MatTooltipModule, SourceBadgeComponent, PropertyRowComponent],
  templateUrl: './relation-row.component.html'
})
export class RelationRowComponent implements OnChanges {

  @Input({ required: true }) relationRow!: RelationRow;
  @Input({ required: true }) displayedEntityIri!: string;
  @Input({ required: true }) ontologyCatalog: any;
  @Input() internalDataSourceShortName: string | null = null;

  /** A relation was created, deleted or turned into direct links: the displayed entity must be read again. */
  @Output() relationsChanged = new EventEmitter<void>();
  /** The values of a relation entity changed: the editor saves it. */
  @Output() relationEntityChanged = new EventEmitter<RelationBullet>();
  @Output() entityNavigationRequested = new EventEmitter<string>();

  private entityHttpService = inject(EntityHttpService);
  private matDialog = inject(MatDialog);
  private snackBar = inject(MatSnackBar);

  /** The new-relation bullet: an entity that does not exist yet, and its target line. */
  newRelationDraft = new EditableEntity({ iri: null, properties: [] });
  newRelationTargetLine: any = null;
  /** The displayed entity, hidden in the "connected with" line of its own relations. */
  displayedEntityIris: ReadonlySet<string> = new Set();
  /** True while a relation is being created (the drop-down cannot create two). */
  isCreatingRelation = false;

  ngOnChanges(): void {
    this.displayedEntityIris = new Set([this.displayedEntityIri]);
    this.resetNewRelationDraft();
  }

  private resetNewRelationDraft(): void {
    const relationClass = this.relationRow.relationClass;
    const targetTypeIris = relationClass.shape === 'DIRECTED' ? relationClass.targetTypeIris : relationClass.connectedTypeIris;
    this.newRelationDraft = new EditableEntity({ iri: null, properties: [] });
    this.newRelationTargetLine = {
      predicateIri: targetLinePredicateIriOf(relationClass),
      valueKind: 'IRI',
      values: [],
      propertyDefinition: {
        label: this.targetLineLabel,
        rangeIriOrIris: targetTypeIris,
        rangeLocalNameOrNames: targetTypeIris.map(typeIri => localNameOfIri(typeIri))
      }
    };
  }

  get targetLineLabel(): string {
    return this.relationRow.relationClass.shape === 'DIRECTED' ? 'target' : 'connected with';
  }

  get newRelationPrompt(): string {
    return this.relationRow.relationClass.shape === 'DIRECTED' ? 'Choose the target…' : 'Choose who…';
  }

  rangeLabelOf(row: any): string {
    const rangeLocalNameOrNames = row?.propertyDefinition?.rangeLocalNameOrNames ?? row?.rangeLocalNameOrNames;
    return Array.isArray(rangeLocalNameOrNames) ? rangeLocalNameOrNames.join(', ') : (rangeLocalNameOrNames ?? '');
  }

  rowLabelOf(row: any): string {
    return row?.propertyDefinition?.label || row?.predicateLabel || row?.predicateLocalName || localNameOfIri(row?.predicateIri ?? '');
  }

  isTargetLine(row: any): boolean {
    return row?.predicateIri === targetLinePredicateIriOf(this.relationRow.relationClass);
  }

  showNewRelationBullet(): void {
    this.relationRow.isNewRelationBulletShown = true;
  }

  // ── Creating, deleting, converting ─────────────────────────────────────────

  /** The target (or the other connected entity) was chosen in the new-relation bullet: the relation is created. */
  createRelationWithChosenTarget(): void {
    const chosenEntityIri = this.newRelationTargetLine.values.find((value: any) => !!value?.value)?.value;
    if (!chosenEntityIri || this.isCreatingRelation) return;
    const relationClass = this.relationRow.relationClass;
    const createRelationRequest: CreateRelationRequest = relationClass.shape === 'DIRECTED'
      ? { relationClassIri: relationClass.iri, sourceIri: this.displayedEntityIri, targetIri: chosenEntityIri, connectedIris: null }
      : { relationClassIri: relationClass.iri, sourceIri: null, targetIri: null, connectedIris: [this.displayedEntityIri, chosenEntityIri] };
    this.isCreatingRelation = true;
    this.entityHttpService.createRelation(createRelationRequest).subscribe({
      next: () => {
        this.isCreatingRelation = false;
        this.snackBar.open(`${relationClass.label} created.`, 'Close', { duration: 4000 });
        this.relationsChanged.emit();
      },
      error: (err) => {
        this.isCreatingRelation = false;
        this.resetNewRelationDraft();
        this.snackBar.open(backendErrorMessageOf(err, `Could not create the ${relationClass.label}.`), 'Close', { duration: 6000 });
      }
    });
  }

  confirmAndDeleteRelation(relationBullet: RelationBullet): void {
    const otherValueCount = relationBullet.subFormRows
      .filter(row => !this.isTargetLine(row))
      .reduce((valueCount, row) => valueCount + (row.values ?? []).filter((value: any) => !isBlankValue(value?.value)).length, 0);
    this.matDialog.open(ConfirmDialogComponent, {
      width: '480px',
      data: {
        title: `Delete this ${this.relationRow.relationClass.label}?`,
        message: 'The relation entity is removed from the internal data source, with its values. The entities it links are kept.',
        details: [
          { label: 'Relation', value: relationBullet.displayName },
          { label: 'Other values', value: String(otherValueCount) }
        ],
        confirmLabel: 'Delete',
        isDestructive: true
      } as ConfirmDialogData
    }).afterClosed().subscribe((isConfirmed: boolean) => {
      if (!isConfirmed) return;
      this.entityHttpService.deleteEntityFromInternalDataSource(relationBullet.editableRelationEntity.iri).subscribe({
        next: () => {
          this.snackBar.open(`${this.relationRow.relationClass.label} deleted.`, 'Close', { duration: 4000 });
          this.relationsChanged.emit();
        },
        error: (err) => this.snackBar.open(backendErrorMessageOf(err, 'Could not delete the relation.'), 'Close', { duration: 6000 })
      });
    });
  }

  get directLinkLabel(): string {
    return equivalentPropertyLabelOf(this.relationRow.relationClass, this.ontologyCatalog);
  }

  /**
   * ⇄ on a relation: turns it into direct links of its class's equivalent property. A dry run first says what would be
   * lost; with nothing to lose, it is done at once, else after a confirmation that lists the values.
   */
  turnRelationIntoDirectLinks(relationBullet: RelationBullet): void {
    const relationIri = relationBullet.editableRelationEntity.iri;
    this.entityHttpService.turnRelationIntoDirectLinks(relationIri, this.displayedEntityIri, true).subscribe({
      next: (dryRunResult) => {
        if (dryRunResult.valuesToLose.length === 0) {
          this.runRelationToDirectLinks(relationIri);
          return;
        }
        this.matDialog.open(ConfirmDialogComponent, {
          width: '520px',
          data: {
            title: 'Turn this relation into a direct link?',
            message: `This ${this.relationRow.relationClass.label} holds more than its ${this.relationRow.relationClass.shape === 'DIRECTED' ? 'source and target' : 'connected entities'}. `
              + `A direct link can only say that ${this.directLinksSentenceOf(dryRunResult)}: the values below will be deleted with the relation.`,
            details: dryRunResult.valuesToLose.map(lostValue => ({
              label: lostValue.isRelationTheObject ? `${lostValue.linkedEntityName ?? lostValue.value} ${lostValue.propertyLabel}` : lostValue.propertyLabel,
              value: lostValue.isRelationTheObject ? 'this relation' : (lostValue.linkedEntityName || lostValue.value)
            })),
            confirmLabel: 'Turn into a direct link',
            isDestructive: true
          } as ConfirmDialogData
        }).afterClosed().subscribe((isConfirmed: boolean) => {
          if (isConfirmed) this.runRelationToDirectLinks(relationIri);
        });
      },
      error: (err) => this.snackBar.open(backendErrorMessageOf(err, 'Could not turn the relation into a direct link.'), 'Close', { duration: 6000 })
    });
  }

  /** "Session 3 is or was performed by Abigael Kelele", the links already present marked so. */
  private directLinksSentenceOf(result: RelationToDirectLinksResult): string {
    const directLinksSentence = result.directLinks.map(directLink => `${directLink.subjectName} ${directLink.propertyLabel} ${directLink.objectName}`).join(', ');
    return result.directLinks.length && result.directLinks.every(directLink => directLink.isAlreadyPresent)
      ? `${directLinksSentence} (${result.directLinks.length === 1 ? 'this link is' : 'these links are'} already there)`
      : directLinksSentence;
  }

  private runRelationToDirectLinks(relationIri: string): void {
    this.entityHttpService.turnRelationIntoDirectLinks(relationIri, this.displayedEntityIri, false).subscribe({
      next: (result) => {
        const linkCount = result.directLinks.length;
        this.snackBar.open(linkCount === 1 ? `Turned into a direct link: ${this.directLinkLabel}.` : `Turned into ${linkCount} direct links: ${this.directLinkLabel}.`, 'Close', { duration: 5000 });
        this.relationsChanged.emit();
      },
      error: (err) => this.snackBar.open(backendErrorMessageOf(err, 'Could not turn the relation into a direct link.'), 'Close', { duration: 6000 })
    });
  }

  // ── The relation's own properties ──────────────────────────────────────────

  /** "+ Add property" in a sub-form: the properties of the relation class (and its superclasses) not shown yet. */
  openPropertySelectorDialogForRelation(relationBullet: RelationBullet): void {
    const relationEntity = relationBullet.editableRelationEntity.entity;
    const relationTypeIris = (relationEntity.types ?? []).map((entityType: any) => entityType.iri);
    const ontologyNamespace = ontologyNamespaceOfType(this.relationRow.relationClass.iri, this.ontologyCatalog);
    if (!ontologyNamespace) return;
    // the source, target and connected entities are wired by the relation row itself
    const hiddenPredicateIris = relationValuedPropertyIrisOfCatalog(this.ontologyCatalog);
    [RELATION_HAS_SOURCE_IRI, RELATION_HAS_TARGET_IRI, RELATION_CONNECTS_IRI].forEach(wiringPredicateIri => hiddenPredicateIris.add(wiringPredicateIri));
    const addablePropertyDefinitions = addablePropertyDefinitionsOf(this.ontologyCatalog[ontologyNamespace],
      typeIrisWithAllSuperclasses(relationTypeIris, this.ontologyCatalog), predicateIrisOfRows(relationEntity.properties), hiddenPredicateIris);
    this.matDialog.open(PropertySelectorDialogComponent, {
      width: '600px',
      maxHeight: '85vh',
      data: {
        addablePropertyDefinitions,
        mainTypeIrisOfOntology: this.ontologyCatalog[ontologyNamespace].mainTypeIris ?? [],
        hiddenPropertyLocalNames: this.ontologyCatalog[ontologyNamespace].hiddenPropertyLocalNames
      } as PropertySelectorDialogData
    }).afterClosed().subscribe((propertySelectorResult: PropertySelectorDialogResult | undefined) => {
      if (!propertySelectorResult || !('chosenPropertyDefinition' in propertySelectorResult)) return;
      const chosenPropertyDefinition = propertySelectorResult.chosenPropertyDefinition;
      const existingProperty = relationEntity.properties.find((entityProperty: any) => entityProperty.predicateIri === chosenPropertyDefinition.iri);
      relationBullet.editableRelationEntity.addEmptyValueOfChosenProperty(chosenPropertyDefinition,
        datatypeOfNewLiteralValue(existingProperty ?? { predicateIri: chosenPropertyDefinition.iri, values: [] }, this.ontologyCatalog, chosenPropertyDefinition),
        this.internalDataSourceShortName);
      this.rebuildBullet(relationBullet);
    });
  }

  /** Builds a bullet's sub-form again after a property was added to its relation entity. */
  private rebuildBullet(relationBullet: RelationBullet): void {
    const bulletIndex = this.relationRow.bullets.indexOf(relationBullet);
    if (bulletIndex === -1) return;
    this.relationRow.bullets[bulletIndex] = buildRelationBullet(relationBullet.editableRelationEntity.entity, this.relationRow.relationClass,
      this.ontologyCatalog, this.internalDataSourceShortName);
  }

  trackBulletByIri(_index: number, relationBullet: RelationBullet): string {
    return relationBullet.editableRelationEntity.iri;
  }
}
