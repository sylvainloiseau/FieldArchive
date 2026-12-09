import {ChangeDetectionStrategy,ChangeDetectorRef, Component, OnInit, OnDestroy } from '@angular/core';
import { Subscription } from 'rxjs';
import { EntityEditorDialogService } from '../../services/entity-editor-dialog.service';
import { CommonModule, KeyValue } from '@angular/common';
import { FormsModule, ReactiveFormsModule } from '@angular/forms';
import { trigger, transition, style, animate } from '@angular/animations';

import { MatTooltipModule } from '@angular/material/tooltip';
import { MatDialogModule } from '@angular/material/dialog';
import { EntitySummary } from '../../models/entity-summary.model';

import { EntityListComponent } from '../entity-list/entity-list.component';

import { EntityHttpService } from '../../services/entity-http.service';
import { OntologyHttpService } from '../../services/ontology-http.service';
import { SparqlHttpService } from '../../services/sparql-http.service';

/** One section of an ontology in the TypeNavigator: its main types, used types or main terminologies. */
interface TypeNavigatorSection {
  name: string;
  typeIris: string[];
}

@Component({
  selector: 'app-entities-page',
  standalone: true,
  imports: [CommonModule,
    FormsModule,
    ReactiveFormsModule,
    MatDialogModule,
    MatTooltipModule,
    EntityListComponent],
  templateUrl: './entities-page.component.html',
  styleUrl: './entities-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
  animations: [
    trigger('slideIn', [
      transition(':enter', [
        style({ transform: 'translateX(100%)', opacity: 0 }),
        animate('300ms ease-out', style({ transform: 'translateX(0)', opacity: 1 }))
      ]),
      transition(':leave', [
        animate('200ms ease-in', style({ transform: 'translateX(100%)', opacity: 0 }))
      ])
    ])
  ]
})
export class EntitiesPageComponent implements OnInit, OnDestroy {
  /** Expanded ontologies (namespace) and sections (namespace|section name) of the TypeNavigator. */
  private typeNavigatorKeysExpandedByUser = new Set<string>();
  private typeNavigatorKeysCollapsedByUser = new Set<string>();
  isUntypedEntitiesEntrySelected = false;
  isOntologyCatalogLoaded = false;

  entitySummariesOfSelectedType : EntitySummary[] = [];

  ontologyCatalog : any = [];

  entitySummaryToOpen: EntitySummary | null = null;

  typeIriSelectedInNavigator: string | null = null;
  ontologyNameOfSelectedType : string | null = null;

  areEntitySummariesLoading : boolean = false;

  openEntityEditorDialogForEntitySummary() {
    this.entityEditorDialogService.open(this.ontologyCatalog, this.entitySummaryToOpen!.iri);
  }

  private sparqlUpdateAppliedSubscription?: Subscription;

  constructor(
    private entityHttpService: EntityHttpService,
    private ontologyHttpService: OntologyHttpService,
    private sparqlHttpService: SparqlHttpService,
    private changeDetectorRef: ChangeDetectorRef,
    private entityEditorDialogService: EntityEditorDialogService

  ) {}

  ngOnDestroy(): void {
    this.sparqlUpdateAppliedSubscription?.unsubscribe();
  }

  /** Ontologies start collapsed except RiC-O; their sections start expanded. */
  isTypeNavigatorNodeExpanded(navigatorKey: string): boolean {
    if (navigatorKey.includes('|')) return !this.typeNavigatorKeysCollapsedByUser.has(navigatorKey);
    return this.typeNavigatorKeysExpandedByUser.has(navigatorKey)
      || (navigatorKey.startsWith(this.RICO_NAMESPACE_WITHOUT_HASH) && !this.typeNavigatorKeysCollapsedByUser.has(navigatorKey));
  }

  toggleTypeNavigatorNode(navigatorKey: string): void {
    const isExpanded = this.isTypeNavigatorNodeExpanded(navigatorKey);
    if (isExpanded) { this.typeNavigatorKeysExpandedByUser.delete(navigatorKey); this.typeNavigatorKeysCollapsedByUser.add(navigatorKey); }
    else { this.typeNavigatorKeysCollapsedByUser.delete(navigatorKey); this.typeNavigatorKeysExpandedByUser.add(navigatorKey); }
  }

  private readonly RICO_NAMESPACE_WITHOUT_HASH = 'https://www.ica.org/standards/RiC/ontology';

  /** The non-empty sections of an ontology in the TypeNavigator, in display order. */
  typeNavigatorSectionsOf(ontologyCatalogEntry: any): TypeNavigatorSection[] {
    return [
      { name: 'Main Types', typeIris: ontologyCatalogEntry.mainTypeIris },
      { name: 'Used Types', typeIris: ontologyCatalogEntry.usedTypeIris },
      { name: 'Main Terminologies', typeIris: ontologyCatalogEntry.mainTerminologyIris }
    ].filter(typeNavigatorSection => typeNavigatorSection.typeIris?.length);
  }

  private readonly typeLocalNameCollator = new Intl.Collator(undefined, { sensitivity: 'base', numeric: true });

  /** Sorts the types of each TypeNavigator section (main / used / terminologies) by their local name, once at load. */
  private sortTypeNavigatorSectionsByLocalName(ontologyCatalog: any): any {
    for (const ontologyCatalogEntry of Object.values<any>(ontologyCatalog ?? {})) {
      for (const sectionKey of ['mainTypeIris', 'usedTypeIris', 'mainTerminologyIris']) {
        const typeIrisOfSection = ontologyCatalogEntry?.[sectionKey];
        if (!Array.isArray(typeIrisOfSection)) continue;
        ontologyCatalogEntry[sectionKey] = [...typeIrisOfSection].sort((firstTypeIri, secondTypeIri) =>
          this.typeLocalNameCollator.compare(this.localNameOfIri(firstTypeIri), this.localNameOfIri(secondTypeIri)));
      }
    }
    return ontologyCatalog;
  }

  localNameOfIri(iri : any ) : string {
    if (iri === null ) return "" ;
    if (iri.includes('#')) return iri.substring(iri.lastIndexOf('#') + 1)
    else if (iri.includes('/')) return iri.substring(iri.lastIndexOf('/') + 1);
    else return iri;
  }

  typeCountInTypeNavigator(ontologyCatalogEntry: any): number {
    return (ontologyCatalogEntry.mainTypeIris?.length ?? 0) +
          (ontologyCatalogEntry.mainTerminologyIris?.length ?? 0) +
          (ontologyCatalogEntry.usedTypeIris?.length ?? 0);
  }

  ricoFirstThenByNameComparator = (
    firstOntology: KeyValue<string, any>,
    secondOntology: KeyValue<string, any>
  ): number => {
    const ricoNamespaceKey = 'https://www.ica.org/standards/RiC/ontology';

    if (firstOntology.key === ricoNamespaceKey) return -1;
    if (secondOntology.key === ricoNamespaceKey) return 1;

    return firstOntology.value.name.localeCompare(secondOntology.value.name);
  };

  ngOnInit() {

    // An update run from a question (header field / question dialog) changed the data: reload the list.
    this.sparqlUpdateAppliedSubscription = this.sparqlHttpService.sparqlUpdateApplied$.subscribe(() => {
      if (this.typeIriSelectedInNavigator !== null || this.entitySummariesOfSelectedType.length > 0) this.reloadEntitySummariesOfCurrentSelection();
    });

    this.ontologyHttpService.getOntologyCatalog().subscribe({
      next: (ontologyCatalog) => {
        console.log("Ontology catalog ", ontologyCatalog);
        this.ontologyCatalog = this.sortTypeNavigatorSectionsByLocalName(ontologyCatalog);
        this.isOntologyCatalogLoaded = true;
        this.changeDetectorRef.markForCheck();
      }
    });

  }

  onEntityOpenRequested(entitySummary: EntitySummary) {
    console.log('Received from child:', entitySummary);
    this.entitySummaryToOpen = { ...entitySummary }; // nouvelle ref
    this.openEntityEditorDialogForEntitySummary();
    this.changeDetectorRef.markForCheck();
  }

  reloadEntitySummariesOfCurrentSelection(): void {
    if (this.typeIriSelectedInNavigator) {
      this.loadEntitySummariesOfType(this.ontologyNameOfSelectedType ?? '', this.typeIriSelectedInNavigator);
    } else {
      this.loadUntypedEntitySummaries();
    }
  }

  loadUntypedEntitySummaries() {
    this.areEntitySummariesLoading = true;
    this.typeIriSelectedInNavigator = null;
    this.isUntypedEntitiesEntrySelected = true;

    this.entityHttpService.getUntypedEntitySummaries().subscribe({
      next: (untypedEntitySummaries) => {
        console.log("Entities without a type ", " : ", untypedEntitySummaries);
        this.entitySummariesOfSelectedType = untypedEntitySummaries;
        this.areEntitySummariesLoading = false;
        this.changeDetectorRef.markForCheck();

      },
      error: (err : any) => {
        this.areEntitySummariesLoading = false;
        console.error(err);
      }
    });
  }

  loadEntitySummariesOfType(ontologyName : string, typeIri: string) : void {
    this.areEntitySummariesLoading = true;
    this.typeIriSelectedInNavigator = typeIri;
    this.isUntypedEntitiesEntrySelected = false;
    console.log("Searching for Entity Type :", typeIri);
    this.ontologyNameOfSelectedType = ontologyName;
    this.entityHttpService.getEntitySummariesOfTypes(typeIri).subscribe({
      next: (entitySummaries) => {
        console.log("Entities for type ", typeIri, " : ", entitySummaries);
        this.entitySummariesOfSelectedType = entitySummaries;
        this.areEntitySummariesLoading = false;
        this.changeDetectorRef.markForCheck();

      },
      error: (err : any) => {
        this.areEntitySummariesLoading = false;
        console.error(err);
      }
    });
  }
}
