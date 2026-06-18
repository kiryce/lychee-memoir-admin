package cn.lycheememoir.admin.service;

import cn.lycheememoir.admin.config.AdminProperties;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import static org.assertj.core.api.Assertions.assertThat;

class AdminHtmlProjectImportServiceTests {

    @Test
    void importProjectRewritesLocalAssetsWithoutMalformedHttpsPrefixes() {
        AdminHtmlProjectImportService service = new AdminHtmlProjectImportService(new FakeStorageService());
        String html = """
                <!doctype html>
                <html>
                <head>
                  <link rel="stylesheet" href="./style.css">
                  <style>:root { font-family: Georgia, "Times New Roman", "Songti SC", "SimSun", serif; }</style>
                </head>
                <body>
                  <img src="./hero.jpg" alt="hero">
                  <img src="./scribble-vector.svg" alt="scribble">
                  <img src="/gallery/card.jpg" alt="card">
                  <script src="./script.js"></script>
                </body>
                </html>
                """;
        String css = """
                .hero { background: url('./hero.jpg'); }
                .card { background-image: url(/gallery/card.jpg); }
                .scribble { background-image: url("./scribble-vector.svg"); }
                """;
        String js = """
                const hero = "./hero.jpg";
                const card = "/gallery/card.jpg";
                const scribble = "./scribble-vector.svg";
                """;

        AdminHtmlProjectImportService.ImportedHtmlProject imported = service.importProject(173L, List.of(
                file("index.html", html),
                file("style.css", css),
                file("script.js", js),
                file("hero.jpg", "hero"),
                file("scribble-vector.svg", "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>"),
                file("gallery/card.jpg", "card")
        ), null);

        assertThat(imported.body()).contains("https://oss.example.com/hero.jpg");
        assertThat(imported.body()).contains("https://oss.example.com/card.jpg");
        assertThat(imported.body()).contains("https://oss.example.com/scribble-vector.svg");
        assertThat(imported.body()).contains("html, body { font-family: Georgia, \"Times New Roman\", \"Songti SC\", \"SimSun\", serif; }");
        assertThat(imported.imageUrls()).contains("https://oss.example.com/scribble-vector.svg");
        assertThat(imported.body()).doesNotContain(".https://");
        assertThat(imported.body()).doesNotContain("/https://");
    }

    @Test
    void importProjectMirrorsDataImageAndKeepsDirectPublishMetadata() {
        AdminHtmlProjectImportService service = new AdminHtmlProjectImportService(new FakeStorageService());
        String html = """
                <!doctype html>
                <html>
                <body>
                  <img src="data:image/png;base64,iVBORw0KGgo=">
                  <div style="background-image:url(data:image/png;base64,iVBORw0KGgo=)"></div>
                </body>
                </html>
                """;

        AdminHtmlProjectImportService.ImportedHtmlProject imported = service.importProject(173L, List.of(
                file("index.html", html)
        ), null);

        assertThat(imported.body()).doesNotContain("data:image");
        assertThat(imported.body()).contains("https://oss.example.com/data-asset.png");
        assertThat(imported.riskFlags()).contains("DATA_IMAGE_MIRRORED");
        assertThat(imported.externalAssets()).hasSize(2);
    }

    @Test
    void importProjectMirrorsResidualWebpDataUriInScriptOrCustomAttributes() {
        AdminHtmlProjectImportService service = new AdminHtmlProjectImportService(new FakeStorageService());
        String webp = "data:image/webp;base64,UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA";
        String html = """
                <!doctype html>
                <html>
                <body>
                  <div data-preview="%s"></div>
                  <script>window.hero = "%s";</script>
                </body>
                </html>
                """.formatted(webp, webp);

        AdminHtmlProjectImportService.ImportedHtmlProject imported = service.importProject(173L, List.of(
                file("index.html", html)
        ), null);

        assertThat(imported.body()).doesNotContain("data:image");
        assertThat(imported.body()).contains("https://oss.example.com/data-asset.webp");
        assertThat(imported.riskFlags()).contains("DATA_IMAGE_MIRRORED");
        assertThat(imported.externalAssets())
                .allSatisfy(asset -> assertThat(asset.riskFlags()).contains("DATA_IMAGE_MIRRORED"));
    }

    @Test
    void importProjectMirrorsCommonDataImageAndFontTypes() {
        AdminHtmlProjectImportService service = new AdminHtmlProjectImportService(new FakeStorageService());
        String html = """
                <!doctype html>
                <html>
                <body>
                  <img src="data:image/avif;base64,AAAAIGZ0eXBhdmlmAAAAAGF2aWY=">
                  <img src="data:image/vnd.microsoft.icon;base64,AAABAAEA">
                  <style>@font-face{font-family:x;src:url(data:application/vnd.ms-fontobject;base64,AAECAw==)}</style>
                </body>
                </html>
                """;

        AdminHtmlProjectImportService.ImportedHtmlProject imported = service.importProject(173L, List.of(
                file("index.html", html)
        ), null);

        assertThat(imported.body()).doesNotContain("data:");
        assertThat(imported.body()).contains("https://oss.example.com/data-asset.avif");
        assertThat(imported.body()).contains("https://oss.example.com/data-asset.ico");
        assertThat(imported.body()).contains("https://oss.example.com/data-asset.eot");
        assertThat(imported.riskFlags()).contains("DATA_IMAGE_MIRRORED", "DATA_FONT_MIRRORED");
    }

    @Test
    void importProjectRejectsMissingFolderRelativeAssets() {
        AdminHtmlProjectImportService service = new AdminHtmlProjectImportService(new FakeStorageService());
        String html = """
                <!doctype html>
                <html>
                <body>
                  <script src="./script.js"></script>
                </body>
                </html>
                """;
        String js = """
                const works = [
                  { image: "./assets/photos/1.jpg" },
                  { image: "./assets/photos/2.jpg" }
                ];
                """;

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.importProject(173L, List.of(
                file("index.html", html),
                file("script.js", js),
                file("1.jpg", "one")
        ), null))
                .hasMessageContaining("网页项目缺少资源文件或文件夹路径未保留")
                .hasMessageContaining("assets/photos/2.jpg");
    }

    @Test
    void importProjectUsesExplicitFilePathsForFolderUploads() {
        AdminHtmlProjectImportService service = new AdminHtmlProjectImportService(new FakeStorageService());
        String html = """
                <!doctype html>
                <html>
                <body>
                  <img src="./assets/photos/1.jpg">
                  <script src="./script.js"></script>
                </body>
                </html>
                """;
        String js = """
                const works = [
                  { image: "./assets/photos/1.jpg" },
                  { image: "./assets/photos/2.jpg" }
                ];
                """;

        AdminHtmlProjectImportService.ImportedHtmlProject imported = service.importProject(173L, List.of(
                file("index.html", html),
                file("script.js", js),
                file("1.jpg", "one"),
                file("2.jpg", "two")
        ), null, List.of(
                "校园摄影/index.html",
                "校园摄影/script.js",
                "校园摄影/assets/photos/1.jpg",
                "校园摄影/assets/photos/2.jpg"
        ));

        assertThat(imported.body())
                .contains("https://oss.example.com/1.jpg")
                .contains("https://oss.example.com/2.jpg")
                .doesNotContain("./assets/photos/");
    }

    @Test
    void importProjectRejectsUnsupportedDataUri() {
        AdminHtmlProjectImportService service = new AdminHtmlProjectImportService(new FakeStorageService());
        String html = """
                <!doctype html>
                <html><body><script src="data:application/javascript;base64,YWxlcnQoMSk="></script></body></html>
                """;

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.importProject(173L, List.of(
                file("index.html", html)
        ), null)).hasMessageContaining("不支持该 data URI 类型");
    }

    private static MockMultipartFile file(String path, String content) {
        return new MockMultipartFile("files", path, "application/octet-stream", content.getBytes());
    }

    private static final class FakeStorageService extends AdminOssStorageService {

        private FakeStorageService() {
            super(new AdminProperties(null, null, null, null, null, null));
        }

        @Override
        public StoredAsset uploadWebProjectAsset(byte[] bytes, String originalPath, long authorId) {
            String filename = originalPath.substring(originalPath.lastIndexOf('/') + 1);
            return new StoredAsset("fake/" + filename, "https://oss.example.com/" + filename);
        }

        @Override
        public boolean isSupportedAssetPath(String path) {
            return path.endsWith(".jpg") || path.endsWith(".svg");
        }
    }
}
