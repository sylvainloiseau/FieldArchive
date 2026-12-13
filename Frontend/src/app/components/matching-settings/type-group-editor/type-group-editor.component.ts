import { Component, EventEmitter, Input, OnChanges, OnDestroy, OnInit, Output, SimpleChanges } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Subject, debounceTime, switchMap, takeUntil, catchError, of } from 'rxjs';
import { MatchingSettingsHttpService } from '../../../services/matching-settings-http.service';
import { ComparatorName, TypeGroupCoverage, MatchingConcept, MatchingDefaults, PredicateCandidate, TypeCandidate, TypeGroup, ValidationIssue } from '../../../models/matching.model';
import { HELP_TEXT_BY_COMPARATOR_NAME } from '../../../shared/utils/matching-texts';
import { compactIri } from '../../../shared/utils/curies';
import { IriChipInputComponent, IriOption } from '../iri-chip-input/iri-chip-input.component';

const COMPARATOR_NAMES: ComparatorName[] = ['auto', 'string', 'name', 'text', 'exact', 'date', 'number', 'linkedEntity'];

/** The options each comparator accepts (mirrors the backend ComparatorKind). */
const COMPARATOR_OPTIONS: Record<ComparatorName, { name: string; label: string; kind: 'unit' | 'nonNegative' | 'boolean'; default: number | boolean }[]> = {
  auto: [], string: [], name: [], text: [],
  exact: [{ name: 'caseSensitive', label: 'Case sensitive', kind: 'boolean', default: false }],
  date: [{ name: 'partialOverlapScore', label: 'Score of overlapping dates', kind: 'unit', default: 0.85 }],
  number: [{ name: 'tolerance', label: 'Tolerance', kind: 'nonNegative', default: 0 }],
  linkedEntity: [{ name: 'labelFactor', label: 'Weight of a similar label vs the same entity', kind: 'unit', default: 0.9 }]
};

/** Edits one type group in place: its types, overrides and compared concepts. */
@Component({
  selector: 'app-type-group-editor',
  standalone: true,
  imports: [CommonModule, FormsModule, MatButtonModule, MatCheckboxModule, MatFormFieldModule, MatInputModule,
    MatSelectModule, MatTooltipModule, IriChipInputComponent],
  template: `
    <div class="space-y-4">
      <div class="grid grid-cols-[1fr_12rem] gap-3">
        <mat-form-field appearance="outline" subscriptSizing="dynamic">
          <mat-label>Label</mat-label>
          <input matInput [(ngModel)]="typeGroup.label" (ngModelChange)="emitEditedAndMaybeRefresh()">
        </mat-form-field>
        <mat-form-field appearance="outline" subscriptSizing="dynamic"
                        [matTooltip]="isTypeGroupIdLocked ? 'The id is fixed once saved: stored links refer to it.' : 'Lowercase letters, digits and dashes.'">
          <mat-label>Id</mat-label>
          <input matInput [(ngModel)]="typeGroup.id" (ngModelChange)="emitEditedAndMaybeRefresh()" [readonly]="isTypeGroupIdLocked">
        </mat-form-field>
      </div>
      <mat-form-field appearance="outline" subscriptSizing="dynamic" class="w-full">
        <mat-label>Note</mat-label>
        <input matInput [(ngModel)]="typeGroup.note" (ngModelChange)="emitEditedAndMaybeRefresh()">
      </mat-form-field>

      <div>
        <div class="text-sm font-medium mb-1">Equivalent types</div>
        <app-iri-chip-input [values]="typeGroup.equivalentTypes" [iriOptions]="typeChipOptions" [prefixes]="prefixes"
                            placeholder="Add a type…" (valuesChange)="typeGroup.equivalentTypes = $event; emitEditedAndMaybeRefresh(true)"></app-iri-chip-input>
        <p class="text-xs text-gray-500 mt-1" *ngIf="typeGroupCoverage">
          {{ includeSubclasses ? 'With their subclasses: ' : '' }}
          <span *ngFor="let sourceCoverage of typeGroupCoverage.coverageOfDataSources; let last = last">{{ sourceCoverage.dataSourceShortName }} {{ sourceCoverage.entityCount }}{{ last ? '' : ' · ' }}</span>
          entities
        </p>
      </div>

      <div class="flex gap-3">
        <mat-form-field appearance="outline" subscriptSizing="dynamic" class="w-48"
                        matTooltip="A pair is proposed when its score reaches this value (0–1).">
          <mat-label>Threshold</mat-label>
          <input matInput type="number" min="0" max="1" step="0.05" [placeholder]="'default ' + defaults.threshold"
                 [ngModel]="typeGroup.threshold" (ngModelChange)="typeGroup.threshold = numberOrNull($event); emitEditedAndMaybeRefresh()">
        </mat-form-field>
        <mat-form-field appearance="outline" subscriptSizing="dynamic" class="w-48"
                        matTooltip="Total weight of the concepts that must be comparable before a pair can be proposed.">
          <mat-label>Min. evidence</mat-label>
          <input matInput type="number" min="0" step="0.5" [placeholder]="'default ' + defaults.minimumComparedWeight"
                 [ngModel]="typeGroup.minimumComparedWeight" (ngModelChange)="typeGroup.minimumComparedWeight = numberOrNull($event); emitEditedAndMaybeRefresh()">
        </mat-form-field>
      </div>

      <div>
        <div class="flex items-center mb-1">
          <div class="text-sm font-medium">Compared concepts</div>
          <span class="flex-1"></span>
          <button mat-stroked-button (click)="addConcept()">+ Add concept</button>
        </div>
        <table class="w-full text-sm">
          <thead>
            <tr class="text-xs text-gray-500 text-left">
              <th class="py-1 w-36">Concept</th>
              <th class="py-1">Predicates</th>
              <th class="py-1 w-36">Compare</th>
              <th class="py-1 w-36" matTooltip="Weight of the concept in the mean">Weight</th>
              <th class="py-1 w-10 text-center" matTooltip="Required: a pair is only proposed when this concept could be compared">Req</th>
              <th class="py-1 w-10 text-center" matTooltip="Blocking key: on large sources, only entities sharing a key are compared">Blk</th>
              <th class="py-1 w-32" matTooltip="Share of the group's entities that have a value, per source">Coverage</th>
              <th class="w-14"></th>
            </tr>
          </thead>
          <tbody>
            <ng-container *ngFor="let conceptName of conceptNames(); trackBy: trackConceptName">
              <tr class="border-t border-gray-100 align-top" *ngIf="typeGroup.concepts[conceptName] as concept">
                <td class="py-1 pr-2">
                  <input class="w-full px-1 py-0.5 border rounded border-gray-200" [ngModel]="conceptName" (change)="renameConcept(conceptName, $any($event.target).value)">
                </td>
                <td class="py-1 pr-2">
                  <app-iri-chip-input [values]="concept.predicates" [iriOptions]="predicateChipOptions" [prefixes]="prefixes"
                                      placeholder="Add a predicate…" (valuesChange)="concept.predicates = $event; emitEditedAndMaybeRefresh(true)"></app-iri-chip-input>
                  <p *ngIf="comparatorWarningOf(concept) as comparatorWarning" class="text-xs text-amber-700 mt-0.5">{{ comparatorWarning }}</p>
                </td>
                <td class="py-1 pr-2">
                  <select class="w-full px-1 py-1 border rounded border-gray-200" [(ngModel)]="concept.comparator" (ngModelChange)="dropOptionsOfOtherComparators(concept)"
                          [title]="comparatorHelpText(concept.comparator)">
                    <option *ngFor="let comparatorName of comparatorNames" [value]="comparatorName">{{ comparatorName }}</option>
                  </select>
                  <p class="text-[11px] text-gray-500 leading-tight mt-0.5">{{ comparatorHelpText(concept.comparator) }}</p>
                </td>
                <td class="py-1 pr-2">
                  <div class="flex items-center gap-1">
                    <input type="range" min="0.5" max="10" step="0.5" class="w-20" [(ngModel)]="concept.weight" (ngModelChange)="emitEditedAndMaybeRefresh()">
                    <input type="number" min="0.5" max="100" step="0.5" class="w-14 px-1 border rounded border-gray-200" [(ngModel)]="concept.weight" (ngModelChange)="emitEditedAndMaybeRefresh()">
                  </div>
                </td>
                <td class="py-1 text-center">
                  <input type="checkbox" [checked]="typeGroup.requiredConcepts.includes(conceptName)" (change)="toggleConceptRequired(conceptName)">
                </td>
                <td class="py-1 text-center">
                  <input type="checkbox" [(ngModel)]="concept.blocking" (ngModelChange)="emitEditedAndMaybeRefresh()">
                </td>
                <td class="py-1 text-xs">
                  <div *ngFor="let sourceCoverage of typeGroupCoverage?.coverageOfDataSources ?? []" [hidden]="!sourceCoverage.entityCount"
                       [ngClass]="coveragePercentClass(conceptName, sourceCoverage.coverageByConceptName[conceptName]?.percentageOfEntities ?? 0)">
                    {{ sourceCoverage.dataSourceShortName }} {{ sourceCoverage.coverageByConceptName[conceptName]?.percentageOfEntities ?? 0 | number:'1.0-0' }} %
                  </div>
                </td>
                <td class="py-1 text-right whitespace-nowrap">
                  <button *ngIf="comparatorOptionsOf(concept).length" class="px-1 text-gray-600" matTooltip="Options" (click)="toggleComparatorOptions(conceptName)">⚙</button>
                  <button class="px-1 text-red-600" matTooltip="Remove" (click)="removeConcept(conceptName)">×</button>
                </td>
              </tr>
              <tr *ngIf="conceptNameWithComparatorOptionsShown === conceptName && typeGroup.concepts[conceptName] as concept">
                <td></td>
                <td colspan="7" class="pb-2">
                  <div class="flex flex-wrap gap-4 p-2 rounded bg-gray-50 text-xs">
                    <label *ngFor="let comparatorOption of comparatorOptionsOf(concept)" class="flex items-center gap-1">
                      {{ comparatorOption.label }}
                      <input *ngIf="comparatorOption.kind === 'boolean'" type="checkbox" [checked]="comparatorOptionValue(concept, comparatorOption) === true"
                             (change)="setComparatorOption(concept, comparatorOption.name, $any($event.target).checked)">
                      <input *ngIf="comparatorOption.kind !== 'boolean'" type="number" class="w-20 px-1 border rounded border-gray-200"
                             [min]="0" [max]="comparatorOption.kind === 'unit' ? 1 : null" step="0.05"
                             [ngModel]="comparatorOptionValue(concept, comparatorOption)" (ngModelChange)="setComparatorOption(concept, comparatorOption.name, numberOrNull($event))">
                    </label>
                  </div>
                </td>
              </tr>
            </ng-container>
          </tbody>
        </table>
      </div>

      <div *ngIf="suggestedPredicates.length">
        <button type="button" class="text-sm text-blue-700" (click)="arePredicateSuggestionsShown = !arePredicateSuggestionsShown">
          {{ arePredicateSuggestionsShown ? '▾' : '▸' }} Predicates used by these types and not compared ({{ suggestedPredicates.length }})
        </button>
        <div *ngIf="arePredicateSuggestionsShown" class="mt-1 border rounded-lg divide-y border-gray-200 divide-gray-200">
          <div *ngFor="let predicateCandidate of suggestedPredicates" class="flex items-center gap-2 px-2 py-1 text-sm">
            <div class="flex-1 min-w-0">
              <span class="font-medium">{{ predicateCandidate.curie }}</span>
              <span class="text-xs text-gray-500 ml-1">{{ predicateCandidate.mostFrequentValueKind }} · {{ usageTextOfPredicate(predicateCandidate) }}</span>
              <div class="text-xs text-gray-400 truncate">{{ predicateCandidate.sampleValues.join(' · ') }}</div>
            </div>
            <span class="text-xs text-gray-500">{{ predicateCandidate.suggestedComparator }}</span>
            <button mat-button (click)="addConceptForPredicate(predicateCandidate)">Add as concept</button>
            <select class="text-xs border rounded px-1 py-0.5 border-gray-200" (change)="addPredicateToConcept(predicateCandidate, $any($event.target).value); $any($event.target).value = ''">
              <option value="">Add to…</option>
              <option *ngFor="let conceptName of conceptNames()" [value]="conceptName">{{ conceptName }}</option>
            </select>
          </div>
        </div>
      </div>

      <div *ngIf="issuesShownInEditor.length" class="text-xs space-y-0.5">
        <p *ngFor="let issueShown of issuesShownInEditor" [ngClass]="issueShown.severity === 'error' ? 'text-red-700' : 'text-amber-700'">
          {{ issueShown.severity === 'error' ? '✕' : '⚠' }} <span class="text-gray-500">{{ issueShown.where }}</span> {{ issueShown.message }}
        </p>
      </div>
    </div>
  `
})
export class TypeGroupEditorComponent implements OnInit, OnChanges, OnDestroy {
  @Input({ required: true }) typeGroup!: TypeGroup;
  @Input({ required: true }) defaults!: MatchingDefaults;
  @Input() prefixes: Record<string, string> = {};
  @Input() includeSubclasses = true;
  @Input() typeCandidates: TypeCandidate[] = [];
  @Input() isTypeGroupIdLocked = false;
  /** Issues of this group, with paths relative to the group ("concepts.name.weight"). */
  @Input() issuesOfTypeGroup: { severity: 'error' | 'warning'; issue: ValidationIssue; relativePath: string }[] = [];
  @Output() typeGroupEdited = new EventEmitter<void>();

  readonly comparatorNames = COMPARATOR_NAMES;
  predicateCandidates: PredicateCandidate[] = [];
  typeGroupCoverage: TypeGroupCoverage | null = null;
  arePredicateSuggestionsShown = false;
  conceptNameWithComparatorOptionsShown: string | null = null;
  private typeGroupRefreshRequested$ = new Subject<void>();
  private destroy$ = new Subject<void>();

  constructor(private matchingSettingsHttpService: MatchingSettingsHttpService) {}

  ngOnInit(): void {
    this.typeGroupRefreshRequested$.pipe(
      debounceTime(400),
      switchMap(() => this.matchingSettingsHttpService.getPredicateCandidates(this.typeGroup.equivalentTypes)
        .pipe(catchError(() => of([] as PredicateCandidate[])))),
      takeUntil(this.destroy$)
    ).subscribe(predicateCandidates => this.predicateCandidates = predicateCandidates);
    this.typeGroupRefreshRequested$.pipe(
      debounceTime(600),
      switchMap(() => this.matchingSettingsHttpService.getTypeGroupCoverage(this.typeGroup, this.prefixes, this.includeSubclasses)
        .pipe(catchError(() => of(null)))),
      takeUntil(this.destroy$)
    ).subscribe(typeGroupCoverage => this.typeGroupCoverage = typeGroupCoverage);
    this.typeGroupRefreshRequested$.next();
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['typeGroup'] && !changes['typeGroup'].firstChange) {
      this.conceptNameWithComparatorOptionsShown = null;
      this.typeGroupRefreshRequested$.next();
    }
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  get typeChipOptions(): IriOption[] {
    return this.typeCandidates.map(typeCandidate => ({
      iri: typeCandidate.iri, curie: typeCandidate.curie, label: typeCandidate.label,
      hint: Object.keys(typeCandidate.usageCountByDataSourceShortName).length
        ? this.usageText(typeCandidate.usageCountByDataSourceShortName) : (typeCandidate.isDefined ? 'defined' : '')
    }));
  }

  get predicateChipOptions(): IriOption[] {
    return this.predicateCandidates.map(predicateCandidate => ({
      iri: predicateCandidate.iri, curie: predicateCandidate.curie, label: predicateCandidate.label,
      hint: Object.keys(predicateCandidate.usageCountByDataSourceShortName).length
        ? this.usageText(predicateCandidate.usageCountByDataSourceShortName) : 'unused',
      unused: !Object.keys(predicateCandidate.usageCountByDataSourceShortName).length
    }));
  }

  get suggestedPredicates(): PredicateCandidate[] {
    const predicatesAlreadyCompared = new Set(Object.values(this.typeGroup.concepts).flatMap(concept => concept?.predicates ?? []));
    return this.predicateCandidates.filter(predicateCandidate =>
      Object.keys(predicateCandidate.usageCountByDataSourceShortName).length && !predicatesAlreadyCompared.has(predicateCandidate.iri));
  }

  get issuesShownInEditor(): { severity: 'error' | 'warning'; where: string; message: string }[] {
    // unused predicates are shown greyed in the chips, not repeated here
    return this.issuesOfTypeGroup
      .filter(issueOfTypeGroup => issueOfTypeGroup.issue.code !== 'UNUSED_PREDICATE')
      .map(issueOfTypeGroup => ({ severity: issueOfTypeGroup.severity, where: issueOfTypeGroup.relativePath, message: issueOfTypeGroup.issue.message }));
  }

  conceptNames(): string[] {
    return Object.keys(this.typeGroup.concepts);
  }

  trackConceptName(_: number, conceptName: string): string {
    return conceptName;
  }

  emitEditedAndMaybeRefresh(shouldRefreshCoverage = false): void {
    this.typeGroupEdited.emit();
    if (shouldRefreshCoverage) this.typeGroupRefreshRequested$.next();
  }

  numberOrNull(inputValue: unknown): number | null {
    if (inputValue === '' || inputValue === null || inputValue === undefined) return null;
    const parsedNumber = Number(inputValue);
    return isNaN(parsedNumber) ? null : parsedNumber;
  }

  comparatorHelpText(comparatorName: ComparatorName): string {
    return HELP_TEXT_BY_COMPARATOR_NAME[comparatorName] ?? '';
  }

  usageTextOfPredicate(predicateCandidate: PredicateCandidate): string {
    return this.usageText(predicateCandidate.usageCountByDataSourceShortName);
  }

  private usageText(countByDataSource: Record<string, number>): string {
    return Object.entries(countByDataSource).map(([dataSourceShortName, usageCount]) => `${dataSourceShortName} ${usageCount}`).join(', ');
  }

  coveragePercentClass(conceptName: string, percent: number): string {
    if (this.typeGroup.requiredConcepts.includes(conceptName) && percent < 50) return 'text-red-600 font-medium';
    return percent === 0 ? 'text-gray-400' : 'text-gray-700';
  }

  comparatorWarningOf(concept: MatchingConcept): string | null {
    const predicateKinds = concept.predicates
      .map(predicateIri => this.predicateCandidates.find(predicateCandidate => predicateCandidate.iri === predicateIri)?.mostFrequentValueKind)
      .filter((predicateKind): predicateKind is string => !!predicateKind && predicateKind !== 'unknown');
    if (!predicateKinds.length) return null;
    const areAllIris = predicateKinds.every(predicateKind => predicateKind === 'iri');
    if (concept.comparator === 'number' && areAllIris) return 'These predicates link to entities: numbers cannot be compared.';
    if (concept.comparator === 'date' && areAllIris) return 'Linked entities are only compared as dates when they are rico:Date entities.';
    if (['string', 'name', 'exact', 'text'].includes(concept.comparator) && areAllIris) return 'Linked entities will be compared by their name.';
    if (concept.comparator === 'linkedEntity' && predicateKinds.every(predicateKind => predicateKind.startsWith('literal'))) return 'These predicates hold literals: they are compared as names.';
    return null;
  }

  addConcept(): void {
    let conceptNumber = 1;
    while (this.typeGroup.concepts['concept' + conceptNumber]) conceptNumber++;
    this.typeGroup.concepts['concept' + conceptNumber] = { predicates: [], comparator: 'auto', weight: 1, blocking: false, options: {} };
    this.emitEditedAndMaybeRefresh();
  }

  removeConcept(conceptName: string): void {
    delete this.typeGroup.concepts[conceptName];
    this.typeGroup.requiredConcepts = this.typeGroup.requiredConcepts.filter(requiredConceptName => requiredConceptName !== conceptName);
    this.emitEditedAndMaybeRefresh(true);
  }

  renameConcept(oldConceptName: string, newConceptName: string): void {
    newConceptName = (newConceptName || '').trim();
    if (!newConceptName || newConceptName === oldConceptName || this.typeGroup.concepts[newConceptName]) return;
    const conceptsWithRenamedKey: Record<string, MatchingConcept> = {};
    for (const [conceptName, concept] of Object.entries(this.typeGroup.concepts)) {
      conceptsWithRenamedKey[conceptName === oldConceptName ? newConceptName : conceptName] = concept;
    }
    this.typeGroup.concepts = conceptsWithRenamedKey;
    this.typeGroup.requiredConcepts = this.typeGroup.requiredConcepts.map(requiredConceptName =>
      requiredConceptName === oldConceptName ? newConceptName : requiredConceptName);
    this.emitEditedAndMaybeRefresh(true);
  }

  toggleConceptRequired(conceptName: string): void {
    const requiredConcepts = this.typeGroup.requiredConcepts;
    this.typeGroup.requiredConcepts = requiredConcepts.includes(conceptName)
      ? requiredConcepts.filter(requiredConceptName => requiredConceptName !== conceptName) : [...requiredConcepts, conceptName];
    this.emitEditedAndMaybeRefresh();
  }

  dropOptionsOfOtherComparators(concept: MatchingConcept): void {
    const optionNamesOfComparator = new Set(COMPARATOR_OPTIONS[concept.comparator].map(comparatorOption => comparatorOption.name));
    for (const optionName of Object.keys(concept.options ?? {})) if (!optionNamesOfComparator.has(optionName)) delete concept.options[optionName];
    this.emitEditedAndMaybeRefresh();
  }

  comparatorOptionsOf(concept: MatchingConcept) {
    return COMPARATOR_OPTIONS[concept.comparator] ?? [];
  }

  comparatorOptionValue(concept: MatchingConcept, comparatorOption: { name: string; default: number | boolean }): number | boolean {
    return concept.options?.[comparatorOption.name] ?? comparatorOption.default;
  }

  setComparatorOption(concept: MatchingConcept, optionName: string, value: number | boolean | null): void {
    concept.options = concept.options ?? {};
    if (value === null) delete concept.options[optionName]; else concept.options[optionName] = value;
    this.emitEditedAndMaybeRefresh();
  }

  toggleComparatorOptions(conceptName: string): void {
    this.conceptNameWithComparatorOptionsShown = this.conceptNameWithComparatorOptionsShown === conceptName ? null : conceptName;
  }

  addConceptForPredicate(predicateCandidate: PredicateCandidate): void {
    let conceptName = compactIri(predicateCandidate.iri, this.prefixes).replace(/^.*:/, '').replace(/[^A-Za-z0-9_]/g, '_');
    if (!/^[A-Za-z]/.test(conceptName)) conceptName = 'p_' + conceptName;
    let uniqueConceptName = conceptName;
    for (let suffixNumber = 2; this.typeGroup.concepts[uniqueConceptName]; suffixNumber++) uniqueConceptName = conceptName + suffixNumber;
    this.typeGroup.concepts[uniqueConceptName] = {
      predicates: [predicateCandidate.iri], comparator: predicateCandidate.suggestedComparator, weight: 1, blocking: false, options: {}
    };
    this.emitEditedAndMaybeRefresh(true);
  }

  addPredicateToConcept(predicateCandidate: PredicateCandidate, conceptName: string): void {
    const concept = this.typeGroup.concepts[conceptName];
    if (!concept || concept.predicates.includes(predicateCandidate.iri)) return;
    concept.predicates = [...concept.predicates, predicateCandidate.iri];
    this.emitEditedAndMaybeRefresh(true);
  }
}
