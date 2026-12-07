package lending.catalog;

/**
 * Public contract of the catalog module: the only item information other modules may see.
 * It says nothing about how the catalog stores items.
 */
public record ItemView(String code, String model, boolean needsInspection) {
}
