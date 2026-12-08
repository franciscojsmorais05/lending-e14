package lending.issues.application;

import java.util.List;

import lending.issues.domain.StaffApproval;

/** Persistence port for written staff approvals. */
public interface StaffApprovalRepository {

    /**
     * Reads every approval of the student and locks them until the transaction ends, so a
     * revocation made at the same moment waits and cannot slip in between the check and the issue.
     */
    List<StaffApproval> lockApprovalsOfStudent(String studentId);
}
