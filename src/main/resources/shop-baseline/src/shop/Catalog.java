package shop;

import java.util.*;

public final class Catalog {
    private Catalog() {}

    public record Product(String sku, String name, long priceCents) {}

    public static final List<Product> PRODUCTS = List.of(
        new Product("TEE-01", "Debug Tee", 79900),
        new Product("MUG-02", "Stack Trace Mug", 34900),
        new Product("CAP-03", "Hotfix Cap", 49900),
        new Product("STK-04", "Sticker Pack", 9900));

    public static Product find(String sku) {
        for (Product p : PRODUCTS) if (p.sku().equals(sku)) return p;
        throw new IllegalArgumentException("unknown sku " + sku);
    }
}
