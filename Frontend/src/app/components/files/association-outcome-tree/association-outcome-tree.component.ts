import { Component, Input, OnChanges } from '@angular/core';
import { FileAssociationResult } from '../../../models/file-association.model';
import { DescribedEntity } from '../../../models/folder-item.model';
import { createdEntitiesText } from '../../../services/file-association-actions.service';
import { fileNameOf } from '../../../shared/utils/file-paths';
import { GLYPH_BY_LEVEL, countText } from '../../../shared/utils/file-texts';

interface OutcomeNode {
  entity: DescribedEntity | null;
  isNew: boolean;
  children: OutcomeNode[];
  fileNames: string[];
}

/** What a dry run would write, from the events down to the files; what is new is marked. */
@Component({
  selector: 'app-association-outcome-tree',
  standalone: true,
  template: `
    @if (result; as result) {
      <p class="text-sm text-gray-700 mb-1">{{ createdText }}</p>
      @for (warning of result.warnings; track warning) { <p class="text-xs text-amber-700">⚠ {{ warning }}</p> }
      <div class="max-h-64 overflow-y-auto border rounded-lg border-gray-200 bg-gray-50 p-2 text-xs">
        @for (eventNode of eventNodes; track eventNode) {
          @if (eventNode.entity; as event) { <div>{{ glyphByLevel.EVENT }} <span class="font-medium">{{ event.name }}</span> {{ event.date ?? '' }} @if (eventNode.isNew) { <span class="ml-1 text-emerald-700">new</span> }</div> }
          @for (recordNode of eventNode.children; track recordNode) {
            @if (recordNode.entity; as record) { <div class="pl-4">{{ glyphByLevel.RECORD_RESOURCE }} <span class="font-medium">{{ record.name }}</span> @if (recordNode.isNew) { <span class="ml-1 text-emerald-700">new</span> }</div> }
            @for (instantiationNode of recordNode.children; track instantiationNode) {
              @if (instantiationNode.entity; as instantiation) {
                <div class="pl-8">{{ glyphByLevel.INSTANTIATION }} {{ instantiation.name }} @if (instantiationNode.isNew) { <span class="ml-1 text-emerald-700">new</span> }
                  @if (instantiationNode.fileNames.length > 1 || instantiationNode.fileNames[0] !== instantiation.name) { <span class="ml-1 text-gray-500">— {{ fileNamesText(instantiationNode.fileNames) }}</span> }
                </div>
              }
            }
          }
        }
      </div>
    }
  `
})
export class AssociationOutcomeTreeComponent implements OnChanges {
  @Input({ required: true }) result: FileAssociationResult | null = null;

  eventNodes: OutcomeNode[] = [];
  readonly glyphByLevel = GLYPH_BY_LEVEL;

  ngOnChanges(): void {
    const roots: OutcomeNode[] = [];
    const nodeIn = (nodes: OutcomeNode[], entity: DescribedEntity | null): OutcomeNode => {
      // a new entity has no IRI in a dry run: one name is one entity there
      const knownNode = nodes.find(node => node.entity === null ? entity === null : entity !== null && node.entity.iri === entity.iri && node.entity.name === entity.name);
      if (knownNode) return knownNode;
      const isNew = entity !== null && (this.result?.createdEntities ?? []).some(createdEntity => createdEntity.name === entity.name && createdEntity.level === entity.level && createdEntity.iri === entity.iri);
      const node: OutcomeNode = { entity, isNew, children: [], fileNames: [] };
      nodes.push(node);
      return node;
    };
    // a Record named by several outcomes has its event in the first of them only
    const eventByRecordName = new Map<string, DescribedEntity>();
    for (const outcome of this.result?.outcomes ?? []) if (outcome.recordResource && outcome.event) eventByRecordName.set(outcome.recordResource.name + outcome.recordResource.iri, outcome.event);
    for (const outcome of this.result?.outcomes ?? []) {
      const event = outcome.event ?? (outcome.recordResource ? eventByRecordName.get(outcome.recordResource.name + outcome.recordResource.iri) ?? null : null);
      const recordNode = nodeIn(nodeIn(roots, event).children, outcome.recordResource);
      if (!outcome.instantiation) continue;
      const instantiationNode = nodeIn(recordNode.children, outcome.instantiation);
      instantiationNode.fileNames.push(...(outcome.folderRole ? [countText(outcome.fileCount, 'file')] : outcome.relativePaths.map(fileNameOf)));
    }
    this.eventNodes = roots;
  }

  get createdText(): string {
    const createdText = this.result ? createdEntitiesText(this.result) : '';
    return createdText ? `Creates ${createdText}.` : 'Creates no entity.';
  }

  fileNamesText(fileNames: string[]): string {
    return fileNames.length <= 4 ? fileNames.join(', ') : `${fileNames.slice(0, 3).join(', ')} and ${fileNames.length - 3} more`;
  }
}
