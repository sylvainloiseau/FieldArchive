import {ChangeDetectionStrategy,ChangeDetectorRef, Component, OnInit, OnDestroy, inject } from '@angular/core';
import { Subscription } from 'rxjs';
import { EntityEditorDialogService } from '../../services/entity-editor-dialog.service';
import { CommonModule, KeyValue } from '@angular/common';
import { FormsModule, ReactiveFormsModule, FormBuilder, FormGroup, FormArray, Validators } from '@angular/forms';
import { trigger, transition, style, animate } from '@angular/animations';

import { MatTooltipModule } from '@angular/material/tooltip';
import { MatDialogModule, MatDialog } from '@angular/material/dialog';
import {Entity, EntityType } from '../../models/ressource';

import { ListeEntitesComponent } from '../liste-entites/liste-entites.component';

import { GestionRessourcesService } from '../../services/gestion-ressources.service';
import { GestionProjetsComponent } from '../gestion-projets/gestion-projets.component';
import { error } from 'console';

import { Router } from '@angular/router';

import { MatDialogRef } from '@angular/material/dialog';


@Component({
  selector: 'app-gestion-ressources',
  standalone: true,
  imports: [CommonModule,
    FormsModule,
    ReactiveFormsModule,
    MatDialogModule,
    MatTooltipModule,
    ListeEntitesComponent],
  templateUrl: './gestion-ressources.component.html',
  styleUrl: './gestion-ressources.component.scss',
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
export class GestionRessourcesComponent implements OnInit, OnDestroy {
  /** Expanded ontologies (namespace) and sections (namespace|section name) of the type navigator. */
  private expanded = new Set<string>();
  private collapsed = new Set<string>();
  untypedSelected = false;
  loaded = false;

  formattedEntities : any[] = [];

  ontologyLabels : any[] = [];

  allRicoClasses : any[] = [];

  filteredEntityTypes: EntityType[] = [];
  selectedEntity: any | null = null;
  previousSelectedEntity: Entity | null = null;

  selectedType: string | null = null;
  selectedOntology : string | null = null;

  detailTab: 'ric' | 'foaf' | 'metadata' = 'ric';

  showPersonForm: boolean = false;
  isLoadingEntities : boolean = false;


  expandedIndex = 0;

  openEntityEditorDialog() {
    this.entityEditorDialogService.open(this.ontologyLabels, this.selectedEntity.iri);
  }

  private entitiesChangedSub?: Subscription;

  constructor(
    public dialog: MatDialog,
    private ontologyService: GestionRessourcesService,
    private cdr: ChangeDetectorRef,
    public  router:         Router,
    private entityEditorDialogService: EntityEditorDialogService

  ) {}

  ngOnDestroy(): void {
    this.entitiesChangedSub?.unsubscribe();
  }

  /** Ontologies start collapsed except RiC-O; their sections start expanded. */
  isOpen(key: string): boolean {
    if (key.includes('|')) return !this.collapsed.has(key);
    return this.expanded.has(key) || (key.startsWith(this.RICO_KEY) && !this.collapsed.has(key));
  }

  toggle(key: string): void {
    const open = this.isOpen(key);
    if (open) { this.expanded.delete(key); this.collapsed.add(key); }
    else { this.collapsed.delete(key); this.expanded.add(key); }
  }

  private readonly RICO_KEY = 'https://www.ica.org/standards/RiC/ontology';

  getOntologySections(ontology: any) {
    return [ontology.mainTypes, ontology.usedTypes, ontology.mainTerminologies]
      .filter(section => section)
      .map(section => Array.isArray(section) ? { name: '', value: section } : section)
      .filter(section => section.value?.length);
  }

  private readonly typeCollator = new Intl.Collator(undefined, { sensitivity: 'base', numeric: true });

  /** Sorts the types of each tree section (main / used / terminologies) by their local name, once at load. */
  private sortOntologySections(data: any): any {
    for (const ontology of Object.values<any>(data ?? {})) {
      for (const key of ['mainTypes', 'usedTypes', 'mainTerminologies']) {
        const section = ontology?.[key];
        const list = Array.isArray(section) ? section : section?.value;
        if (!Array.isArray(list)) continue;
        const sorted = [...list].sort((a, b) =>
          this.typeCollator.compare(this.extractEntityTypeFromIRI(a), this.extractEntityTypeFromIRI(b)));
        ontology[key] = Array.isArray(section) ? sorted : { ...section, value: sorted };
      }
    }
    return data;
  }

  extractEntityTypeFromIRI(iri : any ) : string {
    if (iri === null ) return "" ;
    if (iri.includes('#')) return iri.substring(iri.lastIndexOf('#') + 1)
    else if (iri.includes('/')) return iri.substring(iri.lastIndexOf('/') + 1);
    else return iri;
  }

  getLength(ontology: any): number {
    return (ontology.mainTypes?.value?.length ?? 0) +
          (ontology.mainTerminologies?.value?.length ?? 0) +
          (ontology.usedTypes?.value?.length ?? 0);
  }

  getOntologyTypesAndProperties(namespace: string) : any {
    this.ontologyService
      .getOntologyTypesAndProperties(namespace)
      .subscribe({
        next: (res) => {
          console.log('Schemaaaaaa:', res);
          return res;
        },
        error: (err) => {
          console.error('Error:', err);
          return null;
        }
      });
  }

  ontologyOrderComparator = (
    a: KeyValue<string, any>,
    b: KeyValue<string, any>
  ): number => {
    const priorityKey = 'https://www.ica.org/standards/RiC/ontology';

    if (a.key === priorityKey) return -1;
    if (b.key === priorityKey) return 1;

    return a.value.name.localeCompare(b.value.name);
  };

  ngOnInit() {

    // An update run from a question (header field / question dialog) changed the data: reload the list.
    this.entitiesChangedSub = this.ontologyService.entitiesChanged$.subscribe(() => {
      if (this.selectedType !== null || this.formattedEntities.length > 0) this.onEntityCreated();
    });

    // this.filteredEntities = [...this.allEntities];
    // this.filteredEntityTypes = [...this.entityTypes];
    // this.updateEntityTypeCounts();
    this.detailTab = 'ric';
    
  
    this.ontologyService.getTypes().subscribe({
      next: (data) => {
        console.log("Ontology Config and Data ", data);
        this.ontologyLabels = this.sortOntologySections(data);
        this.loaded = true;
        this.cdr.markForCheck();
      }
    });

  }

  handleChildData(data: any) {
    console.log('Received from child:', data);
    this.selectedEntity = { ...data }; // nouvelle ref
    this.openEntityEditorDialog();
    this.detailTab = 'ric';
    this.cdr.markForCheck();            
  }



  backToPreviousEntity() {
    if (this.previousSelectedEntity) {
      const prev = this.previousSelectedEntity;
      this.previousSelectedEntity = null;
      this.selectEntity(prev);
    }
  }

  onEntityCreated(): void {
    if (this.selectedType) {
      this.getAllEntitiesByPath(this.selectedOntology ?? '', this.selectedType);
    } else {
      this.getAllEntitiesWithoutType();
    }
  }

  getAllEntitiesWithoutType() {
    this.isLoadingEntities = true;
    this.selectedType = null;
    this.untypedSelected = true;

    this.ontologyService.getAllEntitiesByType('').subscribe({
      next: (data : any) => {
        console.log("Entities without a type ", " : ", data);  
        this.formattedEntities = data;
        this.isLoadingEntities = false;
        this.cdr.markForCheck();
      
      },
      error: (err : any) => {
        this.isLoadingEntities = false;
        console.error(err);
      }
    });
  }

  getAllEntitiesByPath(ontology_name : string ,entity_type: string) : void {
    this.isLoadingEntities = true;
    this.selectedType = entity_type;
    this.untypedSelected = false;
    console.log("Searching for Entity Type :", entity_type);
    this.selectedOntology = ontology_name;
    const typeUrl = this.ontologyService.getTypeUrlByName(ontology_name ?? '');
    //if (typeUrl) {
      this.ontologyService.getAllEntitiesByType(entity_type).subscribe({
        next: (data : any) => {
          console.log("Entities for type ", entity_type, " : ", data);  
          // this.allEntities = data;
          // this.formattedEntities = { [ontology_name]: data };
          this.formattedEntities = data;
          this.isLoadingEntities = false;
          this.cdr.markForCheck();

        },
        error: (err : any) => {
          this.isLoadingEntities = false;
          console.error(err);
        }
      });
    //}
  }

  // Select entity
  selectEntity(entity: Entity) {
    this.selectedEntity = entity;
  }


  // Edit entity
  editEntity(entity: Entity, event: Event) {
    event.stopPropagation(); // Prevent row click
    console.log('Edit entity:', entity);
    // TODO: Implement edit modal
  }

  // Save entity
  saveEntity() {
    if (this.selectedEntity) {
      console.log('Saving entity:', this.selectedEntity);
      // TODO: Implement save logic (API call)
    }
  }

  // Export data
  exportData() {
    console.log('Exporting data...');
    // TODO: Implement export functionality (CSV, JSON, etc.)
    
    // Simple JSON download example
    const dataStr = JSON.stringify(this.formattedEntities, null, 2);
    const dataBlob = new Blob([dataStr], { type: 'application/json' });
    const url = URL.createObjectURL(dataBlob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `ric-o-export-${new Date().toISOString().split('T')[0]}.json`;
    link.click();
    URL.revokeObjectURL(url);
  }

  // Get icon for entity type
  getIconPath(iconName: string): string {
    const icons: { [key: string]: string } = {
      'calendar': 'M8 2v3m8-3v3m-9 8h10M5 21h14a2 2 0 002-2V7a2 2 0 00-2-2H5a2 2 0 00-2 2v12a2 2 0 002 2z',
      'user': 'M16 7a4 4 0 11-8 0 4 4 0 018 0zM12 14a7 7 0 00-7 7h14a7 7 0 00-7-7z',
      'file-text': 'M9 12h6m-6 4h6m2 5H7a2 2 0 01-2-2V5a2 2 0 012-2h5.586a1 1 0 01.707.293l5.414 5.414a1 1 0 01.293.707V19a2 2 0 01-2 2z',
      'copy': 'M8 16H6a2 2 0 01-2-2V6a2 2 0 012-2h8a2 2 0 012 2v2m-6 12h8a2 2 0 002-2v-8a2 2 0 00-2-2h-8a2 2 0 00-2 2v8a2 2 0 002 2z',
      'users': 'M12 4.354a4 4 0 110 5.292M15 21H3v-1a6 6 0 0112 0v1zm0 0h6v-1a6 6 0 00-9-5.197M13 7a4 4 0 11-8 0 4 4 0 018 0z',
      'map-pin': 'M17.657 16.657L13.414 20.9a1.998 1.998 0 01-2.827 0l-4.244-4.243a8 8 0 1111.314 0z M15 11a3 3 0 11-6 0 3 3 0 016 0z',
      'archive': 'M5 8h14M5 8a2 2 0 110-4h14a2 2 0 110 4M5 8v10a2 2 0 002 2h10a2 2 0 002-2V8m-9 4h4'
    };
    return icons[iconName] || icons['file-text'];
  }



}