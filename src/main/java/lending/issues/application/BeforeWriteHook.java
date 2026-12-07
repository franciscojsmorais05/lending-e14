package lending.issues.application;

/**
 * Point between "read: available" and "write: issue". Production uses {@link #NONE}.
 * The race test uses it to make two transactions both read "available" before either writes.
 */
@FunctionalInterface
public interface BeforeWriteHook {

    BeforeWriteHook NONE = () -> { };

    void beforeWrite();
}
