package cn.lycheememoir.admin.service;

import cn.lycheememoir.admin.config.AdminProperties;
import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.SetBucketCORSRequest;
import jakarta.annotation.PreDestroy;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AdminOssStorageService {

    private static final Logger log = LoggerFactory.getLogger(AdminOssStorageService.class);
    private static final long MAX_ASSET_BYTES = 25L * 1024 * 1024;
    private static final long MAX_ACTIVITY_IMAGE_BYTES = 10L * 1024 * 1024;
    private static final Set<String> ACTIVITY_IMAGE_EXTENSIONS = Set.of(".png", ".jpg", ".jpeg", ".gif", ".webp");
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            ".png", ".jpg", ".jpeg", ".gif", ".webp", ".avif", ".ico", ".bmp", ".svg",
            ".css", ".js", ".mjs", ".map",
            ".woff", ".woff2", ".ttf", ".otf", ".eot",
            ".mp3", ".wav", ".ogg", ".m4a",
            ".mp4", ".webm", ".mov",
            ".json"
    );
    private static final Map<String, String> CONTENT_TYPES = Map.ofEntries(
            Map.entry(".png", "image/png"),
            Map.entry(".jpg", "image/jpeg"),
            Map.entry(".jpeg", "image/jpeg"),
            Map.entry(".gif", "image/gif"),
            Map.entry(".webp", "image/webp"),
            Map.entry(".avif", "image/avif"),
            Map.entry(".ico", "image/x-icon"),
            Map.entry(".bmp", "image/bmp"),
            Map.entry(".svg", "image/svg+xml"),
            Map.entry(".css", "text/css; charset=utf-8"),
            Map.entry(".js", "text/javascript; charset=utf-8"),
            Map.entry(".mjs", "text/javascript; charset=utf-8"),
            Map.entry(".map", "application/json"),
            Map.entry(".woff", "font/woff"),
            Map.entry(".woff2", "font/woff2"),
            Map.entry(".ttf", "font/ttf"),
            Map.entry(".otf", "font/otf"),
            Map.entry(".eot", "application/vnd.ms-fontobject"),
            Map.entry(".mp3", "audio/mpeg"),
            Map.entry(".wav", "audio/wav"),
            Map.entry(".ogg", "audio/ogg"),
            Map.entry(".m4a", "audio/mp4"),
            Map.entry(".mp4", "video/mp4"),
            Map.entry(".webm", "video/webm"),
            Map.entry(".mov", "video/quicktime"),
            Map.entry(".json", "application/json")
    );

    private final AdminProperties properties;
    private OSS ossClient;

    public AdminOssStorageService(AdminProperties properties) {
        this.properties = properties;
    }

    public StoredAsset uploadWebProjectAsset(byte[] bytes, String originalPath, long authorId) {
        String extension = extension(originalPath);
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持上传的网页资源类型：" + originalPath);
        }
        if (bytes.length == 0) {
            throw new IllegalArgumentException("网页资源文件为空：" + originalPath);
        }
        if (bytes.length > MAX_ASSET_BYTES) {
            throw new IllegalArgumentException("网页资源文件超过 25MB：" + originalPath);
        }
        LocalDate now = LocalDate.now();
        String key = "web-projects/%d/%02d/%02d/%d-%s%s".formatted(
                now.getYear(), now.getMonthValue(), now.getDayOfMonth(), authorId, UUID.randomUUID(), extension);
        ObjectMetadata metadata = new ObjectMetadata();
        applyRenderableMetadata(metadata, CONTENT_TYPES.getOrDefault(extension, "application/octet-stream"), bytes.length);
        try {
            client().putObject(storage().ossBucketName(), key, new ByteArrayInputStream(bytes), metadata);
        } catch (OSSException | ClientException ex) {
            log.error("Admin OSS upload failed. key={}, message={}", key, ex.getMessage(), ex);
            throw new IllegalStateException("网页资源上传 OSS 失败，请检查 OSS 配置和权限");
        }
        return new StoredAsset(key, buildPublicUrl(key));
    }

    public StoredAsset uploadHtmlCover(byte[] bytes, long postId) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("HTML 封面截图为空");
        }
        LocalDate now = LocalDate.now();
        String key = "html-covers/%d/%02d/%02d/%d-%s.jpg".formatted(
                now.getYear(), now.getMonthValue(), now.getDayOfMonth(), postId, UUID.randomUUID());
        ObjectMetadata metadata = new ObjectMetadata();
        applyRenderableMetadata(metadata, "image/jpeg", bytes.length);
        try {
            client().putObject(storage().ossBucketName(), key, new ByteArrayInputStream(bytes), metadata);
        } catch (OSSException | ClientException ex) {
            log.error("Admin HTML cover upload failed. key={}, message={}", key, ex.getMessage(), ex);
            throw new IllegalStateException("HTML 封面截图上传 OSS 失败，请检查 OSS 配置和权限");
        }
        return new StoredAsset(key, buildPublicUrl(key));
    }

    public StoredAsset uploadActivityImage(byte[] bytes, String originalFilename) {
        String extension = extension(originalFilename);
        if (!ACTIVITY_IMAGE_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("只支持上传 PNG、JPG、GIF、WebP 活动图片");
        }
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("活动图片文件为空");
        }
        if (bytes.length > MAX_ACTIVITY_IMAGE_BYTES) {
            throw new IllegalArgumentException("活动图片不能超过 10MB");
        }
        LocalDate now = LocalDate.now();
        String key = "admin/activity/%d/%02d/%02d/%s%s".formatted(
                now.getYear(), now.getMonthValue(), now.getDayOfMonth(), UUID.randomUUID(), extension);
        ObjectMetadata metadata = new ObjectMetadata();
        applyRenderableMetadata(metadata, CONTENT_TYPES.getOrDefault(extension, "application/octet-stream"), bytes.length);
        try {
            client().putObject(storage().ossBucketName(), key, new ByteArrayInputStream(bytes), metadata);
        } catch (OSSException | ClientException ex) {
            log.error("Admin activity image upload failed. key={}, message={}", key, ex.getMessage(), ex);
            throw new IllegalStateException("活动图片上传 OSS 失败，请检查 OSS 配置和权限");
        }
        return new StoredAsset(key, buildPublicUrl(key));
    }

    public void deleteByUrl(String url) {
        String key = extractKey(url);
        if (key == null || key.isBlank()) {
            return;
        }
        try {
            client().deleteObject(storage().ossBucketName(), key);
        } catch (Exception ex) {
            log.warn("delete oss object failed, key={}", key, ex);
        }
    }

    public boolean isManagedUrl(String url) {
        return extractKey(url) != null;
    }

    public boolean isSupportedAssetPath(String path) {
        return ALLOWED_EXTENSIONS.contains(extension(path));
    }

    @PreDestroy
    public void destroy() {
        if (ossClient != null) {
            ossClient.shutdown();
        }
    }

    private synchronized OSS client() {
        if (ossClient != null) {
            return ossClient;
        }
        AdminProperties.Storage storage = storage();
        if (isBlank(storage.ossEndpoint())
                || isBlank(storage.ossAccessKeyId())
                || isBlank(storage.ossAccessKeySecret())
                || isBlank(storage.ossBucketName())) {
            throw new IllegalStateException("OSS 配置不完整，无法上传网页资源");
        }
        ossClient = new OSSClientBuilder().build(
                storage.ossEndpoint(),
                storage.ossAccessKeyId(),
                storage.ossAccessKeySecret()
        );
        configureBucketCorsIfEnabled(storage);
        return ossClient;
    }

    private void applyRenderableMetadata(ObjectMetadata metadata, String contentType, long contentLength) {
        metadata.setContentType(contentType);
        metadata.setContentLength(contentLength);
        metadata.setContentDisposition("inline");
        metadata.setCacheControl("public, max-age=31536000, immutable");
    }

    private void configureBucketCorsIfEnabled(AdminProperties.Storage storage) {
        if (!storage.ossCorsAutoConfigure()) {
            return;
        }
        List<String> origins = storage.resolvedOssCorsAllowedOrigins();
        if (origins.isEmpty()) {
            return;
        }
        SetBucketCORSRequest.CORSRule rule = new SetBucketCORSRequest.CORSRule();
        rule.setAllowedOrigins(origins);
        rule.setAllowedMethods(List.of("GET", "HEAD"));
        rule.setAllowedHeaders(List.of("*"));
        rule.setExposeHeaders(List.of("ETag", "Content-Length", "Content-Type"));
        rule.setMaxAgeSeconds(3600);
        try {
            List<SetBucketCORSRequest.CORSRule> existingRules = existingCorsRules(storage);
            if (existingRules.stream().anyMatch(existing -> corsRuleCovers(existing, origins))) {
                log.info("Admin OSS bucket CORS already covers render assets. bucket={}", storage.ossBucketName());
                return;
            }
            if (existingRules.size() >= 10) {
                log.warn("Admin OSS bucket CORS rule limit reached, skip auto configure. bucket={}", storage.ossBucketName());
                return;
            }
            SetBucketCORSRequest request = new SetBucketCORSRequest(storage.ossBucketName());
            existingRules.forEach(request::addCorsRule);
            request.addCorsRule(rule);
            ossClient.setBucketCORS(request);
            log.info("Admin OSS bucket CORS configured. bucket={}, origins={}", storage.ossBucketName(), origins);
        } catch (OSSException | ClientException | IllegalArgumentException ex) {
            log.warn("Admin configure OSS bucket CORS failed. bucket={}, origins={}", storage.ossBucketName(), origins, ex);
        }
    }

    private List<SetBucketCORSRequest.CORSRule> existingCorsRules(AdminProperties.Storage storage) {
        try {
            return ossClient.getBucketCORSRules(storage.ossBucketName());
        } catch (OSSException ex) {
            if ("NoSuchCORSConfiguration".equalsIgnoreCase(ex.getErrorCode())) {
                return List.of();
            }
            throw ex;
        }
    }

    private boolean corsRuleCovers(SetBucketCORSRequest.CORSRule rule, List<String> requiredOrigins) {
        boolean originCovered = rule.getAllowedOrigins().contains("*")
                || rule.getAllowedOrigins().containsAll(requiredOrigins);
        boolean methodCovered = rule.getAllowedMethods().contains("GET") && rule.getAllowedMethods().contains("HEAD");
        return originCovered && methodCovered;
    }

    private AdminProperties.Storage storage() {
        AdminProperties.Storage storage = properties.storage();
        if (storage == null) {
            throw new IllegalStateException("OSS 配置不完整，无法上传网页资源");
        }
        return storage;
    }

    private String buildPublicUrl(String key) {
        AdminProperties.Storage storage = storage();
        if (!isBlank(storage.ossPublicBaseUrl())) {
            return stripTrailingSlash(storage.ossPublicBaseUrl()) + "/" + key;
        }
        String endpoint = storage.ossEndpoint().toLowerCase(Locale.ROOT)
                .replace("https://", "")
                .replace("http://", "");
        return URI.create("https://" + storage.ossBucketName() + "." + endpoint + "/" + key).toString();
    }

    private String extractKey(String url) {
        if (isBlank(url)) {
            return null;
        }
        AdminProperties.Storage storage = storage();
        List<String> publicBases = storage.resolvedOssPublicBaseUrls();
        if (!publicBases.isEmpty()) {
            for (String base : publicBases) {
                String prefix = base + "/";
                if (url.startsWith(prefix)) {
                    return url.substring(prefix.length());
                }
            }
            return null;
        }
        try {
            URI uri = URI.create(url);
            String endpoint = storage.ossEndpoint().toLowerCase(Locale.ROOT)
                    .replace("https://", "")
                    .replace("http://", "");
            String expectedHost = storage.ossBucketName() + "." + endpoint;
            if (uri.getHost() != null && uri.getHost().equalsIgnoreCase(expectedHost)) {
                String path = uri.getPath();
                return path == null || path.isBlank() ? null : path.substring(1);
            }
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        return null;
    }

    private String extension(String path) {
        if (path == null) {
            return "";
        }
        String value = path.toLowerCase(Locale.ROOT);
        int query = value.indexOf('?');
        if (query >= 0) {
            value = value.substring(0, query);
        }
        int hash = value.indexOf('#');
        if (hash >= 0) {
            value = value.substring(0, hash);
        }
        int dot = value.lastIndexOf('.');
        return dot < 0 ? "" : value.substring(dot);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    public record StoredAsset(String key, String url) {
    }
}
