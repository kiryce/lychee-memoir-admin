package cn.lycheememoir.admin.controller;

import cn.lycheememoir.admin.service.AdminDataService;
import cn.lycheememoir.admin.service.PageResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.security.Principal;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/work-scores")
@ConditionalOnProperty(name = "admin.features.work-scores", havingValue = "true")
public class AdminWorkScoreApiController {

    private final AdminDataService dataService;

    public AdminWorkScoreApiController(AdminDataService dataService) {
        this.dataService = dataService;
    }

    @GetMapping("/config")
    public AdminDataService.WorkScoreConfig config() {
        return dataService.workScoreConfig();
    }

    @PatchMapping("/config")
    public AdminDataService.WorkScoreConfig updateConfig(
            @Valid @RequestBody ConfigRequest request,
            Principal principal,
            HttpServletRequest httpRequest
    ) {
        return dataService.updateWorkScoreConfig(request.safetyWeight(), request.costWeight(), request.reliabilityWeight(),
                request.usefulnessWeight(), request.usabilityWeight(), request.originalityWeight(), request.aiPriorCount(),
                request.observedCostMinSamples(), request.model(), request.rubricVersion(), principal.getName(), httpRequest);
    }

    @GetMapping("/reviews")
    public PageResult<AdminDataService.WorkScoreReviewRow> reviews(
            @RequestParam(required = false) String status,
            @RequestParam(required = false, name = "work_type") String workType,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return dataService.workScoreReviews(status, workType, keyword, page, size);
    }

    @GetMapping("/reviews/{id}")
    public AdminDataService.WorkScoreReviewRow review(@PathVariable long id) {
        return dataService.workScoreReview(id);
    }

    @PostMapping("/reviews/{id}/rerun")
    public AdminDataService.WorkScoreReviewRow rerun(
            @PathVariable long id,
            Principal principal,
            HttpServletRequest request
    ) {
        long reviewId = dataService.rerunWorkScoreReview(id, principal.getName(), request);
        return dataService.workScoreReview(reviewId);
    }

    @PostMapping("/reviews/rerun-all")
    public java.util.Map<String, Integer> rerunAll(Principal principal, HttpServletRequest request) {
        return java.util.Map.of("queued", dataService.rerunAllCurrentWorkScores(principal.getName(), request));
    }

    public record ConfigRequest(
            @Min(0) int safetyWeight,
            @Min(0) int costWeight,
            @Min(0) int reliabilityWeight,
            @Min(0) int usefulnessWeight,
            @Min(0) int usabilityWeight,
            @Min(0) int originalityWeight,
            @Min(1) @Max(100) int aiPriorCount,
            @Min(1) @Max(1000) int observedCostMinSamples,
            @NotBlank String model,
            @NotBlank String rubricVersion
    ) {
    }
}
