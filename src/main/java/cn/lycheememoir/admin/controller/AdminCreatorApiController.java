package cn.lycheememoir.admin.controller;

import cn.lycheememoir.admin.service.AdminDataService;
import cn.lycheememoir.admin.service.PageResult;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class AdminCreatorApiController {

    private final AdminDataService dataService;

    public AdminCreatorApiController(AdminDataService dataService) {
        this.dataService = dataService;
    }

    @PatchMapping("/users/{userId}/creator-status")
    public AdminDataService.UserDetail updateCreatorStatus(
            @PathVariable long userId,
            @RequestBody CreatorStatusRequest body,
            Principal principal,
            HttpServletRequest request
    ) {
        boolean enabled = body.enabledValue();
        dataService.updateCreatorStatus(userId, enabled, adminPhone(principal), request);
        return dataService.userDetail(userId);
    }

    @GetMapping("/users/{userId}/creator-profile")
    public AdminDataService.UserDetail creatorProfile(@PathVariable long userId) {
        return dataService.userDetail(userId);
    }

    @GetMapping("/creator-program/config")
    public AdminDataService.CreatorProgramConfig creatorProgramConfig() {
        return dataService.creatorProgramConfig();
    }

    @PatchMapping("/creator-program/config")
    public AdminDataService.CreatorProgramConfig updateCreatorProgramConfig(
            @RequestBody CreatorProgramConfigRequest body,
            Principal principal,
            HttpServletRequest request
    ) {
        dataService.updateCreatorProgramConfig(
                body.creatorShareBps(),
                body.accessFeeCreatorShareBps(),
                body.revenueUnitLychee(),
                body.revenueCentsPerUnit(),
                body.costUnitLychee(),
                body.costCentsPerUnit(),
                adminPhone(principal),
                request);
        return dataService.creatorProgramConfig();
    }

    @GetMapping("/creator-earnings")
    public PageResult<AdminDataService.CreatorEarningRow> creatorEarnings(
            @RequestParam(required = false, name = "creatorUserId") Long creatorUserId,
            @RequestParam(required = false, name = "creator_user_id") Long creatorUserIdSnake,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return dataService.creatorEarnings(firstNonNull(creatorUserId, creatorUserIdSnake), status, keyword, page, size);
    }

    @PostMapping("/creator-payouts")
    public Map<String, Long> createCreatorPayout(
            @RequestBody CreatorPayoutRequest body,
            Principal principal,
            HttpServletRequest request
    ) {
        long payoutId = dataService.createCreatorPayout(
                body.creatorUserId(),
                body.amountCents(),
                body.externalTradeNo(),
                body.note(),
                adminPhone(principal),
                request);
        return Map.of("id", payoutId);
    }

    @GetMapping("/creator-payouts")
    public PageResult<AdminDataService.CreatorPayoutRow> creatorPayouts(
            @RequestParam(required = false, name = "creatorUserId") Long creatorUserId,
            @RequestParam(required = false, name = "creator_user_id") Long creatorUserIdSnake,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return dataService.creatorPayouts(firstNonNull(creatorUserId, creatorUserIdSnake), page, size);
    }

    @GetMapping("/creator-payout-requests")
    public PageResult<AdminDataService.CreatorPayoutRequestRow> creatorPayoutRequests(
            @RequestParam(required = false, name = "creatorUserId") Long creatorUserId,
            @RequestParam(required = false, name = "creator_user_id") Long creatorUserIdSnake,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return dataService.creatorPayoutRequests(firstNonNull(creatorUserId, creatorUserIdSnake), status, page, size);
    }

    @PostMapping("/creator-payout-requests/{id}/pay")
    public AdminDataService.CreatorPayoutRequestRow payCreatorPayoutRequest(
            @PathVariable long id,
            @RequestBody(required = false) CreatorPayoutRequestPayRequest body,
            Principal principal,
            HttpServletRequest request
    ) {
        return dataService.payCreatorPayoutRequest(
                id,
                body == null ? null : body.externalTradeNo(),
                body == null ? null : body.note(),
                adminPhone(principal),
                request);
    }

    @PostMapping("/creator-payout-requests/{id}/reject")
    public AdminDataService.CreatorPayoutRequestRow rejectCreatorPayoutRequest(
            @PathVariable long id,
            @RequestBody(required = false) CreatorPayoutRequestRejectRequest body,
            Principal principal,
            HttpServletRequest request
    ) {
        return dataService.rejectCreatorPayoutRequest(
                id,
                body == null ? null : body.reviewNote(),
                adminPhone(principal),
                request);
    }

    @GetMapping("/creator-applications")
    public PageResult<AdminDataService.CreatorApplicationRow> creatorApplications(
            @RequestParam(required = false) String status,
            @RequestParam(required = false, name = "userId") Long userId,
            @RequestParam(required = false, name = "user_id") Long userIdSnake,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return dataService.creatorApplications(status, firstNonNull(userId, userIdSnake), keyword, page, size);
    }

    @GetMapping("/creator-applications/{id}")
    public AdminDataService.CreatorApplicationRow creatorApplication(@PathVariable long id) {
        return dataService.creatorApplication(id);
    }

    @PostMapping("/creator-applications/{id}/approve")
    public AdminDataService.CreatorApplicationRow approveCreatorApplication(
            @PathVariable long id,
            @RequestBody(required = false) CreatorApplicationReviewRequest body,
            Principal principal,
            HttpServletRequest request
    ) {
        return dataService.approveCreatorApplication(
                id,
                body == null ? null : body.reviewNote(),
                adminPhone(principal),
                request);
    }

    @PostMapping("/creator-applications/{id}/reject")
    public AdminDataService.CreatorApplicationRow rejectCreatorApplication(
            @PathVariable long id,
            @RequestBody(required = false) CreatorApplicationReviewRequest body,
            Principal principal,
            HttpServletRequest request
    ) {
        return dataService.rejectCreatorApplication(
                id,
                body == null ? null : body.reviewNote(),
                adminPhone(principal),
                request);
    }

    private String adminPhone(Principal principal) {
        return principal == null ? null : principal.getName();
    }

    private Long firstNonNull(Long first, Long fallback) {
        return first != null ? first : fallback;
    }

    public record CreatorStatusRequest(Boolean enabled, Boolean aiTreasureEngineer) {
        boolean enabledValue() {
            return enabled != null ? enabled : Boolean.TRUE.equals(aiTreasureEngineer);
        }
    }

    public record CreatorProgramConfigRequest(
            Integer creatorShareBps,
            Integer accessFeeCreatorShareBps,
            Integer revenueUnitLychee,
            Integer revenueCentsPerUnit,
            Integer costUnitLychee,
            Integer costCentsPerUnit
    ) {
    }

    public record CreatorPayoutRequest(
            long creatorUserId,
            Long amountCents,
            String externalTradeNo,
            String note
    ) {
    }

    public record CreatorApplicationReviewRequest(String reviewNote) {
    }

    public record CreatorPayoutRequestPayRequest(String externalTradeNo, String note) {
    }

    public record CreatorPayoutRequestRejectRequest(String reviewNote) {
    }
}
