package lending.issues.application;

/**
 * Identifies one client intent ("issue E-14 for this request"), not one send attempt.
 * The client creates it once and sends the same key on every retry of that intent.
 */
public record IdempotencyKey(String value) {

    public IdempotencyKey {
        if (value == null || value.isBlank() || value.length() > 100) {
            throw new IllegalArgumentException("Idempotency key must have 1 to 100 characters");
        }
    }
}
