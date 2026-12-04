package shop;

import java.sql.*;
import java.util.*;

/** The shop's own database: schema "shop" in PostgreSQL. Plain JDBC, no ORM. */
public final class Db {
    private Db() {}

    private static String env(String k, String d) {
        String v = System.getenv(k);
        return v == null || v.isBlank() ? d : v;
    }

    private static final String URL = env("SHOP_DB_URL", "jdbc:postgresql://localhost:5432/shopdb");
    private static final String USER = env("SHOP_DB_USER", "shop");
    private static final String PASS = env("SHOP_DB_PASSWORD", "shop");
    /** Each instance owns one schema, so a canary/gate copy can never touch live data. */
    private static final String SCHEMA = env("SHOP_DB_SCHEMA", "shop");

    static {
        if (!SCHEMA.matches("[a-z][a-z0-9_]{0,62}")) {
            throw new IllegalArgumentException("invalid shop database schema");
        }
    }

    public static Connection conn() throws SQLException {
        Connection c = DriverManager.getConnection(URL, USER, PASS);
        try (Statement st = c.createStatement()) {
            st.execute("set search_path to " + SCHEMA);
        }
        return c;
    }

    public static void init() throws SQLException {
        try (Connection c = DriverManager.getConnection(URL, USER, PASS); Statement st = c.createStatement()) {
            st.execute("set search_path to " + SCHEMA);
            st.execute("""
                create table if not exists orders (
                  id bigserial primary key,
                  email text not null,
                  subtotal_cents bigint not null,
                  tax_cents bigint not null,
                  total_cents bigint not null,
                  status text not null,
                  release text not null,
                  created_at timestamptz not null default now())""");
            st.execute("""
                create table if not exists payments (
                  id bigserial primary key,
                  order_id bigint not null,
                  amount_cents bigint not null,
                  status text not null,
                  created_at timestamptz not null default now())""");
        }
    }

    public static long insertOrder(String email, long sub, long tax, long total, String release) throws SQLException {
        try (Connection c = conn();
             PreparedStatement ps = c.prepareStatement(
                 "insert into orders(email,subtotal_cents,tax_cents,total_cents,status,release) values (?,?,?,?,'PENDING',?) returning id")) {
            ps.setString(1, email); ps.setLong(2, sub); ps.setLong(3, tax); ps.setLong(4, total); ps.setString(5, release);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); return rs.getLong(1); }
        }
    }

    public static void setStatus(long id, String status) throws SQLException {
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement("update orders set status=? where id=?")) {
            ps.setString(1, status); ps.setLong(2, id); ps.executeUpdate();
        }
    }

    public static void insertPayment(long orderId, long amount, String status) throws SQLException {
        try (Connection c = conn();
             PreparedStatement ps = c.prepareStatement("insert into payments(order_id,amount_cents,status) values (?,?,?)")) {
            ps.setLong(1, orderId); ps.setLong(2, amount); ps.setString(3, status); ps.executeUpdate();
        }
    }

    public static Map<String, Object> order(long id) throws SQLException {
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(
            "select id,email,subtotal_cents,tax_cents,total_cents,status,release from orders where id=?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", rs.getLong(1)); m.put("email", rs.getString(2));
                m.put("subtotalCents", rs.getLong(3)); m.put("taxCents", rs.getLong(4));
                m.put("totalCents", rs.getLong(5)); m.put("status", rs.getString(6)); m.put("release", rs.getString(7));
                return m;
            }
        }
    }
}
