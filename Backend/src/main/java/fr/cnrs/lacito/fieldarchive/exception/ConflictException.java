package fr.cnrs.lacito.fieldarchive.exception;

/** A request that conflicts with the state of the project: answered 409 by {@link ApiExceptionHandler}. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
