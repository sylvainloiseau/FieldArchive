import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { EMPTY, of } from 'rxjs';
import { AssociationProposal, DescriptionCandidate, FileAssociationRequest } from '../../../models/file-association.model';
import { DescribedEntity } from '../../../models/folder-item.model';
import { EntityEditorDialogService } from '../../../services/entity-editor-dialog.service';
import { FileAssociationActionsService } from '../../../services/file-association-actions.service';
import { FileHttpService } from '../../../services/file-http.service';
import { DescribeItemDialogComponent } from './describe-item-dialog.component';

const RICO = 'https://www.ica.org/standards/RiC/ontology#';

describe('DescribeItemDialogComponent, link from the record to the event', () => {
  const newEntityOf = (typeName: string, name: string) => ({ existingIri: null, newEntity: { typeIri: RICO + typeName, name, date: null, activityTypeIri: null } });
  const request: FileAssociationRequest = {
    definedFolderIri: 'urn:folder', relativePaths: ['S3.wav'], folderRole: null, excludedRelativePaths: [],
    instantiation: newEntityOf('Instantiation', 'S3.wav'), recordResource: newEntityOf('Record', 'Record S3'), includedInRecordSetIri: null, event: newEntityOf('Activity', 'Activity S3'),
    eventLinkPropertyIri: null, areAlreadyIncludedFilesMoved: false, isTranscription: false, transcribedRecordResourceIri: null, transcribedRecording: null
  };
  const proposal: AssociationProposal = {
    request, referencedEntities: [], estimatedDates: [], isDateDoubtful: false, isOneInstantiationLikely: false, filesOfFolder: [], transcribedRecordingName: null
  };
  const eventCandidate = (typeName: string, name: string): DescriptionCandidate => ({
    entity: { iri: 'urn:' + name, name, level: 'EVENT', typeIri: RICO + typeName, date: null, dataSourceKind: 'INTERNAL', dataSourceShortName: 'p_internal' } as DescribedEntity,
    recordResources: [], events: [], reasons: [], score: 1, fileCount: 0
  });

  let fixture: ComponentFixture<DescribeItemDialogComponent>;
  let fileAssociationActionsService: jasmine.SpyObj<FileAssociationActionsService>;

  beforeEach(async () => {
    fileAssociationActionsService = jasmine.createSpyObj('FileAssociationActionsService', { associate: EMPTY });
    TestBed.configureTestingModule({
      imports: [DescribeItemDialogComponent],
      providers: [
        { provide: MAT_DIALOG_DATA, useValue: { definedFolderName: 'Corpus', item: { definedFolderIri: 'urn:folder', relativePath: 'S3.wav', name: 'S3.wav', itemKind: 'FILE' } } },
        { provide: MatDialogRef, useValue: { close: () => {} } },
        { provide: FileHttpService, useValue: { getProposal: () => of(structuredClone(proposal)), findCandidates: () => of([eventCandidate('Activity', 'Session 3'), eventCandidate('Event', 'Festival')]) } },
        { provide: FileAssociationActionsService, useValue: fileAssociationActionsService },
        { provide: EntityEditorDialogService, useValue: {} }
      ]
    });
    fixture = TestBed.createComponent(DescribeItemDialogComponent);
    await render();
  });

  async function render(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  const elementOf = <E extends HTMLElement>(selector: string): E => fixture.nativeElement.querySelector(selector);
  const linkSelect = () => elementOf<HTMLSelectElement>('select[aria-label="Link from the record to the event"]');
  const shownLink = () => linkSelect().selectedOptions[0]?.textContent?.trim();

  async function click(selector: string): Promise<void> {
    elementOf(selector).click();
    await render();
  }

  async function chooseLink(label: string): Promise<void> {
    linkSelect().selectedIndex = [...linkSelect().options].findIndex(option => option.textContent?.trim() === label);
    linkSelect().dispatchEvent(new Event('change'));
    await render();
  }

  it('names the default link, which follows the chosen event', async () => {
    expect(shownLink()).toBe('default link (documents)');
    await click('input[name="event-choice"][value="EXISTING"]');
    await click('input[aria-label="Festival"]');
    expect(shownLink()).toBe('default link (results or resulted from)');
    await click('input[aria-label="Session 3"]');
    expect(shownLink()).toBe('default link (documents)');
  });

  it('goes back to the default link when "documents" was chosen and the event is not an activity', async () => {
    await chooseLink('documents');
    await click('input[name="event-choice"][value="EXISTING"]');
    await click('input[aria-label="Session 3"]');
    expect(shownLink()).toBe('documents');
    await click('input[aria-label="Festival"]');
    expect(shownLink()).toBe('default link (results or resulted from)');

    // the same through New, then Existing again
    await click('input[name="event-choice"][value="NEW"]');
    await chooseLink('documents');
    await click('input[name="event-choice"][value="EXISTING"]');
    expect(shownLink()).toBe('default link (results or resulted from)');

    fixture.componentInstance.create();
    const sentRequest = fileAssociationActionsService.associate.calls.mostRecent().args[0];
    expect([sentRequest.event?.existingIri, sentRequest.eventLinkPropertyIri]).toEqual(['urn:Festival', null]);
  });
});
