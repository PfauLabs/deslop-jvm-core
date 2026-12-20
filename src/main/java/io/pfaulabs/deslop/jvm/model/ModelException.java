package io.pfaulabs.deslop.jvm.model;

import java.io.Serial;

/**
 * Thrown when loading, validating, or resolving declarative library models fails.
 */
public final class ModelException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a model exception with a descriptive message.
     *
     * @param message description of the model configuration or loading error
     */
    public ModelException(String message) {
        super(message);
    }

    /**
     * Creates a model exception with a descriptive message and cause.
     *
     * @param message description of the model configuration or loading error
     * @param cause underlying cause
     */
    public ModelException(String message, Throwable cause) {
        super(message, cause);
    }
}
