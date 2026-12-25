import { Component, Inject, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { Subject, Subscription, catchError, debounceTime, of, switchMap } from 'rxjs';
import { PrefixDeclaration } from '../../models/sparql.model';
import { CandidateEntity } from '../../models/question.model';
import { EntityHttpService } from '../../services/entity-http.service';
import { SparqlTerm, curieOrIriOf, sparqlTermsMatching } from '../../shared/utils/sparql-terms';
import { expandCurie, isAbsoluteIri } from '../../shared/utils/curies';
import { localNameOfIri } from '../../shared/utils/iri-names';

/** What the picker offers: entities (searched by name), or the types or properties of the ontology catalog. */
export type TermPickerKind = 'ENTITY' | 'TYPE' | 'PROPERTY';

export interface TermPickerDialogData {
  termPickerKind: TermPickerKind;
  /** TYPE and PROPERTY: the terms offered. */
  sparqlTerms?: SparqlTerm[];
  /** The prefixes shown in the details of the types and properties, and read in a CURIE typed for "Use this IRI". */
  prefixDeclarations?: PrefixDeclaration[];
  /** ENTITY: only the entities of these types or of their subtypes; none or empty: any entity. */
  entityTypeIris?: string[];
  /** ENTITY: offers "Use this IRI" when the text typed is an IRI or a CURIE (a value outside the project). */
  canUseTypedIri?: boolean;
  /** The title; by default "Insert an entity" (a type, a property). */
  title?: string;
}

/** The term chosen: its IRI and what to show for it ("" for an IRI typed with "Use this IRI"). */
export interface PickedTerm {
  iri: string;
  label: string;
}

/**
 * The term picker: picks an entity (searched by name, possibly among some types only), a type or a property. Used by
 * the SPARQL page to insert a term, and by the entity editor in place of a drop-down too long to use. Closes with a
 * PickedTerm.
 */
@Component({
  selector: 'app-term-picker-dialog',
  standalone: true,
  imports: [CommonModule, FormsModule, MatDialogModule, MatButtonModule, MatFormFieldModule, MatInputModule],
  template: `
    <h2 mat-dialog-title>{{ dialogTitle }}</h2>
    <mat-dialog-content class="text-sm">
      <mat-form-field appearance="outline" subscriptSizing="dynamic" class="w-full mb-2">
        <mat-label>Search</mat-label>
        <input matInput [(ngModel)]="searchText" (ngModelChange)="onSearchTextChanged()" cdkFocusInitial autocomplete="off"
               [placeholder]="searchFieldPlaceholder">
      </mat-form-field>
      <p *ngIf="entityTypeLocalNames.length" class="text-xs text-gray-500 mb-2">Among the entities of type {{ entityTypeLocalNames.join(', ') }} (and their subtypes).</p>
      <div class="max-h-80 overflow-y-auto border rounded-lg border-gray-200">
        <button *ngIf="typedIri" type="button" (click)="dialogRef.close({ iri: typedIri, label: '' })"
                class="w-full text-left px-3 py-2 border-b border-gray-100 hover:bg-blue-50">
          <div class="font-medium">Use this IRI</div>
          <div class="text-xs text-gray-500 truncate">{{ typedIri }}</div>
        </button>
        <button *ngFor="let pickedTerm of pickableTerms" type="button" (click)="dialogRef.close(pickedTerm)"
                class="w-full text-left px-3 py-2 border-b border-gray-100 hover:bg-blue-50">
          <div class="font-medium">{{ pickedTerm.label }}</div>
          <div class="text-xs text-gray-500 truncate">{{ detailOf(pickedTerm) }}</div>
        </button>
        <p *ngIf="!pickableTerms.length && !typedIri" class="p-4 text-center text-gray-500">{{ isSearching ? 'Searching…' : 'Nothing found.' }}</p>
      </div>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button (click)="dialogRef.close()">Cancel</button>
    </mat-dialog-actions>
  `
})
export class TermPickerDialogComponent implements OnInit, OnDestroy {
  searchText = '';
  pickableTerms: PickedTerm[] = [];
  isSearching = false;
  /** The text typed read as an IRI ("Use this IRI"), or null. */
  typedIri: string | null = null;
  private detailByIri = new Map<string, string>();
  private readonly entitySearchText$ = new Subject<string>();
  private entitySearchSubscription?: Subscription;

  constructor(public dialogRef: MatDialogRef<TermPickerDialogComponent, PickedTerm>,
              @Inject(MAT_DIALOG_DATA) public dialogData: TermPickerDialogData,
              private entityHttpService: EntityHttpService) {}

  get dialogTitle(): string {
    if (this.dialogData.title) return this.dialogData.title;
    return this.dialogData.termPickerKind === 'ENTITY' ? 'Insert an entity' : this.dialogData.termPickerKind === 'TYPE' ? 'Insert a type' : 'Insert a property';
  }

  get searchFieldPlaceholder(): string {
    if (this.dialogData.termPickerKind !== 'ENTITY') return 'A label, a CURIE or an IRI';
    return this.dialogData.canUseTypedIri ? 'A name (2 letters at least), an IRI or a CURIE' : 'A name (2 letters at least)';
  }

  get entityTypeLocalNames(): string[] {
    return this.dialogData.termPickerKind === 'ENTITY' ? (this.dialogData.entityTypeIris ?? []).map(localNameOfIri) : [];
  }

  ngOnInit(): void {
    this.entitySearchSubscription = this.entitySearchText$.pipe(
      debounceTime(250),
      switchMap(searchText => searchText.trim().length < 2 ? of([] as CandidateEntity[])
        : this.entityHttpService.searchEntitiesByName(searchText, this.dialogData.entityTypeIris ?? null, 30).pipe(catchError(() => of([] as CandidateEntity[]))))
    ).subscribe(candidateEntities => {
      this.isSearching = false;
      this.detailByIri = new Map(candidateEntities.map(candidateEntity => [candidateEntity.iri,
        `${candidateEntity.typeIris.map(localNameOfIri).join(', ') || 'no type'}${candidateEntity.dataSourceShortName ? ' · ' + candidateEntity.dataSourceShortName : ''} · ${candidateEntity.iri}`]));
      this.pickableTerms = candidateEntities.map(candidateEntity => ({ iri: candidateEntity.iri, label: candidateEntity.displayName }));
    });
    this.onSearchTextChanged();
  }

  ngOnDestroy(): void {
    this.entitySearchSubscription?.unsubscribe();
  }

  onSearchTextChanged(): void {
    if (this.dialogData.termPickerKind === 'ENTITY') {
      this.typedIri = this.dialogData.canUseTypedIri ? typedIriOf(this.searchText, this.dialogData.prefixDeclarations ?? []) : null;
      this.isSearching = this.searchText.trim().length >= 2;
      this.entitySearchText$.next(this.searchText);
      return;
    }
    const prefixDeclarations = this.dialogData.prefixDeclarations ?? [];
    const matchingTerms = sparqlTermsMatching(this.dialogData.sparqlTerms ?? [], this.searchText, prefixDeclarations, 100);
    this.detailByIri = new Map(matchingTerms.map(sparqlTerm => [sparqlTerm.iri, `${curieOrIriOf(sparqlTerm.iri, prefixDeclarations)} · ${sparqlTerm.ontologyName}`]));
    this.pickableTerms = matchingTerms.map(sparqlTerm => ({ iri: sparqlTerm.iri, label: sparqlTerm.label }));
  }

  detailOf(pickedTerm: PickedTerm): string {
    return this.detailByIri.get(pickedTerm.iri) ?? pickedTerm.iri;
  }
}

/**
 * The text typed read as an IRI: an absolute IRI (with `://`, or `urn:`), or a CURIE of a standard or declared
 * prefix, without spaces nor the characters an IRI cannot hold; null otherwise.
 */
export function typedIriOf(searchText: string, prefixDeclarations: PrefixDeclaration[]): string | null {
  const trimmedText = (searchText ?? '').trim();
  if (!trimmedText || /[\s<>"{}|\\^`]/.test(trimmedText)) return null;
  const namespaceByPrefix: Record<string, string> = {};
  for (const prefixDeclaration of prefixDeclarations) namespaceByPrefix[prefixDeclaration.prefix] = prefixDeclaration.namespaceIri;
  const expandedIri = expandCurie(trimmedText, namespaceByPrefix);
  if (!isAbsoluteIri(expandedIri)) return null;
  // something after the scheme ("http://" alone is no IRI)
  return /^[A-Za-z][A-Za-z0-9+.-]*:(\/\/)?[^/]/.test(expandedIri) ? expandedIri : null;
}
