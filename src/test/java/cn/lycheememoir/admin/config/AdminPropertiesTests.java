package cn.lycheememoir.admin.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class AdminPropertiesTests {

    @Test
    void storageResolvesPrimaryAndLegacyOssPublicBases() {
        AdminProperties.Storage storage = new AdminProperties.Storage(
                "https://oss-cn-guangzhou.aliyuncs.com",
                "ak",
                "sk",
                "lymem",
                "https://lymem.oss-cn-guangzhou.aliyuncs.com/",
                List.of(
                        "https://lymem.oss-cn-guangzhou.aliyuncs.com",
                        "https://oss-pai-849rcfbcj3zvcshyw1-cn-shanghai.oss-cn-shanghai.aliyuncs.com/"
                ),
                true,
                List.of()
        );

        assertThat(storage.resolvedOssPublicBaseUrls()).containsExactly(
                "https://lymem.oss-cn-guangzhou.aliyuncs.com",
                "https://oss-pai-849rcfbcj3zvcshyw1-cn-shanghai.oss-cn-shanghai.aliyuncs.com"
        );
    }

    @Test
    void aiToolRenderUrlTemplateFallsBackWhenMissingPlaceholder() {
        assertThat(new AdminProperties.AiTool("https://apps.aha-idea.com/").resolvedRenderUrlTemplate())
                .isEqualTo("https://{toolId}.apps.aha-idea.com/");
        assertThat(new AdminProperties.AiTool("/api/ai-tools/{toolId}/render").resolvedRenderUrlTemplate())
                .isEqualTo("/api/ai-tools/{toolId}/render");
    }
}
