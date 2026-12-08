package lending.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import lending.catalog.CatalogQueries;
import lending.catalog.internal.JdbcCatalogQueries;
import lending.issues.application.IssueItemUseCase;
import lending.issues.application.IssueRepository;
import lending.issues.domain.IssueCommand;
import lending.issues.domain.IssueResult;
import lending.issues.infra.JdbcIssueRepository;
import lending.shared.Transactions;
import lending.shared.jdbc.JdbcTransactions;

/**
 * Spring configuration test: starts the ApplicationContext against a real PostgreSQL and checks
 * that each port is connected to the chosen adapter. It does NOT test the issue rule in detail
 * (IssueRuleTest, IssueItemUseCaseTest) or race safety (IssueE14RaceTest).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class WiringTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> lendingPostgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private CatalogQueries catalogQueries;

    @Autowired
    private IssueRepository issueRepository;

    @Autowired
    private Transactions transactions;

    @Autowired
    private IssueItemUseCase issueItemUseCase;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void portsAreConnectedToTheJdbcAdapters() {
        assertInstanceOf(JdbcCatalogQueries.class, catalogQueries);
        assertInstanceOf(JdbcIssueRepository.class, issueRepository);
        assertInstanceOf(JdbcTransactions.class, transactions);
    }

    @Test
    void wiredUseCaseWritesToTheDatabase() {
        IssueResult issueResult = issueItemUseCase.issue(new IssueCommand("E-14", "staff-1", "student-101"));

        assertInstanceOf(IssueResult.Issued.class, issueResult);
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from issue where item_code = 'E-14' and returned_at is null", Integer.class));
    }
}
