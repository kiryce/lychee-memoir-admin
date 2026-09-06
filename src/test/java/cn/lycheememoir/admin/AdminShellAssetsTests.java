package cn.lycheememoir.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class AdminShellAssetsTests {

    @Test
    void sharedShellIncludesResponsiveNavigationAndScript() throws IOException {
        String fragments = read("templates/fragments.html");

        assertThat(fragments)
                .contains("id=\"admin-sidebar\"")
                .contains("data-nav-open")
                .contains("data-nav-close")
                .contains("@{/homepage-works}")
                .doesNotContain("@{/work-scores}")
                .contains("@{/js/admin-shell.js}");
    }

    @Test
    void homepageEditorUsesOneFeaturedAndFourOrderedRecommendations() throws IOException {
        String template = read("templates/homepage-works.html");
        String script = read("static/js/homepage-works.js");

        assertThat(template)
                .contains("homepage-featured-preview")
                .contains("homepage-recommendation-grid")
                .contains("#numbers.sequence(0, 3)")
                .contains("name=\"today_featured_post_id\"")
                .contains("name=\"recommended_post_ids\"");
        assertThat(script)
                .contains("data-home-select")
                .contains("new Set(values)")
                .contains("renderPreview");
    }

    @Test
    void shellScriptKeepsTablesScrollableAndMarksCurrentNavigation() throws IOException {
        String script = read("static/js/admin-shell.js");

        assertThat(script)
                .contains("table-scroll")
                .contains("aria-current")
                .contains("nav-open")
                .contains("event.key === \"Escape\"");
    }

    @Test
    void stylesheetSupportsMobileDrawerAndReducedMotion() throws IOException {
        String stylesheet = read("static/css/admin.css");

        assertThat(stylesheet)
                .contains("@media (max-width: 980px)")
                .contains("body.nav-open .sidebar")
                .contains("@media (prefers-reduced-motion: reduce)");
    }

    private String read(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }
}
