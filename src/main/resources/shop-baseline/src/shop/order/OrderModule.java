package shop.order;

import shop.Catalog;
import shop.Db;
import shop.payment.PaymentModule;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class OrderModule {
    private static final double TAX_RATE = 0.18;
    private final PaymentModule payments;
    private final String release;

    public OrderModule(PaymentModule payments, String release) {
        this.payments = payments;
        this.release = release;
    }

    public Map<String, Object> checkout(String email, List<Object> items) throws Exception {
        long subtotal = priceItems(items);
        long tax = Math.round(subtotal * TAX_RATE);
        long total = subtotal + tax;
        long orderId = Db.insertOrder(email, subtotal, tax, total, release);
        Map<String, Object> charge = payments.charge(orderId, total);
        String status = Boolean.TRUE.equals(charge.get("ok")) ? "PAID" : "PAYMENT_FAILED";
        Db.setStatus(orderId, status);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", orderId);
        out.put("status", status);
        out.put("subtotalCents", subtotal);
        out.put("taxCents", tax);
        out.put("totalCents", total);
        out.put("release", release);
        return out;
    }

    private long priceItems(List<Object> items) {
        long subtotal = 0;
        for (int i = 0; i < items.size(); i++) {
            @SuppressWarnings("unchecked")
            Map<String, Object> it = (Map<String, Object>) items.get(i);
            long qty = ((Number) it.get("qty")).longValue();
            subtotal += Catalog.find((String) it.get("sku")).priceCents() * qty;
        }
        return subtotal;
    }
}
