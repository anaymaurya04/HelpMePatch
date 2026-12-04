package shop;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import shop.auth.AuthModule;
import shop.order.OrderModule;
import shop.payment.PaymentModule;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executors;

/** HelpMePatch demo shop: one small JVM, three modules (auth, order, payment) and a static storefront. */
public final class Main {
    static final String RELEASE = Optional.ofNullable(System.getenv("SHOP_RELEASE")).orElse("dev");
    static final Path PUBLIC = Path.of(Optional.ofNullable(System.getenv("SHOP_PUBLIC")).orElse("public"));

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(Optional.ofNullable(System.getenv("PORT")).orElse("4100"));
        Db.init();
        AuthModule auth = new AuthModule();
        OrderModule orders = new OrderModule(new PaymentModule(), RELEASE);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 128);
        // Small fixed pool on purpose: a hung request really does starve the server.
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.createContext("/", ex -> {
            long t0 = System.currentTimeMillis();
            int status = 500;
            String path = ex.getRequestURI().getPath();
            ex.getResponseHeaders().set("X-Shop-Module", moduleOf(path));
            try {
                status = route(ex, path, auth, orders);
            } catch (IllegalArgumentException e) {
                status = send(ex, 400, Map.of("error", e.getMessage()));
            } catch (Throwable e) {
                String failing = failingModule(e, path);
                log("ERROR", failing, e.getClass().getSimpleName() + ": " + e.getMessage() + " path=" + path);
                ex.getResponseHeaders().set("X-Shop-Module", failing);
                status = send(ex, 500, Map.of("error", "internal_error"));
            } finally {
                ex.close();
                if (path.startsWith("/api/")) log("INFO", moduleOf(path), ex.getRequestMethod() + " " + path + " -> " + status + " " + (System.currentTimeMillis() - t0) + "ms");
            }
        });
        server.start();
        log("INFO", "shop", "release " + RELEASE + " listening on 127.0.0.1:" + port);
    }

    @SuppressWarnings("unchecked")
    static int route(HttpExchange ex, String path, AuthModule auth, OrderModule orders) throws Exception {
        String method = ex.getRequestMethod();
        if (path.equals("/api/health")) {
            return send(ex, 200, Map.of("status", "ok", "release", RELEASE));
        }
        if (path.equals("/api/products")) {
            List<Map<String, Object>> l = new ArrayList<>();
            for (Catalog.Product p : Catalog.PRODUCTS) l.add(Map.of("sku", p.sku(), "name", p.name(), "priceCents", p.priceCents()));
            return send(ex, 200, l);
        }
        if (path.equals("/api/auth/login") && method.equals("POST")) {
            Map<String, Object> body = Json.obj(body(ex));
            return send(ex, 200, Map.of("token", auth.login((String) body.get("email"))));
        }
        if (path.equals("/api/orders") && method.equals("POST")) {
            String email = auth.emailFor(ex.getRequestHeaders().getFirst("X-Demo-Token"));
            if (email == null) return send(ex, 401, Map.of("error", "login required"));
            Map<String, Object> body = Json.obj(body(ex));
            Map<String, Object> order = orders.checkout(email, (List<Object>) body.get("items"));
            return send(ex, "PAID".equals(order.get("status")) ? 200 : 502, order);
        }
        if (path.startsWith("/api/orders/") && method.equals("GET")) {
            Map<String, Object> o = Db.order(Long.parseLong(path.substring("/api/orders/".length())));
            return o == null ? send(ex, 404, Map.of("error", "not found")) : send(ex, 200, o);
        }
        return serveStatic(ex, path);
    }

    static int serveStatic(HttpExchange ex, String path) throws IOException {
        String rel = path.equals("/") ? "index.html" : path.substring(1);
        Path f = PUBLIC.resolve(rel).normalize();
        if (!f.startsWith(PUBLIC.normalize()) || !Files.isRegularFile(f)) return send(ex, 404, Map.of("error", "not found"));
        String ct = rel.endsWith(".html") ? "text/html" : rel.endsWith(".js") ? "text/javascript" : rel.endsWith(".css") ? "text/css" : "application/octet-stream";
        byte[] b = Files.readAllBytes(f);
        ex.getResponseHeaders().add("Content-Type", ct + "; charset=utf-8");
        ex.getResponseHeaders().add("Cache-Control", "no-store");
        ex.sendResponseHeaders(200, b.length);
        ex.getResponseBody().write(b);
        return 200;
    }

    static String body(HttpExchange ex) throws IOException {
        return new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    static int send(HttpExchange ex, int status, Object json) throws IOException {
        byte[] b = Json.write(json).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, b.length);
        ex.getResponseBody().write(b);
        return status;
    }

    /** Attribute a crash to the module whose code threw, not just the endpoint that was called. */
    static String failingModule(Throwable e, String path) {
        for (StackTraceElement f : e.getStackTrace()) {
            String c = f.getClassName();
            if (c.startsWith("shop.payment.")) return "payment";
            if (c.startsWith("shop.order.")) return "order";
            if (c.startsWith("shop.auth.")) return "auth";
        }
        return moduleOf(path);
    }

    static String moduleOf(String path) {
        if (path.startsWith("/api/auth")) return "auth";
        if (path.startsWith("/api/orders")) return "order";
        if (path.startsWith("/api/payments")) return "payment";
        return "shop";
    }

    static void log(String level, String module, String msg) {
        System.out.println(java.time.Instant.now() + " " + level + " " + module + " " + msg);
        System.out.flush();
    }
}
