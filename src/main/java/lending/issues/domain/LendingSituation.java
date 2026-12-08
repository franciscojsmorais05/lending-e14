package lending.issues.domain;

import java.util.Optional;

import lending.catalog.ItemView;

/** Everything the issue rule needs to know about one issue request, read in the same transaction. */
public record LendingSituation(Optional<ItemView> requestedItem, boolean itemAlreadyOut) {
}
