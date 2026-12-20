// SPARQL runs (POST /sparql/select and /sparql/update), demo queries, saved queries, prefix declarations.
import { QuestionContext } from './question.model';
import { ValueKind } from './entity.model';

export type SparqlOperation = 'SELECT' | 'UPDATE';

/** Body of POST /sparql/select and /sparql/update. */
export interface SparqlRunRequest {
  sparql: string;
  /** Only for a run that comes from a question: the run is then recorded in the question history. */
  questionContext?: QuestionContext;
  /** The name field of the SPARQL page: the run counts for the saved query of that name, if any. */
  savedQueryName?: string;
}

/** One value of a SELECT result row (backend SparqlResultCellDto). */
export interface SparqlResultCell {
  valueKind: ValueKind;
  /** The IRI, the literal's lexical form, or the blank node's id. */
  value: string;
  /** A literal's datatype; null for a plain or language-tagged string. */
  datatypeIri: string | null;
  language: string | null;
  /** Only for an IRI that is an entity (it opens the entity editor): its display name. */
  displayName: string | null;
}

/** One row of a SELECT result: variable name → cell; a variable without value in the row is absent. */
export type SparqlSelectResultRow = Record<string, SparqlResultCell>;

/** The answer of POST /sparql/select (backend SparqlSelectResultDto). */
export interface SparqlSelectResult {
  columnNames: string[];
  rows: SparqlSelectResultRow[];
  /** The rows were cut at the backend's row cap. */
  isTruncated: boolean;
  durationInMilliseconds: number;
}

/** What a query placeholder ({{name}}) stands for; decides its input. */
export type QueryPlaceholderKind = 'ENTITY' | 'TYPE' | 'PROPERTY' | 'DATA_SOURCE' | 'TEXT';

/** A query placeholder declaration (backend QueryPlaceholderDto). */
export interface QueryPlaceholder {
  name: string;
  kind: QueryPlaceholderKind;
  label?: string | null;
  /** ENTITY: the type (and subtypes) the entity search is restricted to. */
  typeIri?: string | null;
  /** The value given at first (TYPE, PROPERTY, ENTITY). */
  defaultIri?: string | null;
}

/** A demo query shipped with the application (backend DemoQueryDto). */
export interface DemoQuery {
  id: string;
  name: string;
  description: string;
  operation: SparqlOperation;
  placeholders: QueryPlaceholder[];
  sparql: string;
}

/** A saved query of the open project (backend SavedQueryDto); timestamps are ISO-8601. */
export interface SavedQuery {
  id: string;
  name: string;
  description: string;
  sparql: string;
  operation: SparqlOperation;
  placeholders: QueryPlaceholder[];
  createdAt: string;
  modifiedAt: string;
  firstRunAt: string | null;
  lastRunAt: string | null;
  runCount: number;
  demoQueryId: string | null;
}

/** Body of POST /sparql/saved-queries and PUT /sparql/saved-queries/{savedQueryId}. */
export interface SaveQueryRequest {
  name: string;
  description: string;
  sparql: string;
  operation: SparqlOperation;
  placeholders: QueryPlaceholder[];
  demoQueryId: string | null;
}

/** A prefix the SPARQL page can declare (backend PrefixDeclarationDto). */
export interface PrefixDeclaration {
  prefix: string;
  namespaceIri: string;
  /** A type or a predicate of the project's data sources is in this namespace. */
  isUsedInProject: boolean;
}
