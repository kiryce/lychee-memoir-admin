package cn.lycheememoir.admin.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.lycheememoir.admin.service.AdminDataService;
import cn.lycheememoir.admin.service.AdminOssStorageService;
import cn.lycheememoir.admin.service.PageResult;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

class AdminPageControllerHomepageTests {

    @Test
    void homepagePageLoadsOneFeaturedAndFourRecommendationSelections() {
        AdminDataService dataService = mock(AdminDataService.class);
        AdminDataService.HomepageCandidateRow featuredCandidate = candidate(1L, "今日精选");
        AdminDataService.HomepageWorks configuration = new AdminDataService.HomepageWorks(
                "szu",
                slot("TODAY_FEATURED", 0, featuredCandidate),
                List.of(
                        slot("RECOMMENDED", 1, candidate(2L, "推荐 1")),
                        slot("RECOMMENDED", 2, candidate(3L, "推荐 2")),
                        slot("RECOMMENDED", 3, candidate(4L, "推荐 3")),
                        slot("RECOMMENDED", 4, candidate(5L, "推荐 4"))
                )
        );
        PageResult<AdminDataService.HomepageCandidateRow> page = PageResult.of(
                List.of(featuredCandidate), 0, 20, 1);
        when(dataService.homepageWorks("szu")).thenReturn(configuration);
        when(dataService.homepageWorkCandidates("szu", "相机", 0, 20)).thenReturn(page);
        when(dataService.homepageWorkCandidates("szu", null, 0, 100)).thenReturn(page);
        AdminPageController controller = controller(dataService);
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.homepageWorks("szu", "相机", 0, 20, model);

        assertThat(view).isEqualTo("homepage-works");
        assertThat(model.get("featuredPostId")).isEqualTo(1L);
        assertThat(model.get("recommendationIds")).isEqualTo(List.of(2L, 3L, 4L, 5L));
        assertThat(model.get("candidates")).isSameAs(page);
    }

    @Test
    void homepageUpdatePreservesTheSubmittedRecommendationOrder() {
        AdminDataService dataService = mock(AdminDataService.class);
        AdminPageController controller = controller(dataService);
        RedirectAttributesModelMap attributes = new RedirectAttributesModelMap();
        MockHttpServletRequest request = new MockHttpServletRequest();

        String view = controller.updateHomepageWorks(
                "szu", 1L, List.of(5L, 4L, 3L, 2L), () -> "admin@example.com", request, attributes);

        assertThat(view).isEqualTo("redirect:/homepage-works?campus_id=szu");
        assertThat(attributes.getFlashAttributes().get("message")).isEqualTo("首页精选与推荐已更新");
        verify(dataService).updateHomepageWorks(
                "szu", 1L, List.of(5L, 4L, 3L, 2L), "admin@example.com", request);
    }

    @Test
    void workScorePageIsGoneWhenFeatureIsDisabled() {
        AdminPageController controller = controller(mock(AdminDataService.class));
        ReflectionTestUtils.setField(controller, "workScoresEnabled", false);

        assertThatThrownBy(() -> controller.workScores(null, null, null, 0, 20, new ExtendedModelMap()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("410 GONE")
                .hasMessageContaining("应用评分后台已关闭");
    }

    private AdminPageController controller(AdminDataService dataService) {
        return new AdminPageController(dataService, mock(AdminOssStorageService.class));
    }

    private AdminDataService.HomepageCandidateRow candidate(long postId, String title) {
        return new AdminDataService.HomepageCandidateRow(
                postId,
                "post-" + postId,
                "tool-" + postId,
                title,
                "https://cdn.example.com/" + postId + ".jpg",
                "APP_AESTHETICS",
                "作者 " + postId,
                "13800000000",
                LocalDateTime.of(2026, 9, 6, 12, 0)
        );
    }

    private AdminDataService.HomepageWorkSlotRow slot(
            String slotType,
            int position,
            AdminDataService.HomepageCandidateRow candidate
    ) {
        return new AdminDataService.HomepageWorkSlotRow(
                slotType,
                position,
                candidate.postId(),
                candidate.postPublicId(),
                candidate.toolPublicId(),
                candidate.title(),
                candidate.coverUrl(),
                candidate.category(),
                candidate.authorNickname(),
                candidate.authorPhone(),
                true,
                LocalDateTime.of(2026, 9, 6, 12, 0)
        );
    }
}
