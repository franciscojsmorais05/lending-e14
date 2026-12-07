package lending.shared.jdbc;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.function.Supplier;
import javax.sql.DataSource;

import lending.shared.DataAccessFailure;
import lending.shared.Transactions;

/**
 * Plain JDBC transactions. The open connection is kept per thread, so every adapter
 * called inside {@link #inTransaction} uses the same connection and the same transaction.
 * Isolation level: PostgreSQL default (READ COMMITTED). The invariant does not rely on it:
 * it is protected by a partial unique index, see db/lending-schema.sql.
 */
public final class JdbcTransactions implements Transactions {

    private final DataSource dataSource;
    private final ThreadLocal<Connection> currentTxConnection = new ThreadLocal<>();

    public JdbcTransactions(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public <T> T inTransaction(Supplier<T> transactionWork) {
        if (currentTxConnection.get() != null) {
            return transactionWork.get();
        }
        Connection txConnection = open();
        try {
            txConnection.setAutoCommit(false);
            currentTxConnection.set(txConnection);
            T workResult = transactionWork.get();
            txConnection.commit();
            return workResult;
        } catch (SQLException failure) {
            rollbackQuietly(txConnection, failure);
            throw new DataAccessFailure("Transaction failed", failure);
        } catch (RuntimeException | Error failure) {
            rollbackQuietly(txConnection, failure);
            throw failure;
        } finally {
            currentTxConnection.remove();
            closeQuietly(txConnection);
        }
    }

    /** Runs SQL on the current transaction's connection, or on a short auto-commit connection. */
    public <T> T withConnection(SqlFunction<T> sqlCall) {
        Connection openTxConnection = currentTxConnection.get();
        try {
            if (openTxConnection != null) {
                return sqlCall.apply(openTxConnection);
            }
            try (Connection txConnection = open()) {
                return sqlCall.apply(txConnection);
            }
        } catch (SQLException failure) {
            throw new DataAccessFailure("SQL failed", failure);
        }
    }

    private Connection open() {
        try {
            return dataSource.getConnection();
        } catch (SQLException failure) {
            throw new DataAccessFailure("Cannot open a database connection", failure);
        }
    }

    private static void rollbackQuietly(Connection txConnection, Throwable firstFailure) {
        try {
            txConnection.rollback();
        } catch (SQLException failure) {
            firstFailure.addSuppressed(failure);
        }
    }

    private static void closeQuietly(Connection txConnection) {
        try {
            txConnection.close();
        } catch (SQLException ignored) {
            // the connection is discarded anyway
        }
    }
}
