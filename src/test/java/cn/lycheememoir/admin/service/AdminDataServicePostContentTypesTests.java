package cn.lycheememoir.admin.service;

import static org.assertj.core.api.Assertions.assertThat;

import cn.lycheememoir.admin.config.AdminProperties;
import org.junit.jupiter.api.Test;

class AdminDataServicePostContentTypesTests {

    @Test
    void postFiltersExposeOnlyCurrentContentTypes() {
        AdminDataService service = new AdminDataService(null, null, null, new AdminProperties(null, null, null, null, null));

        assertThat(service.postContentTypes()).containsExactly("TEXT", "AI_TOOL", "AI_SKILL", "EXTERNAL_URL");
    }
}
