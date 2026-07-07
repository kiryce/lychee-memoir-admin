package cn.lycheememoir.admin.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "admin")
public record AdminProperties(
        Auth auth,
        Sms sms,
        Storage storage,
        HtmlCover htmlCover,
        AiTool aiTool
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

    public record AiTool(
            String renderUrlTemplate
    ) {
        public String resolvedRenderUrlTemplate() {
            String value = renderUrlTemplate == null || renderUrlTemplate.isBlank()
                    ? "https://{toolId}.apps.aha-idea.com/"
                    : renderUrlTemplate.trim();
            return value.contains("{toolId}") ? value : "https://{toolId}.apps.aha-idea.com/";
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
