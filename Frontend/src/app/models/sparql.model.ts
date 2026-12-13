// SPARQL runs (POST /sparql/select and /sparql/update).
import { QuestionContext } from './question.model';

export type SparqlOperation = 'SELECT' | 'UPDATE';

/** Body of POST /sparql/select and /sparql/update; questionContext only for a run that comes from a question. */
export interface SparqlRunRequest {
  sparql: string;
  questionContext?: QuestionContext;
}

/** One row of a SELECT result: variable name → value, null when the variable has no value in the row. */
export type SparqlSelectResultRow = Record<string, string | null>;
