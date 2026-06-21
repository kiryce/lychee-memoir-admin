package cn.lycheememoir.admin.controller;

import cn.lycheememoir.admin.service.AdminDataService;
import cn.lycheememoir.admin.service.AdminHtmlProjectImportService;
import cn.lycheememoir.admin.service.KnowledgeImportAdminService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class AdminPageController {

    private final AdminDataService dataService;
    private final AdminHtmlProjectImportService htmlProjectImportService;
    private final KnowledgeImportAdminService knowledgeImportAdminService;

    public AdminPageController(AdminDataService dataService,
                               AdminHtmlProjectImportService htmlProjectImportService,
                               KnowledgeImportAdminService knowledgeImportAdminService) {
        this.dataService = dataService;
        this.htmlProjectImportService = htmlProjectImportService;
        this.knowledgeImportAdminService = knowledgeImportAdminService;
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
            @RequestParam(required = false, name = "campus_id") String campusId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean template,
            @RequestParam(required = false, name = "content_type") String contentType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "帖子审核");
        model.addAttribute("posts", dataService.posts(status, campusId, keyword, template, contentType, page, size));
        model.addAttribute("template", template);
        model.addAttribute("statuses", dataService.postStatuses());
        model.addAttribute("contentTypes", dataService.postContentTypes());
        model.addAttribute("status", status);
        model.addAttribute("campusId", campusId);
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

    @GetMapping("/posts/{postId}/html-preview")
    public String postHtmlPreview(@PathVariable long postId, Model model) {
        model.addAttribute("pageTitle", "HTML 内容预览");
        model.addAttribute("post", dataService.postDetail(postId));
        return "post-html-preview";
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

    @PostMapping("/posts/{postId}/delete")
    public String deletePost(@PathVariable long postId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.deletePost(postId, adminPhone(principal), request), "帖子已删除", "/posts");
    }

    @PostMapping("/posts/{postId}/template")
    public String enableTemplate(
            @PathVariable long postId,
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String description,
            @RequestParam(defaultValue = "0", name = "sort_order") int sortOrder,
            @RequestParam(defaultValue = "false") boolean featured,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.enableHtmlTemplate(postId, title, description, sortOrder, featured, adminPhone(principal), request),
                "HTML 模板已启用",
                "/posts/" + postId);
    }

    @PostMapping("/posts/{postId}/template/disable")
    public String disablePostTemplate(@PathVariable long postId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.disableHtmlTemplate(postId, adminPhone(principal), request), "HTML 模板已取消", "/posts/" + postId);
    }

    @GetMapping("/post-updates")
    public String postUpdates(
            @RequestParam(required = false) String status,
            @RequestParam(required = false, name = "post_id") Long postId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "帖子更新审核");
        model.addAttribute("updates", dataService.postUpdates(status, postId, page, size));
        model.addAttribute("status", status);
        model.addAttribute("postId", postId);
        return "post-updates";
    }

    @GetMapping("/post-updates/{submissionId}")
    public String postUpdateDetail(@PathVariable long submissionId, Model model) {
        model.addAttribute("pageTitle", "帖子更新详情");
        model.addAttribute("update", dataService.postUpdateDetail(submissionId));
        return "post-update-detail";
    }

    @PostMapping("/post-updates/{submissionId}/approve")
    public String approvePostUpdate(@PathVariable long submissionId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.approvePostUpdate(submissionId, adminPhone(principal), request), "帖子更新已通过", "/post-updates/" + submissionId);
    }

    @PostMapping("/post-updates/{submissionId}/reject")
    public String rejectPostUpdate(
            @PathVariable long submissionId,
            @RequestParam String reason,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra, () -> dataService.rejectPostUpdate(submissionId, reason, adminPhone(principal), request), "帖子更新已拒绝", "/post-updates/" + submissionId);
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

    @GetMapping("/users/{userId}")
    public String userDetail(@PathVariable long userId, Model model) {
        model.addAttribute("pageTitle", "用户详情");
        model.addAttribute("user", dataService.userDetail(userId));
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

    @GetMapping("/places")
    public String places(
            @RequestParam(required = false, name = "campus_id") String campusId,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "地图地点");
        model.addAttribute("places", dataService.places(campusId, enabled, keyword, page, size));
        model.addAttribute("campusId", campusId);
        model.addAttribute("enabled", enabled);
        model.addAttribute("keyword", keyword);
        return "places";
    }

    @PostMapping("/places/{placeId}/enable")
    public String enablePlace(@PathVariable long placeId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.setPlaceEnabled(placeId, true, adminPhone(principal), request), "地点已启用", "/places");
    }

    @PostMapping("/places/{placeId}/disable")
    public String disablePlace(@PathVariable long placeId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.setPlaceEnabled(placeId, false, adminPhone(principal), request), "地点已停用", "/places");
    }

    @GetMapping("/knowledge/documents")
    public String knowledge(
            @RequestParam(required = false) String status,
            @RequestParam(required = false, name = "source_type") String sourceType,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "知识库文档");
        model.addAttribute("documents", dataService.knowledge(status, sourceType, keyword, page, size));
        model.addAttribute("statuses", dataService.knowledgeStatuses());
        model.addAttribute("status", status);
        model.addAttribute("sourceType", sourceType);
        model.addAttribute("keyword", keyword);
        return "knowledge";
    }

    @PostMapping("/knowledge/documents/{documentId}/status")
    public String updateKnowledgeStatus(
            @PathVariable long documentId,
            @RequestParam String status,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra, () -> dataService.setKnowledgeStatus(documentId, status, adminPhone(principal), request), "文档状态已更新", "/knowledge/documents");
    }

    @GetMapping("/knowledge/import")
    public String knowledgeImport(Model model) {
        model.addAttribute("pageTitle", "公文通导入");
        model.addAttribute("importStatus", knowledgeImportAdminService.status());
        return "knowledge-import";
    }

    @PostMapping("/knowledge/import/start")
    public String startKnowledgeImport(Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> knowledgeImportAdminService.start(adminPhone(principal), request),
                "公文通导入任务已启动",
                "/knowledge/import");
    }

    @PostMapping("/knowledge/import/stop")
    public String stopKnowledgeImport(Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> knowledgeImportAdminService.stop(adminPhone(principal), request),
                "公文通导入任务已停止",
                "/knowledge/import");
    }

    @GetMapping("/activity")
    public String activity(Model model) {
        model.addAttribute("pageTitle", "活动管理");
        model.addAttribute("activityDashboard", dataService.activityDashboard());
        model.addAttribute("stages", dataService.activityStages());
        return "activity";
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
            @RequestParam(defaultValue = "100", name = "participant_limit") Integer participantLimit,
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
        model.addAttribute("registrations", dataService.activityRegistrations(participationMode, status, keyword, page, size));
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
        model.addAttribute("submissions", dataService.activitySubmissions(status, sourceType, keyword, awardOnly, page, size));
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

    @GetMapping("/activity/awards")
    public String activityAwards(Model model) {
        model.addAttribute("pageTitle", "活动奖项");
        model.addAttribute("awardsData", dataService.activityAwards());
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

    @PostMapping("/activity/awards/{awardId}/delete")
    public String deleteActivityAward(@PathVariable long awardId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> dataService.deleteActivityAward(awardId, adminPhone(principal), request),
                "奖项已删除",
                "/activity/awards");
    }

    @PostMapping("/activity/awards/publish")
    public String publishActivityAwards(Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> dataService.publishActivityAwards(adminPhone(principal), request),
                "获奖结果已发布",
                "/activity/awards");
    }

    @PostMapping("/activity/awards/sync-featured")
    public String syncActivityFeatured(Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra,
                () -> dataService.syncActivityFeatured(adminPhone(principal), request),
                "获奖作品已标记为精选同步",
                "/activity/awards");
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

    @GetMapping("/html-templates")
    public String htmlTemplates(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model
    ) {
        model.addAttribute("pageTitle", "HTML 模板");
        model.addAttribute("templates", dataService.htmlTemplates(keyword, page, size));
        model.addAttribute("keyword", keyword);
        return "html-templates";
    }

    @GetMapping("/html-projects/upload")
    public String uploadHtmlProject(Model model) {
        model.addAttribute("pageTitle", "上传 HTML 项目");
        model.addAttribute("statuses", dataService.postStatuses());
        model.addAttribute("categories", dataService.postCategories());
        model.addAttribute("uploadAuthorPhone", dataService.htmlUploadAuthorPhone());
        model.addAttribute("campuses", dataService.enabledCampuses());
        model.addAttribute("placeOptions", dataService.enabledPlaceOptions());
        return "html-project-upload";
    }

    @PostMapping("/html-projects/upload")
    public String uploadHtmlProject(
            @RequestParam(name = "files", required = false) List<MultipartFile> files,
            @RequestParam(name = "zip", required = false) MultipartFile zip,
            @RequestParam(name = "file_paths", required = false) List<String> filePaths,
            @RequestParam(name = "campus_id") String campusId,
            @RequestParam(required = false, name = "place_id") String placeId,
            @RequestParam(defaultValue = "OTHER") String category,
            @RequestParam(defaultValue = "APPROVED") String status,
            @RequestParam(defaultValue = "false", name = "template_enabled") boolean templateEnabled,
            @RequestParam(required = false, name = "template_title") String templateTitle,
            @RequestParam(required = false, name = "template_description") String templateDescription,
            @RequestParam(defaultValue = "0", name = "template_sort_order") int templateSortOrder,
            @RequestParam(defaultValue = "false", name = "template_featured") boolean templateFeatured,
            @RequestParam(required = false, name = "author_phone") String authorPhone,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        try {
            if (placeId == null || placeId.isBlank()) {
                throw new IllegalArgumentException("请选择地点");
            }
            String resolvedAuthorPhone = dataService.resolveHtmlUploadAuthorPhone(authorPhone);
            long authorId = dataService.htmlUploadAuthorId(resolvedAuthorPhone);
            AdminHtmlProjectImportService.ImportedHtmlProject imported = htmlProjectImportService.importProject(authorId, files, zip, filePaths);
            AdminDataService.HtmlProjectUploadResult result = dataService.createUploadedHtmlPost(
                    imported,
                    authorId,
                    campusId,
                    placeId,
                    category,
                    status,
                    templateEnabled,
                    templateTitle,
                    templateDescription,
                    templateSortOrder,
                    templateFeatured,
                    adminPhone(principal),
                    request
            );
            String message = "HTML 项目已导入，帖子 ID：" + result.postId()
                    + "，作者：" + resolvedAuthorPhone
                    + "，文件：" + result.fileCount()
                    + "，上传资源：" + result.uploadedAssetCount();
            if (!result.warnings().isEmpty()) {
                message += "，警告：" + String.join("；", result.warnings());
            }
            ra.addFlashAttribute("message", message);
            return "redirect:/posts/" + result.postId();
        } catch (RuntimeException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return "redirect:/html-projects/upload";
        }
    }

    @PostMapping("/html-templates/{postId}/update")
    public String updateHtmlTemplate(
            @PathVariable long postId,
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String description,
            @RequestParam(defaultValue = "0", name = "sort_order") int sortOrder,
            @RequestParam(defaultValue = "false") boolean featured,
            Principal principal,
            HttpServletRequest request,
            RedirectAttributes ra
    ) {
        return action(ra,
                () -> dataService.updateHtmlTemplate(postId, title, description, sortOrder, featured, adminPhone(principal), request),
                "模板已更新",
                "/html-templates");
    }

    @PostMapping("/html-templates/{postId}/disable")
    public String disableHtmlTemplate(@PathVariable long postId, Principal principal, HttpServletRequest request, RedirectAttributes ra) {
        return action(ra, () -> dataService.disableHtmlTemplate(postId, adminPhone(principal), request), "模板已下架", "/html-templates");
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
