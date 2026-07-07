package cn.lycheememoir.admin.service;

import static org.assertj.core.api.Assertions.assertThat;

import cn.lycheememoir.admin.config.AdminProperties;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

class AdminDataServiceRenderUrlTests {

    @Test
    void aiToolRenderUrlUsesConfiguredTemplate() throws Exception {
        AdminProperties properties = new AdminProperties(
                null,
                null,
                null,
                null,
                new AdminProperties.AiTool("https://preview.example.com/apps/{toolId}/")
        );
        AdminDataService service = new AdminDataService(null, null, null, properties);

        Method method = AdminDataService.class.getDeclaredMethod("aiToolRenderUrl", String.class);
        method.setAccessible(true);

        assertThat(method.invoke(service, "tool-1"))
                .isEqualTo("https://preview.example.com/apps/tool-1/");
        assertThat(method.invoke(service, " "))
                .isNull();
    }
}
