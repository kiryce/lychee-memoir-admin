package cn.lycheememoir.admin.controller;

import cn.lycheememoir.admin.service.AdminDataService;
import cn.lycheememoir.admin.service.AdminOssStorageService;
import cn.lycheememoir.admin.service.PageResult;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.server.ResponseStatusException;

@Controller
public class AdminPageController {

    private final AdminDataService dataService;
    private final AdminOssStorageService storageService;

    @Value("${admin.features.work-scores:false}")
    private boolean workScoresEnabled;

    public AdminPageController(AdminDataService dataService,
                               AdminOssStorageService storageService) {
        this.dataService = dataService;
        this.storageService = storageService;
    }

    @GetMapping("/")
    public String root() {
        return "redirect:/dashboard";
    }

    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        model.addAttribute("pageTitle", "仪表盘");
        model.addAttribute("dashboard", dataService.dashboard());
        return "dashboard";
    }

    @GetMapping("/posts")
    public String posts(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false, name = "content_type") String contentType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "帖子审核");
        model.addAttribute("posts", dataService.posts(status, keyword, contentType, page, size));
        model.addAttribute("statuses", dataService.postStatuses());
        model.addAttribute("contentTypes", dataService.postContentTypes());
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("contentType", contentType);
        return "posts";
    }

    @GetMapping("/posts/{postId}")
    public String postDetail(@PathVariable long postId, Model model) {
        model.addAttribute("pageTitle", "帖子详情");
        model.addAttribute("post", dataService.postDetail(postId));
        model.addAttribute("aiToolCategories", dataService.aiToolCategories());
        return "post-detail";
    }

    @PostMapping("/posts/{postId}/approve")
    public String approvePost(@PathVariable long postId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.approvePost(postId, adminPhone(principal), request), "帖子已通过", "/posts/" + postId);
    }

    @PostMapping("/posts/{postId}/reject")
    public String rejectPost(
            @PathVariable long postId,
            @RequestParam String reason,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra, () -> dataService.rejectPost(postId, reason, adminPhone(principal), request), "帖子已拒绝", "/posts/" + postId);
    }

    @PostMapping("/posts/{postId}/feature")
    public String featurePost(
            @PathVariable long postId,
            @RequestParam(required = false, name = "featured_sort_order") Integer featuredSortOrder,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.featurePost(postId, featuredSortOrder, adminPhone(principal), request),
                "AI 工具帖子已设为精选",
                "/posts/" + postId);
    }

    @PostMapping("/posts/{postId}/unfeature")
    public String unfeaturePost(@PathVariable long postId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> dataService.unfeaturePost(postId, adminPhone(principal), request),
                "AI 工具帖子已取消精选",
                "/posts/" + postId);
    }

    @PostMapping("/posts/{postId}/delete")
    public String deletePost(@PathVariable long postId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.deletePost(postId, adminPhone(principal), request), "帖子已删除", "/posts");
    }

    @GetMapping("/users")
    public String users(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean disabled,
            @RequestParam(defaultValue = "false", name = "include_deleted") boolean includeDeleted,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "用户管理");
        model.addAttribute("users", dataService.users(keyword, disabled, includeDeleted, page, size));
        model.addAttribute("keyword", keyword);
        model.addAttribute("disabled", disabled);
        model.addAttribute("includeDeleted", includeDeleted);
        return "users";
    }

    @GetMapping("/invite-codes")
    public String inviteCodes(
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "邀请码管理");
        model.addAttribute("inviteCodes", dataService.inviteCodes(enabled, keyword, page, size));
        model.addAttribute("enabled", enabled);
        model.addAttribute("keyword", keyword);
        return "invite-codes";
    }

    @GetMapping("/referrals")
    public String referrals(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "好友邀请记录");
        model.addAttribute("referrals", dataService.referrals(status, keyword, page, size));
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        return "referrals";
    }

    @PostMapping("/invite-codes")
    public String createInviteCode(
            @RequestParam String code,
            @RequestParam(defaultValue = "true") boolean enabled,
            @RequestParam(required = false) String note,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.createInviteCode(code, enabled, note, adminPhone(principal), request),
                "邀请码已创建",
                "/invite-codes");
    }

    @PostMapping("/invite-codes/{id}")
    public String updateInviteCode(
            @PathVariable long id,
            @RequestParam String code,
            @RequestParam(defaultValue = "false") boolean enabled,
            @RequestParam(required = false) String note,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.updateInviteCode(id, code, enabled, note, adminPhone(principal), request),
                "邀请码已更新",
                "/invite-codes");
    }

    @GetMapping("/users/{userId}")
    public String userDetail(@PathVariable long userId, Model model) {
        model.addAttribute("pageTitle", "用户详情");
        model.addAttribute("user", dataService.userDetail(userId));
        model.addAttribute("lycheeLedger", dataService.userLycheeLedger(userId));
        return "user-detail";
    }

    @PostMapping("/users/{userId}/ban")
    public String banUser(@PathVariable long userId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.banUser(userId, adminPhone(principal), request), "用户已封禁", "/users/" + userId);
    }

    @PostMapping("/users/{userId}/unban")
    public String unbanUser(@PathVariable long userId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.unbanUser(userId, adminPhone(principal), request), "用户已解封", "/users/" + userId);
    }

    @PostMapping("/users/{userId}/lychee-adjustments")
    public String adjustUserLychee(
            @PathVariable long userId,
            @RequestParam(name = "amount_delta", required = false) Integer amountDelta,
            @RequestParam(name = "permanent_delta", required = false) Integer permanentDelta,
            @RequestParam(name = "daily_delta", required = false) Integer dailyDelta,
            @RequestParam String reason,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.adjustUserLychee(userId, amountDelta, permanentDelta, dailyDelta, reason, adminPhone(principal), request),
                "荔枝余额已调整",
                "/users/" + userId);
    }

    @PostMapping("/users/{userId}/creator-status")
    public String updateCreatorStatus(
            @PathVariable long userId,
            @RequestParam(defaultValue = "false", name = "enabled") boolean enabled,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.updateCreatorStatus(userId, enabled, adminPhone(principal), request),
                enabled ? "已设为 AI 宝藏工程师" : "已取消 AI 宝藏工程师",
                "/users/" + userId);
    }

    @GetMapping("/creator-applications")
    public String creatorApplications(
            @RequestParam(required = false) String status,
            @RequestParam(required = false, name = "user_id") Long userId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        String resolvedStatus = status == null ? "PENDING" : status;
        model.addAttribute("pageTitle", "创作者申请审核");
        model.addAttribute("applications", dataService.creatorApplications(resolvedStatus, userId, keyword, page, size));
        model.addAttribute("status", resolvedStatus);
        model.addAttribute("userId", userId);
        model.addAttribute("keyword", keyword);
        return "creator-applications";
    }

    @GetMapping("/creator-applications/{id}")
    public String creatorApplicationDetail(@PathVariable long id, Model model) {
        model.addAttribute("pageTitle", "创作者申请详情");
        model.addAttribute("application", dataService.creatorApplication(id));
        return "creator-application-detail";
    }

    @GetMapping("/reports")
    public String reports(
            @RequestParam(required = false) String status,
            @RequestParam(required = false, name = "target_type") String targetType,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        String resolvedStatus = status == null ? "PENDING" : status;
        model.addAttribute("pageTitle", "用户举报处理");
        model.addAttribute("reports", dataService.userReports(resolvedStatus, targetType, keyword, page, size));
        model.addAttribute("status", resolvedStatus);
        model.addAttribute("targetType", targetType);
        model.addAttribute("keyword", keyword);
        return "reports";
    }

    @GetMapping("/reports/{id}")
    public String reportDetail(@PathVariable long id, Model model) {
        model.addAttribute("pageTitle", "举报详情");
        model.addAttribute("report", dataService.userReport(id));
        return "report-detail";
    }

    @PostMapping("/reports/{id}/review")
    public String reviewReport(
            @PathVariable long id,
            @RequestParam String status,
            @RequestParam(required = false, name = "review_note") String reviewNote,
            @RequestParam(required = false, name = "age_rating") String ageRating,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra, () -> dataService.reviewUserReport(id, status, reviewNote, ageRating,
                        adminPhone(principal), request),
                "举报处理结果已保存", "/reports/" + id);
    }

    @PostMapping("/reports/{id}/snapshot/disable")
    public String disableReportedSnapshot(
            @PathVariable long id,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra, () -> dataService.disableReportedSnapshot(id, adminPhone(principal), request),
                "分享内容已禁用", "/reports/" + id);
    }

    @PostMapping("/creator-applications/{id}/approve")
    public String approveCreatorApplication(
            @PathVariable long id,
            @RequestParam(required = false, name = "review_note") String reviewNote,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.approveCreatorApplication(id, reviewNote, adminPhone(principal), request),
                "创作者申请已通过，用户已获得创作者身份",
                "/creator-applications/" + id);
    }

    @PostMapping("/creator-applications/{id}/reject")
    public String rejectCreatorApplication(
            @PathVariable long id,
            @RequestParam(name = "review_note") String reviewNote,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        if (reviewNote == null || reviewNote.isBlank()) {
            ra.addFlashAttribute("error", "拒绝申请时必须填写原因");
            return "redirect:/creator-applications/" + id;
        }
        return action(ra,
                () -> dataService.rejectCreatorApplication(id, reviewNote, adminPhone(principal), request),
                "创作者申请已拒绝",
                "/creator-applications/" + id);
    }

    @GetMapping("/feedback")
    public String feedback(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "用户反馈");
        model.addAttribute("feedbackPage", dataService.feedback(status, keyword, page, size));
        model.addAttribute("statuses", dataService.feedbackStatuses());
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        return "feedback";
    }

    @GetMapping("/feedback/{feedbackId}")
    public String feedbackDetail(@PathVariable long feedbackId, Model model) {
        model.addAttribute("pageTitle", "反馈详情");
        model.addAttribute("feedback", dataService.feedbackDetail(feedbackId));
        model.addAttribute("statuses", dataService.feedbackStatuses());
        return "feedback-detail";
    }

    @PostMapping("/feedback/{feedbackId}/status")
    public String updateFeedback(
            @PathVariable long feedbackId,
            @RequestParam String status,
            @RequestParam(required = false, name = "handler_note") String handlerNote,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra, () -> dataService.updateFeedback(feedbackId, status, handlerNote, adminPhone(principal), request), "反馈已更新", "/feedback/" + feedbackId);
    }

    @GetMapping("/comments")
    public String comments(
            @RequestParam(required = false, name = "post_id") Long postId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "评论管理");
        model.addAttribute("comments", dataService.comments(postId, status, keyword, page, size));
        model.addAttribute("statuses", dataService.commentStatuses());
        model.addAttribute("postId", postId);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        return "comments";
    }

    @GetMapping("/moderation")
    public String moderation(
            @RequestParam(required = false, name = "target_type") String targetType,
            @RequestParam(required = false) String decision,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "机器审核");
        model.addAttribute("records", dataService.moderation(targetType, decision, keyword, page, size));
        model.addAttribute("targetTypes", dataService.moderationTargetTypes());
        model.addAttribute("decisions", dataService.moderationDecisions());
        model.addAttribute("targetType", targetType);
        model.addAttribute("decision", decision);
        model.addAttribute("keyword", keyword);
        return "moderation";
    }

    @PostMapping("/comments/{commentId}/approve")
    public String approveComment(@PathVariable long commentId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.approveComment(commentId, adminPhone(principal), request), "评论已通过", "/comments");
    }

    @PostMapping("/comments/{commentId}/reject")
    public String rejectComment(
            @PathVariable long commentId,
            @RequestParam String reason,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra, () -> dataService.rejectComment(commentId, reason, adminPhone(principal), request), "评论已拒绝", "/comments");
    }

    @PostMapping("/comments/{commentId}/delete")
    public String deleteComment(@PathVariable long commentId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.deleteComment(commentId, adminPhone(principal), request), "评论已删除", "/comments");
    }

    @GetMapping("/activities")
    public String activities(
            @RequestParam(required = false) String stage,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "活动历史");
        model.addAttribute("activities", dataService.activities(stage, keyword, page, size));
        model.addAttribute("stages", dataService.activityStages());
        model.addAttribute("stage", stage);
        model.addAttribute("keyword", keyword);
        return "activities";
    }

    @GetMapping("/activities/new")
    public String newActivity(Model model) {
        model.addAttribute("pageTitle", "新建活动");
        model.addAttribute("stages", dataService.activityStages());
        model.addAttribute("activityBasePath", "/activities");
        return "activity-detail";
    }

    @PostMapping("/activities")
    public String createActivity(
            @RequestParam(name = "public_id") String publicId,
            @RequestParam String title,
            @RequestParam(required = false, name = "short_title") String shortTitle,
            @RequestParam(required = false) String season,
            @RequestParam(required = false) String theme,
            @RequestParam(required = false) String slogan,
            @RequestParam String stage,
            @RequestParam(required = false, name = "stage_label") String stageLabel,
            @RequestParam(required = false, name = "participant_limit") Integer participantLimit,
            @RequestParam(defaultValue = "1", name = "max_submissions_per_user") Integer maxSubmissionsPerUser,
            @RequestParam(defaultValue = "false", name = "registration_enabled") boolean registrationEnabled,
            @RequestParam(defaultValue = "false", name = "submission_enabled") boolean submissionEnabled,
            @RequestParam(defaultValue = "false", name = "voting_enabled") boolean votingEnabled,
            @RequestParam(required = false, name = "poster_url") String posterUrl,
            @RequestParam(required = false, name = "group_qr_url") String groupQrUrl,
            @RequestParam(required = false, name = "qa_group_qr_url") String qaGroupQrUrl,
            @RequestParam(required = false, name = "claim_qr_url") String claimQrUrl,
            @RequestParam(required = false, name = "claim_note") String claimNote,
            @RequestParam(required = false, name = "content_html") String contentHtml,
            @RequestParam(required = false, name = "prizes_json") String prizesJson,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        try {
            long activityId = dataService.createActivity(
                    publicId, title, shortTitle, season, theme, slogan, stage, stageLabel,
                    participantLimit, maxSubmissionsPerUser,
                    registrationEnabled, submissionEnabled, votingEnabled,
                    posterUrl, groupQrUrl, qaGroupQrUrl, claimQrUrl, claimNote,
                    contentHtml, prizesJson, adminPhone(principal), request);
            ra.addFlashAttribute("message", "活动已创建");
            return "redirect:/activities/" + activityId;
        } catch (RuntimeException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return "redirect:/activities/new";
        }
    }

    @GetMapping("/activities/{activityId}")
    public String activityDetail(@PathVariable long activityId, Model model) {
        model.addAttribute("pageTitle", "活动详情");
        model.addAttribute("activityDashboard", dataService.activityDashboard(activityId));
        model.addAttribute("activityBasePath", "/activities/" + activityId);
        model.addAttribute("stages", dataService.activityStages());
        return "activity-detail";
    }

    @PostMapping("/activities/{activityId}")
    public String updateActivityById(
            @PathVariable long activityId,
            @RequestParam String title,
            @RequestParam(required = false, name = "short_title") String shortTitle,
            @RequestParam(required = false) String season,
            @RequestParam(required = false) String theme,
            @RequestParam(required = false) String slogan,
            @RequestParam String stage,
            @RequestParam(required = false, name = "stage_label") String stageLabel,
            @RequestParam(required = false, name = "participant_limit") Integer participantLimit,
            @RequestParam(defaultValue = "1", name = "max_submissions_per_user") Integer maxSubmissionsPerUser,
            @RequestParam(defaultValue = "false", name = "registration_enabled") boolean registrationEnabled,
            @RequestParam(defaultValue = "false", name = "submission_enabled") boolean submissionEnabled,
            @RequestParam(defaultValue = "false", name = "voting_enabled") boolean votingEnabled,
            @RequestParam(required = false, name = "poster_url") String posterUrl,
            @RequestParam(required = false, name = "group_qr_url") String groupQrUrl,
            @RequestParam(required = false, name = "qa_group_qr_url") String qaGroupQrUrl,
            @RequestParam(required = false, name = "claim_qr_url") String claimQrUrl,
            @RequestParam(required = false, name = "claim_note") String claimNote,
            @RequestParam(required = false, name = "content_html") String contentHtml,
            @RequestParam(required = false, name = "prizes_json") String prizesJson,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.updateActivity(
                        activityId, title, shortTitle, season, theme, slogan, stage, stageLabel,
                        participantLimit, maxSubmissionsPerUser,
                        registrationEnabled, submissionEnabled, votingEnabled,
                        posterUrl, groupQrUrl, qaGroupQrUrl, claimQrUrl, claimNote,
                        contentHtml, prizesJson, adminPhone(principal), request),
                "活动配置已保存",
                "/activities/" + activityId);
    }

    @GetMapping("/activity")
    public String activity(Model model) {
        model.addAttribute("pageTitle", "活动管理");
        model.addAttribute("activityDashboard", dataService.activityDashboard());
        model.addAttribute("activityBasePath", "/activity");
        model.addAttribute("stages", dataService.activityStages());
        return "activity-detail";
    }

    @PostMapping("/activity")
    public String updateActivity(
            @RequestParam String title,
            @RequestParam(required = false, name = "short_title") String shortTitle,
            @RequestParam(required = false) String season,
            @RequestParam(required = false) String theme,
            @RequestParam(required = false) String slogan,
            @RequestParam String stage,
            @RequestParam(required = false, name = "stage_label") String stageLabel,
            @RequestParam(required = false, name = "participant_limit") Integer participantLimit,
            @RequestParam(defaultValue = "1", name = "max_submissions_per_user") Integer maxSubmissionsPerUser,
            @RequestParam(defaultValue = "false", name = "registration_enabled") boolean registrationEnabled,
            @RequestParam(defaultValue = "false", name = "submission_enabled") boolean submissionEnabled,
            @RequestParam(defaultValue = "false", name = "voting_enabled") boolean votingEnabled,
            @RequestParam(required = false, name = "poster_url") String posterUrl,
            @RequestParam(required = false, name = "group_qr_url") String groupQrUrl,
            @RequestParam(required = false, name = "qa_group_qr_url") String qaGroupQrUrl,
            @RequestParam(required = false, name = "claim_qr_url") String claimQrUrl,
            @RequestParam(required = false, name = "claim_note") String claimNote,
            @RequestParam(required = false, name = "content_html") String contentHtml,
            @RequestParam(required = false, name = "prizes_json") String prizesJson,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.updateActivity(
                        title, shortTitle, season, theme, slogan, stage, stageLabel,
                        participantLimit, maxSubmissionsPerUser,
                        registrationEnabled, submissionEnabled, votingEnabled,
                        posterUrl, groupQrUrl, qaGroupQrUrl, claimQrUrl, claimNote,
                        contentHtml, prizesJson, adminPhone(principal), request),
                "活动配置已保存",
                "/activity");
    }

    @PostMapping("/activity/images")
    public String uploadDefaultActivityImage(
            @RequestParam String field,
            @RequestParam("file") MultipartFile file,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        try {
            AdminDataService.ActivityDashboard dashboard = dataService.activityDashboard();
            AdminOssStorageService.StoredAsset stored = storageService.uploadActivityImage(file.getBytes(), file.getOriginalFilename());
            dataService.updateActivityImage(dashboard.activity().id(), field, stored.url(), adminPhone(principal), request);
            ra.addFlashAttribute("message", "活动图片已上传：" + stored.url());
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/activity";
    }

    @PostMapping("/activities/{activityId}/images")
    public String uploadActivityImage(
            @PathVariable long activityId,
            @RequestParam String field,
            @RequestParam("file") MultipartFile file,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        try {
            AdminOssStorageService.StoredAsset stored = storageService.uploadActivityImage(file.getBytes(), file.getOriginalFilename());
            dataService.updateActivityImage(activityId, field, stored.url(), adminPhone(principal), request);
            ra.addFlashAttribute("message", "活动图片已上传：" + stored.url());
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/activities/" + activityId;
    }

    @GetMapping("/activity/registrations")
    public String activityRegistrations(
            @RequestParam(required = false, name = "participation_mode") String participationMode,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "活动报名");
        model.addAttribute("activityDashboard", dataService.activityDashboard());
        model.addAttribute("activityBasePath", "/activity");
        model.addAttribute("registrations", dataService.activityRegistrations(participationMode, status, keyword, page, size));
        model.addAttribute("modes", dataService.activityParticipationModes());
        model.addAttribute("statuses", dataService.activityRegistrationStatuses());
        model.addAttribute("participationMode", participationMode);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        return "activity-registrations";
    }

    @GetMapping("/activities/{activityId}/registrations")
    public String activityRegistrationsById(
            @PathVariable long activityId,
            @RequestParam(required = false, name = "participation_mode") String participationMode,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "活动报名");
        model.addAttribute("activityDashboard", dataService.activityDashboard(activityId));
        model.addAttribute("activityBasePath", "/activities/" + activityId);
        model.addAttribute("registrations", dataService.activityRegistrations(activityId, participationMode, status, keyword, page, size));
        model.addAttribute("modes", dataService.activityParticipationModes());
        model.addAttribute("statuses", dataService.activityRegistrationStatuses());
        model.addAttribute("participationMode", participationMode);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        return "activity-registrations";
    }

    @PostMapping("/activity/registrations/{registrationId}")
    public String updateActivityRegistration(
            @PathVariable long registrationId,
            @RequestParam String nickname,
            @RequestParam String wechat,
            @RequestParam(name = "participation_mode") String participationMode,
            @RequestParam(required = false, name = "project_idea") String projectIdea,
            @RequestParam String status,
            @RequestParam(required = false, name = "admin_note") String adminNote,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.updateActivityRegistration(registrationId, nickname, wechat, participationMode, projectIdea,
                        status, adminNote, adminPhone(principal), request),
                "报名记录已更新",
                "/activity/registrations");
    }

    @PostMapping("/activities/{activityId}/registrations/{registrationId}")
    public String updateActivityRegistrationById(
            @PathVariable long activityId,
            @PathVariable long registrationId,
            @RequestParam String nickname,
            @RequestParam String wechat,
            @RequestParam(name = "participation_mode") String participationMode,
            @RequestParam(required = false, name = "project_idea") String projectIdea,
            @RequestParam String status,
            @RequestParam(required = false, name = "admin_note") String adminNote,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> {
                    dataService.requireActivityRegistration(activityId, registrationId);
                    dataService.updateActivityRegistration(registrationId, nickname, wechat, participationMode, projectIdea,
                        status, adminNote, adminPhone(principal), request);
                },
                "报名记录已更新",
                "/activities/" + activityId + "/registrations");
    }

    @GetMapping("/activity/submissions")
    public String activitySubmissions(
            @RequestParam(required = false) String status,
            @RequestParam(required = false, name = "source_type") String sourceType,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "false", name = "award_only") boolean awardOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "活动投稿");
        model.addAttribute("activityDashboard", dataService.activityDashboard());
        model.addAttribute("activityBasePath", "/activity");
        model.addAttribute("submissions", dataService.activitySubmissions(status, sourceType, keyword, awardOnly, page, size));
        model.addAttribute("statuses", dataService.activitySubmissionStatuses());
        model.addAttribute("sourceTypes", dataService.activitySubmissionSourceTypes());
        model.addAttribute("status", status);
        model.addAttribute("sourceType", sourceType);
        model.addAttribute("keyword", keyword);
        model.addAttribute("awardOnly", awardOnly);
        return "activity-submissions";
    }

    @GetMapping("/activities/{activityId}/submissions")
    public String activitySubmissionsById(
            @PathVariable long activityId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false, name = "source_type") String sourceType,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "false", name = "award_only") boolean awardOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "活动投稿");
        model.addAttribute("activityDashboard", dataService.activityDashboard(activityId));
        model.addAttribute("activityBasePath", "/activities/" + activityId);
        model.addAttribute("submissions", dataService.activitySubmissions(activityId, status, sourceType, keyword, awardOnly, page, size));
        model.addAttribute("statuses", dataService.activitySubmissionStatuses());
        model.addAttribute("sourceTypes", dataService.activitySubmissionSourceTypes());
        model.addAttribute("status", status);
        model.addAttribute("sourceType", sourceType);
        model.addAttribute("keyword", keyword);
        model.addAttribute("awardOnly", awardOnly);
        return "activity-submissions";
    }

    @PostMapping("/activity/submissions/{submissionId}/approve")
    public String approveActivitySubmission(@PathVariable long submissionId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> dataService.approveActivitySubmission(submissionId, adminPhone(principal), request),
                "活动投稿已通过",
                "/activity/submissions");
    }

    @PostMapping("/activities/{activityId}/submissions/{submissionId}/approve")
    public String approveActivitySubmissionById(@PathVariable long activityId, @PathVariable long submissionId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> {
                    dataService.requireActivitySubmission(activityId, submissionId);
                    dataService.approveActivitySubmission(submissionId, adminPhone(principal), request);
                },
                "活动投稿已通过",
                "/activities/" + activityId + "/submissions");
    }

    @PostMapping("/activity/submissions/{submissionId}/reject")
    public String rejectActivitySubmission(
            @PathVariable long submissionId,
            @RequestParam(required = false) String reason,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.rejectActivitySubmission(submissionId, reason, adminPhone(principal), request),
                "活动投稿已拒绝",
                "/activity/submissions");
    }

    @PostMapping("/activities/{activityId}/submissions/{submissionId}/reject")
    public String rejectActivitySubmissionById(
            @PathVariable long activityId,
            @PathVariable long submissionId,
            @RequestParam(required = false) String reason,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> {
                    dataService.requireActivitySubmission(activityId, submissionId);
                    dataService.rejectActivitySubmission(submissionId, reason, adminPhone(principal), request);
                },
                "活动投稿已拒绝",
                "/activities/" + activityId + "/submissions");
    }

    @PostMapping("/activity/submissions/{submissionId}/update")
    public String updateActivitySubmission(
            @PathVariable long submissionId,
            @RequestParam String status,
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String excerpt,
            @RequestParam(required = false, name = "review_suggestion") String reviewSuggestion,
            @RequestParam(required = false, name = "admin_note") String adminNote,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.updateActivitySubmission(submissionId, status, title, excerpt, reviewSuggestion,
                        adminNote, adminPhone(principal), request),
                "活动投稿已更新",
                "/activity/submissions");
    }

    @PostMapping("/activities/{activityId}/submissions/{submissionId}/update")
    public String updateActivitySubmissionById(
            @PathVariable long activityId,
            @PathVariable long submissionId,
            @RequestParam String status,
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String excerpt,
            @RequestParam(required = false, name = "review_suggestion") String reviewSuggestion,
            @RequestParam(required = false, name = "admin_note") String adminNote,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> {
                    dataService.requireActivitySubmission(activityId, submissionId);
                    dataService.updateActivitySubmission(submissionId, status, title, excerpt, reviewSuggestion,
                        adminNote, adminPhone(principal), request);
                },
                "活动投稿已更新",
                "/activities/" + activityId + "/submissions");
    }

    @GetMapping("/activity/awards")
    public String activityAwards(Model model) {
        model.addAttribute("pageTitle", "活动奖项");
        model.addAttribute("awardsData", dataService.activityAwards());
        model.addAttribute("activityBasePath", "/activity");
        model.addAttribute("awardTypes", dataService.activityAwardTypes());
        model.addAttribute("claimStatuses", dataService.activityClaimStatuses());
        return "activity-awards";
    }

    @GetMapping("/activities/{activityId}/awards")
    public String activityAwardsById(@PathVariable long activityId, Model model) {
        model.addAttribute("pageTitle", "活动奖项");
        model.addAttribute("awardsData", dataService.activityAwards(activityId));
        model.addAttribute("activityBasePath", "/activities/" + activityId);
        model.addAttribute("awardTypes", dataService.activityAwardTypes());
        model.addAttribute("claimStatuses", dataService.activityClaimStatuses());
        return "activity-awards";
    }

    @PostMapping("/activity/awards/save")
    public String saveActivityAward(
            @RequestParam(required = false, name = "award_id") Long awardId,
            @RequestParam(name = "submission_id") long submissionId,
            @RequestParam(name = "award_type") String awardType,
            @RequestParam(required = false, name = "award_rank") Integer awardRank,
            @RequestParam(name = "award_title") String awardTitle,
            @RequestParam(required = false, name = "prize_value") String prizeValue,
            @RequestParam(required = false, name = "judge_score") Integer judgeScore,
            @RequestParam(required = false, name = "judge_note") String judgeNote,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.saveActivityAward(awardId, submissionId, awardType, awardRank, awardTitle,
                        prizeValue, judgeScore, judgeNote, adminPhone(principal), request),
                "奖项已保存",
                "/activity/awards");
    }

    @PostMapping("/activities/{activityId}/awards/save")
    public String saveActivityAwardById(
            @PathVariable long activityId,
            @RequestParam(required = false, name = "award_id") Long awardId,
            @RequestParam(name = "submission_id") long submissionId,
            @RequestParam(name = "award_type") String awardType,
            @RequestParam(required = false, name = "award_rank") Integer awardRank,
            @RequestParam(name = "award_title") String awardTitle,
            @RequestParam(required = false, name = "prize_value") String prizeValue,
            @RequestParam(required = false, name = "judge_score") Integer judgeScore,
            @RequestParam(required = false, name = "judge_note") String judgeNote,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.saveActivityAward(activityId, awardId, submissionId, awardType, awardRank, awardTitle,
                        prizeValue, judgeScore, judgeNote, adminPhone(principal), request),
                "奖项已保存",
                "/activities/" + activityId + "/awards");
    }

    @PostMapping("/activity/awards/{awardId}/delete")
    public String deleteActivityAward(@PathVariable long awardId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> dataService.deleteActivityAward(awardId, adminPhone(principal), request),
                "奖项已删除",
                "/activity/awards");
    }

    @PostMapping("/activities/{activityId}/awards/{awardId}/delete")
    public String deleteActivityAwardById(@PathVariable long activityId, @PathVariable long awardId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> {
                    dataService.requireActivityAward(activityId, awardId);
                    dataService.deleteActivityAward(awardId, adminPhone(principal), request);
                },
                "奖项已删除",
                "/activities/" + activityId + "/awards");
    }

    @PostMapping("/activity/awards/publish")
    public String publishActivityAwards(Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> dataService.publishActivityAwards(adminPhone(principal), request),
                "获奖结果已发布",
                "/activity/awards");
    }

    @PostMapping("/activities/{activityId}/awards/publish")
    public String publishActivityAwardsById(@PathVariable long activityId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> dataService.publishActivityAwards(activityId, adminPhone(principal), request),
                "获奖结果已发布",
                "/activities/" + activityId + "/awards");
    }

    @PostMapping("/activity/awards/sync-featured")
    public String syncActivityFeatured(Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> dataService.syncActivityFeatured(adminPhone(principal), request),
                "获奖作品已标记为精选同步",
                "/activity/awards");
    }

    @PostMapping("/activities/{activityId}/awards/sync-featured")
    public String syncActivityFeaturedById(@PathVariable long activityId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> dataService.syncActivityFeatured(activityId, adminPhone(principal), request),
                "获奖作品已标记为精选同步",
                "/activities/" + activityId + "/awards");
    }

    @PostMapping("/activity/awards/{awardId}/claim")
    public String updateActivityAwardClaim(
            @PathVariable long awardId,
            @RequestParam(name = "claim_status") String claimStatus,
            @RequestParam(required = false, name = "claim_note") String claimNote,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.updateAwardClaim(awardId, claimStatus, claimNote, adminPhone(principal), request),
                "领奖状态已更新",
                "/activity/awards");
    }

    @PostMapping("/activities/{activityId}/awards/{awardId}/claim")
    public String updateActivityAwardClaimById(
            @PathVariable long activityId,
            @PathVariable long awardId,
            @RequestParam(name = "claim_status") String claimStatus,
            @RequestParam(required = false, name = "claim_note") String claimNote,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> {
                    dataService.requireActivityAward(activityId, awardId);
                    dataService.updateAwardClaim(awardId, claimStatus, claimNote, adminPhone(principal), request);
                },
                "领奖状态已更新",
                "/activities/" + activityId + "/awards");
    }

    @GetMapping("/billing")
    public String billing(
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            Model model
    ) {
        model.addAttribute("pageTitle", "订阅账本");
        model.addAttribute("summary", dataService.billingSummary(from, to));
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        return "billing-ledger";
    }

    @GetMapping("/analytics")
    public String analytics(
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false, name = "event_name") String eventName,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        LocalDate today = LocalDate.now();
        model.addAttribute("pageTitle", "商业闭环分析");
        model.addAttribute("analytics", dataService.behaviorAnalytics(from, to, eventName, keyword, page, size));
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("eventName", eventName);
        model.addAttribute("keyword", keyword);
        model.addAttribute("quickTo", today.toString());
        model.addAttribute("quickFrom7", today.minusDays(6).toString());
        model.addAttribute("quickFrom14", today.minusDays(13).toString());
        model.addAttribute("quickFrom30", today.minusDays(29).toString());
        return "analytics";
    }

    @GetMapping("/homepage-works")
    public String homepageWorks(
            @RequestParam(defaultValue = "szu", name = "campus_id") String campusId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        AdminDataService.HomepageWorks configuration = dataService.homepageWorks(campusId);
        PageResult<AdminDataService.HomepageCandidateRow> candidates =
                dataService.homepageWorkCandidates(campusId, keyword, page, size);
        List<AdminDataService.HomepageCandidateRow> selectableWorks =
                dataService.homepageWorkCandidates(campusId, null, 0, 100).items();
        List<Long> recommendationIds = new ArrayList<>(Collections.nCopies(4, null));
        for (int index = 0; index < Math.min(4, configuration.recommendations().size()); index++) {
            recommendationIds.set(index, configuration.recommendations().get(index).postId());
        }
        model.addAttribute("pageTitle", "首页编排");
        model.addAttribute("configuration", configuration);
        model.addAttribute("candidates", candidates);
        model.addAttribute("selectableWorks", selectableWorks);
        model.addAttribute("featuredPostId", configuration.todayFeatured() == null ? null : configuration.todayFeatured().postId());
        model.addAttribute("recommendationIds", recommendationIds);
        model.addAttribute("campusId", configuration.campusId());
        model.addAttribute("keyword", keyword);
        return "homepage-works";
    }

    @PostMapping("/homepage-works")
    public String updateHomepageWorks(
            @RequestParam(defaultValue = "szu", name = "campus_id") String campusId,
            @RequestParam(name = "today_featured_post_id") Long todayFeaturedPostId,
            @RequestParam(name = "recommended_post_ids") List<Long> recommendedPostIds,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra, () -> dataService.updateHomepageWorks(
                        campusId, todayFeaturedPostId, recommendedPostIds, adminPhone(principal), request),
                "首页精选与推荐已更新", "/homepage-works?campus_id=" + campusId);
    }

    @GetMapping("/work-scores")
    public String workScores(
            @RequestParam(required = false) String status,
            @RequestParam(required = false, name = "work_type") String workType,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        requireWorkScoresEnabled();
        model.addAttribute("pageTitle", "AI 作品评分");
        model.addAttribute("config", dataService.workScoreConfig());
        model.addAttribute("summary", dataService.workScoreSummary());
        model.addAttribute("ratingTags", dataService.workScoreRatingTags());
        model.addAttribute("reviews", dataService.workScoreReviews(status, workType, keyword, page, size));
        model.addAttribute("status", status);
        model.addAttribute("workType", workType);
        model.addAttribute("keyword", keyword);
        return "work-scores";
    }

    @PostMapping("/work-scores/tags")
    public String createWorkScoreRatingTag(
            @RequestParam(name = "tag_key") String tagKey,
            @RequestParam String label,
            @RequestParam String sentiment,
            @RequestParam(defaultValue = "true") boolean enabled,
            @RequestParam(name = "sort_order", defaultValue = "0") int sortOrder,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        requireWorkScoresEnabled();
        return action(ra, () -> dataService.createWorkScoreRatingTag(
                        tagKey, label, sentiment, enabled, sortOrder, adminPhone(principal), request),
                "用户评分标签已创建", "/work-scores");
    }

    @PostMapping("/work-scores/tags/{id}")
    public String updateWorkScoreRatingTag(
            @PathVariable long id,
            @RequestParam String label,
            @RequestParam String sentiment,
            @RequestParam(defaultValue = "false") boolean enabled,
            @RequestParam(name = "sort_order", defaultValue = "0") int sortOrder,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        requireWorkScoresEnabled();
        return action(ra, () -> dataService.updateWorkScoreRatingTag(
                        id, label, sentiment, enabled, sortOrder, adminPhone(principal), request),
                "用户评分标签已更新", "/work-scores");
    }

    @GetMapping("/work-scores/{id}")
    public String workScoreReview(@PathVariable long id, Model model) {
        requireWorkScoresEnabled();
        model.addAttribute("pageTitle", "AI 作品评测详情");
        model.addAttribute("review", dataService.workScoreReview(id));
        return "work-score-review";
    }

    @PostMapping("/work-scores/config")
    public String updateWorkScoreConfig(
            @RequestParam(name = "safety_weight") int safetyWeight,
            @RequestParam(name = "cost_weight") int costWeight,
            @RequestParam(name = "reliability_weight") int reliabilityWeight,
            @RequestParam(name = "usefulness_weight") int usefulnessWeight,
            @RequestParam(name = "usability_weight") int usabilityWeight,
            @RequestParam(name = "originality_weight") int originalityWeight,
            @RequestParam(name = "ai_prior_count") int aiPriorCount,
            @RequestParam(name = "observed_cost_min_samples") int observedCostMinSamples,
            @RequestParam String model,
            @RequestParam(name = "rubric_version") String rubricVersion,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        requireWorkScoresEnabled();
        return action(ra, () -> dataService.updateWorkScoreConfig(safetyWeight, costWeight, reliabilityWeight,
                        usefulnessWeight, usabilityWeight, originalityWeight, aiPriorCount, observedCostMinSamples,
                        model, rubricVersion, adminPhone(principal), request),
                "评分配置已保存，新配置仅用于之后创建或显式重跑的评测", "/work-scores");
    }

    @PostMapping("/work-scores/{id}/rerun")
    public String rerunWorkScoreReview(
            @PathVariable long id,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        requireWorkScoresEnabled();
        return action(ra, () -> dataService.rerunWorkScoreReview(id, adminPhone(principal), request),
                "评测任务已按当前配置重新排队", "/work-scores");
    }

    @PostMapping("/work-scores/rerun-all")
    public String rerunAllWorkScores(Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        requireWorkScoresEnabled();
        return action(ra, () -> dataService.rerunAllCurrentWorkScores(adminPhone(principal), request),
                "当前版本作品已按最新配置批量排队", "/work-scores");
    }

    private void requireWorkScoresEnabled() {
        if (!workScoresEnabled) {
            throw new ResponseStatusException(HttpStatus.GONE, "应用评分后台已关闭");
        }
    }

    @GetMapping("/creator-program")
    public String creatorProgram(
            @RequestParam(required = false, name = "creator_user_id") Long creatorUserId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "0", name = "payout_page") int payoutPage,
            Model model
    ) {
        model.addAttribute("pageTitle", "创作者收益");
        model.addAttribute("config", dataService.creatorProgramConfig());
        model.addAttribute("summary", dataService.creatorRevenueSummary());
        model.addAttribute("earnings", dataService.creatorEarnings(creatorUserId, status, keyword, page, size));
        model.addAttribute("payables", dataService.creatorPayableRows());
        model.addAttribute("payouts", dataService.creatorPayouts(creatorUserId, payoutPage, size));
        model.addAttribute("statuses", dataService.creatorEarningStatuses());
        model.addAttribute("creatorUserId", creatorUserId);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        return "creator-program";
    }

    @PostMapping("/creator-program/config")
    public String updateCreatorProgramConfig(
            @RequestParam(name = "creator_share_bps") Integer creatorShareBps,
            @RequestParam(name = "access_fee_creator_share_bps") Integer accessFeeCreatorShareBps,
            @RequestParam(name = "revenue_unit_lychee") Integer revenueUnitLychee,
            @RequestParam(name = "revenue_cents_per_unit") Integer revenueCentsPerUnit,
            @RequestParam(name = "cost_unit_lychee") Integer costUnitLychee,
            @RequestParam(name = "cost_cents_per_unit") Integer costCentsPerUnit,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.updateCreatorProgramConfig(
                        creatorShareBps, accessFeeCreatorShareBps,
                        revenueUnitLychee, revenueCentsPerUnit,
                        costUnitLychee, costCentsPerUnit, adminPhone(principal), request),
                "创作者分成配置已保存",
                "/creator-program");
    }

    @PostMapping("/creator-program/payouts")
    public String createCreatorPayout(
            @RequestParam(name = "creator_user_id") long creatorUserId,
            @RequestParam(required = false, name = "amount_cents") Long amountCents,
            @RequestParam(required = false, name = "external_trade_no") String externalTradeNo,
            @RequestParam(required = false) String note,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.createCreatorPayout(
                        creatorUserId, amountCents, externalTradeNo, note, adminPhone(principal), request),
                "创作者打款已登记",
                "/creator-program");
    }

    @GetMapping("/billing/orders")
    public String paymentOrders(
            @RequestParam(required = false) String status,
            @RequestParam(required = false, name = "product_type") String productType,
            @RequestParam(required = false, name = "plan_id") String planId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "支付订单");
        model.addAttribute("orders", dataService.paymentOrders(status, productType, planId, keyword, from, to, page, size));
        model.addAttribute("statuses", dataService.paymentStatuses());
        model.addAttribute("productTypes", dataService.paymentProductTypes());
        model.addAttribute("plans", dataService.membershipPlans());
        model.addAttribute("status", status);
        model.addAttribute("productType", productType);
        model.addAttribute("planId", planId);
        model.addAttribute("keyword", keyword);
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        return "payment-orders";
    }

    @GetMapping("/billing/memberships")
    public String memberships(
            @RequestParam(required = false) String status,
            @RequestParam(required = false, name = "plan_id") String planId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "订阅会员");
        model.addAttribute("memberships", dataService.memberships(status, planId, keyword, page, size));
        model.addAttribute("statuses", dataService.membershipStatuses());
        model.addAttribute("plans", dataService.membershipPlans());
        model.addAttribute("status", status);
        model.addAttribute("planId", planId);
        model.addAttribute("keyword", keyword);
        return "memberships";
    }

    @GetMapping("/billing/lychee-ledger")
    public String lycheeLedger(
            @RequestParam(required = false, name = "user_id") Long userId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "荔枝流水");
        model.addAttribute("ledger", dataService.lycheeLedger(userId, type, keyword, page, size));
        model.addAttribute("userId", userId);
        model.addAttribute("type", type);
        model.addAttribute("keyword", keyword);
        return "lychee-ledger";
    }

    @GetMapping("/ai-usages")
    public String aiUsages(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "AI 使用记录");
        model.addAttribute("usages", dataService.aiUsages(keyword, page, size));
        model.addAttribute("keyword", keyword);
        return "ai-usages";
    }

    @GetMapping("/audit-logs")
    public String auditLogs(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "审计日志");
        model.addAttribute("logs", dataService.auditLogs(keyword, page, size));
        model.addAttribute("keyword", keyword);
        return "audit-logs";
    }

    private String action(RedirectAttributes ra, Runnable runnable, String success, String redirectUrl) {
        try {
            runnable.run();
            ra.addFlashAttribute("message", success);
        } catch (RuntimeException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:" + redirectUrl;
    }

    private String adminPhone(Principal principal) {
        return principal == null ? null : principal.getName();
    }
}
