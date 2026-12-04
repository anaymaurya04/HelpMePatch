package shop.payment;

import shop.Db;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Local mock gateway: no real money moves. */
public final class PaymentModule {
    private final AtomicLong seq = new AtomicLong();

    public Map<String, Object> charge(long orderId, long amountCents) throws Exception {
        long n = seq.incrementAndGet();
        Db.insertPayment(orderId, amountCents, "CAPTURED");
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("paymentRef", "mock-" + orderId + "-" + n);
        return r;
    }
}
