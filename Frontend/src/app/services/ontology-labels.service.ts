import { Injectable } from '@angular/core';
import { BehaviorSubject } from 'rxjs';
import { OntologyLabels, DEFAULT_ONTOLOGY_LABELS } from '../models/ontology-labels';

/** The client-side namespace → label map (distinct from the backend). */
@Injectable({
  providedIn: 'root'
})
export class OntologyLabelsService {

  private ontologyLabelsSubject = new BehaviorSubject<OntologyLabels>({...DEFAULT_ONTOLOGY_LABELS});
  ontologyLabels$ = this.ontologyLabelsSubject.asObservable();

  getOntologyLabels(): OntologyLabels {
    return this.ontologyLabelsSubject.value;
  }

  updateOntologyLabel(namespace: string, newLabel: string) {
    const updatedOntologyLabels = { ...this.getOntologyLabels(), [namespace]: newLabel };
    this.ontologyLabelsSubject.next(updatedOntologyLabels);
  }

  addOntologyLabel(namespace: string, label: string) {
    const updatedOntologyLabels = { ...this.getOntologyLabels(), [namespace]: label };
    this.ontologyLabelsSubject.next(updatedOntologyLabels);
  }

  deleteOntologyLabel(namespace: string) {
    const updatedOntologyLabels = { ...this.getOntologyLabels() };
    delete updatedOntologyLabels[namespace];
    this.ontologyLabelsSubject.next(updatedOntologyLabels);
  }

}
