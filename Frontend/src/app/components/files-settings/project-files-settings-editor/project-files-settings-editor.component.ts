import { Component, EventEmitter, Input, Output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { FilesSettings, FilesSettingsAnswer, NameTemplates, TechnicalPropertyKind } from '../../../models/defined-folder.model';
import { TextListInputComponent } from '../../../shared/ui/text-list-input.component';
import { LABEL_BY_TECHNICAL_PROPERTY } from '../../../shared/utils/file-texts';

const EXAMPLE = { fileName: 'S3.wav', baseName: 'S3', date: '2026-03-12' };

/** The files settings of the whole project: names of the created entities, technical properties, transcriptions. Edits them in place. */
@Component({
  selector: 'app-project-files-settings-editor',
  standalone: true,
  imports: [FormsModule, TextListInputComponent],
  template: `
    <div class="space-y-5 text-sm">
      <section>
        <h3 class="section-label mb-1">Names of the entities created from a file</h3>
        <div class="grid grid-cols-[8rem_1fr_1fr] gap-x-3 gap-y-2 items-center">
          @for (nameTemplate of nameTemplateFields; track nameTemplate.field) {
            <label [for]="'name-template-' + nameTemplate.field">{{ nameTemplate.label }}</label>
            <input [id]="'name-template-' + nameTemplate.field" type="text" [(ngModel)]="settings.nameTemplates[nameTemplate.field]" (ngModelChange)="settingsEdited.emit()" [placeholder]="defaultSettings.nameTemplates[nameTemplate.field]" class="px-2 py-1 border rounded border-gray-200">
            <span class="text-xs text-gray-500">{{ exampleOf(nameTemplate.field) }}</span>
          }
        </div>
        <p class="text-xs text-gray-500 mt-1"><code>{{ '{fileName}' }}</code> S3.wav, <code>{{ '{baseName}' }}</code> S3, <code>{{ '{date}' }}</code> the estimated date.</p>
      </section>
      <section>
        <h3 class="section-label mb-1">Written about each associated file</h3>
        <div class="space-y-1">
          @for (technicalProperty of technicalPropertyKinds; track technicalProperty) {
            <label class="flex items-center gap-2"><input type="checkbox" [checked]="settings.technicalProperties.includes(technicalProperty)" (change)="toggleTechnicalProperty(technicalProperty)"> {{ labelByTechnicalProperty[technicalProperty] }}</label>
          }
        </div>
        <p class="text-xs text-gray-500 mt-1">With checksums, a renamed or moved file is found again by its content, and a file altered without changing its size is seen.</p>
      </section>
      <section class="space-y-2">
        <h3 class="section-label">Transcriptions</h3>
        @for (transcriptionList of transcriptionLists; track transcriptionList.field) {
          <div>
            <div>{{ transcriptionList.label }}</div>
            <p class="text-xs text-gray-500">Known already: {{ known[transcriptionList.field].join(', ') }}</p>
            <app-text-list-input [texts]="settings[transcriptionList.field]" (textsChange)="settings[transcriptionList.field] = $event; settingsEdited.emit()" [placeholder]="transcriptionList.placeholder" [label]="transcriptionList.label"></app-text-list-input>
          </div>
        }
      </section>
    </div>
  `
})
export class ProjectFilesSettingsEditorComponent {
  @Input({ required: true }) settings!: FilesSettings;
  @Input({ required: true }) defaultSettings!: FilesSettings;
  @Input({ required: true }) known!: FilesSettingsAnswer['knownTranscriptionVocabulary'];
  @Output() settingsEdited = new EventEmitter<void>();

  readonly nameTemplateFields: { field: keyof NameTemplates; label: string }[] = [
    { field: 'instantiation', label: 'Instantiation' }, { field: 'recordResource', label: 'Record' }, { field: 'event', label: 'Activity' }
  ];
  readonly transcriptionLists: { field: 'transcriptionExtensions' | 'subtitleExtensions' | 'transcriptionWords'; label: string; placeholder: string }[] = [
    { field: 'transcriptionExtensions', label: 'Other extensions of transcription files', placeholder: 'antx' },
    { field: 'subtitleExtensions', label: 'Other extensions of subtitles', placeholder: 'sub' },
    { field: 'transcriptionWords', label: 'Other words of the names of transcriptions', placeholder: 'transkription' }
  ];
  readonly labelByTechnicalProperty = LABEL_BY_TECHNICAL_PROPERTY;
  readonly technicalPropertyKinds = Object.keys(LABEL_BY_TECHNICAL_PROPERTY) as TechnicalPropertyKind[];

  exampleOf(field: keyof NameTemplates): string {
    const template = this.settings.nameTemplates[field].trim() || this.defaultSettings.nameTemplates[field];
    return '→ ' + template.replaceAll('{fileName}', EXAMPLE.fileName).replaceAll('{baseName}', EXAMPLE.baseName).replaceAll('{date}', EXAMPLE.date);
  }

  toggleTechnicalProperty(technicalProperty: TechnicalPropertyKind): void {
    const technicalProperties = this.settings.technicalProperties;
    this.settings.technicalProperties = this.technicalPropertyKinds.filter(kind => kind === technicalProperty ? !technicalProperties.includes(kind) : technicalProperties.includes(kind));
    this.settingsEdited.emit();
  }
}
