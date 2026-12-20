import { Component, EventEmitter, Input, OnChanges, OnDestroy, OnInit, Output, SimpleChanges } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MatAutocompleteModule, MatAutocompleteSelectedEvent } from '@angular/material/autocomplete';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Subject, Subscription, debounceTime, of, switchMap, catchError, map } from 'rxjs';
import { PrefixDeclaration, QueryPlaceholderKind } from '../../models/sparql.model';
import { CandidateEntity } from '../../models/question.model';
import { DataSource } from '../../models/data-source.model';
import { EntityHttpService } from '../../services/entity-http.service';
import { PlaceholderOfText, QueryPlaceholderValue } from '../../shared/utils/query-placeholders';
import { SparqlTerm, curieOrIriOf, sparqlTermsMatching } from '../../shared/utils/sparql-terms';
import { expandCurie, isAbsoluteIri } from '../../shared/utils/curies';
import { localNameOfIri } from '../../shared/utils/iri-names';

/** A placeholder whose value changed. */
export interface PlaceholderValueChange {
  placeholderName: string;
  placeholderValue: QueryPlaceholderValue | undefined;
}

/** A placeholder whose kind the user corrected. */
export interface PlaceholderKindChange {
  placeholderName: string;
  placeholderKind: QueryPlaceholderKind;
}

interface EntitySearch {
  placeholderName: string;
  searchText: string;
  typeIri: string | null;
}

/**
 * One input per query placeholder of the SPARQL text: an entity found by its name, a type or a property of the
 * ontology catalog (or a CURIE / IRI typed in), a data source, or a text. An undeclared placeholder also gets a
 * kind select, to correct the kind inferred from its name.
 */
@Component({
  selector: 'app-query-placeholder-form',
  standalone: true,
  imports: [CommonModule, FormsModule, MatAutocompleteModule, MatFormFieldModule, MatInputModule, MatSelectModule, MatTooltipModule],
  template: `
    <div class="p-3 rounded-lg border border-amber-200 bg-amber-50/60">
      <div class="flex items-center gap-2 mb-2">
        <span class="section-label">Placeholders</span>
        <span class="text-xs text-gray-500">Give a value to each {{ '{{' }}…{{ '}}' }} of the query: it replaces every occurrence when the query runs.</span>
      </div>
      <div class="flex flex-wrap gap-3">
        <div *ngFor="let placeholder of placeholdersOfText" class="flex items-start gap-1">
          <ng-container>
            <!-- ENTITY -->
            <mat-form-field *ngIf="placeholder.kind === 'ENTITY'" appearance="outline" subscriptSizing="dynamic" class="w-72">
              <mat-label>{{ labelOf(placeholder) }}</mat-label>
              <input matInput [ngModel]="inputTextByPlaceholderName[placeholder.name]" (ngModelChange)="onEntityInputChanged(placeholder, $event)"
                     (blur)="takeTypedIriAsValue(placeholder)" [matAutocomplete]="entityAutocomplete" placeholder="Type a name, or paste an IRI">
              <mat-autocomplete #entityAutocomplete="matAutocomplete" (optionSelected)="onEntitySelected(placeholder, $event)">
                <mat-option *ngFor="let candidateEntity of entityCandidatesByPlaceholderName[placeholder.name] ?? []" [value]="candidateEntity">
                  <span class="font-medium">{{ candidateEntity.displayName }}</span>
                  <span class="text-xs text-gray-500"> · {{ typeLocalNamesOf(candidateEntity) }}{{ candidateEntity.dataSourceShortName ? ' · ' + candidateEntity.dataSourceShortName : '' }}</span>
                </mat-option>
              </mat-autocomplete>
              <mat-hint *ngIf="valueByPlaceholderName[placeholder.name]?.value as entityIri" class="truncate">{{ entityIri }}</mat-hint>
            </mat-form-field>

            <!-- TYPE / PROPERTY -->
            <mat-form-field *ngIf="placeholder.kind === 'TYPE' || placeholder.kind === 'PROPERTY'" appearance="outline" subscriptSizing="dynamic" class="w-72">
              <mat-label>{{ labelOf(placeholder) }}</mat-label>
              <input matInput [ngModel]="inputTextByPlaceholderName[placeholder.name]" (ngModelChange)="onTermInputChanged(placeholder, $event)"
                     (blur)="takeTypedIriAsValue(placeholder)" [matAutocomplete]="termAutocomplete" placeholder="Type a name, a CURIE or an IRI">
              <mat-autocomplete #termAutocomplete="matAutocomplete" (optionSelected)="onTermSelected(placeholder, $event)">
                <mat-option *ngFor="let sparqlTerm of termCandidatesOf(placeholder)" [value]="sparqlTerm">
                  <span class="font-medium">{{ sparqlTerm.label }}</span>
                  <span class="text-xs text-gray-500"> · {{ curieOrIriOf(sparqlTerm.iri) }}</span>
                </mat-option>
              </mat-autocomplete>
              <mat-hint *ngIf="valueByPlaceholderName[placeholder.name]?.value as termIri" class="truncate">{{ termIri }}</mat-hint>
            </mat-form-field>

            <!-- DATA_SOURCE -->
            <mat-form-field *ngIf="placeholder.kind === 'DATA_SOURCE'" appearance="outline" subscriptSizing="dynamic" class="w-60">
              <mat-label>{{ labelOf(placeholder) }}</mat-label>
              <mat-select [ngModel]="valueByPlaceholderName[placeholder.name]?.value" (ngModelChange)="onDataSourceSelected(placeholder, $event)">
                <mat-option *ngFor="let dataSource of dataSourcesWithGraph" [value]="dataSource.graphIri">
                  {{ dataSource.shortName }}<span class="text-xs text-gray-500"> · {{ dataSource.dataSourceKind === 'INTERNAL' ? 'internal' : 'external' }}</span>
                </mat-option>
              </mat-select>
            </mat-form-field>

            <!-- TEXT -->
            <mat-form-field *ngIf="placeholder.kind === 'TEXT'" appearance="outline" subscriptSizing="dynamic" class="w-60">
              <mat-label>{{ labelOf(placeholder) }}</mat-label>
              <input matInput [ngModel]="valueByPlaceholderName[placeholder.name]?.value" (ngModelChange)="emitPlaceholderValue(placeholder.name, $event ? { value: $event } : undefined)">
            </mat-form-field>
          </ng-container>

          <mat-form-field *ngIf="!placeholder.isDeclared || areDeclaredKindsEditable" appearance="outline" subscriptSizing="dynamic" class="w-32" matTooltip="The kind of this placeholder (guessed from its name when it was not declared)">
            <mat-label>Kind</mat-label>
            <mat-select [ngModel]="placeholder.kind" (ngModelChange)="placeholderKindChanged.emit({ placeholderName: placeholder.name, placeholderKind: $event })">
              <mat-option *ngFor="let placeholderKind of placeholderKinds" [value]="placeholderKind.id">{{ placeholderKind.label }}</mat-option>
            </mat-select>
          </mat-form-field>
        </div>
      </div>
    </div>
  `
})
export class QueryPlaceholderFormComponent implements OnInit, OnChanges, OnDestroy {
  @Input({ required: true }) placeholdersOfText: PlaceholderOfText[] = [];
  @Input({ required: true }) valueByPlaceholderName: Record<string, QueryPlaceholderValue | undefined> = {};
  @Input() typeTerms: SparqlTerm[] = [];
  @Input() propertyTerms: SparqlTerm[] = [];
  @Input() dataSources: DataSource[] = [];
  @Input() prefixDeclarations: PrefixDeclaration[] = [];
  /** Whether the kinds of the declared placeholders can be corrected (not for a demo query). */
  @Input() areDeclaredKindsEditable = false;
  /** Changes when another query is loaded: the inputs then start again from the values given. */
  @Input() loadedQueryKey = '';
  @Output() placeholderValueChanged = new EventEmitter<PlaceholderValueChange>();
  @Output() placeholderKindChanged = new EventEmitter<PlaceholderKindChange>();

  readonly placeholderKinds: { id: QueryPlaceholderKind; label: string }[] = [
    { id: 'ENTITY', label: 'Entity' }, { id: 'TYPE', label: 'Type' }, { id: 'PROPERTY', label: 'Property' },
    { id: 'DATA_SOURCE', label: 'Data source' }, { id: 'TEXT', label: 'Text' }
  ];
  /** What each input shows (the entity's name, the CURIE, the text typed). */
  inputTextByPlaceholderName: Record<string, string> = {};
  entityCandidatesByPlaceholderName: Record<string, CandidateEntity[]> = {};
  private readonly entitySearch$ = new Subject<EntitySearch>();
  private entitySearchSubscription?: Subscription;

  constructor(private entityHttpService: EntityHttpService) {}

  ngOnInit(): void {
    this.entitySearchSubscription = this.entitySearch$.pipe(
      debounceTime(250),
      switchMap(entitySearch => entitySearch.searchText.trim().length < 2
        ? of({ placeholderName: entitySearch.placeholderName, candidateEntities: [] as CandidateEntity[] })
        : this.entityHttpService.searchEntitiesByName(entitySearch.searchText, entitySearch.typeIri, 20).pipe(
            map(candidateEntities => ({ placeholderName: entitySearch.placeholderName, candidateEntities })),
            catchError(() => of({ placeholderName: entitySearch.placeholderName, candidateEntities: [] as CandidateEntity[] }))))
    ).subscribe(entitySearchResult => this.entityCandidatesByPlaceholderName[entitySearchResult.placeholderName] = entitySearchResult.candidateEntities);
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['loadedQueryKey'] && !changes['loadedQueryKey'].firstChange) {
      this.inputTextByPlaceholderName = {};
      this.entityCandidatesByPlaceholderName = {};
    }
    // an input shows the value given from outside (a default) until the user types in it
    for (const placeholder of this.placeholdersOfText) {
      const placeholderValue = this.valueByPlaceholderName[placeholder.name];
      if (placeholderValue && this.inputTextByPlaceholderName[placeholder.name] === undefined) {
        this.inputTextByPlaceholderName[placeholder.name] = placeholderValue.displayedValue ?? placeholderValue.value;
      }
    }
  }

  ngOnDestroy(): void {
    this.entitySearchSubscription?.unsubscribe();
  }

  get dataSourcesWithGraph(): DataSource[] {
    return this.dataSources.filter(dataSource => !!dataSource.graphIri);
  }

  labelOf(placeholder: PlaceholderOfText): string {
    return `{{${placeholder.name}}}` + (placeholder.label && placeholder.label !== placeholder.name ? ` — ${placeholder.label}` : '');
  }

  curieOrIriOf(iri: string): string {
    return curieOrIriOf(iri, this.prefixDeclarations);
  }

  typeLocalNamesOf(candidateEntity: CandidateEntity): string {
    return candidateEntity.typeIris.map(localNameOfIri).join(', ') || 'no type';
  }

  termCandidatesOf(placeholder: PlaceholderOfText): SparqlTerm[] {
    const sparqlTerms = placeholder.kind === 'TYPE' ? this.typeTerms : this.propertyTerms;
    return sparqlTermsMatching(sparqlTerms, this.inputTextByPlaceholderName[placeholder.name] ?? '', this.prefixDeclarations, 50);
  }

  onEntityInputChanged(placeholder: PlaceholderOfText, inputText: string | CandidateEntity): void {
    if (typeof inputText !== 'string') return; // an option chosen: onEntitySelected handles it
    this.inputTextByPlaceholderName[placeholder.name] = inputText;
    if (!inputText.trim()) this.emitPlaceholderValue(placeholder.name, undefined);
    this.entitySearch$.next({ placeholderName: placeholder.name, searchText: inputText, typeIri: placeholder.typeIri ?? null });
  }

  onEntitySelected(placeholder: PlaceholderOfText, optionSelectedEvent: MatAutocompleteSelectedEvent): void {
    const candidateEntity = optionSelectedEvent.option.value as CandidateEntity;
    this.inputTextByPlaceholderName[placeholder.name] = candidateEntity.displayName;
    this.emitPlaceholderValue(placeholder.name, { value: candidateEntity.iri, displayedValue: candidateEntity.displayName });
  }

  onTermInputChanged(placeholder: PlaceholderOfText, inputText: string | SparqlTerm): void {
    if (typeof inputText !== 'string') return;
    this.inputTextByPlaceholderName[placeholder.name] = inputText;
    if (!inputText.trim()) this.emitPlaceholderValue(placeholder.name, undefined);
  }

  onTermSelected(placeholder: PlaceholderOfText, optionSelectedEvent: MatAutocompleteSelectedEvent): void {
    const sparqlTerm = optionSelectedEvent.option.value as SparqlTerm;
    const displayedCurie = this.curieOrIriOf(sparqlTerm.iri);
    this.inputTextByPlaceholderName[placeholder.name] = displayedCurie;
    this.emitPlaceholderValue(placeholder.name, { value: sparqlTerm.iri, displayedValue: displayedCurie });
  }

  /** A full IRI, `<IRI>` or a CURIE of a known prefix typed in the input becomes the value. */
  takeTypedIriAsValue(placeholder: PlaceholderOfText): void {
    const typedText = (this.inputTextByPlaceholderName[placeholder.name] ?? '').trim();
    if (!typedText) return;
    const currentValue = this.valueByPlaceholderName[placeholder.name];
    if (currentValue && (currentValue.displayedValue ?? currentValue.value) === typedText) return;
    const namespaceByPrefix: Record<string, string> = {};
    for (const prefixDeclaration of this.prefixDeclarations) namespaceByPrefix[prefixDeclaration.prefix] = prefixDeclaration.namespaceIri;
    const iriWithoutBrackets = typedText.replace(/^<(.*)>$/, '$1');
    const expandedIri = expandCurie(iriWithoutBrackets, namespaceByPrefix);
    if (isAbsoluteIri(expandedIri)) this.emitPlaceholderValue(placeholder.name, { value: expandedIri, displayedValue: typedText });
  }

  onDataSourceSelected(placeholder: PlaceholderOfText, dataSourceGraphIri: string): void {
    const dataSource = this.dataSources.find(candidate => candidate.graphIri === dataSourceGraphIri);
    this.emitPlaceholderValue(placeholder.name, dataSourceGraphIri ? { value: dataSourceGraphIri, displayedValue: dataSource?.shortName } : undefined);
  }

  emitPlaceholderValue(placeholderName: string, placeholderValue: QueryPlaceholderValue | undefined): void {
    this.placeholderValueChanged.emit({ placeholderName, placeholderValue });
  }
}
