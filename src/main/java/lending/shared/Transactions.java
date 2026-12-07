package lending.shared;

import java.util.function.Supplier;

/**
 * Port: runs work in one database transaction.
 * A nested call joins the transaction that is already open on the same thread.
 */
public interface Transactions {

    <T> T inTransaction(Supplier<T> transactionWork);
}
