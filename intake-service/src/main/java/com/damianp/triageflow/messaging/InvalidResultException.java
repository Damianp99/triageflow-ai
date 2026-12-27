package com.damianp.triageflow.messaging;

/**
 * Schema or format error in a triage result. Retrying cannot fix it, so it goes straight to the DLT.
 */
public class InvalidResultException extends RuntimeException {

    public InvalidResultException(String message) {
        super(message);
    }
}
