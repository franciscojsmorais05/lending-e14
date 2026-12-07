package lending.catalog.internal;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Optional;

import lending.catalog.CatalogQueries;
import lending.catalog.ItemView;
import lending.shared.jdbc.JdbcTransactions;

/** Catalog adapter: reads the item table and returns only the public view. */
public final class JdbcCatalogQueries implements CatalogQueries {

    private static final String FIND_ITEM =
            "select code, model, needs_inspection from item where code = ?";

    private final JdbcTransactions jdbcTransactions;

    public JdbcCatalogQueries(JdbcTransactions jdbcTransactions) {
        this.jdbcTransactions = jdbcTransactions;
    }

    @Override
    public Optional<ItemView> findItem(String itemCode) {
        return jdbcTransactions.withConnection(dbConnection -> {
            try (PreparedStatement findItemStatement = dbConnection.prepareStatement(FIND_ITEM)) {
                findItemStatement.setString(1, itemCode);
                try (ResultSet itemRows = findItemStatement.executeQuery()) {
                    if (!itemRows.next()) {
                        return Optional.empty();
                    }
                    ItemRow itemRow = new ItemRow(
                            itemRows.getString("code"),
                            itemRows.getString("model"),
                            itemRows.getBoolean("needs_inspection"));
                    return Optional.of(itemRow.toView());
                }
            }
        });
    }
}
