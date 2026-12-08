package lending.config;

import java.time.Clock;
import javax.sql.DataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import lending.catalog.CatalogQueries;
import lending.catalog.internal.JdbcCatalogQueries;
import lending.issues.application.BeforeWriteHook;
import lending.issues.application.IdempotencyStore;
import lending.issues.application.IdempotentIssue;
import lending.issues.application.IssueItemUseCase;
import lending.issues.application.IssueRepository;
import lending.issues.application.ReturnItemUseCase;
import lending.issues.application.StaffApprovalRepository;
import lending.issues.infra.JdbcIdempotencyStore;
import lending.issues.infra.JdbcIssueRepository;
import lending.issues.infra.JdbcStaffApprovalRepository;
import lending.shared.Transactions;
import lending.shared.jdbc.JdbcTransactions;

/**
 * The only place that knows which adapter implements which port.
 * Every object receives its collaborators through its constructor; no class outside this
 * package (and the web controller) carries a Spring annotation.
 */
@Configuration(proxyBeanMethods = false)
public class LendingConfiguration {

    @Bean
    public JdbcTransactions jdbcTransactions(DataSource dataSource) {
        return new JdbcTransactions(dataSource);
    }

    @Bean
    public CatalogQueries catalogQueries(JdbcTransactions jdbcTransactions) {
        return new JdbcCatalogQueries(jdbcTransactions);
    }

    @Bean
    public IssueRepository issueRepository(JdbcTransactions jdbcTransactions) {
        return new JdbcIssueRepository(jdbcTransactions);
    }

    @Bean
    public StaffApprovalRepository staffApprovalRepository(JdbcTransactions jdbcTransactions) {
        return new JdbcStaffApprovalRepository(jdbcTransactions);
    }

    @Bean
    public Clock lendingClock() {
        return Clock.systemUTC();
    }

    @Bean
    public IssueItemUseCase issueItemUseCase(CatalogQueries catalogQueries, IssueRepository issueRepository,
                                             StaffApprovalRepository staffApprovalRepository,
                                             Transactions transactions, Clock lendingClock) {
        return new IssueItemUseCase(catalogQueries, issueRepository, staffApprovalRepository, transactions,
                lendingClock, BeforeWriteHook.NONE);
    }

    @Bean
    public IdempotencyStore idempotencyStore(JdbcTransactions jdbcTransactions) {
        return new JdbcIdempotencyStore(jdbcTransactions);
    }

    @Bean
    public IdempotentIssue idempotentIssue(IssueItemUseCase issueItemUseCase, IdempotencyStore idempotencyStore,
                                           Transactions transactions) {
        return new IdempotentIssue(issueItemUseCase, idempotencyStore, transactions);
    }

    @Bean
    public ReturnItemUseCase returnItemUseCase(IssueRepository issueRepository, Transactions transactions,
                                               Clock lendingClock) {
        return new ReturnItemUseCase(issueRepository, transactions, lendingClock);
    }
}
