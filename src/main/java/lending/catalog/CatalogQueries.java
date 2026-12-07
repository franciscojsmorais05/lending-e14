package lending.catalog;

import java.util.Optional;

/** Public contract of the catalog module (the port that the issues module depends on). */
public interface CatalogQueries {

    Optional<ItemView> findItem(String itemCode);
}
