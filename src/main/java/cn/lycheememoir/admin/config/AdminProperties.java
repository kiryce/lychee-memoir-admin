package cn.lycheememoir.admin.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "admin")
public record AdminProperties(
        Auth auth,
        Sms sms,
        Storage storage,
        HtmlProject htmlProject,
        KnowledgeImport knowledgeImport,
        HtmlCover htmlCover
) {
    public record Auth(
            String username,
            List<String> allowedPhones,
            int codeLength,
            Duration codeTtl,
            Duration cooldown,
            int maxVerifyAttempts,
            int maxPhonePerDay,
            Duration lockDuration,
            String fixedCode
    ) {
        public boolean isAllowed(String phone) {
            return phone != null
                    && allowedPhones != null
                    && allowedPhones.stream().map(String::trim).anyMatch(phone::equals);
        }

        public String loginUsername() {
            return username == null ? "" : username.trim();
        }

        public String primaryPhone() {
            if (allowedPhones == null || allowedPhones.isEmpty()) {
                return "";
            }
            return allowedPhones.get(0).trim();
        }
    }

    public record Sms(
            boolean enabled,
            String signName,
            String templateCode,
            String aliyunAccessKeyId,
            String aliyunAccessKeySecret,
            String aliyunEndpoint
    ) {
        public String resolvedEndpoint() {
            return aliyunEndpoint == null || aliyunEndpoint.isBlank()
                    ? "dysmsapi.aliyuncs.com"
                    : aliyunEndpoint.trim();
        }
    }

    public record Storage(
            String ossEndpoint,
            String ossAccessKeyId,
            String ossAccessKeySecret,
            String ossBucketName,
            String ossPublicBaseUrl,
            List<String> ossManagedPublicBaseUrls,
            boolean ossCorsAutoConfigure,
            List<String> ossCorsAllowedOrigins
    ) {
        public List<String> resolvedOssPublicBaseUrls() {
            java.util.stream.Stream<String> configured = ossManagedPublicBaseUrls == null
                    ? java.util.stream.Stream.empty()
                    : ossManagedPublicBaseUrls.stream();
            return java.util.stream.Stream.concat(java.util.stream.Stream.of(ossPublicBaseUrl), configured)
                    .filter(value -> value != null && !value.isBlank())
                    .map(String::trim)
                    .map(AdminProperties::stripTrailingSlash)
                    .distinct()
                    .toList();
        }

        public List<String> resolvedOssCorsAllowedOrigins() {
            if (ossCorsAllowedOrigins == null || ossCorsAllowedOrigins.isEmpty()) {
                return List.of(
                        "null",
                        "https://lychee-memoir.cn",
                        "https://www.lychee-memoir.cn",
                        "http://localhost:5173",
                        "http://localhost:3000",
                        "http://127.0.0.1:5173",
                        "http://127.0.0.1:3000"
                );
            }
            return ossCorsAllowedOrigins.stream()
                    .filter(value -> value != null && !value.isBlank())
                    .map(String::trim)
                    .distinct()
                    .toList();
        }
    }

    public record HtmlProject(
            String uploadAuthorPhone
    ) {
    }

    public record HtmlCover(
            boolean enabled,
            String baseUrl,
            String captureCommand,
            int captureTimeoutSeconds,
            int viewportWidth,
            int viewportHeight,
            int waitAfterLoadMillis
    ) {
        public String resolvedBaseUrl() {
            String value = blankToDefault(baseUrl, "http://127.0.0.1:8080").trim();
            return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
        }

        public String resolvedCaptureCommand() {
            return blankToDefault(captureCommand, "node /opt/lychee/tools/html-cover-capture.mjs");
        }

        public int resolvedTimeoutSeconds() {
            return captureTimeoutSeconds <= 0 ? 30 : captureTimeoutSeconds;
        }

        public int resolvedViewportWidth() {
            return viewportWidth <= 0 ? 1200 : viewportWidth;
        }

        public int resolvedViewportHeight() {
            return viewportHeight <= 0 ? 900 : viewportHeight;
        }

        public int resolvedWaitAfterLoadMillis() {
            return waitAfterLoadMillis < 0 ? 1500 : waitAfterLoadMillis;
        }

        private static String blankToDefault(String value, String defaultValue) {
            return value == null || value.isBlank() ? defaultValue : value.trim();
        }
    }

    public record KnowledgeImport(
            String apiJarPath,
            String runtimeEnvPath,
            String excelPath,
            String logPath,
            String pidPath,
            String javaBin,
            String userHealthUrl,
            int importPort,
            int nice,
            int activeProcessorCount,
            int hikariMaxPoolSize,
            long docDelayMs,
            int embeddingBatchSize,
            long embeddingBatchDelayMs,
            int embeddingMaxChunksPerRun
    ) {
        public String resolvedApiJarPath() {
            return blankToDefault(apiJarPath, "/opt/lychee-memoir-api-0.0.1-SNAPSHOT.jar");
        }

        public String resolvedRuntimeEnvPath() {
            return blankToDefault(runtimeEnvPath, "/opt/lychee/runtime.env");
        }

        public String resolvedExcelPath() {
            return blankToDefault(excelPath, "/opt/lychee/imports/szu_board_20250101_20260522.xlsx");
        }

        public String resolvedLogPath() {
            return blankToDefault(logPath, "/opt/lychee/szu-board-import.log");
        }

        public String resolvedPidPath() {
            return blankToDefault(pidPath, "/opt/lychee/szu-board-import.pid");
        }

        public String resolvedJavaBin() {
            return blankToDefault(javaBin, "java");
        }

        public String resolvedUserHealthUrl() {
            return blankToDefault(userHealthUrl, "http://127.0.0.1:8080/actuator/health");
        }

        public int resolvedImportPort() {
            return importPort <= 0 ? 18080 : importPort;
        }

        public int resolvedNice() {
            return nice <= 0 ? 15 : nice;
        }

        public int resolvedActiveProcessorCount() {
            return activeProcessorCount <= 0 ? 1 : activeProcessorCount;
        }

        public int resolvedHikariMaxPoolSize() {
            return hikariMaxPoolSize <= 0 ? 2 : hikariMaxPoolSize;
        }

        public long resolvedDocDelayMs() {
            return Math.max(0, docDelayMs);
        }

        public int resolvedEmbeddingBatchSize() {
            return embeddingBatchSize <= 0 ? 5 : Math.min(10, embeddingBatchSize);
        }

        public long resolvedEmbeddingBatchDelayMs() {
            return embeddingBatchDelayMs <= 0 ? 2000 : embeddingBatchDelayMs;
        }

        public int resolvedEmbeddingMaxChunksPerRun() {
            return Math.max(0, embeddingMaxChunksPerRun);
        }

        private static String blankToDefault(String value, String defaultValue) {
            return value == null || value.isBlank() ? defaultValue : value.trim();
        }
    }

    private static String stripTrailingSlash(String value) {
        String result = value;
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }
}
