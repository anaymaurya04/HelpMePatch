INSERT INTO releases (service_name, version, healthy, changelog) VALUES
('payment-service','v1.0.3',true ,'Baseline release.'),
('payment-service','v1.0.4',true ,'Fix rounding in refund totals.'),
('payment-service','v1.0.5',false,'Switch to new payment client; retries gateway timeouts up to 5 times.'),
('payment-service','v2.1.0',true ,'New payment client with bounded retries and a circuit breaker.'),
('payment-service','v2.2.0-faulty',false,'Experimental batching; known memory leak.'),
('auth-service','v2.3.0',true ,'Token refresh fix.'),
('auth-service','v2.3.1',true ,'Rate-limit tuning.'),
('auth-service','v2.4.0',true ,'PKCE required by default.'),
('order-service','v3.0.1',true ,'Baseline release.'),
('order-service','v3.0.2',true ,'Inventory lookup caching.'),
('order-service','v3.1.0',true ,'Bulk order import.')
ON CONFLICT (service_name, version) DO UPDATE
SET healthy = EXCLUDED.healthy, changelog = EXCLUDED.changelog;
