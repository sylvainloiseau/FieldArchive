package fr.cnrs.lacito.fieldarchive.exception;

/**
 * A SPARQL text that does not parse: answered 400 by {@link ApiExceptionHandler}, with the position of the error,
 * when the parser gives it, as {@code line} / {@code column} (counted from 1).
 */
public class SparqlSyntaxException extends BadRequestException {
    private final Integer lineNumber;
    private final Integer columnNumber;

    public SparqlSyntaxException(String message, Integer lineNumber, Integer columnNumber) {
        super(message);
        this.lineNumber = lineNumber;
        this.columnNumber = columnNumber;
    }

    public Integer getLineNumber() { return lineNumber; }
    public Integer getColumnNumber() { return columnNumber; }
}
