import { DataSourceKind } from '../../models/entity.model';
import { Component, Input } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MatTooltipModule } from '@angular/material/tooltip';

/**
 * Where a value or a type comes from: the internal data source (editable) or an external one
 * (read-only, with a lock).
 */
@Component({
  selector: 'app-source-badge',
  standalone: true,
  imports: [CommonModule, MatTooltipModule],
  template: `
    <span class="inline-flex items-center gap-0.5 px-1.5 py-0.5 rounded text-[10px] leading-none whitespace-nowrap"
          [ngClass]="dataSourceKind === 'INTERNAL' ? 'bg-blue-50 text-blue-700' : 'bg-gray-100 text-gray-600'"
          [matTooltip]="tooltipText">
      <span *ngIf="dataSourceKind !== 'INTERNAL'" aria-hidden="true">🔒</span>{{ dataSourceShortName || dataSourceKindLabel }}
    </span>
  `
})
export class SourceBadgeComponent {
  @Input() dataSourceKind: DataSourceKind | null | undefined = 'EXTERNAL';
  /** The data source's short name. */
  @Input() dataSourceShortName: string | null | undefined = null;

  /** Shown when the data source has no short name: "internal" or "external". */
  get dataSourceKindLabel(): string {
    return this.dataSourceKind === 'INTERNAL' ? 'internal' : 'external';
  }

  get tooltipText(): string {
    return this.dataSourceKind === 'INTERNAL'
      ? 'Internal data source (editable)'
      : `From the external source ${this.dataSourceShortName ?? ''} (read-only)`;
  }
}
