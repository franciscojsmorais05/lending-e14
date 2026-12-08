package lending.issues.api;

import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import lending.issues.application.ReturnItemUseCase;
import lending.issues.domain.ReturnResult;

/** HTTP adapter for the second operation of the contract: POST /issues/{issueId}/return. */
@RestController
@RequestMapping("/issues")
public class IssueReturnController {

    private final ReturnItemUseCase returnItemUseCase;

    public IssueReturnController(ReturnItemUseCase returnItemUseCase) {
        this.returnItemUseCase = returnItemUseCase;
    }

    public record ReturnResponse(long issueId, String itemCode, Instant returnedAt, boolean alreadyReturned) {
    }

    @PostMapping("/{issueId}/return")
    public ResponseEntity<?> returnItem(@PathVariable("issueId") long issueId) {
        ReturnResult returnResult = returnItemUseCase.returnItem(issueId);
        if (returnResult instanceof ReturnResult.Returned returned) {
            return ResponseEntity.ok(new ReturnResponse(returned.issueId(), returned.itemCode(),
                    returned.returnedAt(), returned.alreadyReturned()));
        }
        ProblemDetail unknownIssue = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "No issue with this id.");
        unknownIssue.setTitle("Unknown issue");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(unknownIssue);
    }
}
