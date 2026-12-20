package fr.cnrs.lacito.fieldarchive.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns the exceptions of the services into RFC 9457 Problem Details
 * ({@code application/problem+json}: {@code status}, {@code title}, {@code detail}, plus named
 * extensions such as {@code validation}). The only place that writes an error body.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(BadRequestException.class)
    public ProblemDetail toBadRequestProblem(BadRequestException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(NotFoundException.class)
    public ProblemDetail toNotFoundProblem(NotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, exception.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    public ProblemDetail toConflictProblem(ConflictException exception) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
        exception.getProblemExtensions().forEach(problemDetail::setProperty);
        return problemDetail;
    }

    /** A SPARQL text that does not parse; the position of the error, when known, as {@code line} / {@code column}. */
    @ExceptionHandler(SparqlSyntaxException.class)
    public ProblemDetail toSparqlSyntaxProblem(SparqlSyntaxException exception) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
        if (exception.getLineNumber() != null) problemDetail.setProperty("line", exception.getLineNumber());
        if (exception.getColumnNumber() != null) problemDetail.setProperty("column", exception.getColumnNumber());
        return problemDetail;
    }

    @ExceptionHandler(ServerErrorException.class)
    public ProblemDetail toServerErrorProblem(ServerErrorException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, exception.getMessage());
    }

    /** An import that could not read its file; the position in the file, when known, as {@code line} / {@code column}. */
    @ExceptionHandler(ImportException.class)
    public ProblemDetail toImportProblem(ImportException exception) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
        // the parser gives -1 for a position it does not know
        if (exception.getLineNumber() != null && exception.getLineNumber() >= 0) problemDetail.setProperty("line", exception.getLineNumber());
        if (exception.getColumnNumber() != null && exception.getColumnNumber() >= 0) problemDetail.setProperty("column", exception.getColumnNumber());
        return problemDetail;
    }

    @ExceptionHandler(InvalidMatchingConfigurationException.class)
    public ProblemDetail toInvalidMatchingConfigurationProblem(InvalidMatchingConfigurationException exception) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
        problemDetail.setProperty("validation", exception.getValidationReport());
        return problemDetail;
    }
}
