import { Injectable } from '@angular/core';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Observable, Subject, of, switchMap, catchError, map, EMPTY } from 'rxjs';
import { EntityNodeReference, LinkAction, LinkChangeResult, MatchLink } from '../models/matching.model';
import { backendErrorMessageOf } from '../shared/utils/backend-error-message';
import { MatchingHttpService } from './matching-http.service';
import { LinkChangeConfirmDialogComponent } from '../components/data-matching/link-change-confirm-dialog/link-change-confirm-dialog.component';

/**
 * Applies link changes the same way everywhere: a dry run first; when it has side effects
 * (inferred links added or removed, warnings) the user confirms; then the change; then a
 * snackbar, with "Undo" when the change can be undone.
 */
@Injectable({
  providedIn: 'root'
})
export class MatchingActionsService {

  /** Emits after every applied change (including an undo from the snackbar), so lists can reload. */
  readonly linksChanged$ = new Subject<void>();

  constructor(private matchingHttpService: MatchingHttpService, private matDialog: MatDialog, private snackBar: MatSnackBar) {}

  /** Emits the applied result, or completes without emitting when cancelled or failed. */
  applyLinkAction(link: MatchLink, linkAction: LinkAction, note?: string | null): Observable<LinkChangeResult> {
    const actionVerb = this.actionVerbOf(linkAction);
    return this.dryRunThenConfirmThenApply(
      () => this.matchingHttpService.applyLinkAction(link.id, linkAction, true, note),
      () => this.matchingHttpService.applyLinkAction(link.id, linkAction, false, note),
      `${actionVerb} this link?`, actionVerb,
      linkAction === 'UNDO' ? null : () => this.matchingHttpService.applyLinkAction(link.id, 'UNDO', false));
  }

  applyLinkActionToLinks(linkIds: string[], linkAction: LinkAction): Observable<LinkChangeResult> {
    const actionVerb = this.actionVerbOf(linkAction);
    return this.dryRunThenConfirmThenApply(
      () => this.matchingHttpService.applyLinkActionToLinks(linkIds, linkAction, true),
      () => this.matchingHttpService.applyLinkActionToLinks(linkIds, linkAction, false),
      `${actionVerb} ${linkIds.length} link(s)?`, actionVerb, null, true);
  }

  createManualLink(entityA: EntityNodeReference, entityB: EntityNodeReference,
                   note?: string | null): Observable<LinkChangeResult> {
    return this.dryRunThenConfirmThenApply(
      () => this.matchingHttpService.createManualLink(entityA, entityB, true, note),
      () => this.matchingHttpService.createManualLink(entityA, entityB, false, note),
      'Link these two entities?', 'Link', null);
  }

  removeOrphanedLinks(sourcePairKey: string | null, dataSourceShortName: string | null): Observable<LinkChangeResult> {
    return this.dryRunThenConfirmThenApply(
      () => this.matchingHttpService.deleteOrphanedLinks(sourcePairKey, dataSourceShortName, true),
      () => this.matchingHttpService.deleteOrphanedLinks(sourcePairKey, dataSourceShortName, false),
      'Remove the links of entities that no longer exist?', 'Remove', null, true);
  }

  private actionVerbOf(linkAction: LinkAction): string {
    return linkAction === 'ACCEPT' ? 'Accept' : linkAction === 'REJECT' ? 'Reject' : 'Undo';
  }

  private dryRunThenConfirmThenApply(dryRunRequest: () => Observable<LinkChangeResult>, applyRequest: () => Observable<LinkChangeResult>,
                           confirmationTitle: string, confirmLabel: string,
                           undoRequest: (() => Observable<LinkChangeResult>) | null,
                           isConfirmationAlwaysAsked = false): Observable<LinkChangeResult> {
    return dryRunRequest().pipe(
      switchMap(dryRunResult => {
        const hasSideEffects = !!(dryRunResult.inferredAdded.length || dryRunResult.inferredRemoved.length || dryRunResult.warnings.length);
        if (!hasSideEffects && !isConfirmationAlwaysAsked) return of(true);
        if (isConfirmationAlwaysAsked && !hasSideEffects && dryRunResult.links.length === 0) {
          this.snackBar.open('Nothing to change.', 'Close', { duration: 3000 });
          return of(false);
        }
        return this.matDialog.open(LinkChangeConfirmDialogComponent, {
          width: '560px',
          data: {
            title: isConfirmationAlwaysAsked && dryRunResult.links.length ? `${confirmationTitle} (${dryRunResult.links.length})` : confirmationTitle,
            confirmLabel, result: dryRunResult
          }
        }).afterClosed().pipe(map(isConfirmed => !!isConfirmed));
      }),
      switchMap(isConfirmed => isConfirmed ? applyRequest() : EMPTY),
      map(appliedLinkChangeResult => {
        this.showResultWithUndo(appliedLinkChangeResult, undoRequest);
        this.linksChanged$.next();
        return appliedLinkChangeResult;
      }),
      catchError(httpError => {
        this.snackBar.open(backendErrorMessageOf(httpError, 'The link change failed.'), 'Close', { duration: 8000 });
        return EMPTY;
      })
    );
  }

  private showResultWithUndo(linkChangeResult: LinkChangeResult, undoRequest: (() => Observable<LinkChangeResult>) | null): void {
    const summaryParts: string[] = [];
    if (linkChangeResult.links.length) summaryParts.push(`${linkChangeResult.links.length} link(s) updated`);
    if (linkChangeResult.inferredAdded.length) summaryParts.push(`${linkChangeResult.inferredAdded.length} inferred`);
    if (linkChangeResult.inferredRemoved.length) summaryParts.push(`${linkChangeResult.inferredRemoved.length} inferred link(s) removed`);
    const summaryMessage = summaryParts.join(' · ') || 'Done';
    const snackBarRef = this.snackBar.open(summaryMessage, undoRequest ? 'Undo' : 'Close', { duration: 6000 });
    if (undoRequest) {
      snackBarRef.onAction().pipe(switchMap(() => undoRequest()), catchError(httpError => {
        this.snackBar.open(backendErrorMessageOf(httpError, 'The undo failed.'), 'Close', { duration: 8000 });
        return EMPTY;
      })).subscribe(() => {
        this.linksChanged$.next();
        this.snackBar.open('Undone.', 'Close', { duration: 3000 });
      });
    }
  }
}
