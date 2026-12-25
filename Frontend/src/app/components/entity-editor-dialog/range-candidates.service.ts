import { Injectable, inject } from '@angular/core';
import { Subject } from 'rxjs';
import { EntitySummary } from '../../models/entity-summary.model';
import { ApplicationPreferencesHttpService } from '../../services/application-preferences-http.service';
import { EntityHttpService } from '../../services/entity-http.service';
import { localNameOfIri } from '../../shared/utils/iri-names';

/** The range candidates of one type, under their own heading of the drop-down. */
export interface RangeCandidateGroup {
  typeIri: string;
  typeLabel: string;
  candidateEntities: EntitySummary[];
}

/**
 * The entities offered by the drop-down of an object property, loaded once per set of ranges (or of a link value of a
 * text or link property, whatever their type). At most the *maximum drop-down size* are kept: a longer list is
 * chosen from with the term picker instead (`isLongerThanDropDown`).
 */
export interface RangeCandidates {
  isLoading: boolean;
  candidateGroupsByType: RangeCandidateGroup[];
  allCandidateEntities: EntitySummary[];
  /** There are more candidates than the maximum drop-down size: the row offers the term picker, not the drop-down. */
  isLongerThanDropDown: boolean;
}

/** The cache key of the candidates of any type (the link values of the text or link properties). */
const CACHE_KEY_OF_ANY_TYPE = '<any type>';

/** The range type IRIs of an object property row (main property rows keep them in `propertyDefinition`). */
export function rangeTypeIrisOf(objectProperty: any): string[] {
  const rangeIriOrIris = objectProperty?.propertyDefinition?.rangeIriOrIris ?? objectProperty?.rangeIriOrIris;
  return (Array.isArray(rangeIriOrIris) ? rangeIriOrIris : [rangeIriOrIris]).filter((rangeTypeIri: any) => !!rangeTypeIri);
}

/**
 * The range candidates of the object property drop-downs of one entity editor, cached per set of ranges (their sorted
 * IRIs), shared by the editor's rows and those of its relation sub-forms. Provided by the editor: one per open editor.
 */
@Injectable()
export class RangeCandidatesService {

  private entityHttpService = inject(EntityHttpService);
  private applicationPreferencesHttpService = inject(ApplicationPreferencesHttpService);

  private rangeCandidatesByCacheKey = new Map<string, RangeCandidates>();

  /** Emits when candidates finished loading (the rows showing them are refreshed). */
  readonly rangeCandidatesLoaded$ = new Subject<void>();

  private cacheKeyOf(objectProperty: any): string {
    return [...new Set(rangeTypeIrisOf(objectProperty))].sort().join(' ');
  }

  /** A property's range candidates, or undefined while never requested. */
  rangeCandidatesOf(objectProperty: any): RangeCandidates | undefined {
    return this.rangeCandidatesByCacheKey.get(this.cacheKeyOf(objectProperty));
  }

  /** Loads a property's range candidates once per set of ranges. */
  loadRangeCandidatesOnce(objectProperty: any): void {
    this.loadRangeCandidatesOfCacheKeyOnce(this.cacheKeyOf(objectProperty));
  }

  /** The candidates of a link value of a text or link property (any entity), or undefined while never requested. */
  rangeCandidatesOfAnyType(): RangeCandidates | undefined {
    return this.rangeCandidatesByCacheKey.get(CACHE_KEY_OF_ANY_TYPE);
  }

  loadRangeCandidatesOfAnyTypeOnce(): void {
    this.loadRangeCandidatesOfCacheKeyOnce(CACHE_KEY_OF_ANY_TYPE);
  }

  private loadRangeCandidatesOfCacheKeyOnce(cacheKey: string): void {
    if (!cacheKey || this.rangeCandidatesByCacheKey.has(cacheKey)) return;
    const rangeCandidates: RangeCandidates = { isLoading: true, candidateGroupsByType: [], allCandidateEntities: [], isLongerThanDropDown: false };
    this.rangeCandidatesByCacheKey.set(cacheKey, rangeCandidates);
    // one more than the drop-down shows, to know whether the list is longer
    const maximumDropDownSize = this.applicationPreferencesHttpService.currentApplicationPreferences.maximumDropDownSize;
    const candidateEntities$ = cacheKey === CACHE_KEY_OF_ANY_TYPE
      ? this.entityHttpService.getEntitySummariesOfAnyType(maximumDropDownSize + 1)
      : this.entityHttpService.getEntitySummariesOfTypes(cacheKey.split(' '), true, maximumDropDownSize + 1);
    candidateEntities$.subscribe({
      next: (candidateEntities) => {
        rangeCandidates.isLongerThanDropDown = candidateEntities.length > maximumDropDownSize;
        rangeCandidates.allCandidateEntities = rangeCandidates.isLongerThanDropDown ? [] : candidateEntities;
        rangeCandidates.candidateGroupsByType = this.groupRangeCandidatesByMatchedType(rangeCandidates.allCandidateEntities);
        rangeCandidates.isLoading = false;
        this.rangeCandidatesLoaded$.next();
      },
      error: (err) => {
        console.error('Error fetching the range candidates: ', err);
        rangeCandidates.isLoading = false;
        this.rangeCandidatesByCacheKey.delete(cacheKey); // retried on the next focus
      }
    });
  }

  /** Forgets every cached list (an entity was created, or another entity is shown). */
  forgetAll(): void {
    this.rangeCandidatesByCacheKey.clear();
  }

  /** Reloads every list loaded so far (after an entity was created, so that it is offered). */
  reloadAll(): void {
    const loadedCacheKeys = [...this.rangeCandidatesByCacheKey.keys()];
    this.rangeCandidatesByCacheKey.clear();
    loadedCacheKeys.forEach(cacheKey => this.loadRangeCandidatesOfCacheKeyOnce(cacheKey));
  }

  /**
   * Groups range candidates by their own asserted type(s) among those matched by the query (`matchedTypeIris`, set by
   * the backend), sorted by type label. An entity asserted with several matching types appears once per group.
   */
  private groupRangeCandidatesByMatchedType(candidateEntities: EntitySummary[]): RangeCandidateGroup[] {
    const candidateGroupsByTypeIri = new Map<string, RangeCandidateGroup>();
    for (const candidateEntity of candidateEntities) {
      const matchedTypeIris: string[] = candidateEntity.matchedTypeIris?.length ? candidateEntity.matchedTypeIris : [''];
      for (const typeIri of matchedTypeIris) {
        if (!candidateGroupsByTypeIri.has(typeIri)) {
          candidateGroupsByTypeIri.set(typeIri, { typeIri, typeLabel: typeIri ? localNameOfIri(typeIri) : 'Other', candidateEntities: [] });
        }
        candidateGroupsByTypeIri.get(typeIri)!.candidateEntities.push(candidateEntity);
      }
    }
    return Array.from(candidateGroupsByTypeIri.values()).sort((firstGroup, secondGroup) => firstGroup.typeLabel.localeCompare(secondGroup.typeLabel));
  }
}
