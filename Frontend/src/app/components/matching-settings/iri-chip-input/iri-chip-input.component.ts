import { Component, EventEmitter, Input, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MatChipsModule, MatChipInputEvent } from '@angular/material/chips';
import { MatAutocompleteModule, MatAutocompleteSelectedEvent } from '@angular/material/autocomplete';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatTooltipModule } from '@angular/material/tooltip';
import { COMMA, ENTER } from '@angular/cdk/keycodes';
import { compactIri, expandCurie } from '../../../models/matching.model';

export interface IriOption {
  iri: string;
  curie: string;
  label?: string | null;
  /** Shown on the right of the option, e.g. usage counts. */
  hint?: string;
  /** Greyed in the chips (e.g. a predicate never used in the data). */
  unused?: boolean;
}

/** A list of IRIs as chips, with autocompletion; accepts a typed IRI or CURIE. */
@Component({
  selector: 'app-iri-chip-input',
  standalone: true,
  imports: [CommonModule, FormsModule, MatChipsModule, MatAutocompleteModule, MatFormFieldModule, MatTooltipModule],
  template: `
    <mat-form-field appearance="outline" subscriptSizing="dynamic" class="w-full iri-chip-input--dense">
      <mat-chip-grid #chipGrid>
        <mat-chip-row *ngFor="let iri of values" (removed)="removeIri(iri)" [matTooltip]="iri"
                      [ngClass]="isUnusedInData(iri) ? 'opacity-50' : ''">
          {{ compactIriForDisplay(iri) }}
          <button matChipRemove aria-label="remove">×</button>
        </mat-chip-row>
        <input [placeholder]="placeholder" [(ngModel)]="typedText" [matChipInputFor]="chipGrid" [matAutocomplete]="iriAutocomplete"
               [matChipInputSeparatorKeyCodes]="chipSeparatorKeyCodes" (matChipInputTokenEnd)="addTypedIriOrCurie($event)">
      </mat-chip-grid>
      <mat-autocomplete #iriAutocomplete="matAutocomplete" (optionSelected)="addSelectedIriOption($event)">
        <mat-option *ngFor="let iriOption of iriOptionsMatchingTypedText" [value]="iriOption.iri">
          <span class="text-sm">{{ iriOption.curie }}</span>
          <span *ngIf="iriOption.label" class="text-xs text-gray-500"> — {{ iriOption.label }}</span>
          <span *ngIf="iriOption.hint" class="text-xs text-gray-400 float-right ml-2">{{ iriOption.hint }}</span>
        </mat-option>
      </mat-autocomplete>
    </mat-form-field>
  `,
  styles: [`:host ::ng-deep .iri-chip-input--dense .mat-mdc-form-field-infix { padding-top: 6px; padding-bottom: 6px; min-height: 0; }`]
})
export class IriChipInputComponent {
  @Input() values: string[] = [];
  @Input() iriOptions: IriOption[] = [];
  @Input() prefixes: Record<string, string> = {};
  @Input() placeholder = 'Add…';
  @Output() valuesChange = new EventEmitter<string[]>();

  typedText = '';
  readonly chipSeparatorKeyCodes = [ENTER, COMMA];

  get iriOptionsMatchingTypedText(): IriOption[] {
    const lowerCaseTypedText = (this.typedText || '').toLowerCase();
    return this.iriOptions
      .filter(iriOption => !this.values.includes(iriOption.iri))
      .filter(iriOption => !lowerCaseTypedText || iriOption.curie.toLowerCase().includes(lowerCaseTypedText)
        || (iriOption.label ?? '').toLowerCase().includes(lowerCaseTypedText))
      .slice(0, 50);
  }

  compactIriForDisplay(iri: string): string {
    return compactIri(iri, this.prefixes);
  }

  isUnusedInData(iri: string): boolean {
    return !!this.iriOptions.find(iriOption => iriOption.iri === iri)?.unused;
  }

  addTypedIriOrCurie(chipInputEvent: MatChipInputEvent): void {
    const typedIriOrCurie = (chipInputEvent.value || '').trim();
    if (typedIriOrCurie) this.addIri(expandCurie(typedIriOrCurie, this.prefixes));
    chipInputEvent.chipInput.clear();
    this.typedText = '';
  }

  addSelectedIriOption(autocompleteSelectedEvent: MatAutocompleteSelectedEvent): void {
    this.addIri(autocompleteSelectedEvent.option.value);
    this.typedText = '';
  }

  removeIri(iri: string): void {
    this.valuesChange.emit(this.values.filter(valueIri => valueIri !== iri));
  }

  private addIri(iri: string): void {
    if (!this.values.includes(iri)) this.valuesChange.emit([...this.values, iri]);
  }
}
