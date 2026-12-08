package lending.issues.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import lending.catalog.CatalogQueries;
import lending.catalog.ItemView;
import lending.issues.domain.IssueCommand;
import lending.issues.domain.NewIssue;
import lending.issues.domain.IssueResult;
import lending.issues.domain.RefusalReason;
import lending.issues.domain.ReturnResult;
import lending.issues.domain.StaffApproval;
import lending.shared.Transactions;

/**
 * Fast rule test: the use case is built with "new", with no Spring container and no database.
 * It does NOT show race safety (the fakes are single-threaded) or that Spring wires anything.
 */
class IssueItemUseCaseTest {

    private final FakeCatalog fakeCatalog = new FakeCatalog();
    private final FakeIssues fakeIssues = new FakeIssues();
    private final Transactions noDatabaseTransactions = new Transactions() {
        @Override
        public <T> T inTransaction(Supplier<T> transactionWork) {
            return transactionWork.get();
        }
    };
    private final StaffApprovalRepository noApprovals = studentId -> List.<StaffApproval>of();
    private final Clock deskClock = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneOffset.UTC);
    private final IssueItemUseCase issueUseCase = new IssueItemUseCase(fakeCatalog, fakeIssues, noApprovals,
            noDatabaseTransactions, deskClock, BeforeWriteHook.NONE);

    @Test
    void issuesAnAvailableItem() {
        fakeCatalog.add(new ItemView("E-14", "Laptop", false));

        IssueResult issueResult = issueUseCase.issue(new IssueCommand("E-14", "staff-1", "student-101"));

        assertInstanceOf(IssueResult.Issued.class, issueResult);
        assertEquals(Set.of("E-14"), fakeIssues.activeItemCodes);
    }

    @Test
    void secondIssueOfTheSameItemIsRefused() {
        fakeCatalog.add(new ItemView("E-14", "Laptop", false));
        issueUseCase.issue(new IssueCommand("E-14", "staff-1", "student-101"));

        IssueResult issueResult = issueUseCase.issue(new IssueCommand("E-14", "staff-2", "student-101"));

        assertEquals(new IssueResult.Refused(RefusalReason.ALREADY_ISSUED), issueResult);
    }

    @Test
    void writeConflictIsTranslatedIntoAlreadyIssued() {
        fakeCatalog.add(new ItemView("E-14", "Laptop", false));
        fakeIssues.loseNextRace = true; // read said "available", the write finds another active issue

        IssueResult issueResult = issueUseCase.issue(new IssueCommand("E-14", "staff-1", "student-101"));

        assertEquals(new IssueResult.Refused(RefusalReason.ALREADY_ISSUED), issueResult);
    }

    private static final class FakeCatalog implements CatalogQueries {
        private final Map<String, ItemView> itemsByCode = new HashMap<>();

        void add(ItemView catalogItem) {
            itemsByCode.put(catalogItem.code(), catalogItem);
        }

        @Override
        public Optional<ItemView> findItem(String itemCode) {
            return Optional.ofNullable(itemsByCode.get(itemCode));
        }
    }

    private static final class FakeIssues implements IssueRepository {
        private final Set<String> activeItemCodes = new HashSet<>();
        private long nextIssueId = 1;
        private boolean loseNextRace;

        @Override
        public boolean hasActiveIssue(String itemCode) {
            return activeItemCodes.contains(itemCode);
        }

        @Override
        public void lockIssuesOfStudent(String studentId) {
        }

        @Override
        public int countActiveIssuesOfStudent(String studentId) {
            return 0;
        }

        @Override
        public boolean studentHasOverdueIssue(String studentId, Instant decidedAt) {
            return false;
        }

        @Override
        public ReturnResult markReturned(long issueId, Instant returnedAt) {
            throw new UnsupportedOperationException("not used by these tests");
        }

        @Override
        public Optional<Long> insertIfNoActiveIssue(NewIssue newIssue) {
            if (loseNextRace || !activeItemCodes.add(newIssue.itemCode())) {
                loseNextRace = false;
                return Optional.empty();
            }
            return Optional.of(nextIssueId++);
        }
    }
}
