import { ChangeDetectorRef, Component, DestroyRef, EventEmitter, Input, OnInit, Output, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { finalize } from 'rxjs';
import { CommonModule } from '@angular/common';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatTooltipModule } from '@angular/material/tooltip';

import { EntityHttpService } from '../../../services/entity-http.service';
import { EntitySummary } from '../../../models/entity-summary.model';
import { ValueKind } from '../../../models/entity.model';
import { ConfirmDialogComponent, ConfirmDialogData } from '../../../shared/ui/confirm-dialog.component';
import { SourceBadgeComponent } from '../../../shared/ui/source-badge.component';
import { localNameOfIri } from '../../../shared/utils/iri-names';
import { FileViewerDialogComponent } from '../../file-viewer-dialog/file-viewer-dialog.component';
import { RangeTypeChoiceDialogComponent, RangeTypeChoiceDialogData } from '../../range-type-choice-dialog/range-type-choice-dialog.component';
import { TypeSelectorDialogComponent, TypeSelectorDialogData } from '../../type-selector-dialog/type-selector-dialog.component';
import { PickedTerm, TermPickerDialogComponent, TermPickerDialogData } from '../../term-picker-dialog/term-picker-dialog.component';
import {
  EditableEntity, isPendingLinkValue, literalProblemOf, turnLiteralValueIntoPendingLink, turnPendingLinkIntoLiteralValue, valueKindOfValue
} from '../editable-entity';
import { LiteralChange, LiteralValueInputComponent } from '../literal-value-input/literal-value-input.component';
import {
  BOOKKEEPING_PREDICATE_IRIS, RICO_NAME_PROPERTY_IRI, datatypeOfNewLiteralValue, fixedDatatypeIriOf, isBlankValue, isTextOrLinkRow,
  valueKindOfNewValuesOf
} from '../property-sheet';
import { RangeCandidates, RangeCandidatesService, rangeTypeIrisOf } from '../range-candidates.service';

/** The values added by each "Show more". */
const VALUE_PAGE_SIZE = 100;

/** A direct link of a row whose switch to a relation was asked (⇄). */
export interface DirectLinkConversionRequest {
  property: any;
  linkedEntityValue: any;
}

/**
 * One property row of the entity editor, for the displayed entity or for a relation entity of a relation sub-form:
 * the label column (name, range, cardinality) and the values, each with its own kind: links to entities, literals
 * (literal-value-input), ✎ / ✓ / ×, the file viewer of a file path, "Add a value…" with the range candidates (a
 * drop-down, or the term picker beyond the maximum drop-down size), and "Create" (× only for a delete-only row,
 * `isDeleteOnly`; nothing for the bookkeeping dates). A text or link property starts its new values as literals, and
 * its new or edited literal can be switched to a link (🔗) and back (T). The row edits its entity
 * (`editableEntity`) and emits `valuesChanged` when it must be saved: its owner saves it.
 */
@Component({
  selector: 'app-property-row',
  standalone: true,
  imports: [CommonModule, MatButtonModule, MatDialogModule, MatTooltipModule, SourceBadgeComponent, LiteralValueInputComponent],
  templateUrl: './property-row.component.html'
})
export class PropertyRowComponent implements OnInit {

  /** The row: the entity's property object, or a main property placeholder. */
  @Input({ required: true }) property: any;
  /** The entity the row edits. */
  @Input({ required: true }) editableEntity!: EditableEntity;
  @Input() propertyLabel: string | null = null;
  /** Under the label, for an object property: its range. */
  @Input() rangeLocalNameLabel: any = null;
  /** An object property without value still shows its drop-down (main property rows). */
  @Input() showLinkPickerWithoutValue = false;
  /** False for the name field: no "+" to add a value. */
  @Input() canAddLiteralValue = true;
  /** The name field: no range nor cardinality under the label. */
  @Input() isNameField = false;
  /** The first, disabled option of the drop-down of an object property. */
  @Input() linkPickerPrompt = 'Add a value…';
  /** Choosing an entity replaces the internal values (the target line of a relation) instead of adding one. */
  @Input() isChosenEntityReplacingValues = false;
  /** False on a relation that is not entirely internal: its linked entities cannot be changed here (no drop-down). */
  @Input() canLinkAnotherEntity = true;
  /** In a relation sub-form: a narrower label column. */
  @Input() isInSubForm = false;
  /** False for the target line of a relation: its last value is removed by deleting the relation. */
  @Input() canDeleteLastValue = true;
  /** Values not shown, such as the displayed entity in the "connected with" line of its own relation. */
  @Input() hiddenValueIris: ReadonlySet<string> = new Set();
  /** The name of the entity, in the delete confirmation. */
  @Input() entityName = '';
  @Input({ required: true }) ontologyCatalog: any;
  @Input() internalDataSourceShortName: string | null = null;
  /**
   * A row of a property of no defined ontology (the unknown-ontologies tab): its values are shown, the internal ones with
   * their × only; no edit, no datatype choice, no "Add a value…", no "Create", no range nor cardinality.
   */
  @Input() isDeleteOnly = false;
  /** A delete-only row: the grey line under its label (the namespace of the property). */
  @Input() secondaryLabel: string | null = null;
  /** The label of the relation a direct link of this row can turn into ("Performance Relation"), or null: no ⇄. */
  @Input() relationLabelOfDirectLinks: string | null = null;

  /** The entity's values changed: its owner saves it. */
  @Output() valuesChanged = new EventEmitter<void>();
  @Output() entityNavigationRequested = new EventEmitter<string>();
  /** ⇄ on a direct link: the owner turns it into a relation. */
  @Output() directLinkConversionRequested = new EventEmitter<DirectLinkConversionRequest>();

  private matDialog = inject(MatDialog);
  private rangeCandidatesService = inject(RangeCandidatesService);
  private entityHttpService = inject(EntityHttpService);
  private changeDetectorRef = inject(ChangeDetectorRef);
  private destroyRef = inject(DestroyRef);

  readonly literalProblemOf = literalProblemOf;
  readonly fixedDatatypeIriOf = fixedDatatypeIriOf;
  readonly isPendingLinkValue = isPendingLinkValue;

  ngOnInit(): void {
    this.rangeCandidatesService.rangeCandidatesLoaded$.pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.changeDetectorRef.markForCheck());
    // loaded at once, so that the row shows the drop-down or, for a long list, the term picker button
    if (this.valueKindOfNewValues === 'IRI' && this.canLinkAnotherEntity && !this.isDeleteOnly && !this.isReadOnlyRow && this.rangeTypeIrisOf(this.property).length) {
      this.rangeCandidatesService.loadRangeCandidatesOnce(this.property);
    }
    if ((this.property?.values ?? []).some((value: any) => isPendingLinkValue(value))) this.rangeCandidatesService.loadRangeCandidatesOfAnyTypeOnce();
  }

  // ── Kinds of values ────────────────────────────────────────────────────────

  /** IRI when the row adds links (an object property), LITERAL when it adds literals. */
  get valueKindOfNewValues(): ValueKind | null {
    return valueKindOfNewValuesOf(this.property);
  }

  get isTextOrLinkRow(): boolean {
    return isTextOrLinkRow(this.property);
  }

  /** dcterms:created / dcterms:modified: written by the application, shown read-only. */
  get isBookkeepingRow(): boolean {
    return BOOKKEEPING_PREDICATE_IRIS.has(this.property?.predicateIri);
  }

  /** A borrowed property the editor never changes (the files of an Instantiation, the path of a storage location). */
  get isReadOnlyRow(): boolean {
    return !!this.property?.isReadOnlyRow;
  }

  /** The values not loaded yet ("Show more"), when the backend gave only the first ones. */
  get remainingValueCount(): number {
    return Math.max(0, (this.property?.valueCount ?? 0) - (this.property?.values?.length ?? 0));
  }

  isLoadingNextValuePage = false;

  /** "Show more": the next values are appended. They are never sent back when saving (a read-only property). */
  loadNextValuePage(): void {
    const propertyOfPage = this.property;
    this.isLoadingNextValuePage = true;
    this.entityHttpService.getPropertyValuePage(this.editableEntity.iri, propertyOfPage.predicateIri, propertyOfPage.values.length, VALUE_PAGE_SIZE)
      .pipe(finalize(() => { this.isLoadingNextValuePage = false; this.changeDetectorRef.markForCheck(); }))
      .subscribe({
        next: nextPage => {
          propertyOfPage.values = [...propertyOfPage.values, ...nextPage.values];
          propertyOfPage.valueCount = nextPage.valueCount;
        },
        error: (err) => console.error('Could not load more values:', err)
      });
  }

  valueKindOf(propertyValue: any): ValueKind | null {
    return valueKindOfValue(propertyValue, this.property);
  }

  /** 🔗: only for a text or link property, and only on a new value or a value being edited. */
  canSwitchLiteralToLink(literalValue: any): boolean {
    return this.isTextOrLinkRow && !this.isDeleteOnly && !!literalValue?.isBeingEdited && literalValue.dataSourceKind === 'INTERNAL';
  }

  switchLiteralToPendingLink(literalValue: any): void {
    turnLiteralValueIntoPendingLink(literalValue);
    this.rangeCandidatesService.loadRangeCandidatesOfAnyTypeOnce();
  }

  switchPendingLinkToLiteral(pendingLinkValue: any): void {
    turnPendingLinkIntoLiteralValue(pendingLinkValue);
  }

  // ── Object properties ──────────────────────────────────────────────────────

  rangeTypeIrisOf(objectProperty: any): string[] {
    return rangeTypeIrisOf(objectProperty);
  }

  rangeCandidatesOf(objectProperty: any): RangeCandidates | undefined {
    return this.rangeCandidatesService.rangeCandidatesOf(objectProperty);
  }

  loadRangeCandidatesOnce(objectProperty: any): void {
    this.rangeCandidatesService.loadRangeCandidatesOnce(objectProperty);
  }

  trackRangeCandidateByIri(_index: number, rangeCandidate: EntitySummary): string {
    return rangeCandidate.iri;
  }

  isValueShown(propertyValue: any): boolean {
    return !this.hiddenValueIris.has(propertyValue?.value);
  }

  /** The candidates of the row's new link (its range candidates), or of a pending link value (any entity). */
  linkCandidatesOf(pendingLinkValue: any | null): RangeCandidates | undefined {
    return pendingLinkValue ? this.rangeCandidatesService.rangeCandidatesOfAnyType() : this.rangeCandidatesOf(this.property);
  }

  loadLinkCandidatesOnce(pendingLinkValue: any | null): void {
    if (pendingLinkValue) this.rangeCandidatesService.loadRangeCandidatesOfAnyTypeOnce();
    else this.loadRangeCandidatesOnce(this.property);
  }

  onLinkCandidateChosen(selectChangeEvent: Event, pendingLinkValue: any | null): void {
    const chosenEntityIri = (selectChangeEvent.target as HTMLSelectElement).value;
    if (!chosenEntityIri) return;
    const chosenCandidate = this.linkCandidatesOf(pendingLinkValue)?.allCandidateEntities.find(candidateEntity => candidateEntity.iri === chosenEntityIri);
    (selectChangeEvent.target as HTMLSelectElement).value = '';
    if (!chosenCandidate) return;
    this.linkChosenEntityToRowOrPendingValue(chosenCandidate.iri, chosenCandidate.displayName, pendingLinkValue);
  }

  /**
   * The term picker in place of a drop-down too long to use: the range candidates of the row (its range types and
   * their subtypes), or for a pending link value any entity, or an IRI typed ("Use this IRI").
   */
  openTermPickerToChooseLinkedEntity(pendingLinkValue: any | null): void {
    const termPickerDialogData: TermPickerDialogData = {
      termPickerKind: 'ENTITY',
      entityTypeIris: pendingLinkValue ? [] : this.rangeTypeIrisOf(this.property),
      canUseTypedIri: !!pendingLinkValue,
      title: `${this.propertyLabel ?? 'Link'}: choose an entity`
    };
    this.matDialog.open<TermPickerDialogComponent, TermPickerDialogData, PickedTerm>(TermPickerDialogComponent, { width: '40rem', data: termPickerDialogData })
      .afterClosed().subscribe(pickedTerm => {
        if (!pickedTerm?.iri) return;
        this.linkChosenEntityToRowOrPendingValue(pickedTerm.iri, pickedTerm.label, pendingLinkValue);
        this.changeDetectorRef.markForCheck();
      });
  }

  private linkChosenEntityToRowOrPendingValue(chosenEntityIri: string, chosenEntityName: string, pendingLinkValue: any | null): void {
    if (pendingLinkValue) {
      this.editableEntity.linkPendingLinkValue(this.property, pendingLinkValue, chosenEntityIri, chosenEntityName);
      this.valuesChanged.emit();
      return;
    }
    this.linkChosenEntity(chosenEntityIri, chosenEntityName);
  }

  /** Links a chosen (or created) entity, replacing the internal values when the row asks so, and asks to save. */
  private linkChosenEntity(chosenEntityIri: string, chosenEntityName: string): void {
    if (this.isChosenEntityReplacingValues) {
      this.property.values = (this.property.values ?? []).filter((value: any) => value.dataSourceKind !== 'INTERNAL' || !this.isValueShown(value));
    }
    this.editableEntity.addLinkedEntityValue(this.property, chosenEntityIri, chosenEntityName, this.internalDataSourceShortName);
    this.valuesChanged.emit();
  }

  /** "Create" next to an object property's drop-down: creates an entity of its range and links it. */
  createEntityOfRangeAndLinkIt(): void {
    const rangeTypeIris: string[] = this.rangeTypeIrisOf(this.property);
    const rangeLocalNameOrNames = this.property.propertyDefinition?.rangeLocalNameOrNames ?? this.property.rangeLocalNameOrNames;
    const rangeTypeLocalNames: string[] = Array.isArray(rangeLocalNameOrNames) ? rangeLocalNameOrNames : [rangeLocalNameOrNames];
    if (!rangeTypeIris.length || !rangeTypeIris[0]) return;

    if (rangeTypeIris.length === 1) {
      this.openTypeSelectorDialogToCreateLinkedEntity(rangeTypeIris[0]);
      return;
    }
    // several possible types: the user picks one first
    const rangeTypeChoices = rangeTypeIris.map((rangeTypeIri, index) => ({ iri: rangeTypeIri, localName: rangeTypeLocalNames[index] || localNameOfIri(rangeTypeIri) }));
    this.matDialog.open(RangeTypeChoiceDialogComponent, { width: '450px', data: { rangeTypeChoices } as RangeTypeChoiceDialogData })
      .afterClosed().subscribe((chosenRangeType: any) => {
        if (chosenRangeType?.iri) this.openTypeSelectorDialogToCreateLinkedEntity(chosenRangeType.iri);
      });
  }

  private openTypeSelectorDialogToCreateLinkedEntity(rangeTypeIri: string): void {
    this.matDialog.open(TypeSelectorDialogComponent, {
      width: '600px',
      data: {
        typeIriOfNewEntity: rangeTypeIri,
        ontologyCatalog: this.ontologyCatalog,
        internalDataSourceShortName: this.internalDataSourceShortName
      } as TypeSelectorDialogData
    }).afterClosed().subscribe((createdEntity: any) => {
      // the dialog closes with the created entity on success
      if (!createdEntity?.iri) return;
      const createdEntityNameProperty = (createdEntity.properties ?? []).find((entityProperty: any) => entityProperty.predicateIri === RICO_NAME_PROPERTY_IRI);
      const createdEntityName = createdEntityNameProperty?.values?.[0]?.value ?? createdEntity.iri;
      this.linkChosenEntity(createdEntity.iri, createdEntityName);
      this.rangeCandidatesService.reloadAll(); // the new entity is offered from now on
    });
  }

  // ── Deleting a value ───────────────────────────────────────────────────────

  canDeleteValue(propertyValue: any): boolean {
    if (propertyValue?.dataSourceKind !== 'INTERNAL' || this.isBookkeepingRow || this.isReadOnlyRow) return false;
    return this.canDeleteLastValue || (this.property.values ?? []).filter((value: any) => !isBlankValue(value?.value) && this.isValueShown(value)).length > 1;
  }

  confirmAndDeleteValue(valueToDelete: any): void {
    const valueText: string = valueToDelete?.value ?? '';
    // a value that was never saved (empty, being typed, or a pending link) is just dropped
    if (valueText.trim() === '' || (valueToDelete.isBeingEdited && this.valueKindOf(valueToDelete) === 'LITERAL') || isPendingLinkValue(valueToDelete)) {
      this.property.values = this.property.values.filter((value: any) => value !== valueToDelete);
      return;
    }
    const propertyLabelForConfirmation = this.property.predicateLocalName ?? this.property.propertyDefinition?.label ?? localNameOfIri(this.property.predicateIri);
    this.matDialog.open(ConfirmDialogComponent, {
      width: '460px',
      data: {
        title: 'Delete this value?',
        message: 'The value is removed from the internal data source.',
        details: [
          { label: 'Entity', value: this.entityName },
          { label: 'Property', value: propertyLabelForConfirmation },
          { label: 'Value', value: valueToDelete?.linkedEntityName || valueText }
        ],
        confirmLabel: 'Delete',
        isDestructive: true
      } as ConfirmDialogData
    }).afterClosed().subscribe((isConfirmed: boolean) => {
      if (!isConfirmed) return;
      this.property.values = this.property.values.filter((value: any) => value !== valueToDelete);
      this.valuesChanged.emit();
    });
  }

  // ── Literal values ─────────────────────────────────────────────────────────

  /** A new empty value can be added once every existing value of the property is filled in. */
  canAddEmptyLiteralValue(): boolean {
    return !(this.property.values ?? []).some((existingValue: any) => isBlankValue(existingValue.value));
  }

  addEmptyLiteralValue(): void {
    this.editableEntity.addEmptyLiteralValue(this.property, datatypeOfNewLiteralValue(this.property, this.ontologyCatalog));
  }

  /** Applies what the literal input sends (the text, the datatype, the language tag) to the value. */
  applyLiteralChange(literalValue: any, literalChange: LiteralChange): void {
    literalValue.value = literalChange.value;
    literalValue.datatype = literalChange.datatypeIri;
    literalValue.languageTag = literalChange.languageTag;
  }

  /** ✓ (or Enter): ends the edit and saves; a blank value is removed rather than saved. */
  finishLiteralValueEditingAndSave(literalValue: any): void {
    literalValue.isBeingEdited = false;
    delete literalValue.savedLiteral;
    if (isBlankValue(literalValue.value)) {
      this.property.values = this.property.values.filter((value: any) => value !== literalValue);
    }
    this.valuesChanged.emit();
  }

  toggleLiteralValueEditing(literalValue: any): void {
    if (literalValue.isBeingEdited) {
      this.finishLiteralValueEditingAndSave(literalValue);
    } else {
      // what Escape, or discarding the change on leaving, restores
      literalValue.savedLiteral = { value: literalValue.value, datatype: literalValue.datatype ?? null, languageTag: literalValue.languageTag ?? null };
      literalValue.isBeingEdited = true;
    }
  }

  cancelLiteralValueEditing(literalValue: any): void {
    cancelLiteralValueEditing(literalValue);
  }

  // ── File paths ─────────────────────────────────────────────────────────────

  looksLikeLocalFilePath(text: string): boolean {
    if (!text) return false;
    const windowsDrivePathPattern = /^[a-zA-Z]:\\.*$/;             // C:\...
    const windowsUncPathPattern = /^\\\\[^\\]+\\[^\\]+/;           // \\Server\Share
    const unixPathPattern = /^\/(Users|home|tmp|var|etc|opt)/;     // /Users/... or /home/...
    const fileUrlPattern = /^file:\/\/\/.+/;                       // file:///...
    return windowsDrivePathPattern.test(text) || windowsUncPathPattern.test(text) || unixPathPattern.test(text) || fileUrlPattern.test(text);
  }

  /** Previews the file a file link points to; for an internal value, the chosen file replaces it. */
  openFileViewerForFileLink(fileLinkValue: any): void {
    const filePath = fileLinkValue?.value;
    if (!filePath) return;
    const isInternalValue = fileLinkValue.dataSourceKind === 'INTERNAL';
    this.matDialog.open(FileViewerDialogComponent, { width: '1000px', maxWidth: '95vw', data: { path: filePath, readOnly: !isInternalValue } })
      .afterClosed().subscribe((chosenFilePath) => {
        if (isInternalValue && chosenFilePath && chosenFilePath !== fileLinkValue.value) {
          fileLinkValue.value = chosenFilePath;
          this.valuesChanged.emit();
          this.changeDetectorRef.markForCheck();
        }
      });
  }
}

/** Escape in a value: back to its saved text, datatype and language tag (a new value is emptied). */
export function cancelLiteralValueEditing(literalValue: any): void {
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
