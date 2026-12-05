package com.busres.exception;

import java.sql.SQLException;

/** Unchecked wrapper for SQL failures. Its details are logged, never sent to clients. */
public class DataAccessException extends RuntimeException {
    private static final int MYSQL_DUPLICATE_KEY = 1062;

    private final boolean duplicateKey;

    public DataAccessException(SQLException cause) {
        super("Database error: " + cause.getMessage(), cause);
        this.duplicateKey = cause.getErrorCode() == MYSQL_DUPLICATE_KEY;
    }

    public boolean isDuplicateKey() {
        return duplicateKey;
    }
}
