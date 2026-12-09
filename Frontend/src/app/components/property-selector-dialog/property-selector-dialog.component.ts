import { Component, Inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatChipsModule } from '@angular/material/chips';
import { MatTooltipModule } from '@angular/material/tooltip';

/** The data of the PropertySelectorDialog. */
export interface PropertySelectorDialogData {
  /** The property definitions the entity's types allow and that the editor does not show yet. */
  addablePropertyDefinitions: any[];
  /** The ontology's configured main types (null when its configuration has none). */
  mainTypeIrisOfOntology: string[] | null;
  /** Local names of the properties never offered (configuration.json; null when none). */
  hiddenPropertyLocalNames: string[] | null;
}

/**
 * "Add property" dialog of the entity editor: the properties the entity's types allow,
 * filtered by the kind of their value (a literal, or an entity of a given type). Closes with
 * the chosen property definition.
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

  addablePropertyDefinitions: any[] = [];
  hiddenPropertyLocalNames: string[] = [];
  /** The main types that are a range of some addable property. */
  mainTypeIrisInRanges: string[] = [];
  otherRangeTypeIris: string[] = [];

  /** All the proposable property definitions (those listed in `hiddenPropertyLocalNames` are left out). */
  proposablePropertyDefinitions: any[] = [];
  propertyDefinitionsPassingValueKindFilter: any[] = [];
  /** 'literal', a range type IRI, or null for no filter. */
  valueKindFilter: string | null = null;

  constructor(@Inject(MAT_DIALOG_DATA) public propertySelectorDialogData: PropertySelectorDialogData,
              private dialogRef: MatDialogRef<PropertySelectorDialogComponent>) {
    this.addablePropertyDefinitions = propertySelectorDialogData.addablePropertyDefinitions ?? [];
    // configuration.json defines these for some ontologies only
    this.mainTypeIrisInRanges = propertySelectorDialogData.mainTypeIrisOfOntology ?? [];
    this.hiddenPropertyLocalNames = propertySelectorDialogData.hiddenPropertyLocalNames ?? [];
  }

  ngOnInit() {
    this.proposablePropertyDefinitions = this.addablePropertyDefinitions.filter((propertyDefinition: any) =>
      !this.hiddenPropertyLocalNames.includes(this.localNameOfIri(propertyDefinition.iri))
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

  localNameOfIri(iri : string | any) {
    if (iri.includes('#')){
      return iri.split('#').pop();
    }
    if (iri.includes('/')){
      return iri.split('/').pop();
    }
    else return iri;
  }

  /** One filter at a time, always applied to the full list: no value, 'literal', or a range type IRI. */
  applyValueKindFilter(valueKindFilter: string | null | undefined): void {
    this.valueKindFilter = valueKindFilter || null;
    if (!this.valueKindFilter) {
      this.propertyDefinitionsPassingValueKindFilter = this.proposablePropertyDefinitions;
    } else if (this.valueKindFilter === 'literal') {
      this.propertyDefinitionsPassingValueKindFilter = this.proposablePropertyDefinitions.filter(propertyDefinition => propertyDefinition.kind === 'DATA_PROPERTY');
    } else {
      const rangeTypeIri = this.valueKindFilter;
      this.propertyDefinitionsPassingValueKindFilter = this.proposablePropertyDefinitions.filter(
        propertyDefinition => (propertyDefinition.rangeTypes ?? []).some((rangeType: any) => rangeType.iri === rangeTypeIri)
      );
    }
  }

  onOtherRangeTypeSelected(selectChangeEvent: Event) {
    this.applyValueKindFilter((selectChangeEvent.target as HTMLSelectElement)?.value);
  }

  closeWithChosenPropertyDefinition(propertyDefinition: any) {
    this.dialogRef.close(propertyDefinition);
  }
}
