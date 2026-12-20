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
import { localNameOfIri } from '../../shared/utils/iri-names';

/** What the picker offers: entities (searched by name), or the types or properties of the ontology catalog. */
export type SparqlTermPickerKind = 'ENTITY' | 'TYPE' | 'PROPERTY';

export interface SparqlTermPickerDialogData {
  termPickerKind: SparqlTermPickerKind;
  sparqlTerms: SparqlTerm[];
  prefixDeclarations: PrefixDeclaration[];
}

/** The term chosen: its IRI and what to show for it. */
export interface PickedSparqlTerm {
  iri: string;
  label: string;
}

/** Picks an entity, a type or a property to insert in the SPARQL text; closes with a PickedSparqlTerm. */
@Component({
  selector: 'app-sparql-term-picker-dialog',
  standalone: true,
  imports: [CommonModule, FormsModule, MatDialogModule, MatButtonModule, MatFormFieldModule, MatInputModule],
  template: `
    <h2 mat-dialog-title>Insert {{ termPickerKindLabel }}</h2>
    <mat-dialog-content class="text-sm">
      <mat-form-field appearance="outline" subscriptSizing="dynamic" class="w-full mb-2">
        <mat-label>Search</mat-label>
        <input matInput [(ngModel)]="searchText" (ngModelChange)="onSearchTextChanged()" cdkFocusInitial autocomplete="off"
               [placeholder]="dialogData.termPickerKind === 'ENTITY' ? 'A name (2 letters at least)' : 'A label, a CURIE or an IRI'">
      </mat-form-field>
      <div class="max-h-80 overflow-y-auto border rounded-lg border-gray-200">
        <button *ngFor="let pickedTerm of pickableTerms" type="button" (click)="dialogRef.close(pickedTerm)"
                class="w-full text-left px-3 py-2 border-b border-gray-100 hover:bg-blue-50">
          <div class="font-medium">{{ pickedTerm.label }}</div>
          <div class="text-xs text-gray-500 truncate">{{ detailOf(pickedTerm) }}</div>
        </button>
        <p *ngIf="!pickableTerms.length" class="p-4 text-center text-gray-500">{{ isSearching ? 'Searching…' : 'Nothing found.' }}</p>
      </div>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button (click)="dialogRef.close()">Cancel</button>
    </mat-dialog-actions>
  `
})
export class SparqlTermPickerDialogComponent implements OnInit, OnDestroy {
  searchText = '';
  pickableTerms: PickedSparqlTerm[] = [];
  isSearching = false;
  private detailByIri = new Map<string, string>();
  private readonly entitySearchText$ = new Subject<string>();
  private entitySearchSubscription?: Subscription;

  constructor(public dialogRef: MatDialogRef<SparqlTermPickerDialogComponent, PickedSparqlTerm>,
              @Inject(MAT_DIALOG_DATA) public dialogData: SparqlTermPickerDialogData,
              private entityHttpService: EntityHttpService) {}

  get termPickerKindLabel(): string {
    return this.dialogData.termPickerKind === 'ENTITY' ? 'an entity' : this.dialogData.termPickerKind === 'TYPE' ? 'a type' : 'a property';
  }

  ngOnInit(): void {
    this.entitySearchSubscription = this.entitySearchText$.pipe(
      debounceTime(250),
      switchMap(searchText => searchText.trim().length < 2 ? of([] as CandidateEntity[])
        : this.entityHttpService.searchEntitiesByName(searchText, null, 30).pipe(catchError(() => of([] as CandidateEntity[]))))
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
      this.isSearching = this.searchText.trim().length >= 2;
      this.entitySearchText$.next(this.searchText);
      return;
    }
    const matchingTerms = sparqlTermsMatching(this.dialogData.sparqlTerms, this.searchText, this.dialogData.prefixDeclarations, 100);
    this.detailByIri = new Map(matchingTerms.map(sparqlTerm => [sparqlTerm.iri, `${curieOrIriOf(sparqlTerm.iri, this.dialogData.prefixDeclarations)} · ${sparqlTerm.ontologyName}`]));
    this.pickableTerms = matchingTerms.map(sparqlTerm => ({ iri: sparqlTerm.iri, label: sparqlTerm.label }));
  }

  detailOf(pickedTerm: PickedSparqlTerm): string {
    return this.detailByIri.get(pickedTerm.iri) ?? pickedTerm.iri;
  }
}
