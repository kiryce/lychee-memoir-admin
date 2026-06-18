package cn.lycheememoir.admin.service;

import cn.lycheememoir.admin.config.AdminProperties;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class AdminHtmlCoverCaptureService {

    private static final Logger log = LoggerFactory.getLogger(AdminHtmlCoverCaptureService.class);
    private static final int MAX_OUTPUT_CHARS = 2000;

    private final AdminProperties properties;
    private final AdminOssStorageService storageService;
    private final JdbcTemplate jdbcTemplate;

    public AdminHtmlCoverCaptureService(
            AdminProperties properties,
            AdminOssStorageService storageService,
            JdbcTemplate jdbcTemplate
    ) {
        this.properties = properties;
        this.storageService = storageService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Async("adminHtmlCoverTaskExecutor")
    public void captureApprovedPostCover(long postId) {
        AdminProperties.HtmlCover config = config();
        if (!config.enabled()) {
            return;
        }
        CoverTarget target = findTarget(postId);
        if (target == null) {
            return;
        }
        Path output = null;
        try {
            output = Files.createTempFile("lychee-admin-html-cover-" + postId + "-", ".jpg");
            String renderUrl = config.resolvedBaseUrl() + "/api/posts/" + postId + "/render";
            runCaptureCommand(config, renderUrl, output);
            byte[] bytes = Files.readAllBytes(output);
            AdminOssStorageService.StoredAsset stored = storageService.uploadHtmlCover(bytes, postId);
            jdbcTemplate.update("""
                            update public.alumni_post
                            set html_cover_url = ?, updated_at = updated_at
                            where id = ? and status = 'APPROVED' and content_type = 'HTML'
                            """,
                    stored.url(), postId);
            if (target.previousCoverUrl() != null
                    && !target.previousCoverUrl().isBlank()
                    && storageService.isManagedUrl(target.previousCoverUrl())) {
                storageService.deleteByUrl(target.previousCoverUrl());
            }
            log.info("Admin HTML cover captured. post_id={}, url={}", postId, stored.url());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Admin HTML cover capture interrupted. post_id={}", postId, ex);
        } catch (Exception ex) {
            log.warn("Admin HTML cover capture failed. post_id={}, message={}", postId, ex.getMessage(), ex);
            uploadFallbackCover(postId, target);
        } finally {
            if (output != null) {
                try {
                    Files.deleteIfExists(output);
                } catch (IOException ex) {
                    log.debug("Unable to delete admin HTML cover temp file. path={}", output, ex);
                }
            }
        }
    }

    private CoverTarget findTarget(long postId) {
        return jdbcTemplate.query("""
                        select html_cover_url,
                               coalesce(nullif(template_title, ''), nullif(left(coalesce(plain_body, body), 40), ''), '荔园记忆') as title,
                               left(coalesce(plain_body, body, ''), 180) as excerpt
                        from public.alumni_post
                        where id = ? and status = 'APPROVED' and content_type = 'HTML'
                        """,
                rs -> rs.next() ? new CoverTarget(
                        rs.getString("html_cover_url"),
                        rs.getString("title"),
                        rs.getString("excerpt")
                ) : null,
                postId);
    }

    private void uploadFallbackCover(long postId, CoverTarget target) {
        try {
            byte[] bytes = fallbackCoverBytes(target.title(), target.excerpt());
            AdminOssStorageService.StoredAsset stored = storageService.uploadHtmlCover(bytes, postId);
            jdbcTemplate.update("""
                            update public.alumni_post
                            set html_cover_url = ?, updated_at = updated_at
                            where id = ? and status = 'APPROVED' and content_type = 'HTML'
                            """,
                    stored.url(), postId);
            if (target.previousCoverUrl() != null
                    && !target.previousCoverUrl().isBlank()
                    && storageService.isManagedUrl(target.previousCoverUrl())) {
                storageService.deleteByUrl(target.previousCoverUrl());
            }
            log.info("Admin fallback HTML cover generated. post_id={}, url={}", postId, stored.url());
        } catch (Exception fallbackEx) {
            log.warn("Admin fallback HTML cover failed. post_id={}, message={}", postId, fallbackEx.getMessage(), fallbackEx);
        }
    }

    private void runCaptureCommand(AdminProperties.HtmlCover config, String renderUrl, Path output)
            throws IOException, InterruptedException {
        String command = config.resolvedCaptureCommand()
                + " " + shellQuote(renderUrl)
                + " " + shellQuote(output.toAbsolutePath().toString())
                + " " + config.resolvedViewportWidth()
                + " " + config.resolvedViewportHeight()
                + " " + config.resolvedWaitAfterLoadMillis()
                + " " + (config.resolvedTimeoutSeconds() * 1000);
        Process process = new ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start();
        boolean finished = process.waitFor(config.resolvedTimeoutSeconds() + 5L, TimeUnit.SECONDS);
        if (!finished) {
            destroyProcessTree(process);
            process.waitFor(5, TimeUnit.SECONDS);
            throw new IllegalStateException("截图命令超时，耗时超过 "
                    + Duration.ofSeconds(config.resolvedTimeoutSeconds())
                    + " output=" + truncate(readProcessOutput(process)));
        }
        String outputText = readProcessOutput(process);
        if (process.exitValue() != 0) {
            throw new IllegalStateException("截图命令失败，exit=" + process.exitValue() + " output=" + truncate(outputText));
        }
        if (!Files.exists(output) || Files.size(output) == 0) {
            throw new IllegalStateException("截图命令未生成有效文件 output=" + truncate(outputText));
        }
    }

    private byte[] fallbackCoverBytes(String title, String excerpt) throws IOException {
        int width = 1200;
        int height = 900;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setPaint(new GradientPaint(0, 0, new Color(247, 242, 234), width, height, new Color(230, 244, 247)));
            graphics.fillRect(0, 0, width, height);
            graphics.setColor(new Color(255, 255, 255, 225));
            graphics.fillRoundRect(120, 130, 960, 640, 48, 48);
            graphics.setColor(new Color(188, 82, 58));
            graphics.setStroke(new BasicStroke(10f));
            graphics.drawLine(210, 315, 990, 315);
            graphics.setColor(new Color(34, 42, 45));
            graphics.setFont(new Font("Serif", Font.BOLD, 72));
            drawWrapped(graphics, blankToDefault(title, "荔园记忆"), 210, 245, 780, 92, 2);
            graphics.setColor(new Color(72, 82, 88));
            graphics.setFont(new Font("SansSerif", Font.PLAIN, 32));
            drawWrapped(graphics, blankToDefault(excerpt, "HTML 网页作品"), 210, 405, 780, 52, 5);
            graphics.setColor(new Color(181, 78, 56));
            graphics.setFont(new Font("SansSerif", Font.BOLD, 28));
            graphics.drawString("Lychee Memoir", 210, 690);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", output);
        return output.toByteArray();
    }

    private void drawWrapped(Graphics2D graphics, String text, int x, int y, int maxWidth, int lineHeight, int maxLines) {
        FontMetrics metrics = graphics.getFontMetrics();
        int currentY = y;
        for (String line : wrap(text, metrics, maxWidth, maxLines)) {
            graphics.drawString(line, x, currentY);
            currentY += lineHeight;
        }
    }

    private List<String> wrap(String text, FontMetrics metrics, int maxWidth, int maxLines) {
        String normalized = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            String candidate = line + String.valueOf(ch);
            if (!line.isEmpty() && metrics.stringWidth(candidate) > maxWidth) {
                lines.add(line.toString());
                line.setLength(0);
                if (lines.size() >= maxLines) {
                    break;
                }
            }
            line.append(ch);
        }
        if (!line.isEmpty() && lines.size() < maxLines) {
            lines.add(line.toString());
        }
        return lines;
    }

    private AdminProperties.HtmlCover config() {
        AdminProperties.HtmlCover config = properties.htmlCover();
        return config == null
                ? new AdminProperties.HtmlCover(true, null, null, 30, 1200, 900, 1500)
                : config;
    }

    private String shellQuote(String value) {
        return "'" + value.replace("'", "'\"'\"'") + "'";
    }

    private String truncate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= MAX_OUTPUT_CHARS ? value : value.substring(0, MAX_OUTPUT_CHARS) + "...";
    }

    private String readProcessOutput(Process process) {
        try {
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return "读取截图命令输出失败: " + ex.getMessage();
        }
    }

    private void destroyProcessTree(Process process) {
        process.descendants().forEach(child -> {
            try {
                child.destroyForcibly();
            } catch (IllegalStateException ignored) {
                // Process already exited.
            }
        });
        process.destroyForcibly();
    }

    private String blankToDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    private record CoverTarget(String previousCoverUrl, String title, String excerpt) {
    }
}
