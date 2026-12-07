package lending.shared;

/** Infrastructure failure (database unreachable, SQL error). Not a business refusal. */
public class DataAccessFailure extends RuntimeException {

    public DataAccessFailure(String message, Throwable cause) {
        super(message, cause);
    }
}
