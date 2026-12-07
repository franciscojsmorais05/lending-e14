package lending.catalog.internal;

import lending.catalog.ItemView;

/** Storage detail of the catalog: one row of the item table. Not part of the public contract. */
public record ItemRow(String code, String model, boolean needsInspection) {

    ItemView toView() {
        return new ItemView(code, model, needsInspection);
    }
}
