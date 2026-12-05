package com.busres.db;

import com.busres.config.AppConfig;
import com.busres.exception.DataAccessException;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.SQLException;

/** Connection pool plus the single place where transactions are started, committed and rolled back. */
public final class Database implements AutoCloseable {
    private static final int MAX_ATTEMPTS = 3;
    private static final int MYSQL_LOCK_WAIT_TIMEOUT = 1205;
    private static final int MYSQL_DEADLOCK = 1213;

    private final HikariDataSource dataSource;

    @FunctionalInterface
    public interface Work<T> {
        T run(Connection connection) throws SQLException;
    }

    public Database(AppConfig config) {
        HikariConfig hikari = new HikariConfig();
        hikari.setJdbcUrl(config.dbUrl());
        hikari.setUsername(config.dbUsername());
        hikari.setPassword(config.dbPassword());
        hikari.setMaximumPoolSize(config.dbPoolSize());
        hikari.setTransactionIsolation("TRANSACTION_READ_COMMITTED");
        this.dataSource = new HikariDataSource(hikari);
    }

    /** Runs read-only work on a pooled connection in auto-commit mode. */
    public <T> T read(Work<T> work) {
        try (Connection connection = dataSource.getConnection()) {
            return work.run(connection);
        } catch (SQLException e) {
            throw new DataAccessException(e);
        }
    }

    /**
     * Runs work atomically. Any exception rolls the transaction back. Deadlocks and lock wait
     * timeouts are transient, so the whole unit of work is retried a few times.
     */
    public <T> T inTransaction(Work<T> work) {
        for (int attempt = 1; ; attempt++) {
            try (Connection connection = dataSource.getConnection()) {
                connection.setAutoCommit(false);
                boolean committed = false;
                try {
                    T result = work.run(connection);
                    connection.commit();
                    committed = true;
                    return result;
                } finally {
                    if (!committed) {
                        connection.rollback();
                    }
                }
            } catch (SQLException e) {
                boolean transientFailure = e.getErrorCode() == MYSQL_DEADLOCK
                        || e.getErrorCode() == MYSQL_LOCK_WAIT_TIMEOUT;
                if (!transientFailure || attempt >= MAX_ATTEMPTS) {
                    throw new DataAccessException(e);
                }
            }
        }
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
