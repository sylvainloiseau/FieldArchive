import { Injectable } from '@angular/core';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { EMPTY, MonoTypeOperatorFunction, Observable, Subject, catchError, map, of, switchMap, tap } from 'rxjs';
import {
  AddFileChoice, AddFileChoiceDialogComponent, AddFileChoiceDialogData
} from '../components/files/add-file-choice-dialog/add-file-choice-dialog.component';
import { existingEntityChoice, folderRoleWithCandidate, requestOfCandidate } from '../components/files/candidate-request';
import {
  RemoveAssociationChoice, RemoveAssociationDialogComponent, RemoveAssociationDialogData
} from '../components/files/remove-association-dialog/remove-association-dialog.component';
import {
  AssociationRemovalResult, DescribeTogetherRequest, DescriptionCandidate, FileAssociationRequest, FileAssociationResult, RelinkRequest, RelinkResult, TechnicalPropertiesUpdate
} from '../models/file-association.model';
import { FolderItem, FolderRole, ItemAssociation } from '../models/folder-item.model';
import { ConfirmDialogComponent, ConfirmDialogData } from '../shared/ui/confirm-dialog.component';
import { backendErrorMessageOf } from '../shared/utils/backend-error-message';
import { countText, typeLabelOfEntity } from '../shared/utils/file-texts';
import { FileHttpService } from './file-http.service';

/**
 * Applies the changes of associations the same way everywhere: the questions that the change raises, then the change, then a
 * snackbar with "Undo". The observables emit the applied result, or complete without emitting when the user cancels or the
 * change fails (the message is then shown).
 */
@Injectable({
  providedIn: 'root'
})
export class FileAssociationActionsService {

  /** Emits after every applied change, an undo included, so that the lists reload. */
  readonly associationsChanged$ = new Subject<void>();

  constructor(private fileHttpService: FileHttpService, private matDialog: MatDialog, private snackBar: MatSnackBar) {}

  /** "Create all": the whole chain with the default choices, without a question. */
  describeWithDefaults(definedFolderIri: string, relativePath: string): Observable<FileAssociationResult> {
    return this.fileHttpService.getProposal(definedFolderIri, [relativePath]).pipe(
      switchMap(proposal => this.fileHttpService.associate(proposal.request, false)), this.showingAssociationResult());
  }

  associate(fileAssociationRequest: FileAssociationRequest): Observable<FileAssociationResult> {
    return this.fileHttpService.associate(fileAssociationRequest, false).pipe(this.showingAssociationResult());
  }

  describeTogether(describeTogetherRequest: DescribeTogetherRequest): Observable<FileAssociationResult> {
    return this.fileHttpService.describeTogether(describeTogetherRequest, false).pipe(this.showingAssociationResult());
  }

  acceptSureSuggestions(definedFolderIri: string, suggestionIds: string[]): Observable<FileAssociationResult> {
    return this.fileHttpService.acceptSureSuggestions(definedFolderIri, suggestionIds, false).pipe(this.showingAssociationResult());
  }

  /** Associates an item with a candidate, and creates what is missing below it. */
  associateWithCandidate(item: FolderItem, candidate: DescriptionCandidate, likelyFolderRole: FolderRole | null): Observable<FileAssociationResult> {
    return this.confirmMove(item, candidate).pipe(
      switchMap(() => this.fileHttpService.getProposal(item.definedFolderIri, [item.relativePath], folderRoleWithCandidate(item, candidate, likelyFolderRole))),
      map(proposal => ({ ...requestOfCandidate(proposal, candidate), areAlreadyIncludedFilesMoved: isIncludedInInstantiation(item) })),
      switchMap(request => this.askWhetherAnotherPart(item, candidate, request)),
      switchMap(request => this.fileHttpService.associate(request, false)),
      this.showingAssociationResult());
  }

  /** A file has one Instantiation: with another one, it leaves the first. */
  private confirmMove(item: FolderItem, candidate: DescriptionCandidate): Observable<unknown> {
    if (!isIncludedInInstantiation(item)) return of(null);
    const confirmDialogData: ConfirmDialogData = {
      title: 'Move this file?', confirmLabel: 'Move',
      message: `"${item.name}" is a file of "${item.associations[0].describedEntity.name}". It leaves this instantiation for ${candidate.entity.level === 'INSTANTIATION' ? `"${candidate.entity.name}"` : 'a new one'}.`
    };
    return this.matDialog.open(ConfirmDialogComponent, { width: '480px', data: confirmDialogData }).afterClosed().pipe(switchMap(isConfirmed => isConfirmed ? of(null) : EMPTY));
  }

  /** Asked only when the Instantiation has files already, and this one is not an identical copy of one of them. */
  private askWhetherAnotherPart(item: FolderItem, candidate: DescriptionCandidate, request: FileAssociationRequest): Observable<FileAssociationRequest> {
    if (item.itemKind === 'FOLDER' || candidate.entity.level !== 'INSTANTIATION' || candidate.fileCount === 0) return of(request);
    if (candidate.reasons.some(reason => reason.reason === 'NEXT_PART' || reason.reason === 'SAME_LOCATION')) return of(request);
    return this.fileHttpService.associate(request, true).pipe(switchMap(dryRunResult => {
      if (dryRunResult.identicalCopyCount > 0) return of(request);
      const addFileChoiceDialogData: AddFileChoiceDialogData = { fileName: item.name, candidate };
      return this.matDialog.open(AddFileChoiceDialogComponent, { width: '520px', data: addFileChoiceDialogData }).afterClosed().pipe(switchMap((addFileChoice: AddFileChoice | undefined) => {
        if (!addFileChoice) return EMPTY;
        if (addFileChoice === 'ANOTHER_PART') return of(request);
        return this.fileHttpService.getProposal(item.definedFolderIri, [item.relativePath]).pipe(map(proposal => ({
          ...request, instantiation: proposal.request.instantiation, recordResource: existingEntityChoice(candidate.recordResources[0].iri!)
        })));
      }));
    }));
  }

  removeAssociation(item: FolderItem, association: ItemAssociation): Observable<AssociationRemovalResult> {
    const entityIri = association.describedEntity.iri;
    return this.fileHttpService.removeAssociation(item.definedFolderIri, item.relativePath, entityIri, false, true).pipe(
      switchMap(dryRunResult => {
        const removeAssociationDialogData: RemoveAssociationDialogData = { itemName: item.name, association, dryRunResult };
        return this.matDialog.open(RemoveAssociationDialogComponent, { width: '520px', data: removeAssociationDialogData }).afterClosed();
      }),
      switchMap((choice: RemoveAssociationChoice | undefined) => choice ? this.fileHttpService.removeAssociation(item.definedFolderIri, item.relativePath, entityIri, choice.areFilesKept, false) : EMPTY),
      this.showingResult(() => 'Association removed.', 'The association could not be removed.'));
  }

  relink(relinkRequest: RelinkRequest): Observable<RelinkResult> {
    return this.fileHttpService.relink(relinkRequest, false).pipe(
      this.showingResult(result => result.pathCount === 1 ? 'Linked again.' : `${result.pathCount} paths linked again.`, 'The path could not be changed.'));
  }

  updateTechnicalProperties(definedFolderIri: string, relativePaths: string[]): Observable<TechnicalPropertiesUpdate> {
    return this.fileHttpService.updateTechnicalProperties(definedFolderIri, relativePaths).pipe(
      this.showingResult(result => `Technical properties of ${countText(result.updatedFileCount, 'file')} updated.`, 'The technical properties could not be updated.'));
  }

  /** Opens the file manager of the system on a file or folder. */
  async showInFileManager(actualPath: string): Promise<void> {
    const errorMessage = await window.electronAPI?.showItemInFileManager?.(actualPath);
    if (errorMessage) this.showError(errorMessage);
  }

  private showingAssociationResult(): MonoTypeOperatorFunction<FileAssociationResult> {
    return this.showingResult(textOfAssociationResult, 'The association failed.');
  }

  /** The end that every change has: snackbar with "Undo", reload of the lists, or the message of the failure. */
  private showingResult<Result extends { changeId: string | null }>(textOfResult: (result: Result) => string, fallbackErrorMessage: string): MonoTypeOperatorFunction<Result> {
    return source => source.pipe(
      tap(result => {
        const changeId = result.changeId;
        const snackBarRef = this.snackBar.open(textOfResult(result), changeId ? 'Undo' : 'Close', { duration: 8000 });
        if (changeId) snackBarRef.onAction().subscribe(() => this.undoChange(changeId));
        this.associationsChanged$.next();
      }),
      catchError(httpError => {
        this.showError(backendErrorMessageOf(httpError, fallbackErrorMessage));
        return EMPTY;
      }));
  }

  private undoChange(changeId: string): void {
    this.fileHttpService.undoChange(changeId).subscribe({
      next: () => {
        this.snackBar.open('Undone.', 'Close', { duration: 3000 });
        this.associationsChanged$.next();
      },
      error: httpError => this.showError(backendErrorMessageOf(httpError, 'The undo failed.'))
    });
  }

  private showError(message: string): void {
    this.snackBar.open(message, 'Close', { duration: 8000, panelClass: ['snackbar-error'] });
  }
}

function isIncludedInInstantiation(item: FolderItem): boolean {
  return item.itemKind === 'FILE' && item.associations.length > 0;
}

/** "2 files associated · Record and Instantiation created". */
export function textOfAssociationResult(result: FileAssociationResult): string {
  const texts: string[] = [];
  if (result.associatedFolderCount) texts.push(`${countText(result.associatedFolderCount, 'folder')} associated`);
  if (result.associatedFileCount) texts.push(`${countText(result.associatedFileCount, 'file')} associated`);
  if (result.identicalCopyCount) texts.push(`${result.identicalCopyCount === 1 ? 'identical copy' : result.identicalCopyCount + ' identical copies'} of a known file`);
  const createdText = createdEntitiesText(result);
  if (createdText) texts.push(`${createdText} created`);
  return [texts.join(' · ') || 'Nothing to change.', ...result.warnings].join(' ');
}

/** "2 records, 2 instantiations, 1 activity": from the most general. */
export function createdEntitiesText(result: FileAssociationResult): string {
  const countByTypeLabel = new Map<string, number>();
  for (const entity of result.createdEntities) countByTypeLabel.set(typeLabelOfEntity(entity), (countByTypeLabel.get(typeLabelOfEntity(entity)) ?? 0) + 1);
  return [...countByTypeLabel].map(([typeLabel, count]) => countText(count, typeLabel.toLowerCase(), typeLabel.toLowerCase().replace(/y$/, 'ie') + 's')).join(', ');
}
