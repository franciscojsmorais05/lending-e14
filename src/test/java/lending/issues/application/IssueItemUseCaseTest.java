package lending.issues.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import lending.catalog.CatalogQueries;
import lending.catalog.ItemView;
import lending.issues.domain.IssueCommand;
import lending.issues.domain.IssueResult;
import lending.issues.domain.RefusalReason;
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
    private final IssueItemUseCase issueUseCase = new IssueItemUseCase(fakeCatalog, fakeIssues, noDatabaseTransactions, BeforeWriteHook.NONE);

    @Test
    void issuesAnAvailableItem() {
        fakeCatalog.add(new ItemView("E-14", "Laptop", false));

        IssueResult issueResult = issueUseCase.issue(new IssueCommand("E-14", "staff-1"));

        assertInstanceOf(IssueResult.Issued.class, issueResult);
        assertEquals(Set.of("E-14"), fakeIssues.activeItemCodes);
    }

    @Test
    void secondIssueOfTheSameItemIsRefused() {
        fakeCatalog.add(new ItemView("E-14", "Laptop", false));
        issueUseCase.issue(new IssueCommand("E-14", "staff-1"));

        IssueResult issueResult = issueUseCase.issue(new IssueCommand("E-14", "staff-2"));

        assertEquals(new IssueResult.Refused(RefusalReason.ALREADY_ISSUED), issueResult);
    }

    @Test
    void writeConflictIsTranslatedIntoAlreadyIssued() {
        fakeCatalog.add(new ItemView("E-14", "Laptop", false));
        fakeIssues.loseNextRace = true; // read said "available", the write finds another active issue

        IssueResult issueResult = issueUseCase.issue(new IssueCommand("E-14", "staff-1"));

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
        public Optional<Long> insertIfNoActiveIssue(IssueCommand issueCommand) {
            if (loseNextRace || !activeItemCodes.add(issueCommand.itemCode())) {
                loseNextRace = false;
                return Optional.empty();
            }
            return Optional.of(nextIssueId++);
        }
    }
}
