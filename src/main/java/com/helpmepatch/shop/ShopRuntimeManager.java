package com.helpmepatch.shop;

import com.helpmepatch.sim.DatabaseInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

@Service
public class ShopRuntimeManager {
    private static final Logger log = LoggerFactory.getLogger(ShopRuntimeManager.class);
    private static final String DB_ROLE = "shop_demo";
    private static final String DB_SCHEMA = "shop_demo";
    private static final String PATCH_RESOURCE = "shop-patches/payment-flaky-6pct.patch";
    private static final String PATCH_SHA256 =
        "ec6c973916323be4ff203bfd93e7f0d0b85317437f21c737f4582dea65d0fe4e";
    private static final List<String> SHOP_SOURCES = List.of(
        "src/shop/Main.java",
        "src/shop/Db.java",
        "src/shop/Catalog.java",
        "src/shop/Json.java",
        "src/shop/auth/AuthModule.java",
        "src/shop/order/OrderModule.java",
        "src/shop/payment/PaymentModule.java");
    private static final int OUTPUT_LIMIT = 12_000;

    private final boolean enabled;
    private final int port;
    private final String appAddress;
    private final Environment environment;
    private final DatabaseInitializer database;
    private final DataSource dataSource;
    private final ShopReleaseRepository releases;
    private final ReentrantLock mutationLock = new ReentrantLock();
    private final Path workspace = Path.of("target", "helpmepatch-shop").toAbsolutePath().normalize();
    private final Path repository = workspace.resolve("repository");
    private final Path catalog = workspace.resolve("catalog");
    private final String shopDbUrl;
    private volatile Process shopProcess;
    private volatile String headSha;
    private volatile String shopDbPassword;
    private volatile String processLog = "";

    public ShopRuntimeManager(
        @Value("${helpmepatch.shop.enabled:false}") boolean enabled,
        @Value("${helpmepatch.shop.port:4100}") int port,
        @Value("${spring.datasource.url}") String shopDbUrl,
        @Value("${server.address:}") String appAddress,
        Environment environment,
        DatabaseInitializer database,
        DataSource dataSource,
        ShopReleaseRepository releases) {
        this.enabled = enabled;
        this.port = port;
        this.shopDbUrl = shopDbUrl;
        this.appAddress = appAddress;
        this.environment = environment;
        this.database = database;
        this.dataSource = dataSource;
        this.releases = releases;
        if (port < 1024 || port > 65535) {
            throw new IllegalArgumentException("Shop port must be between 1024 and 65535");
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public synchronized void startIfEnabled() {
        if (!enabled || isRunning()) {
            return;
        }
        requireLocalRuntime();
        validateShopDbUrl();
        if (!database.ensureSchema()) {
            throw new ShopRuntimeException("Database is not ready for the local shop");
        }
        try {
            provisionDatabase();
            prepareRepository();
            if (shopProcess == null || !shopProcess.isAlive()) {
                compile(headSha);
                startShopProcess(headSha);
            }
        } catch (IOException | InterruptedException | SQLException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            stopShopProcess();
            throw new ShopRuntimeException("Could not start the local shop: " + safeMessage(e), e);
        }
    }

    public Map<String, Object> status() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("mode", enabled ? "LOCAL_LIVE" : "SIMULATED");
        status.put("running", isRunning());
        status.put("release_sha", headSha);
        status.put("last_healthy_sha", releases.latestHealthy().orElse(null));
        status.put("base_url", enabled ? "http://127.0.0.1:" + port : null);
        if (enabled && !isRunning()) {
            status.put("diagnostic", tail(processLog, 1200));
        }
        return status;
    }

    public String currentSha() {
        requireRunning();
        return headSha;
    }

    public Map<String, Object> previewRollback() {
        requireRunning();
        String target = releases.latestHealthy()
            .orElseThrow(() -> new ShopRuntimeException("No verified healthy shop release exists"));
        if (target.equals(headSha)) {
            throw new ShopRuntimeException("The local shop is already on its last healthy release");
        }
        validateRollbackTarget(headSha, target);
        return Map.of(
            "current_sha", headSha,
            "target_sha", target,
            "target_source", releases.sourceOf(target).orElse("unknown"));
    }

    public Map<String, Object> rollbackToHealthy() {
        acquireMutationLock();
        try {
            Map<String, Object> preview = previewRollback();
            String current = String.valueOf(preview.get("current_sha"));
            String target = String.valueOf(preview.get("target_sha"));
            if (releases.isHealthy(current)) {
                throw new ShopRuntimeException("Refusing to revert a release already marked healthy");
            }
            stopShopProcess();
            runGit("revert", "--no-edit", current);
            String reverted = gitOutput("rev-parse", "HEAD");
            String revertedTree = gitOutput("rev-parse", "HEAD^{tree}");
            String targetTree = gitOutput("rev-parse", target + "^{tree}");
            if (!revertedTree.equals(targetTree)) {
                throw new ShopRuntimeException("Git revert did not restore the verified release tree");
            }
            headSha = reverted;
            releases.record(reverted, false, "rollback");
            compile(reverted);
            startShopProcess(reverted);
            return Map.of("current_sha", current, "target_sha", target, "release_sha", reverted);
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new ShopRuntimeException("Could not roll back the local shop: " + safeMessage(e), e);
        } finally {
            mutationLock.unlock();
        }
    }

    public Map<String, Object> resetIncident() {
        acquireMutationLock();
        try {
            requireRunning();
            if (!releases.isHealthy(headSha)) {
                throw new ShopRuntimeException("The local shop is already running the demo incident");
            }
            stopShopProcess();
            applyIncidentPatch();
            String incident = gitOutput("rev-parse", "HEAD");
            headSha = incident;
            releases.record(incident, false, "scenario");
            compile(incident);
            startShopProcess(incident);
            return Map.of("incident_release_sha", incident);
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new ShopRuntimeException("Could not reset the local shop incident: " + safeMessage(e), e);
        } finally {
            mutationLock.unlock();
        }
    }

    public boolean isAtHealthyTree(Map<String, Object> before) {
        Object target = before.get("target_sha");
        if (target == null || !isRunning()) {
            return false;
        }
        try {
            return gitOutput("rev-parse", "HEAD^{tree}")
                .equals(gitOutput("rev-parse", target + "^{tree}"));
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    public void markHealthy(String sha) {
        if (!sha.equals(headSha)) {
            throw new ShopRuntimeException("Cannot mark a non-active shop release healthy");
        }
        releases.markHealthy(sha);
    }

    public void stop() {
        stopShopProcess();
    }

    private void prepareRepository() throws IOException, InterruptedException {
        if (Files.isSymbolicLink(workspace) || Files.isSymbolicLink(repository)
            || Files.isSymbolicLink(catalog)
            || Files.isSymbolicLink(repository.resolve(".git"))) {
            throw new ShopRuntimeException("Managed shop paths must not be symbolic links");
        }
        if (Files.exists(repository.resolve(".git"))) {
            String status = gitOutput("status", "--porcelain");
            if (!status.isBlank()) {
                throw new ShopRuntimeException(
                    "Managed shop source has unexpected changes; refusing to run or overwrite it");
            }
            headSha = gitOutput("rev-parse", "HEAD");
            if (releases.sourceOf(headSha).isEmpty()) {
                throw new ShopRuntimeException(
                    "Managed shop HEAD is not a recorded release; refusing to execute unknown code");
            }
            return;
        }
        if (Files.exists(repository)) {
            throw new ShopRuntimeException("Managed shop directory exists without its Git repository");
        }
        Files.createDirectories(repository);
        Files.createDirectories(catalog);
        copyBaselineSources();
        copyVerifiedPatch();
        runGit("init");
        runGit("config", "user.name", "HelpMePatch Local Demo");
        runGit("config", "user.email", "helpmepatch-local@example.invalid");
        runGit("add", "--", ".");
        runGit("commit", "-m", "Known-good local shop baseline");
        String baseline = gitOutput("rev-parse", "HEAD");
        headSha = baseline;
        releases.record(baseline, false, "baseline");
        compile(baseline);
        startShopProcess(baseline);
        stopShopProcess();
        releases.markHealthy(baseline);
        applyIncidentPatch();
        String incident = gitOutput("rev-parse", "HEAD");
        headSha = incident;
        releases.record(incident, false, "scenario");
    }

    private void copyBaselineSources() throws IOException {
        for (String relative : SHOP_SOURCES) {
            Path target = repository.resolve(relative).normalize();
            if (!target.startsWith(repository)) {
                throw new ShopRuntimeException("Invalid bundled shop source path");
            }
            Files.createDirectories(target.getParent());
            try (InputStream input = new ClassPathResource(
                "shop-baseline/" + relative).getInputStream()) {
                Files.copy(input, target);
            }
        }
    }

    private void copyVerifiedPatch() throws IOException {
        Files.createDirectories(catalog);
        byte[] patch;
        try (InputStream input = new ClassPathResource(PATCH_RESOURCE).getInputStream()) {
            patch = input.readAllBytes();
        }
        String sha;
        try {
            sha = HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(patch));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
        if (!PATCH_SHA256.equals(sha)) {
            throw new ShopRuntimeException("The bundled payment patch failed its integrity check");
        }
        Files.write(catalog.resolve("payment-flaky-6pct.patch"), patch);
    }

    private void applyIncidentPatch() throws IOException, InterruptedException {
        String status = gitOutput("status", "--porcelain");
        if (!status.isBlank()) {
            throw new ShopRuntimeException("Refusing to patch a non-clean shop repository");
        }
        copyVerifiedPatch();
        runGit("apply", "--check", catalog.resolve("payment-flaky-6pct.patch").toString());
        runGit("apply", "--index", catalog.resolve("payment-flaky-6pct.patch").toString());
        runGit("diff", "--cached", "--check");
        String changed = gitOutput("diff", "--cached", "--name-only");
        if (!changed.equals("src/shop/payment/PaymentModule.java")) {
            throw new ShopRuntimeException("Payment patch touched an unexpected shop path");
        }
        runGit("commit", "-m", "Demo scenario: deterministic payment timeouts");
    }

    private void provisionDatabase() throws SQLException {
        shopDbPassword = randomPassword();
        String quotedPassword = "'" + shopDbPassword + "'";
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            boolean roleExists;
            try (ResultSet roles = statement.executeQuery(
                "SELECT 1 FROM pg_roles WHERE rolname = '" + DB_ROLE + "'")) {
                roleExists = roles.next();
            }
            statement.execute((roleExists ? "ALTER ROLE " : "CREATE ROLE ")
                + DB_ROLE + " LOGIN PASSWORD " + quotedPassword);
            statement.execute("CREATE SCHEMA IF NOT EXISTS " + DB_SCHEMA
                + " AUTHORIZATION " + DB_ROLE);
            statement.execute("ALTER SCHEMA " + DB_SCHEMA + " OWNER TO " + DB_ROLE);
        }
    }

    private void compile(String sha) throws IOException, InterruptedException {
        Path driverJar = postgresDriverJar();
        Path classes = classesFor(sha);
        Files.createDirectories(classes);
        List<String> command = new ArrayList<>();
        command.add(javaExecutable("javac").toString());
        command.add("-encoding");
        command.add("UTF-8");
        command.add("--add-modules");
        command.add("jdk.httpserver");
        command.add("-classpath");
        command.add(driverJar.toString());
        command.add("-d");
        command.add(classes.toString());
        try (Stream<Path> files = Files.walk(repository.resolve("src"))) {
            files.filter(path -> path.toString().endsWith(".java"))
                .sorted()
                .map(Path::toString)
                .forEach(command::add);
        }
        runCommand(command, repository, Duration.ofSeconds(25));
    }

    private void startShopProcess(String sha) throws IOException, InterruptedException {
        if (shopProcess != null && shopProcess.isAlive()) {
            if (sha.equals(headSha)) {
                return;
            }
            throw new ShopRuntimeException("A managed shop process is already running");
        }
        ProcessBuilder builder = new ProcessBuilder(
            javaExecutable("java").toString(),
            "--add-modules", "jdk.httpserver",
            "-classpath", classesFor(sha) + System.getProperty("path.separator")
                + postgresDriverJar(),
            "shop.Main");
        builder.directory(repository.toFile());
        Map<String, String> childEnv = builder.environment();
        childEnv.clear();
        childEnv.put("PORT", Integer.toString(port));
        childEnv.put("SHOP_RELEASE", sha);
        childEnv.put("SHOP_DB_URL", shopDbUrl);
        childEnv.put("SHOP_DB_USER", DB_ROLE);
        childEnv.put("SHOP_DB_PASSWORD", shopDbPassword);
        childEnv.put("SHOP_DB_SCHEMA", DB_SCHEMA);
        childEnv.put("SHOP_PUBLIC", workspace.resolve("public").toString());
        copyPlatformEnvironment(childEnv);
        Process process = builder.start();
        shopProcess = process;
        StringBuilder output = new StringBuilder();
        Thread reader = new Thread(() -> drain(process.getInputStream(), output),
            "helpmepatch-shop-output");
        reader.setDaemon(true);
        reader.start();
        if (!awaitReady(process, sha)) {
            processLog = output.toString();
            stopShopProcess();
            throw new ShopRuntimeException("Local shop did not become ready. "
                + tail(processLog, 1200));
        }
        processLog = output.toString();
        log.info("Local shop release {} is ready at 127.0.0.1:{}", sha, port);
    }

    private boolean awaitReady(Process process, String sha) throws InterruptedException {
        HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(500))
            .build();
        long deadline = System.nanoTime() + Duration.ofSeconds(8).toNanos();
        while (System.nanoTime() < deadline && process.isAlive()) {
            try {
                HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("http://127.0.0.1:" + port + "/api/health"))
                    .timeout(Duration.ofMillis(700))
                    .GET()
                    .build();
                HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() == 200
                    && response.body().contains("\"release\":\"" + sha + "\"")) {
                    return true;
                }
            } catch (IOException ignored) {
                // The child is still starting; retry only within the fixed readiness deadline.
            }
            Thread.sleep(150);
        }
        return false;
    }

    private void stopShopProcess() {
        Process process = shopProcess;
        if (process == null || !process.isAlive()) {
            shopProcess = null;
            return;
        }
        process.destroy();
        try {
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.toHandle().descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                if (!process.waitFor(2, TimeUnit.SECONDS)) {
                    throw new ShopRuntimeException("Managed shop process did not stop");
                }
            }
            shopProcess = null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new ShopRuntimeException("Interrupted while stopping the managed shop", e);
        }
    }

    private void validateRollbackTarget(String current, String target) {
        try {
            CommandResult ancestor = command(List.of("git", "merge-base", "--is-ancestor",
                target, current), repository, Duration.ofSeconds(5));
            if (ancestor.exitCode() != 0) {
                throw new ShopRuntimeException("Healthy rollback target is not an ancestor of current release");
            }
            String distance = gitOutput("rev-list", "--count", target + ".." + current);
            if (!"1".equals(distance)) {
                throw new ShopRuntimeException("Rollback is limited to the single reviewed shop change");
            }
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new ShopRuntimeException("Could not validate the healthy rollback target", e);
        }
    }

    private String gitOutput(String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(List.of(args));
        CommandResult result = command(command, repository, Duration.ofSeconds(8));
        if (result.exitCode() != 0) {
            throw new ShopRuntimeException("Git command failed: " + tail(result.output(), 1200));
        }
        return result.output().trim();
    }

    private void runGit(String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(List.of(args));
        runCommand(command, repository, Duration.ofSeconds(8));
    }

    private void runCommand(List<String> command, Path directory, Duration timeout)
        throws IOException, InterruptedException {
        CommandResult result = command(command, directory, timeout);
        if (result.exitCode() != 0) {
            throw new ShopRuntimeException("Command failed: " + safeCommand(command)
                + "\n" + tail(result.output(), 1600));
        }
    }

    private CommandResult command(List<String> command, Path directory, Duration timeout)
        throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command)
            .directory(directory.toFile())
            .redirectErrorStream(true)
            .start();
        StringBuilder output = new StringBuilder();
        Thread reader = new Thread(() -> drain(process.getInputStream(), output),
            "helpmepatch-shop-command-output");
        reader.setDaemon(true);
        reader.start();
        if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            process.toHandle().descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            process.waitFor(2, TimeUnit.SECONDS);
            reader.join(1000);
            throw new ShopRuntimeException("Command timed out: " + safeCommand(command)
                + "\n" + tail(output.toString(), 1200));
        }
        reader.join(1000);
        return new CommandResult(process.exitValue(), output.toString());
    }

    private static void drain(InputStream input, StringBuilder output) {
        try (input) {
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) >= 0) {
                synchronized (output) {
                    output.append(new String(buffer, 0, count, StandardCharsets.UTF_8));
                    if (output.length() > OUTPUT_LIMIT) {
                        output.delete(0, output.length() - OUTPUT_LIMIT);
                    }
                }
            }
        } catch (IOException ignored) {
            // The child may close its output stream during shutdown.
        }
    }

    private Path postgresDriverJar() {
        try {
            // The PostgreSQL driver has runtime scope, so it cannot be referenced at compile time.
            Class<?> driver = Class.forName("org.postgresql.Driver", false,
                ShopRuntimeManager.class.getClassLoader());
            URI location = driver.getProtectionDomain().getCodeSource().getLocation().toURI();
            Path path = Path.of(location).toAbsolutePath().normalize();
            if (!Files.isRegularFile(path)
                || !path.getFileName().toString().startsWith("postgresql-")) {
                throw new ShopRuntimeException(
                    "Live shop requires the PostgreSQL driver as a local JAR dependency");
            }
            return path;
        } catch (Exception e) {
            if (e instanceof ShopRuntimeException runtime) {
                throw runtime;
            }
            throw new ShopRuntimeException("Could not locate the PostgreSQL driver JAR", e);
        }
    }

    private Path javaExecutable(String name) {
        String suffix = System.getProperty("os.name").toLowerCase().contains("win") ? ".exe" : "";
        Path executable = Path.of(System.getProperty("java.home"), "bin", name + suffix)
            .toAbsolutePath().normalize();
        if (!Files.isRegularFile(executable)) {
            throw new ShopRuntimeException("Required Java executable is unavailable: " + name);
        }
        return executable;
    }

    private static void copyPlatformEnvironment(Map<String, String> childEnv) {
        for (String name : List.of("SystemRoot", "WINDIR", "TEMP", "TMP")) {
            String value = System.getenv(name);
            if (value != null && !value.isBlank()) {
                childEnv.put(name, value);
            }
        }
    }

    private Path classesFor(String sha) {
        return workspace.resolve("classes-" + sha.substring(0, 12));
    }

    private void requireLocalRuntime() {
        if (!environment.acceptsProfiles(Profiles.of("local"))) {
            throw new ShopRuntimeException("Live shop is permitted only with the local Spring profile");
        }
        try {
            if (appAddress.isBlank() || !InetAddress.getByName(appAddress).isLoopbackAddress()) {
                throw new ShopRuntimeException("Live shop requires a loopback-bound HelpMePatch server");
            }
        } catch (IOException e) {
            throw new ShopRuntimeException("Could not validate the HelpMePatch bind address", e);
        }
    }

    private void validateShopDbUrl() {
        String prefix = "jdbc:";
        if (!shopDbUrl.startsWith(prefix)) {
            throw new ShopRuntimeException("Live shop requires a local JDBC database URL");
        }
        try {
            URI uri = URI.create(shopDbUrl.substring(prefix.length()));
            String host = uri.getHost();
            if (!"postgresql".equals(uri.getScheme())
                || !("127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host)
                    || "::1".equals(host) || "[::1]".equals(host))
                || uri.getUserInfo() != null
                || (uri.getQuery() != null
                    && uri.getQuery().matches("(?is).*(^|&)(user|password)=.*"))) {
                throw new ShopRuntimeException(
                    "Live shop database URL must use loopback without embedded credentials");
            }
        } catch (IllegalArgumentException e) {
            throw new ShopRuntimeException("Live shop database URL is invalid", e);
        }
    }

    private void requireRunning() {
        if (!enabled) {
            throw new ShopRuntimeException("Local live shop is disabled");
        }
        if (shopProcess == null || !shopProcess.isAlive() || headSha == null) {
            throw new ShopRuntimeException("Local shop process is not running");
        }
    }

    private boolean isRunning() {
        return enabled && shopProcess != null && shopProcess.isAlive();
    }

    private void acquireMutationLock() {
        if (!mutationLock.tryLock()) {
            throw new ShopRuntimeException("Another local shop operation is in progress");
        }
    }

    private static String randomPassword() {
        byte[] bytes = new byte[32];
        new java.security.SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static String safeCommand(List<String> args) {
        return args.stream().map(arg -> arg.contains("PASSWORD") ? "<redacted>" : arg)
            .reduce((a, b) -> a + " " + b).orElse("<empty>");
    }

    private static String safeMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static String tail(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value == null ? "" : value;
        }
        return value.substring(value.length() - maxLength);
    }

    private record CommandResult(int exitCode, String output) {
    }
}
