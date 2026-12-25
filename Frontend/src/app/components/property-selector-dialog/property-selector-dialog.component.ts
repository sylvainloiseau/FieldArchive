import { Component, Inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatChipsModule } from '@angular/material/chips';
import { MatTooltipModule } from '@angular/material/tooltip';
import { localNameOfIri } from '../../shared/utils/iri-names';
import { RelationClass } from '../../models/ontology-catalog.model';

/** The data of the PropertySelectorDialog. */
export interface PropertySelectorDialogData {
  /** The relation classes the entity can be the source (or a connected entity) of and that the editor does not show yet. */
  addableRelationClasses?: RelationClass[];
  /** The property definitions the entity's types allow and that the editor does not show yet. */
  addablePropertyDefinitions: any[];
  /** The ontology's configured main types (null when its configuration has none). */
  mainTypeIrisOfOntology: string[] | null;
  /** Local names of the properties never offered (configuration.json; null when none). */
  hiddenPropertyLocalNames: string[] | null;
}

/** What the PropertySelectorDialog closes with: a property, or a relation class. */
export type PropertySelectorDialogResult = { chosenPropertyDefinition: any } | { chosenRelationClass: RelationClass };

/**
 * "Add property" dialog of the entity editor: the properties the entity's types allow, and the relation classes it can
 * be the source of, filtered by the kind of their value (a literal, an entity of a given type, or a relation; a text
 * or link property passes every filter but "relation"). Closes with a PropertySelectorDialogResult.
 */
@Component({
  selector: 'app-property-selector-dialog',
  imports: [
    CommonModule,
    MatDialogModule,
    MatButtonModule,
    MatChipsModule,
    MatTooltipModule
  ],
  templateUrl: './property-selector-dialog.component.html'
})
export class PropertySelectorDialogComponent implements OnInit {

  readonly localNameOfIri = localNameOfIri;

  addablePropertyDefinitions: any[] = [];
  hiddenPropertyLocalNames: string[] = [];
  /** The main types that are a range of some addable property. */
  mainTypeIrisInRanges: string[] = [];
  otherRangeTypeIris: string[] = [];

  /** All the proposable property definitions (those listed in `hiddenPropertyLocalNames` are left out). */
  proposablePropertyDefinitions: any[] = [];
  propertyDefinitionsPassingValueKindFilter: any[] = [];
  /** 'literal', 'relation', a range type IRI, or null for no filter. */
  valueKindFilter: string | null = null;

  addableRelationClasses: RelationClass[] = [];
  relationClassesPassingValueKindFilter: RelationClass[] = [];

  constructor(@Inject(MAT_DIALOG_DATA) public propertySelectorDialogData: PropertySelectorDialogData,
              private dialogRef: MatDialogRef<PropertySelectorDialogComponent>) {
    this.addablePropertyDefinitions = propertySelectorDialogData.addablePropertyDefinitions ?? [];
    // configuration.json defines these for some ontologies only
    this.mainTypeIrisInRanges = propertySelectorDialogData.mainTypeIrisOfOntology ?? [];
    this.hiddenPropertyLocalNames = propertySelectorDialogData.hiddenPropertyLocalNames ?? [];
    this.addableRelationClasses = propertySelectorDialogData.addableRelationClasses ?? [];
    this.relationClassesPassingValueKindFilter = this.addableRelationClasses;
  }

  ngOnInit() {
    this.proposablePropertyDefinitions = this.addablePropertyDefinitions.filter((propertyDefinition: any) =>
      !this.hiddenPropertyLocalNames.includes(localNameOfIri(propertyDefinition.iri))
    );
    this.propertyDefinitionsPassingValueKindFilter = this.proposablePropertyDefinitions;

    const rangeTypeIrisOfAllProperties: string[] = [...new Set<string>(
      this.addablePropertyDefinitions
        .flatMap((propertyDefinition: any) => propertyDefinition.rangeTypes ?? [])
        .map((rangeType: any) => rangeType.iri)
        .filter((rangeTypeIri: any) => !!rangeTypeIri)
    )];
    this.mainTypeIrisInRanges = this.mainTypeIrisInRanges.filter((mainTypeIri: string) => rangeTypeIrisOfAllProperties.includes(mainTypeIri));
    this.otherRangeTypeIris = rangeTypeIrisOfAllProperties.filter((rangeTypeIri: string) => !this.mainTypeIrisInRanges.includes(rangeTypeIri));
  }


  /** One filter at a time, always applied to the full list: no value, 'literal', or a range type IRI. */
  applyValueKindFilter(valueKindFilter: string | null | undefined): void {
    this.valueKindFilter = valueKindFilter || null;
    this.relationClassesPassingValueKindFilter = !this.valueKindFilter || this.valueKindFilter === 'relation' ? this.addableRelationClasses : [];
    if (this.valueKindFilter === 'relation') {
      this.propertyDefinitionsPassingValueKindFilter = [];
    } else if (!this.valueKindFilter) {
      this.propertyDefinitionsPassingValueKindFilter = this.proposablePropertyDefinitions;
    } else if (this.valueKindFilter === 'literal') {
      this.propertyDefinitionsPassingValueKindFilter = this.proposablePropertyDefinitions.filter(propertyDefinition =>
        propertyDefinition.kind === 'DATA_PROPERTY' || isTextOrLinkPropertyDefinition(propertyDefinition));
    } else {
      // a text or link property may link an entity of any type
      const rangeTypeIri = this.valueKindFilter;
      this.propertyDefinitionsPassingValueKindFilter = this.proposablePropertyDefinitions.filter(propertyDefinition =>
        isTextOrLinkPropertyDefinition(propertyDefinition)
        || (propertyDefinition.rangeTypes ?? []).some((rangeType: any) => rangeType.iri === rangeTypeIri)
      );
    }
  }

  valueKindChipLabelOf(propertyDefinition: any): string {
    if (isTextOrLinkPropertyDefinition(propertyDefinition)) return 'text or link';
    return propertyDefinition.kind === 'OBJECT_PROPERTY' ? 'entity' : 'literal';
  }

  valueKindChipClassOf(propertyDefinition: any): string {
    if (isTextOrLinkPropertyDefinition(propertyDefinition)) return 'bg-amber-100 text-amber-800';
    return propertyDefinition.kind === 'OBJECT_PROPERTY' ? 'bg-blue-100 text-blue-700' : 'bg-emerald-100 text-emerald-700';
  }

  onOtherRangeTypeSelected(selectChangeEvent: Event) {
    this.applyValueKindFilter((selectChangeEvent.target as HTMLSelectElement)?.value);
  }

  closeWithChosenPropertyDefinition(propertyDefinition: any) {
    this.dialogRef.close({ chosenPropertyDefinition: propertyDefinition } as PropertySelectorDialogResult);
  }

  closeWithChosenRelationClass(relationClass: RelationClass) {
    this.dialogRef.close({ chosenRelationClass: relationClass } as PropertySelectorDialogResult);
  }
}

/** A text or link property (declared without a range): its values may be literals or links to entities of any type. */
function isTextOrLinkPropertyDefinition(propertyDefinition: any): boolean {
  return propertyDefinition?.kind === 'TEXT_OR_LINK_PROPERTY';
}
