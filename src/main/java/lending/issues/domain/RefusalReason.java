package lending.issues.domain;

/** Business reasons for refusing an issue. These are answers, not failures. */
public enum RefusalReason {
    UNKNOWN_ITEM,
    NEEDS_INSPECTION,
    ALREADY_ISSUED,
    STUDENT_HAS_OVERDUE_ITEM,
    ACTIVE_ISSUE_LIMIT_REACHED
}
