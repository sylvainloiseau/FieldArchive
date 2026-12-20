package fr.cnrs.lacito.fieldarchive.exception;

import java.util.Map;

/**
 * A request that conflicts with the state of the project: answered 409 by {@link ApiExceptionHandler}, with the
 * named extensions given (such as {@code existingSavedQueryId}).
 */
public class ConflictException extends RuntimeException {

    private final Map<String, Object> problemExtensions;

    public ConflictException(String message) {
        this(message, Map.of());
    }

    public ConflictException(String message, Map<String, Object> problemExtensions) {
        super(message);
        this.problemExtensions = Map.copyOf(problemExtensions);
    }

    public Map<String, Object> getProblemExtensions() {
        return problemExtensions;
    }
}
