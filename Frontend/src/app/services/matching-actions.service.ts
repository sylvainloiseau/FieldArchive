import { Injectable } from '@angular/core';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Observable, Subject, of, switchMap, catchError, map, EMPTY } from 'rxjs';
import { LinkAction, LinkChangeResult, MatchLink } from '../models/matching.model';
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
  applyAction(link: MatchLink, action: LinkAction, note?: string | null): Observable<LinkChangeResult> {
    const verb = action === 'ACCEPT' ? 'Accept' : action === 'REJECT' ? 'Reject' : 'Undo';
    return this.dryRunThenConfirmThenApply(
      () => this.matchingHttpService.applyLinkAction(link.id, action, true, note),
      () => this.matchingHttpService.applyLinkAction(link.id, action, false, note),
      `${verb} this link?`, verb,
      action === 'UNDO' ? null : () => this.matchingHttpService.applyLinkAction(link.id, 'UNDO', false));
  }

  applyActionToLinks(linkIds: string[], action: LinkAction): Observable<LinkChangeResult> {
    const verb = action === 'ACCEPT' ? 'Accept' : action === 'REJECT' ? 'Reject' : 'Undo';
    return this.dryRunThenConfirmThenApply(
      () => this.matchingHttpService.applyLinkActionToLinks(linkIds, action, true),
      () => this.matchingHttpService.applyLinkActionToLinks(linkIds, action, false),
      `${verb} ${linkIds.length} link(s)?`, verb, null, true);
  }

  createManualLink(entityA: { dataSourceShortName: string; iri: string }, entityB: { dataSourceShortName: string; iri: string },
                   note?: string | null): Observable<LinkChangeResult> {
    return this.dryRunThenConfirmThenApply(
      () => this.matchingHttpService.createManualLink(entityA, entityB, true, note),
      () => this.matchingHttpService.createManualLink(entityA, entityB, false, note),
      'Link these two entities?', 'Link', null);
  }

  removeOrphaned(sourcePairKey: string | null, dataSourceShortName: string | null): Observable<LinkChangeResult> {
    return this.dryRunThenConfirmThenApply(
      () => this.matchingHttpService.removeOrphaned(sourcePairKey, dataSourceShortName, true),
      () => this.matchingHttpService.removeOrphaned(sourcePairKey, dataSourceShortName, false),
      'Remove the links of entities that no longer exist?', 'Remove', null, true);
  }

  private dryRunThenConfirmThenApply(dryRunRequest: () => Observable<LinkChangeResult>, applyRequest: () => Observable<LinkChangeResult>,
                           title: string, confirmLabel: string,
                           undoRequest: (() => Observable<LinkChangeResult>) | null,
                           alwaysConfirm = false): Observable<LinkChangeResult> {
    return dryRunRequest().pipe(
      switchMap(dry => {
        const sideEffects = dry.inferredAdded.length || dry.inferredRemoved.length || dry.warnings.length;
        if (!sideEffects && !alwaysConfirm) return of(true);
        if (alwaysConfirm && !sideEffects && dry.links.length === 0) {
          this.snackBar.open('Nothing to change.', 'Close', { duration: 3000 });
          return of(false);
        }
        return this.matDialog.open(LinkChangeConfirmDialogComponent, {
          width: '560px',
          data: {
            title: alwaysConfirm && dry.links.length ? `${title} (${dry.links.length})` : title,
            confirmLabel, result: dry
          }
        }).afterClosed().pipe(map(ok => !!ok));
      }),
      switchMap(ok => ok ? applyRequest() : EMPTY),
      map(result => {
        this.showResultWithUndo(result, undoRequest);
        this.linksChanged$.next();
        return result;
      }),
      catchError(err => {
        this.snackBar.open(MatchingHttpService.errorMessage(err), 'Close', { duration: 8000 });
        return EMPTY;
      })
    );
  }

  private showResultWithUndo(linkChangeResult: LinkChangeResult, undoRequest: (() => Observable<LinkChangeResult>) | null): void {
    const parts: string[] = [];
    if (linkChangeResult.links.length) parts.push(`${linkChangeResult.links.length} link(s) updated`);
    if (linkChangeResult.inferredAdded.length) parts.push(`${linkChangeResult.inferredAdded.length} inferred`);
    if (linkChangeResult.inferredRemoved.length) parts.push(`${linkChangeResult.inferredRemoved.length} inferred link(s) removed`);
    const message = parts.join(' · ') || 'Done';
    const snackBarRef = this.snackBar.open(message, undoRequest ? 'Undo' : 'Close', { duration: 6000 });
    if (undoRequest) {
      snackBarRef.onAction().pipe(switchMap(() => undoRequest()), catchError(err => {
        this.snackBar.open(MatchingHttpService.errorMessage(err), 'Close', { duration: 8000 });
        return EMPTY;
      })).subscribe(() => {
        this.linksChanged$.next();
        this.snackBar.open('Undone.', 'Close', { duration: 3000 });
      });
    }
  }
}
