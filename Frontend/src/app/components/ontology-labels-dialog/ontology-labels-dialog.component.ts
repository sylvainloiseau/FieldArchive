import { Component, OnInit } from '@angular/core';
import { FormBuilder, FormGroup } from '@angular/forms';
import { OntologyLabelsService } from '../../services/ontology-labels.service';

import { FormsModule, ReactiveFormsModule } from '@angular/forms';
import { CommonModule } from '@angular/common';
import { MatDialogRef } from '@angular/material/dialog';

/** Edits the client-side ontology labels (namespace → short name). Not opened anywhere today. */
@Component({
  selector: 'app-ontology-labels-dialog',
  templateUrl: './ontology-labels-dialog.component.html',
  standalone: true,
  imports: [FormsModule, ReactiveFormsModule, CommonModule],
})
export class OntologyLabelsDialogComponent implements OnInit {

  ontologyLabelRows: { namespace: string; label: string }[] = [];
  newOntologyLabelForm: FormGroup;

  constructor(
    private ontologyLabelsService: OntologyLabelsService,
    private formBuilder: FormBuilder,
    private dialogRef: MatDialogRef<OntologyLabelsDialogComponent>
  ) {
    this.newOntologyLabelForm = this.formBuilder.group({
      namespace: [''],
      label: ['']
    });
  }

  ngOnInit() {
    this.ontologyLabelsService.ontologyLabels$.subscribe(ontologyLabels => {
      this.ontologyLabelRows = Object.entries(ontologyLabels).map(([namespace, label]) => ({
        namespace,
        label
      }));

      console.log("UPDATED LIST 👉", this.ontologyLabelRows); // debug
    });
  }

  updateOntologyLabel(namespace: string, newLabel: string) {
    this.ontologyLabelsService.updateOntologyLabel(namespace, newLabel);
  }

  deleteOntologyLabel(namespace: string) {
    this.ontologyLabelsService.deleteOntologyLabel(namespace);
  }

  addOntologyLabelFromForm() {
    const { namespace, label } = this.newOntologyLabelForm.value;

    if (!namespace?.trim() || !label?.trim()) return;

    this.ontologyLabelsService.addOntologyLabel(namespace.trim(), label.trim());
    this.newOntologyLabelForm.reset();
  }

  close(): void {
    this.dialogRef.close();
  }
}
