package cn.lycheememoir.admin.controller;

import cn.lycheememoir.admin.service.AdminDataService;
import cn.lycheememoir.admin.service.AdminOssStorageService;
import cn.lycheememoir.admin.service.PageResult;
import java.security.Principal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminPageControllerCreatorApplicationTests {

    @Test
    void listPageLoadsCreatorApplicationsWithFilters() {
        AdminDataService dataService = mock(AdminDataService.class);
        PageResult<AdminDataService.CreatorApplicationRow> page = PageResult.of(List.of(), 0, 20, 0);
        when(dataService.creatorApplications("PENDING", 33L, "微信", 0, 20)).thenReturn(page);
        AdminPageController controller = controller(dataService);
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.creatorApplications("PENDING", 33L, "微信", 0, 20, model);

        assertThat(view).isEqualTo("creator-applications");
        assertThat(model.get("applications")).isSameAs(page);
        assertThat(model.get("status")).isEqualTo("PENDING");
        assertThat(model.get("userId")).isEqualTo(33L);
        assertThat(model.get("keyword")).isEqualTo("微信");
    }

    @Test
    void detailPageLoadsCreatorApplication() {
        AdminDataService dataService = mock(AdminDataService.class);
        AdminDataService.CreatorApplicationRow application = application(7L, "PENDING");
        when(dataService.creatorApplication(7L)).thenReturn(application);
        AdminPageController controller = controller(dataService);
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.creatorApplicationDetail(7L, model);

        assertThat(view).isEqualTo("creator-application-detail");
        assertThat(model.get("application")).isSameAs(application);
    }

    @Test
    void approveActionUsesExistingTransactionalReviewService() {
        AdminDataService dataService = mock(AdminDataService.class);
        when(dataService.approveCreatorApplication(
                org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.eq("资料完整"),
                org.mockito.ArgumentMatchers.eq("admin@example.com"),
                org.mockito.ArgumentMatchers.any()
        )).thenReturn(application(7L, "APPROVED"));
        AdminPageController controller = controller(dataService);
        MockHttpServletRequest request = new MockHttpServletRequest();
        RedirectAttributesModelMap attributes = new RedirectAttributesModelMap();
        Principal principal = () -> "admin@example.com";

        String view = controller.approveCreatorApplication(7L, "资料完整", principal, request, attributes);

        assertThat(view).isEqualTo("redirect:/creator-applications/7");
        assertThat(attributes.getFlashAttributes().get("message")).isEqualTo("创作者申请已通过，用户已获得创作者身份");
        verify(dataService).approveCreatorApplication(7L, "资料完整", "admin@example.com", request);
    }

    @Test
    void rejectActionRequiresAReviewReason() {
        AdminDataService dataService = mock(AdminDataService.class);
        AdminPageController controller = controller(dataService);
        RedirectAttributesModelMap attributes = new RedirectAttributesModelMap();

        String view = controller.rejectCreatorApplication(
                7L,
                "  ",
                () -> "admin@example.com",
                new MockHttpServletRequest(),
                attributes
        );

        assertThat(view).isEqualTo("redirect:/creator-applications/7");
        assertThat(attributes.getFlashAttributes().get("error")).isEqualTo("拒绝申请时必须填写原因");
        verify(dataService, never()).rejectCreatorApplication(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()
        );
    }

    private AdminPageController controller(AdminDataService dataService) {
        return new AdminPageController(dataService, mock(AdminOssStorageService.class));
    }

    private AdminDataService.CreatorApplicationRow application(long id, String status) {
        LocalDateTime now = LocalDateTime.of(2026, 7, 16, 10, 0);
        return new AdminDataService.CreatorApplicationRow(
                id,
                33L,
                "13800000000",
                "测试用户",
                "APPROVED".equals(status),
                "aha-user",
                "希望发布 AI 应用",
                status,
                "PENDING".equals(status) ? null : "admin@example.com",
                "PENDING".equals(status) ? null : "资料完整",
                "PENDING".equals(status) ? null : now,
                now.minusDays(1),
                now
        );
    }
}
