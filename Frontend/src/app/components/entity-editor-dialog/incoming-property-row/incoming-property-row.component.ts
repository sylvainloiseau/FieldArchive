import { Component, EventEmitter, Input, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MatTooltipModule } from '@angular/material/tooltip';

import { IncomingStatement } from '../../../models/entity.model';
import { SourceBadgeComponent } from '../../../shared/ui/source-badge.component';
import { localNameOfIri } from '../../../shared/utils/iri-names';
import { IncomingPropertyRow } from '../incoming-statement-rows';

/**
 * One predicate of the incoming statements section of the entity editor, read-only: its label (in the direction of
 * the displayed entity, the stored predicate under it), then one bullet per subject, a link that opens it, with its
 * type, its source badge and ↔ when the entity also states the link; "Show N more" for a long list.
 */
@Component({
  selector: 'app-incoming-property-row',
  standalone: true,
  imports: [CommonModule, MatTooltipModule, SourceBadgeComponent],
  templateUrl: './incoming-property-row.component.html'
})
export class IncomingPropertyRowComponent {

  @Input({ required: true }) incomingPropertyRow!: IncomingPropertyRow;
  /** The grey line under the label when there is no stored predicate line (the namespace of an unknown ontology). */
  @Input() secondaryLabel: string | null = null;
  /** The next page of this row is being loaded. */
  @Input() isLoadingNextPage = false;

  @Output() entityNavigationRequested = new EventEmitter<string>();
  /** "Show more": the owner loads the next page of the row. */
  @Output() nextPageRequested = new EventEmitter<IncomingPropertyRow>();

  get remainingStatementCount(): number {
    return Math.max(0, this.incomingPropertyRow.statementCount - this.incomingPropertyRow.statements.length);
  }

  typeHintOf(incomingStatement: IncomingStatement): string {
    return incomingStatement.subjectTypeIris?.length ? localNameOfIri(incomingStatement.subjectTypeIris[0]) : '';
  }

  alsoStatedTooltipOf(): string {
    return this.incomingPropertyRow.inversePropertyLabel
      ? `Also stated on this entity as «${this.incomingPropertyRow.inversePropertyLabel}»`
      : 'Also stated on this entity, in the other direction';
  }

  trackIncomingStatement(_index: number, incomingStatement: IncomingStatement): string {
    return `${incomingStatement.subjectIri}|${incomingStatement.dataSourceKind}`;
  }
}
