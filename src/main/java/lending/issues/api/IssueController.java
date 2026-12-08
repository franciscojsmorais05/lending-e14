package lending.issues.api;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import lending.issues.application.IdempotencyKey;
import lending.issues.application.IdempotentIssue;
import lending.issues.application.IdempotentOutcome;
import lending.issues.domain.IssueCommand;
import lending.issues.domain.IssueResult;
import lending.issues.domain.RefusalReason;
import lending.shared.DataAccessFailure;

/**
 * HTTP adapter. It only translates: no lending rule lives here.
 * Errors use RFC 9457 problem details (application/problem+json).
 */
@RestController
@RequestMapping("/issues")
public class IssueController {

    private final IdempotentIssue idempotentIssue;

    public IssueController(IdempotentIssue idempotentIssue) {
        this.idempotentIssue = idempotentIssue;
    }

    public record IssueRequest(String itemCode, String staffId, String studentId) {
    }

    public record IssueResponse(long issueId, String itemCode) {
    }

    @PostMapping
    public ResponseEntity<?> issue(@RequestHeader("Idempotency-Key") String idempotencyKeyHeader,
                                   @RequestHeader(value = "X-Attempt", defaultValue = "1") int attemptNumber,
                                   @RequestBody IssueRequest issueRequest) {
        IdempotencyKey idempotencyKey;
        IssueCommand issueCommand;
        try {
            idempotencyKey = new IdempotencyKey(idempotencyKeyHeader);
            issueCommand = new IssueCommand(issueRequest.itemCode(), issueRequest.staffId(), issueRequest.studentId());
        } catch (IllegalArgumentException failure) {
            return problemResponse(HttpStatus.BAD_REQUEST, "Invalid request", failure.getMessage(), null);
        }

        IdempotentOutcome idempotentOutcome = idempotentIssue.issue(idempotencyKey, attemptNumber, issueCommand);

        if (idempotentOutcome instanceof IdempotentOutcome.KeyReusedWithDifferentData) {
            return problemResponse(HttpStatus.UNPROCESSABLE_ENTITY, "Idempotency key reused",
                    "This key was already used for a different request. Use a new key for a new intent.", null);
        }
        boolean isReplay = idempotentOutcome instanceof IdempotentOutcome.Replayed;
        IssueResult issueResult = isReplay
                ? ((IdempotentOutcome.Replayed) idempotentOutcome).result()
                : ((IdempotentOutcome.Fresh) idempotentOutcome).result();

        if (issueResult instanceof IssueResult.Issued issued) {
            return ResponseEntity.created(URI.create("/issues/" + issued.issueId()))
                    .header("Idempotent-Replayed", String.valueOf(isReplay))
                    .body(new IssueResponse(issued.issueId(), issued.itemCode()));
        }
        RefusalReason refusalReason = ((IssueResult.Refused) issueResult).reason();
        HttpStatus httpStatus = refusalReason == RefusalReason.UNKNOWN_ITEM ? HttpStatus.NOT_FOUND : HttpStatus.CONFLICT;
        return ResponseEntity.status(httpStatus)
                .header("Idempotent-Replayed", String.valueOf(isReplay))
                .body(refusalProblem(httpStatus, refusalReason));
    }

    /** Infrastructure failure: the client cannot know if anything was committed, so it may retry with the SAME key. */
    @ExceptionHandler(DataAccessFailure.class)
    public ResponseEntity<ProblemDetail> unavailable(DataAccessFailure failure) {
        return problemResponse(HttpStatus.SERVICE_UNAVAILABLE, "Temporarily unavailable",
                "Retry later with the same Idempotency-Key.", null);
    }

    private static ProblemDetail refusalProblem(HttpStatus httpStatus, RefusalReason refusalReason) {
        ProblemDetail problemResponse = ProblemDetail.forStatusAndDetail(httpStatus, switch (refusalReason) {
            case ALREADY_ISSUED -> "The item already has an active issue.";
            case NEEDS_INSPECTION -> "The item needs inspection before it can be issued.";
            case UNKNOWN_ITEM -> "No item with this code.";
            case STUDENT_HAS_OVERDUE_ITEM -> "The student has an overdue item and no valid staff approval for this item.";
            case ACTIVE_ISSUE_LIMIT_REACHED -> "The student already has the maximum number of active issues.";
        });
        problemResponse.setTitle("Issue refused");
        problemResponse.setProperty("reason", refusalReason.name());
        return problemResponse;
    }

    private static ResponseEntity<ProblemDetail> problemResponse(HttpStatus httpStatus, String title, String detail, String refusalReason) {
        ProblemDetail problemResponse = ProblemDetail.forStatusAndDetail(httpStatus, detail);
        problemResponse.setTitle(title);
        if (refusalReason != null) {
            problemResponse.setProperty("reason", refusalReason);
        }
        return ResponseEntity.status(httpStatus).body(problemResponse);
    }
}
