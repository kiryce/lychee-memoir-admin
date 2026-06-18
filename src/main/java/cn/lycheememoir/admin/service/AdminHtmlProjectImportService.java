package cn.lycheememoir.admin.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.jsoup.Jsoup;
import org.jsoup.nodes.DataNode;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Tag;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AdminHtmlProjectImportService {

    private static final int MAX_FILES = 300;
    private static final long MAX_TOTAL_BYTES = 100L * 1024 * 1024;
    private static final long MAX_TEXT_BYTES = 25L * 1024 * 1024;
    private static final long MAX_REMOTE_ASSET_BYTES = 25L * 1024 * 1024;
    private static final long MAX_DATA_ASSET_BYTES = 10L * 1024 * 1024;
    private static final long MAX_DATA_ASSETS_TOTAL_BYTES = 50L * 1024 * 1024;
    private static final Set<String> TEXT_EXTENSIONS = Set.of(".html", ".htm", ".css", ".js", ".mjs");
    private static final Pattern ATTR_URL_PATTERN = Pattern.compile("(?is)\\b(?:src|href|poster|action)\\s*=\\s*([\"'])(.*?)\\1");
    private static final Pattern CSS_URL_PATTERN = Pattern.compile("(?is)url\\((['\"]?)(.*?)\\1\\)");
    private static final Pattern LOCAL_RESOURCE_STRING_PATTERN = Pattern.compile(
            "([\"'`])((?:\\.{1,2}/)?[A-Za-z0-9_./%()@\\- ]+\\.(?:png|jpe?g|gif|webp|avif|bmp|svg|ico|woff2?|ttf|otf|eot|mp3|wav|ogg|m4a|mp4|webm|mov))([?#][^\"'`]*)?\\1",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern DATA_URI_PATTERN = Pattern.compile("^data:([^;,]+);base64,(.*)$", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern SAFE_DATA_URI_TOKEN_PATTERN = Pattern.compile(
            "(?i)data:((?:image/(?:png|apng|jpe?g|gif|webp|avif|bmp|svg\\+xml|x-icon|vnd\\.microsoft\\.icon))|(?:font/(?:woff2?|ttf|otf))|(?:application/(?:octet-stream|font-woff|x-font-woff2?|x-font-ttf|x-font-otf|vnd\\.ms-fontobject)));base64,([A-Za-z0-9+/=\\r\\n]+)"
    );
    private static final Pattern RAW_BASE64_IMAGE_LITERAL_PATTERN = Pattern.compile(
            "([\"'`])([A-Za-z0-9+/]{4096,}={0,2})\\1"
    );
    private static final Pattern ROOT_FONT_FAMILY_PATTERN = Pattern.compile("(?is):root\\s*\\{[^}]*?font-family\\s*:\\s*([^;{}]+)");
    private static final String ASSET_PLACEHOLDER_PREFIX = "__LYCHEE_WEB_ASSET_";

    private final AdminOssStorageService storageService;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    public AdminHtmlProjectImportService(AdminOssStorageService storageService) {
        this.storageService = storageService;
    }

    public ImportedHtmlProject importProject(long authorId, List<MultipartFile> folderFiles, MultipartFile zipFile) {
        return importProject(authorId, folderFiles, zipFile, null);
    }

    public ImportedHtmlProject importProject(long authorId, List<MultipartFile> folderFiles, MultipartFile zipFile, List<String> filePaths) {
        Map<String, ProjectFile> rawFiles = readInputFiles(folderFiles, zipFile, filePaths);
        ProjectRoot root = normalizeProjectRoot(rawFiles);
        Map<String, ProjectFile> files = root.files();
        ProjectFile index = files.get("index.html");
        if (index == null) {
            throw new IllegalArgumentException("上传目录中必须包含 index.html");
        }
        List<String> warnings = new ArrayList<>();
        Map<String, String> uploadedAssetUrls = uploadAssets(files, authorId);
        Map<String, String> rewrittenTexts = rewriteTextFiles(files, uploadedAssetUrls, warnings);
        String body = normalizeMalformedHttpsReferences(composeHtmlBody(rewrittenTexts, warnings));
        MirrorResult mirrorResult = mirrorExternalResources(body, authorId, warnings);
        body = mirrorResult.html();
        validateDangerousProtocols(body, false);
        String plainBody = resolvePlainBody(body, rewrittenTexts.get("index.html"));
        List<String> riskFlags = new ArrayList<>(mirrorResult.riskFlags());
        if (plainBody.startsWith("动态网页项目")) {
            warnings.add("静态正文为空，内容由脚本/Canvas/WebGL 动态渲染，请重点检查预览效果。");
            if (!riskFlags.contains("DYNAMIC_SCRIPT_RENDERED_CONTENT")) {
                riskFlags.add("DYNAMIC_SCRIPT_RENDERED_CONTENT");
            }
        }
        return new ImportedHtmlProject(
                body,
                plainBody,
                imageUrls(uploadedAssetUrls),
                files.size(),
                uploadedAssetUrls.size(),
                warnings,
                mirrorResult.reviewRequired(),
                List.copyOf(riskFlags),
                mirrorResult.assets()
        );
    }

    private Map<String, ProjectFile> readInputFiles(List<MultipartFile> folderFiles, MultipartFile zipFile, List<String> filePaths) {
        try {
            if (zipFile != null && !zipFile.isEmpty()) {
                return readZip(zipFile);
            }
            Map<String, ProjectFile> files = new LinkedHashMap<>();
            if (folderFiles != null) {
                for (int i = 0; i < folderFiles.size(); i++) {
                    MultipartFile file = folderFiles.get(i);
                    if (file == null || file.isEmpty()) {
                        continue;
                    }
                    String path = normalizePath(firstNonBlank(filePathAt(filePaths, i), file.getOriginalFilename()));
                    if (path.isBlank() || path.endsWith("/") || isSystemJunkPath(path)) {
                        continue;
                    }
                    files.put(path, new ProjectFile(path, file.getBytes()));
                }
            }
            validateFileLimits(files);
            if (files.isEmpty()) {
                throw new IllegalArgumentException("请选择包含 index.html 的文件夹或 zip 包");
            }
            return files;
        } catch (IOException ex) {
            throw new IllegalArgumentException("读取上传文件失败");
        }
    }

    private String filePathAt(List<String> filePaths, int index) {
        if (filePaths == null || index < 0 || index >= filePaths.size()) {
            return "";
        }
        return filePaths.get(index);
    }

    private Map<String, ProjectFile> readZip(MultipartFile zipFile) throws IOException {
        Map<String, ProjectFile> files = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(zipFile.getInputStream(), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String path = normalizePath(entry.getName());
                if (path.isBlank() || path.contains("../")) {
                    throw new IllegalArgumentException("zip 中存在不安全路径：" + entry.getName());
                }
                if (isSystemJunkPath(path)) {
                    continue;
                }
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                zip.transferTo(buffer);
                files.put(path, new ProjectFile(path, buffer.toByteArray()));
            }
        }
        validateFileLimits(files);
        return files;
    }

    private ProjectRoot normalizeProjectRoot(Map<String, ProjectFile> rawFiles) {
        String indexPath = rawFiles.keySet().stream()
                .filter(path -> path.equals("index.html") || path.endsWith("/index.html"))
                .min(Comparator.comparingInt(path -> path.split("/").length))
                .orElseThrow(() -> new IllegalArgumentException("上传目录中必须包含 index.html"));
        String rootPrefix = parentPath(indexPath);
        if (!rootPrefix.isBlank()) {
            rootPrefix = rootPrefix + "/";
        }
        Map<String, ProjectFile> normalized = new LinkedHashMap<>();
        for (ProjectFile file : rawFiles.values()) {
            if (!rootPrefix.isBlank() && !file.path().startsWith(rootPrefix)) {
                continue;
            }
            String projectPath = rootPrefix.isBlank() ? file.path() : file.path().substring(rootPrefix.length());
            if (!projectPath.isBlank()) {
                normalized.put(projectPath, new ProjectFile(projectPath, file.bytes()));
            }
        }
        return new ProjectRoot(normalized);
    }

    private void validateFileLimits(Map<String, ProjectFile> files) {
        if (files.size() > MAX_FILES) {
            throw new IllegalArgumentException("文件数量超过限制：" + MAX_FILES);
        }
        long total = 0;
        for (ProjectFile file : files.values()) {
            total += file.bytes().length;
            if (isTextPath(file.path()) && file.bytes().length > MAX_TEXT_BYTES) {
                throw new IllegalArgumentException("文本文件超过 25MB：" + file.path());
            }
        }
        if (total > MAX_TOTAL_BYTES) {
            throw new IllegalArgumentException("上传项目总大小超过 100MB");
        }
    }

    private Map<String, String> uploadAssets(Map<String, ProjectFile> files, long authorId) {
        Map<String, String> uploaded = new LinkedHashMap<>();
        for (ProjectFile file : files.values()) {
            if (isTextPath(file.path())) {
                continue;
            }
            if (!storageService.isSupportedAssetPath(file.path())) {
                continue;
            }
            AdminOssStorageService.StoredAsset asset = storageService.uploadWebProjectAsset(file.bytes(), file.path(), authorId);
            uploaded.put(file.path(), asset.url());
        }
        return uploaded;
    }

    private Map<String, String> rewriteTextFiles(Map<String, ProjectFile> files, Map<String, String> uploadedAssetUrls, List<String> warnings) {
        Map<String, String> rewritten = new HashMap<>();
        for (ProjectFile file : files.values()) {
            if (!isTextPath(file.path())) {
                continue;
            }
            String text = new String(file.bytes(), StandardCharsets.UTF_8);
            validateDangerousProtocols(text, true);
            text = replaceLocalAssetReferences(text, file.path(), uploadedAssetUrls);
            text = preserveRootFontFamily(text);
            rewritten.put(file.path(), text);
        }
        rejectMissingLocalAssets(rewritten, uploadedAssetUrls.keySet(), files.keySet());
        return rewritten;
    }

    private String preserveRootFontFamily(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        Matcher matcher = ROOT_FONT_FAMILY_PATTERN.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        String fontFamily = matcher.group(1).trim();
        if (fontFamily.isBlank() || hasDangerousCssValue(fontFamily)) {
            return text;
        }
        return text + "\nhtml, body { font-family: " + fontFamily + "; }\n";
    }

    private boolean hasDangerousCssValue(String value) {
        String normalized = value == null ? "" : value.toLowerCase(Locale.ROOT);
        return normalized.contains("url(")
                || normalized.contains("@import")
                || normalized.contains("expression(")
                || normalized.contains("javascript:")
                || normalized.contains("</style");
    }

    private String composeHtmlBody(Map<String, String> rewrittenTexts, List<String> warnings) {
        String indexHtml = rewrittenTexts.get("index.html");
        if (indexHtml == null || indexHtml.isBlank()) {
            throw new IllegalArgumentException("index.html 为空");
        }
        Document document = Jsoup.parse(indexHtml);
        document.outputSettings().prettyPrint(false);
        String indexPath = "index.html";
        for (Element link : new ArrayList<>(document.select("link[href]"))) {
            String rel = link.attr("rel");
            if (rel == null || !rel.toLowerCase(Locale.ROOT).contains("stylesheet")) {
                continue;
            }
            String href = normalizeProtocolRelativeUrl(link.attr("href"));
            link.attr("href", href);
            if (isRemoteHttp(href)) {
                continue;
            }
            String cssPath = resolveLocalReference(indexPath, href);
            String css = rewrittenTexts.get(cssPath);
            if (css == null) {
                warnings.add("未找到本地样式文件：" + href);
                continue;
            }
            Element style = new Element(Tag.valueOf("style"), "");
            style.attr("data-source-path", cssPath);
            style.appendChild(new DataNode(css));
            link.after(style);
            link.remove();
        }
        for (Element script : new ArrayList<>(document.select("script[src]"))) {
            String src = normalizeProtocolRelativeUrl(script.attr("src"));
            script.attr("src", src);
            if (isRemoteHttp(src)) {
                continue;
            }
            String jsPath = resolveLocalReference(indexPath, src);
            String js = rewrittenTexts.get(jsPath);
            if (js == null) {
                warnings.add("未找到本地脚本文件：" + src);
                continue;
            }
            Element inlineScript = new Element(Tag.valueOf("script"), "");
            if (script.hasAttr("type")) {
                inlineScript.attr("type", script.attr("type"));
            }
            inlineScript.attr("data-source-path", jsPath);
            inlineScript.appendChild(new DataNode(js));
            script.after(inlineScript);
            script.remove();
        }

        StringBuilder body = new StringBuilder();
        for (Element child : document.head().children()) {
            if (isRenderableHeadChild(child)) {
                body.append(child.outerHtml()).append('\n');
            }
        }
        if (document.body() != null) {
            body.append(document.body().html());
        }
        return body.toString().trim();
    }

    private String resolvePlainBody(String body, String indexHtml) {
        String plainBody = Jsoup.parse(body == null ? "" : body).text();
        if (plainBody != null && !plainBody.isBlank()) {
            return limit(plainBody.trim(), 3000);
        }
        Document index = Jsoup.parse(indexHtml == null ? "" : indexHtml);
        index.outputSettings().prettyPrint(false);
        String fallback = firstNonBlank(
                index.title(),
                firstNonBlank(
                        metaContent(index, "meta[name=description]"),
                        firstNonBlank(
                                metaContent(index, "meta[property=og:title]"),
                                metaContent(index, "meta[property=og:description]")
                        )
                )
        );
        if (!fallback.isBlank()) {
            return limit(fallback, 3000);
        }
        Document preview = Jsoup.parseBodyFragment(body == null ? "" : body);
        preview.outputSettings().prettyPrint(false);
        if (hasDynamicOrRenderableContent(index, preview)) {
            return "动态网页项目，包含脚本/Canvas/WebGL 内容";
        }
        return "HTML 网页作品";
    }

    private String metaContent(Document document, String selector) {
        Element element = document.selectFirst(selector);
        return element == null ? "" : element.attr("content").trim();
    }

    private boolean hasDynamicOrRenderableContent(Document index, Document preview) {
        if (index.selectFirst("script,canvas,svg,img,picture,video,audio,iframe") != null) {
            return true;
        }
        if (preview.selectFirst("script,canvas,svg,img,picture,video,audio,iframe") != null) {
            return true;
        }
        return index.selectFirst("[id],[class]") != null
                && (index.selectFirst("style,link[rel=stylesheet]") != null || preview.selectFirst("style,link[rel=stylesheet]") != null);
    }

    private boolean isRenderableHeadChild(Element child) {
        String tag = child.tagName().toLowerCase(Locale.ROOT);
        if ("style".equals(tag) || "script".equals(tag)) {
            return true;
        }
        if ("link".equals(tag)) {
            String rel = child.attr("rel");
            return rel != null && rel.toLowerCase(Locale.ROOT).contains("stylesheet");
        }
        return false;
    }

    private String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first.trim() : (second == null ? "" : second.trim());
    }

    private String replaceLocalAssetReferences(String text, String textPath, Map<String, String> uploadedAssetUrls) {
        String rewritten = text;
        Map<String, String> placeholders = new LinkedHashMap<>();
        List<AssetReplacement> replacements = new ArrayList<>();
        for (Map.Entry<String, String> entry : uploadedAssetUrls.entrySet()) {
            for (String candidate : referenceCandidates(textPath, entry.getKey()).stream()
                    .sorted(Comparator.comparingInt(String::length).reversed())
                    .toList()) {
                replacements.add(new AssetReplacement(candidate, entry.getValue()));
            }
        }
        replacements.sort(Comparator.comparingInt((AssetReplacement item) -> item.reference().length()).reversed());
        int index = 0;
        for (AssetReplacement replacement : replacements) {
            if (replacement.reference().isBlank() || !rewritten.contains(replacement.reference())) {
                continue;
            }
            String placeholder = ASSET_PLACEHOLDER_PREFIX + index++ + "__";
            placeholders.put(placeholder, replacement.url());
            rewritten = rewritten.replace(replacement.reference(), placeholder);
        }
        for (Map.Entry<String, String> placeholder : placeholders.entrySet()) {
            rewritten = rewritten.replace(placeholder.getKey(), placeholder.getValue());
        }
        return normalizeMalformedHttpsReferences(rewritten);
    }

    private String normalizeMalformedHttpsReferences(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        return text
                .replace(".https://", "https://")
                .replace("/https://", "https://");
    }

    private Set<String> referenceCandidates(String textPath, String assetPath) {
        Set<String> values = new LinkedHashSet<>();
        String relative = relativize(parentPath(textPath), assetPath);
        addRawAndEncoded(values, assetPath);
        addRawAndEncoded(values, "/" + assetPath);
        addRawAndEncoded(values, "./" + assetPath);
        addRawAndEncoded(values, relative);
        if (!relative.startsWith("../")) {
            addRawAndEncoded(values, "./" + relative);
        }
        return values;
    }

    private void addRawAndEncoded(Set<String> values, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        values.add(value);
        values.add(encodePath(value));
    }

    private String encodePath(String value) {
        StringBuilder encoded = new StringBuilder();
        for (String part : value.split("/", -1)) {
            if (!encoded.isEmpty()) {
                encoded.append('/');
            }
            encoded.append(URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return encoded.toString();
    }

    private void rejectMissingLocalAssets(
            Map<String, String> rewrittenTexts,
            Set<String> uploadedAssetPaths,
            Set<String> allProjectPaths
    ) {
        Set<String> missing = new LinkedHashSet<>();
        for (Map.Entry<String, String> entry : rewrittenTexts.entrySet()) {
            collectMissingLocalReferences(entry.getKey(), entry.getValue(), uploadedAssetPaths, allProjectPaths, missing);
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("网页项目缺少资源文件或文件夹路径未保留：" + String.join("，", missing));
        }
    }

    private void collectMissingLocalReferences(
            String textPath,
            String text,
            Set<String> uploadedAssetPaths,
            Set<String> allProjectPaths,
            Set<String> missing
    ) {
        String lowerPath = textPath == null ? "" : textPath.toLowerCase(Locale.ROOT);
        boolean html = lowerPath.endsWith(".html") || lowerPath.endsWith(".htm");
        boolean cssLike = html || lowerPath.endsWith(".css");
        boolean scriptLike = lowerPath.endsWith(".js") || lowerPath.endsWith(".mjs");

        if (html) {
            Matcher attr = ATTR_URL_PATTERN.matcher(text);
            while (attr.find()) {
                collectMissing(textPath, attr.group(2), uploadedAssetPaths, allProjectPaths, missing);
            }
        }
        if (cssLike) {
            Matcher css = CSS_URL_PATTERN.matcher(text);
            while (css.find()) {
                collectMissing(textPath, css.group(2), uploadedAssetPaths, allProjectPaths, missing);
            }
        }
        if (scriptLike) {
            Matcher localString = LOCAL_RESOURCE_STRING_PATTERN.matcher(text);
            while (localString.find()) {
                collectMissing(textPath, localString.group(2), uploadedAssetPaths, allProjectPaths, missing);
            }
        }
    }

    private void collectMissing(
            String textPath,
            String raw,
            Set<String> uploadedAssetPaths,
            Set<String> allProjectPaths,
            Set<String> missing
    ) {
        raw = normalizeProtocolRelativeUrl(raw);
        if (raw == null || raw.isBlank() || isRemoteHttp(raw) || raw.startsWith("#")) {
            return;
        }
        if (hasForbiddenProtocol(raw)) {
            return;
        }
        String resolved = resolveLocalReference(textPath, raw);
        if (resolved.isBlank()) {
            return;
        }
        if (!uploadedAssetPaths.contains(resolved) && !allProjectPaths.contains(resolved)) {
            missing.add(raw);
        }
    }

    private void validateDangerousProtocols(String text, boolean allowDataUri) {
        if (text == null || text.isBlank()) {
            return;
        }
        Matcher attr = ATTR_URL_PATTERN.matcher(text);
        while (attr.find()) {
            rejectForbiddenUrl(attr.group(2), allowDataUri);
        }
        Matcher css = CSS_URL_PATTERN.matcher(text);
        while (css.find()) {
            rejectForbiddenUrl(css.group(2), allowDataUri);
        }
    }

    private void rejectForbiddenUrl(String raw, boolean allowDataUri) {
        if (raw == null) {
            return;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (allowDataUri && value.startsWith("data:")) {
            return;
        }
        if (hasForbiddenProtocol(value)) {
            throw new IllegalArgumentException("不允许的资源地址：" + raw);
        }
    }

    private boolean hasForbiddenProtocol(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        return normalized.startsWith("javascript:")
                || normalized.startsWith("data:")
                || normalized.startsWith("file:");
    }

    private String resolveLocalReference(String basePath, String rawRef) {
        if (rawRef == null || rawRef.isBlank()) {
            return "";
        }
        String ref = stripQueryAndFragment(normalizeProtocolRelativeUrl(rawRef.trim()));
        if (isRemoteHttp(ref) || hasForbiddenProtocol(ref) || ref.startsWith("#")) {
            return "";
        }
        try {
            ref = URLDecoder.decode(ref, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
            // Keep the original value if it is not valid percent-encoding.
        }
        ref = ref.replace('\\', '/');
        if (ref.startsWith("/")) {
            return normalizePath(ref.substring(1));
        }
        String parent = parentPath(basePath);
        return normalizePath(parent.isBlank() ? ref : parent + "/" + ref);
    }

    private String stripQueryAndFragment(String value) {
        int query = value.indexOf('?');
        int hash = value.indexOf('#');
        int end = value.length();
        if (query >= 0) {
            end = Math.min(end, query);
        }
        if (hash >= 0) {
            end = Math.min(end, hash);
        }
        return value.substring(0, end);
    }

    private boolean isRemoteHttp(String value) {
        if (value == null) {
            return false;
        }
        String normalized = normalizeProtocolRelativeUrl(value).trim().toLowerCase(Locale.ROOT);
        return normalized.startsWith("https://") || normalized.startsWith("http://");
    }

    private String normalizeProtocolRelativeUrl(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.startsWith("//")) {
            return "https:" + normalized;
        }
        return normalized;
    }

    private boolean isDataUri(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        return normalized.startsWith("data:");
    }

    private String resourceTypeByDataUri(String value, String fallback) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("data:image/")) {
            return "IMAGE";
        }
        if (normalized.startsWith("data:font/")
                || normalized.startsWith("data:application/font-")
                || normalized.startsWith("data:application/x-font-")) {
            return "FONT";
        }
        return fallback;
    }

    private boolean isTextPath(String path) {
        return TEXT_EXTENSIONS.contains(extension(path));
    }

    private MirrorResult mirrorExternalResources(String html, long authorId, List<String> warnings) {
        if (html == null || html.isBlank()) {
            return new MirrorResult("", false, List.of(), List.of());
        }
        Document document = Jsoup.parseBodyFragment(html);
        document.outputSettings().prettyPrint(false);
        List<ExternalAssetSnapshot> assets = new ArrayList<>();
        Set<String> riskFlags = new LinkedHashSet<>();
        long[] dataAssetBytes = new long[]{0L};

        for (Element iframe : document.select("iframe[src]")) {
            String src = normalizeProtocolRelativeUrl(iframe.attr("src"));
            iframe.attr("src", src);
            if (isRemoteHttp(src)) {
                addRisk(riskFlags, "IFRAME_REVIEW_REQUIRED");
                assets.add(new ExternalAssetSnapshot(src, null, "IFRAME", null, null, "REVIEW",
                        List.of("IFRAME_REVIEW_REQUIRED"), "iframe 需要管理员重点确认来源和展示内容"));
            } else if (hasForbiddenProtocol(src)) {
                addRisk(riskFlags, "FORBIDDEN_URL_SCHEME");
                assets.add(new ExternalAssetSnapshot(src, null, "IFRAME", null, null, "REMOVED",
                        List.of("FORBIDDEN_URL_SCHEME"), "iframe 使用了不允许的地址协议"));
                iframe.removeAttr("src");
            }
        }

        for (Element script : document.select("script[src]")) {
            mirrorAttribute(script, "src", "SCRIPT", authorId, assets, riskFlags, warnings, dataAssetBytes);
        }
        for (Element link : document.select("link[href]")) {
            String rel = link.attr("rel");
            String type = rel != null && rel.toLowerCase(Locale.ROOT).contains("stylesheet")
                    ? "STYLESHEET"
                    : "LINK_RESOURCE";
            mirrorAttribute(link, "href", type, authorId, assets, riskFlags, warnings, dataAssetBytes);
        }
        for (Element element : document.select("[src]")) {
            if ("script".equalsIgnoreCase(element.tagName()) || "iframe".equalsIgnoreCase(element.tagName())) {
                continue;
            }
            mirrorAttribute(element, "src", resourceType(element), authorId, assets, riskFlags, warnings, dataAssetBytes);
        }
        for (Element element : document.select("[poster]")) {
            mirrorAttribute(element, "poster", "POSTER", authorId, assets, riskFlags, warnings, dataAssetBytes);
        }
        for (Element element : document.select("[srcset]")) {
            String rewritten = mirrorSrcset(element.attr("srcset"), authorId, assets, riskFlags, warnings, dataAssetBytes);
            if (rewritten.isBlank()) {
                element.removeAttr("srcset");
            } else {
                element.attr("srcset", rewritten);
            }
        }
        for (Element style : document.select("style")) {
            style.text(mirrorCssUrls(style.data(), authorId, assets, riskFlags, warnings, dataAssetBytes));
        }
        for (Element element : document.select("[style]")) {
            element.attr("style", mirrorCssUrls(element.attr("style"), authorId, assets, riskFlags, warnings, dataAssetBytes));
        }
        addLazyLoadingAttributes(document);

        String rewrittenHtml = document.body() == null ? document.html() : document.body().html();
        rewrittenHtml = mirrorResidualDataUris(rewrittenHtml, authorId, assets, riskFlags, dataAssetBytes);
        return new MirrorResult(
                rewrittenHtml,
                !riskFlags.isEmpty(),
                List.copyOf(riskFlags),
                List.copyOf(assets)
        );
    }

    private void addLazyLoadingAttributes(Document document) {
        for (Element image : document.select("img[src]")) {
            if (!image.hasAttr("loading")) {
                image.attr("loading", "lazy");
            }
            if (!image.hasAttr("decoding")) {
                image.attr("decoding", "async");
            }
        }
    }

    private void mirrorAttribute(
            Element element,
            String attrName,
            String resourceType,
            long authorId,
            List<ExternalAssetSnapshot> assets,
            Set<String> riskFlags,
            List<String> warnings,
            long[] dataAssetBytes
    ) {
        String raw = normalizeProtocolRelativeUrl(element.attr(attrName));
        if (raw == null || raw.isBlank()) {
            return;
        }
        if (isDataUri(raw)) {
            MirroredAsset mirrored = mirrorDataUri(raw, resourceType, authorId, assets, riskFlags, dataAssetBytes);
            if (mirrored == null) {
                element.removeAttr(attrName);
            } else {
                element.attr(attrName, mirrored.ossUrl());
            }
            return;
        }
        if (isRemoteHttp(raw)) {
            MirroredAsset mirrored = mirrorRemoteAsset(raw, resourceType, authorId, assets, riskFlags, warnings);
            if (mirrored == null) {
                element.removeAttr(attrName);
            } else {
                element.attr(attrName, mirrored.ossUrl());
            }
            return;
        }
        if (hasForbiddenProtocol(raw)) {
            addRisk(riskFlags, "FORBIDDEN_URL_SCHEME");
            assets.add(new ExternalAssetSnapshot(raw, null, resourceType, null, null, "REMOVED",
                    List.of("FORBIDDEN_URL_SCHEME"), "资源使用了不允许的地址协议"));
            element.removeAttr(attrName);
        }
    }

    private String mirrorSrcset(
            String srcset,
            long authorId,
            List<ExternalAssetSnapshot> assets,
            Set<String> riskFlags,
            List<String> warnings,
            long[] dataAssetBytes
    ) {
        if (srcset == null || srcset.isBlank()) {
            return "";
        }
        List<String> rewritten = new ArrayList<>();
        for (String item : srcset.split(",")) {
            String trimmed = item.trim();
            if (trimmed.isBlank()) {
                continue;
            }
            String[] parts = trimmed.split("\\s+", 2);
            String url = normalizeProtocolRelativeUrl(parts[0]);
            String descriptor = parts.length > 1 ? " " + parts[1] : "";
            if (isDataUri(url)) {
                MirroredAsset mirrored = mirrorDataUri(url, "SRCSET_IMAGE", authorId, assets, riskFlags, dataAssetBytes);
                if (mirrored != null) {
                    rewritten.add(mirrored.ossUrl() + descriptor);
                }
            } else if (isRemoteHttp(url)) {
                MirroredAsset mirrored = mirrorRemoteAsset(url, "SRCSET_IMAGE", authorId, assets, riskFlags, warnings);
                if (mirrored != null) {
                    rewritten.add(mirrored.ossUrl() + descriptor);
                }
            } else if (hasForbiddenProtocol(url)) {
                addRisk(riskFlags, "FORBIDDEN_URL_SCHEME");
                assets.add(new ExternalAssetSnapshot(url, null, "SRCSET_IMAGE", null, null, "REMOVED",
                        List.of("FORBIDDEN_URL_SCHEME"), "srcset 使用了不允许的地址协议"));
            } else {
                rewritten.add(trimmed);
            }
        }
        return String.join(", ", rewritten);
    }

    private String mirrorCssUrls(
            String css,
            long authorId,
            List<ExternalAssetSnapshot> assets,
            Set<String> riskFlags,
            List<String> warnings,
            long[] dataAssetBytes
    ) {
        if (css == null || css.isBlank()) {
            return css == null ? "" : css;
        }
        Matcher matcher = CSS_URL_PATTERN.matcher(css);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String raw = normalizeProtocolRelativeUrl(matcher.group(2) == null ? "" : matcher.group(2).trim());
            if (isDataUri(raw)) {
                MirroredAsset mirrored = mirrorDataUri(raw, resourceTypeByDataUri(raw, "CSS_RESOURCE"), authorId, assets, riskFlags, dataAssetBytes);
                if (mirrored == null) {
                    matcher.appendReplacement(buffer, "url('')");
                } else {
                    matcher.appendReplacement(buffer, Matcher.quoteReplacement("url('" + mirrored.ossUrl() + "')"));
                }
            } else if (isRemoteHttp(raw)) {
                MirroredAsset mirrored = mirrorRemoteAsset(raw, "CSS_RESOURCE", authorId, assets, riskFlags, warnings);
                if (mirrored == null) {
                    matcher.appendReplacement(buffer, "url('')");
                } else {
                    matcher.appendReplacement(buffer, Matcher.quoteReplacement("url('" + mirrored.ossUrl() + "')"));
                }
            } else if (hasForbiddenProtocol(raw)) {
                addRisk(riskFlags, "FORBIDDEN_URL_SCHEME");
                assets.add(new ExternalAssetSnapshot(raw, null, "CSS_RESOURCE", null, null, "REMOVED",
                        List.of("FORBIDDEN_URL_SCHEME"), "CSS url 使用了不允许的地址协议"));
                matcher.appendReplacement(buffer, "url('')");
            } else {
                matcher.appendReplacement(buffer, Matcher.quoteReplacement(matcher.group(0)));
            }
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    private String mirrorResidualDataUris(
            String html,
            long authorId,
            List<ExternalAssetSnapshot> assets,
            Set<String> riskFlags,
            long[] dataAssetBytes
    ) {
        if (html == null || html.isBlank()) {
            return html == null ? "" : html;
        }
        Matcher matcher = SAFE_DATA_URI_TOKEN_PATTERN.matcher(html);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String raw = matcher.group(0);
            MirroredAsset mirrored = mirrorDataUri(raw, resourceTypeByDataUri(raw, "DATA_RESOURCE"), authorId, assets, riskFlags, dataAssetBytes);
            String replacement = mirrored == null || mirrored.ossUrl() == null ? "" : mirrored.ossUrl();
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(buffer);
        return mirrorRawBase64ImageLiterals(buffer.toString(), authorId, assets, riskFlags, dataAssetBytes);
    }

    private String mirrorRawBase64ImageLiterals(
            String content,
            long authorId,
            List<ExternalAssetSnapshot> assets,
            Set<String> riskFlags,
            long[] dataAssetBytes
    ) {
        if (content == null || content.isBlank()) {
            return content == null ? "" : content;
        }
        Matcher matcher = RAW_BASE64_IMAGE_LITERAL_PATTERN.matcher(content);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String quote = matcher.group(1);
            String rawBase64 = matcher.group(2);
            RawImageData image = parseRawBase64Image(rawBase64);
            if (image == null) {
                matcher.appendReplacement(buffer, Matcher.quoteReplacement(matcher.group(0)));
                continue;
            }
            MirroredAsset mirrored = mirrorRawBase64Image(rawBase64, image, authorId, assets, riskFlags, dataAssetBytes);
            String replacement = quote + (mirrored == null || mirrored.ossUrl() == null ? "" : mirrored.ossUrl()) + quote;
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    private MirroredAsset mirrorDataUri(
            String rawDataUri,
            String resourceType,
            long authorId,
            List<ExternalAssetSnapshot> assets,
            Set<String> riskFlags,
            long[] dataAssetBytes
    ) {
        DataAsset dataAsset = parseDataUri(rawDataUri, resourceType);
        dataAssetBytes[0] += dataAsset.bytes().length;
        if (dataAssetBytes[0] > MAX_DATA_ASSETS_TOTAL_BYTES) {
            addRisk(riskFlags, "DATA_URI_TOO_LARGE");
            throw new IllegalArgumentException("HTML 内嵌资源总大小超过 50MB");
        }
        byte[] bytes = dataAsset.bytes();
        List<String> assetRisks = new ArrayList<>();
        assetRisks.add(dataAsset.image() ? "DATA_IMAGE_MIRRORED" : "DATA_FONT_MIRRORED");
        if (dataAsset.svg()) {
            bytes = sanitizeSvg(bytes).getBytes(StandardCharsets.UTF_8);
            assetRisks.add("SVG_SANITIZED");
        }
        AdminOssStorageService.StoredAsset stored = storageService.uploadWebProjectAsset(bytes, dataAsset.filename(), authorId);
        riskFlags.addAll(assetRisks);
        assets.add(new ExternalAssetSnapshot(
                dataAsset.snapshotSource(),
                stored.url(),
                dataAsset.resourceType(),
                dataAsset.mimeType(),
                (long) bytes.length,
                "MIRRORED",
                List.copyOf(assetRisks),
                null
        ));
        return new MirroredAsset(stored.url());
    }

    private MirroredAsset mirrorRawBase64Image(
            String rawBase64,
            RawImageData image,
            long authorId,
            List<ExternalAssetSnapshot> assets,
            Set<String> riskFlags,
            long[] dataAssetBytes
    ) {
        dataAssetBytes[0] += image.bytes().length;
        if (dataAssetBytes[0] > MAX_DATA_ASSETS_TOTAL_BYTES) {
            addRisk(riskFlags, "DATA_URI_TOO_LARGE");
            throw new IllegalArgumentException("HTML 内嵌资源总大小超过 50MB");
        }
        List<String> assetRisks = new ArrayList<>();
        assetRisks.add("RAW_BASE64_IMAGE_MIRRORED");
        AdminOssStorageService.StoredAsset stored = storageService.uploadWebProjectAsset(
                image.bytes(),
                "data-asset" + image.extension(),
                authorId
        );
        riskFlags.addAll(assetRisks);
        assets.add(new ExternalAssetSnapshot(
                "raw-base64:" + limit(rawBase64, 80),
                stored.url(),
                "IMAGE",
                image.mimeType(),
                (long) image.bytes().length,
                "MIRRORED",
                List.copyOf(assetRisks),
                null
        ));
        return new MirroredAsset(stored.url());
    }

    private RawImageData parseRawBase64Image(String rawBase64) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(rawBase64);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (bytes.length == 0 || bytes.length > MAX_DATA_ASSET_BYTES) {
            return null;
        }
        return sniffImage(bytes);
    }

    private RawImageData sniffImage(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return new RawImageData(bytes, "image/jpeg", ".jpg");
        }
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A) {
            return new RawImageData(bytes, "image/png", ".png");
        }
        if (bytes.length >= 6
                && bytes[0] == 0x47
                && bytes[1] == 0x49
                && bytes[2] == 0x46
                && bytes[3] == 0x38) {
            return new RawImageData(bytes, "image/gif", ".gif");
        }
        if (bytes.length >= 12
                && bytes[0] == 0x52
                && bytes[1] == 0x49
                && bytes[2] == 0x46
                && bytes[3] == 0x46
                && bytes[8] == 0x57
                && bytes[9] == 0x45
                && bytes[10] == 0x42
                && bytes[11] == 0x50) {
            return new RawImageData(bytes, "image/webp", ".webp");
        }
        if (bytes.length >= 2 && bytes[0] == 0x42 && bytes[1] == 0x4D) {
            return new RawImageData(bytes, "image/bmp", ".bmp");
        }
        return null;
    }

    private DataAsset parseDataUri(String rawDataUri, String resourceType) {
        Matcher matcher = DATA_URI_PATTERN.matcher(rawDataUri == null ? "" : rawDataUri.trim());
        if (!matcher.matches()) {
            throw new IllegalArgumentException("只支持 base64 编码的图片或字体 data URI");
        }
        String mimeType = matcher.group(1).trim().toLowerCase(Locale.ROOT);
        byte[] bytes;
        try {
            bytes = Base64.getMimeDecoder().decode(matcher.group(2).replaceAll("\\s+", ""));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("data URI 不是有效的 base64 内容");
        }
        if (bytes.length == 0) {
            throw new IllegalArgumentException("data URI 内容为空");
        }
        if (bytes.length > MAX_DATA_ASSET_BYTES) {
            throw new IllegalArgumentException("单个内嵌图片或字体超过 10MB");
        }
        DataAssetKind kind = dataAssetKind(mimeType);
        String effectiveMimeType = mimeType;
        if (kind == null && "application/octet-stream".equals(mimeType)) {
            RawImageData image = sniffImage(bytes);
            if (image != null) {
                kind = new DataAssetKind(image.extension(), true, false);
                effectiveMimeType = image.mimeType();
            }
        }
        if (kind == null) {
            throw new IllegalArgumentException("不支持该 data URI 类型：" + mimeType);
        }
        String resolvedType = kind.image() ? "IMAGE" : "FONT";
        if ("CSS_RESOURCE".equals(resourceType) && kind.image()) {
            resolvedType = "CSS_IMAGE";
        }
        String source = "data:" + mimeType + ";base64," + limit(matcher.group(2), 80);
        return new DataAsset(bytes, effectiveMimeType, kind.extension(), resolvedType, source, kind.image(), kind.svg());
    }

    private DataAssetKind dataAssetKind(String mimeType) {
        return switch (mimeType) {
            case "image/png" -> new DataAssetKind(".png", true, false);
            case "image/apng" -> new DataAssetKind(".png", true, false);
            case "image/jpeg", "image/jpg" -> new DataAssetKind(".jpg", true, false);
            case "image/gif" -> new DataAssetKind(".gif", true, false);
            case "image/webp" -> new DataAssetKind(".webp", true, false);
            case "image/avif" -> new DataAssetKind(".avif", true, false);
            case "image/bmp" -> new DataAssetKind(".bmp", true, false);
            case "image/x-icon", "image/vnd.microsoft.icon" -> new DataAssetKind(".ico", true, false);
            case "image/svg+xml" -> new DataAssetKind(".svg", true, true);
            case "font/woff", "application/font-woff", "application/x-font-woff" -> new DataAssetKind(".woff", false, false);
            case "font/woff2", "application/x-font-woff2" -> new DataAssetKind(".woff2", false, false);
            case "font/ttf", "application/x-font-ttf" -> new DataAssetKind(".ttf", false, false);
            case "font/otf", "application/x-font-otf" -> new DataAssetKind(".otf", false, false);
            case "application/vnd.ms-fontobject" -> new DataAssetKind(".eot", false, false);
            default -> null;
        };
    }

    private MirroredAsset mirrorRemoteAsset(
            String rawUrl,
            String resourceType,
            long authorId,
            List<ExternalAssetSnapshot> assets,
            Set<String> riskFlags,
            List<String> warnings
    ) {
        List<String> assetRisks = new ArrayList<>();
        if ("SCRIPT".equals(resourceType)) {
            assetRisks.add("UNKNOWN_SCRIPT");
            addRisk(riskFlags, "UNKNOWN_SCRIPT");
        }
        try {
            RemoteAsset remote = downloadRemoteAsset(rawUrl);
            byte[] bytes = remote.bytes();
            if ("STYLESHEET".equals(resourceType)) {
                String css = new String(bytes, StandardCharsets.UTF_8);
                bytes = mirrorCssUrls(css, authorId, assets, riskFlags, warnings, new long[]{0L}).getBytes(StandardCharsets.UTF_8);
            }
            if (isSvg(rawUrl, remote.contentType())) {
                bytes = sanitizeSvg(bytes).getBytes(StandardCharsets.UTF_8);
            }
            AdminOssStorageService.StoredAsset stored = storageService.uploadWebProjectAsset(bytes, filenameFor(rawUrl, remote.contentType(), resourceType), authorId);
            assets.add(new ExternalAssetSnapshot(rawUrl, stored.url(), resourceType, remote.contentType(), (long) bytes.length,
                    assetRisks.isEmpty() ? "MIRRORED" : "REVIEW", List.copyOf(assetRisks), null));
            return new MirroredAsset(stored.url());
        } catch (RuntimeException ex) {
            addRisk(riskFlags, "MIRROR_FAILED");
            warnings.add("外链资源镜像失败：" + rawUrl + "（" + ex.getMessage() + "）");
            assets.add(new ExternalAssetSnapshot(rawUrl, null, resourceType, null, null, "ERROR",
                    List.of("MIRROR_FAILED"), limit(ex.getMessage(), 200)));
            return null;
        }
    }

    private RemoteAsset downloadRemoteAsset(String rawUrl) {
        URI uri = parseRemoteUri(rawUrl);
        validatePublicHost(uri);
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(8))
                    .GET()
                    .header("User-Agent", "LycheeMemoirAdmin/1.0")
                    .build();
            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalArgumentException("HTTP " + response.statusCode());
            }
            byte[] bytes = response.body();
            if (bytes == null || bytes.length == 0) {
                throw new IllegalArgumentException("资源为空");
            }
            if (bytes.length > MAX_REMOTE_ASSET_BYTES) {
                throw new IllegalArgumentException("资源超过 25MB");
            }
            String contentType = response.headers().firstValue("content-type")
                    .map(value -> value.split(";", 2)[0].trim().toLowerCase(Locale.ROOT))
                    .orElse("application/octet-stream");
            return new RemoteAsset(bytes, contentType);
        } catch (IOException ex) {
            throw new IllegalArgumentException("下载失败");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalArgumentException("下载被中断");
        }
    }

    private URI parseRemoteUri(String rawUrl) {
        try {
            URI uri = new URI(normalizeProtocolRelativeUrl(rawUrl).trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!"https".equals(scheme) && !"http".equals(scheme)) {
                throw new IllegalArgumentException("只允许 http/https 外链");
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new IllegalArgumentException("外链缺少 host");
            }
            return uri;
        } catch (URISyntaxException ex) {
            throw new IllegalArgumentException("外链 URL 格式错误");
        }
    }

    private void validatePublicHost(URI uri) {
        try {
            for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
                if (address.isAnyLocalAddress()
                        || address.isLoopbackAddress()
                        || address.isLinkLocalAddress()
                        || address.isSiteLocalAddress()
                        || address.isMulticastAddress()) {
                    throw new IllegalArgumentException("不允许镜像内网或本机地址");
                }
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("外链域名无法解析");
        }
    }

    private String sanitizeSvg(byte[] bytes) {
        String svg = new String(bytes, StandardCharsets.UTF_8);
        Document document = Jsoup.parse(svg);
        document.outputSettings().prettyPrint(false);
        document.select("script").remove();
        for (Element element : document.getAllElements()) {
            for (org.jsoup.nodes.Attribute attribute : new ArrayList<>(element.attributes().asList())) {
                String key = attribute.getKey().toLowerCase(Locale.ROOT);
                String value = attribute.getValue() == null ? "" : attribute.getValue().trim().toLowerCase(Locale.ROOT);
                if (key.startsWith("on") || value.startsWith("javascript:") || value.startsWith("data:") || value.startsWith("file:")) {
                    element.removeAttr(attribute.getKey());
                }
            }
        }
        return document.body() == null ? document.html() : document.body().html();
    }

    private boolean isSvg(String rawUrl, String contentType) {
        return "image/svg+xml".equalsIgnoreCase(contentType) || extension(rawUrl).equals(".svg");
    }

    private String filenameFor(String rawUrl, String contentType, String resourceType) {
        String path = parseRemoteUri(rawUrl).getPath();
        String ext = extension(path);
        if (ext.isBlank()) {
            ext = extensionForContentType(contentType);
        }
        if (ext.isBlank() && "SCRIPT".equals(resourceType)) {
            ext = ".js";
        }
        if (ext.isBlank() && "STYLESHEET".equals(resourceType)) {
            ext = ".css";
        }
        if (ext.isBlank()) {
            ext = ".json";
        }
        return "remote-asset" + ext;
    }

    private String extensionForContentType(String contentType) {
        if (contentType == null) {
            return "";
        }
        return switch (contentType.toLowerCase(Locale.ROOT)) {
            case "image/png" -> ".png";
            case "image/jpeg" -> ".jpg";
            case "image/gif" -> ".gif";
            case "image/webp" -> ".webp";
            case "image/avif" -> ".avif";
            case "image/bmp" -> ".bmp";
            case "image/x-icon", "image/vnd.microsoft.icon" -> ".ico";
            case "image/svg+xml" -> ".svg";
            case "text/css" -> ".css";
            case "text/javascript", "application/javascript" -> ".js";
            case "font/woff", "application/font-woff", "application/x-font-woff" -> ".woff";
            case "font/woff2", "application/x-font-woff2" -> ".woff2";
            case "font/ttf", "application/x-font-ttf" -> ".ttf";
            case "font/otf", "application/x-font-otf" -> ".otf";
            case "application/vnd.ms-fontobject" -> ".eot";
            case "audio/mpeg" -> ".mp3";
            case "audio/wav" -> ".wav";
            case "video/mp4" -> ".mp4";
            case "video/webm" -> ".webm";
            default -> "";
        };
    }

    private String resourceType(Element element) {
        return switch (element.tagName().toLowerCase(Locale.ROOT)) {
            case "img" -> "IMAGE";
            case "video" -> "VIDEO";
            case "audio" -> "AUDIO";
            case "source" -> "SOURCE";
            default -> "RESOURCE";
        };
    }

    private void addRisk(Set<String> riskFlags, String riskFlag) {
        if (riskFlag != null && !riskFlag.isBlank()) {
            riskFlags.add(riskFlag);
        }
    }

    private String limit(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }

    private List<String> imageUrls(Map<String, String> uploadedAssetUrls) {
        return uploadedAssetUrls.entrySet().stream()
                .filter(entry -> {
                    String ext = extension(entry.getKey());
                    return Set.of(".png", ".jpg", ".jpeg", ".gif", ".webp", ".avif", ".ico", ".bmp", ".svg").contains(ext);
                })
                .map(Map.Entry::getValue)
                .limit(9)
                .toList();
    }

    private String parentPath(String path) {
        int slash = path == null ? -1 : path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    private String relativize(String fromDir, String toPath) {
        if (fromDir == null || fromDir.isBlank()) {
            return toPath;
        }
        return Path.of(fromDir).relativize(Path.of(toPath)).toString().replace('\\', '/');
    }

    private String extension(String path) {
        String value = stripQueryAndFragment(path == null ? "" : path).toLowerCase(Locale.ROOT);
        int dot = value.lastIndexOf('.');
        return dot < 0 ? "" : value.substring(dot);
    }

    private String normalizePath(String path) {
        if (path == null) {
            return "";
        }
        String normalized = path.replace('\\', '/');
        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }
        List<String> segments = new ArrayList<>();
        for (String segment : normalized.split("/")) {
            if (segment.isBlank() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                if (!segments.isEmpty()) {
                    segments.remove(segments.size() - 1);
                }
                continue;
            }
            segments.add(segment);
        }
        return String.join("/", segments);
    }

    private boolean isSystemJunkPath(String path) {
        if (path == null || path.isBlank()) {
            return true;
        }
        for (String segment : path.replace('\\', '/').split("/")) {
            String lower = segment.toLowerCase(Locale.ROOT);
            if (segment.isBlank()
                    || ".DS_Store".equals(segment)
                    || lower.equals("thumbs.db")
                    || lower.equals("desktop.ini")
                    || lower.equals("__macosx")
                    || lower.equals(".git")
                    || lower.equals(".svn")
                    || segment.startsWith("._")) {
                return true;
            }
        }
        return false;
    }

    public record ImportedHtmlProject(
            String body,
            String plainBody,
            List<String> imageUrls,
            int fileCount,
            int uploadedAssetCount,
            List<String> warnings,
            boolean reviewRequired,
            List<String> riskFlags,
            List<ExternalAssetSnapshot> externalAssets
    ) {
    }

    public record ExternalAssetSnapshot(
            String originalUrl,
            String ossUrl,
            String resourceType,
            String mimeType,
            Long sizeBytes,
            String status,
            List<String> riskFlags,
            String errorMessage
    ) {
    }

    private record MirrorResult(
            String html,
            boolean reviewRequired,
            List<String> riskFlags,
            List<ExternalAssetSnapshot> assets
    ) {
    }

    private record MirroredAsset(String ossUrl) {
    }

    private record RemoteAsset(byte[] bytes, String contentType) {
    }

    private record DataAsset(
            byte[] bytes,
            String mimeType,
            String extension,
            String resourceType,
            String snapshotSource,
            boolean image,
            boolean svg
    ) {
        private String filename() {
            return "data-asset" + extension;
        }
    }

    private record DataAssetKind(String extension, boolean image, boolean svg) {
    }

    private record RawImageData(byte[] bytes, String mimeType, String extension) {
    }

    private record ProjectFile(String path, byte[] bytes) {
    }

    private record ProjectRoot(Map<String, ProjectFile> files) {
    }

    private record AssetReplacement(String reference, String url) {
    }
}
