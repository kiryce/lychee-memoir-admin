package cn.lycheememoir.admin.service;

import cn.lycheememoir.admin.config.AdminProperties;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class KnowledgeImportAdminService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeImportAdminService.class);
    private static final Duration HEALTH_TIMEOUT = Duration.ofSeconds(10);

    private final AdminProperties properties;
    private final JdbcTemplate jdbcTemplate;
    private final AdminAuditService auditService;
    private final HttpClient httpClient;

    public KnowledgeImportAdminService(AdminProperties properties,
                                       JdbcTemplate jdbcTemplate,
                                       AdminAuditService auditService) {
        this.properties = properties;
        this.jdbcTemplate = jdbcTemplate;
        this.auditService = auditService;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(HEALTH_TIMEOUT)
                .build();
    }

    public ImportStatus status() {
        AdminProperties.KnowledgeImport config = config();
        Long pid = readPid(config).orElse(null);
        boolean running = pid != null && isAlive(pid);
        HealthStatus userHealth = checkUserBackendHealth(config);
        ImportCounts counts = loadCounts();
        ImportJob latestJob = loadLatestJob().orElse(null);
        List<String> logTail = tail(config.resolvedLogPath(), 100);
        return new ImportStatus(
                running,
                pid,
                userHealth.healthy(),
                userHealth.message(),
                counts,
                latestJob,
                logTail,
                config.resolvedApiJarPath(),
                config.resolvedExcelPath(),
                config.resolvedLogPath(),
                config.resolvedPidPath(),
                config.resolvedUserHealthUrl(),
                config.resolvedImportPort(),
                config.resolvedDocDelayMs(),
                config.resolvedEmbeddingBatchSize(),
                config.resolvedEmbeddingBatchDelayMs(),
                config.resolvedEmbeddingMaxChunksPerRun()
        );
    }

    @Transactional
    public void start(String actorPhone, HttpServletRequest request) {
        AdminProperties.KnowledgeImport config = config();
        readPid(config).ifPresent(pid -> {
            if (isAlive(pid)) {
                throw new IllegalStateException("导入任务正在运行，PID=" + pid);
            }
        });

        HealthStatus health = checkUserBackendHealth(config);
        if (!health.healthy()) {
            throw new IllegalStateException("用户后端健康检查未通过：" + health.message());
        }

        Path jarPath = requireRegularFile(config.resolvedApiJarPath(), "用户后端 jar 不存在");
        Path envPath = requireRegularFile(config.resolvedRuntimeEnvPath(), "运行环境变量文件不存在");
        Path excelPath = requireRegularFile(config.resolvedExcelPath(), "公文通 Excel 文件不存在");
        Path logPath = Path.of(config.resolvedLogPath());
        Path pidPath = Path.of(config.resolvedPidPath());
        try {
            if (logPath.getParent() != null) {
                Files.createDirectories(logPath.getParent());
            }
            if (pidPath.getParent() != null) {
                Files.createDirectories(pidPath.getParent());
            }
            Files.writeString(logPath,
                    "Starting SZU board import at " + LocalDateTime.now() + System.lineSeparator(),
                    StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("无法初始化导入日志或 PID 文件：" + ex.getMessage(), ex);
        }

        markRunningJobsInterrupted("Restarted from admin import console");

        List<String> command = buildCommand(config, jarPath, excelPath);
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.appendTo(logPath.toFile()));
        builder.environment().putAll(loadRuntimeEnv(envPath));

        try {
            Process process = builder.start();
            long pid = process.pid();
            Files.writeString(pidPath, Long.toString(pid), StandardCharsets.UTF_8);
            auditService.record(actorPhone, "START_SZU_BOARD_IMPORT", "knowledge_import", pid,
                    "port=" + config.resolvedImportPort()
                            + ", docDelayMs=" + config.resolvedDocDelayMs()
                            + ", embeddingBatchSize=" + config.resolvedEmbeddingBatchSize(),
                    request);
            startHealthWatchdog(pid, actorPhone);
        } catch (IOException ex) {
            throw new IllegalStateException("启动导入进程失败：" + ex.getMessage(), ex);
        }
    }

    @Transactional
    public void stop(String actorPhone, HttpServletRequest request) {
        AdminProperties.KnowledgeImport config = config();
        Long pid = readPid(config).orElse(null);
        if (pid == null) {
            throw new IllegalStateException("没有找到导入进程 PID");
        }
        terminate(pid);
        deletePidFile(config);
        markRunningJobsInterrupted("Stopped from admin import console");
        auditService.record(actorPhone, "STOP_SZU_BOARD_IMPORT", "knowledge_import", pid, null, request);
    }

    private List<String> buildCommand(AdminProperties.KnowledgeImport config, Path jarPath, Path excelPath) {
        List<String> command = new ArrayList<>();
        command.add("nice");
        command.add("-n");
        command.add(Integer.toString(config.resolvedNice()));
        command.add(config.resolvedJavaBin());
        command.add("-XX:ActiveProcessorCount=" + config.resolvedActiveProcessorCount());
        command.add("-jar");
        command.add(jarPath.toString());
        command.add("--server.port=" + config.resolvedImportPort());
        command.add("--spring.datasource.hikari.maximum-pool-size=" + config.resolvedHikariMaxPoolSize());
        command.add("--app.agent.szu-board-excel.run-on-startup=true");
        command.add("--app.agent.szu-board-excel.exit-after-run=true");
        command.add("--app.agent.szu-board-excel.backfill-after-run=true");
        command.add("--app.agent.embed-on-import=false");
        command.add("--app.agent.szu-board-excel-path=" + excelPath);
        command.add("--app.agent.szu-board-excel.doc-delay-ms=" + config.resolvedDocDelayMs());
        command.add("--app.agent.embedding-backfill.batch-size=" + config.resolvedEmbeddingBatchSize());
        command.add("--app.agent.embedding-backfill.batch-delay-ms=" + config.resolvedEmbeddingBatchDelayMs());
        command.add("--app.agent.embedding-backfill.max-chunks-per-run=" + config.resolvedEmbeddingMaxChunksPerRun());
        return command;
    }

    private Map<String, String> loadRuntimeEnv(Path envPath) {
        Map<String, String> env = new HashMap<>();
        try {
            for (String line : Files.readAllLines(envPath, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                if (trimmed.startsWith("export ")) {
                    trimmed = trimmed.substring("export ".length()).trim();
                }
                int equals = trimmed.indexOf('=');
                if (equals <= 0) {
                    continue;
                }
                String key = trimmed.substring(0, equals).trim();
                String value = unquote(trimmed.substring(equals + 1).trim());
                if (!key.isBlank()) {
                    env.put(key, value);
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("读取运行环境变量文件失败：" + ex.getMessage(), ex);
        }
        return env;
    }

    private String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '\'' && last == '\'') || (first == '"' && last == '"')) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }

    private void startHealthWatchdog(long pid, String actorPhone) {
        Thread thread = new Thread(() -> {
            AdminProperties.KnowledgeImport config = config();
            while (isAlive(pid)) {
                try {
                    Thread.sleep(30_000);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return;
                }
                HealthStatus health = checkUserBackendHealth(config);
                if (!health.healthy() && isAlive(pid)) {
                    log.warn("Stopping SZU board import because user backend health check failed: {}", health.message());
                    terminate(pid);
                    deletePidFile(config);
                    markRunningJobsInterrupted("Stopped by admin watchdog: " + health.message());
                    auditService.record(actorPhone, "AUTO_STOP_SZU_BOARD_IMPORT", "knowledge_import", pid, health.message(), null);
                    return;
                }
            }
            deletePidFile(config);
        }, "szu-board-import-watchdog-" + pid);
        thread.setDaemon(true);
        thread.start();
    }

    private HealthStatus checkUserBackendHealth(AdminProperties.KnowledgeImport config) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(config.resolvedUserHealthUrl()))
                    .timeout(HEALTH_TIMEOUT)
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            boolean ok = response.statusCode() >= 200 && response.statusCode() < 300
                    && response.body() != null
                    && response.body().contains("UP");
            return new HealthStatus(ok, "HTTP " + response.statusCode());
        } catch (IOException ex) {
            return new HealthStatus(false, ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new HealthStatus(false, "health check interrupted");
        } catch (RuntimeException ex) {
            return new HealthStatus(false, ex.getMessage());
        }
    }

    private ImportCounts loadCounts() {
        long docs = safeCount("select count(*) from public.knowledge_document where source_path like 'szu-board/%'");
        long chunks = safeCount("""
                select count(*)
                from public.knowledge_chunk c
                join public.knowledge_document d on d.id = c.document_id
                where d.source_path like 'szu-board/%'
                """);
        long indexed = safeCount("""
                select count(*)
                from public.knowledge_chunk c
                join public.knowledge_document d on d.id = c.document_id
                where d.source_path like 'szu-board/%'
                  and c.embedding_indexed = true
                """);
        long unindexed = safeCount("""
                select count(*)
                from public.knowledge_chunk c
                join public.knowledge_document d on d.id = c.document_id
                where d.source_path like 'szu-board/%'
                  and c.embedding_indexed = false
                """);
        return new ImportCounts(docs, chunks, indexed, unindexed);
    }

    private Optional<ImportJob> loadLatestJob() {
        try {
            List<ImportJob> jobs = jdbcTemplate.query("""
                    select id, job_type, status, total_count, success_count, failed_count,
                           started_at, finished_at, error_message
                    from public.knowledge_ingestion_job
                    where job_type in ('SZU_BOARD_EXCEL', 'EMBEDDING_BACKFILL')
                    order by started_at desc nulls last, id desc
                    limit 1
                    """, (rs, rowNum) -> new ImportJob(
                    rs.getLong("id"),
                    rs.getString("job_type"),
                    rs.getString("status"),
                    rs.getInt("total_count"),
                    rs.getInt("success_count"),
                    rs.getInt("failed_count"),
                    rs.getObject("started_at", LocalDateTime.class),
                    rs.getObject("finished_at", LocalDateTime.class),
                    rs.getString("error_message")
            ));
            return jobs.stream().findFirst();
        } catch (RuntimeException ex) {
            return Optional.empty();
        }
    }

    private long safeCount(String sql) {
        try {
            Long value = jdbcTemplate.queryForObject(sql, Long.class);
            return value == null ? 0L : value;
        } catch (RuntimeException ex) {
            return 0L;
        }
    }

    private void markRunningJobsInterrupted(String reason) {
        try {
            jdbcTemplate.update("""
                    update public.knowledge_ingestion_job
                    set status = 'FAILED',
                        finished_at = CURRENT_TIMESTAMP,
                        error_message = ?
                    where job_type in ('SZU_BOARD_EXCEL', 'EMBEDDING_BACKFILL')
                      and status = 'RUNNING'
                    """, reason);
        } catch (RuntimeException ex) {
            log.warn("Failed to mark stale import jobs interrupted: {}", ex.getMessage());
        }
    }

    private List<String> tail(String logPath, int maxLines) {
        Path path = Path.of(logPath);
        if (!Files.isRegularFile(path)) {
            return List.of("日志文件尚不存在：" + logPath);
        }
        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            int from = Math.max(0, lines.size() - maxLines);
            return lines.subList(from, lines.size());
        } catch (IOException ex) {
            return List.of("读取日志失败：" + ex.getMessage());
        }
    }

    private Optional<Long> readPid(AdminProperties.KnowledgeImport config) {
        Path pidPath = Path.of(config.resolvedPidPath());
        if (!Files.isRegularFile(pidPath)) {
            return Optional.empty();
        }
        try {
            String text = Files.readString(pidPath, StandardCharsets.UTF_8).trim();
            if (text.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(Long.parseLong(text));
        } catch (IOException | NumberFormatException ex) {
            return Optional.empty();
        }
    }

    private boolean isAlive(long pid) {
        return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    private void terminate(long pid) {
        ProcessHandle.of(pid).ifPresent(handle -> {
            handle.destroy();
            try {
                handle.onExit().get(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception ignored) {
                if (handle.isAlive()) {
                    handle.destroyForcibly();
                }
            }
        });
    }

    private void deletePidFile(AdminProperties.KnowledgeImport config) {
        try {
            Files.deleteIfExists(Path.of(config.resolvedPidPath()));
        } catch (IOException ex) {
            log.warn("Failed to delete import pid file: {}", ex.getMessage());
        }
    }

    private Path requireRegularFile(String value, String message) {
        Path path = Path.of(value);
        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException(message + "：" + value);
        }
        return path;
    }

    private AdminProperties.KnowledgeImport config() {
        return properties.knowledgeImport() == null
                ? new AdminProperties.KnowledgeImport(null, null, null, null, null, null, null,
                0, 0, 0, 0, 0, 0, 0, 0)
                : properties.knowledgeImport();
    }

    private record HealthStatus(boolean healthy, String message) {
    }

    public record ImportCounts(
            long szuBoardDocuments,
            long szuBoardChunks,
            long szuBoardEmbeddingIndexedChunks,
            long szuBoardUnindexedChunks
    ) {
    }

    public record ImportJob(
            long id,
            String jobType,
            String status,
            int totalCount,
            int successCount,
            int failedCount,
            LocalDateTime startedAt,
            LocalDateTime finishedAt,
            String errorMessage
    ) {
    }

    public record ImportStatus(
            boolean running,
            Long pid,
            boolean userBackendHealthy,
            String userBackendHealthMessage,
            ImportCounts counts,
            ImportJob latestJob,
            List<String> logTail,
            String apiJarPath,
            String excelPath,
            String logPath,
            String pidPath,
            String userHealthUrl,
            int importPort,
            long docDelayMs,
            int embeddingBatchSize,
            long embeddingBatchDelayMs,
            int embeddingMaxChunksPerRun
    ) {
    }
}
