package cn.lycheememoir.admin.service;

import cn.lycheememoir.admin.config.AdminProperties;
import jakarta.servlet.http.HttpServletRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class AdminDataService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final List<String> FEEDBACK_STATUSES = List.of("OPEN", "PROCESSING", "RESOLVED", "CLOSED");
    private static final List<String> POST_STATUSES = List.of("PENDING", "APPROVED", "REJECTED", "DELETED");
    private static final List<String> POST_CONTENT_TYPES = List.of("TEXT", "HTML", "AI_TOOL");
    private static final List<String> POST_CATEGORIES = List.of("SECOND_HAND", "TUTORING", "QNA", "RENTAL", "OTHER");
    private static final List<String> AI_TOOL_CATEGORIES = List.of("ARTWORK", "PROFILE", "UTILITY", "GAME", "EXPERIMENT");
    private static final List<String> COMMENT_STATUSES = List.of("PENDING", "APPROVED", "REJECTED", "DELETED");
    private static final List<String> KNOWLEDGE_STATUSES = List.of("ACTIVE", "DISABLED", "ARCHIVED");
    private static final String DEFAULT_ACTIVITY_ID = "aha-s1";
    private static final List<String> ACTIVITY_STAGES = List.of("REGISTRATION", "BUILDING", "REVIEW_VOTING", "AWARDED");
    private static final List<String> ACTIVITY_PARTICIPATION_MODES = List.of("SOLO", "TEAM", "MATCH");
    private static final List<String> ACTIVITY_REGISTRATION_STATUSES = List.of("ACTIVE", "CANCELLED", "INVALID");
    private static final List<String> ACTIVITY_SUBMISSION_STATUSES = List.of("DRAFT", "PENDING_REVIEW", "APPROVED", "REJECTED", "WITHDRAWN");
    private static final List<String> ACTIVITY_SUBMISSION_SOURCE_TYPES = List.of("CREATE_CENTER", "ZIP_UPLOAD", "FOLDER_UPLOAD");
    private static final List<String> ACTIVITY_AWARD_TYPES = List.of("JUDGE", "POPULARITY", "OTHER");
    private static final List<String> ACTIVITY_CLAIM_STATUSES = List.of("AVAILABLE", "CLAIMED");
    private static final List<String> PAYMENT_STATUSES = List.of("CREATED", "PREPAY", "PAID", "CLOSED", "FAILED", "ABNORMAL");
    private static final List<String> PAYMENT_PRODUCT_TYPES = List.of("MEMBERSHIP", "LYCHEE_TOPUP");
    private static final List<String> MEMBERSHIP_STATUSES = List.of("ACTIVE", "EXPIRED");
    private static final List<String> MEMBERSHIP_PLANS = List.of("FREE", "STARTER", "PRO", "ADVANCED", "FLAGSHIP");
    private static final List<String> ACTIVITY_IMAGE_FIELDS = List.of("poster_url", "group_qr_url", "qa_group_qr_url", "claim_qr_url");
    private static final List<String> MODERATION_TARGET_TYPES = List.of("POST", "COMMENT", "POST_IMAGE", "AVATAR", "FEEDBACK_IMAGE", "USER_PROFILE");
    private static final List<String> MODERATION_DECISIONS = List.of("PASS", "REVIEW", "BLOCK", "ERROR");
    private static final Pattern SCRIPT_SRC_PATTERN = Pattern.compile("(?is)<script\\b[^>]*\\bsrc\\s*=\\s*([\"'])(.*?)\\1");
    private static final Pattern STYLESHEET_HREF_PATTERN = Pattern.compile("(?is)<link\\b(?=[^>]*\\brel\\s*=\\s*([\"'])[^\"']*stylesheet[^\"']*\\1)[^>]*\\bhref\\s*=\\s*([\"'])(.*?)\\2");
    private static final Pattern RESOURCE_URL_PATTERN = Pattern.compile("(?is)\\b(?:src|poster)\\s*=\\s*([\"'])(https://[^\"']+)\\1|url\\((['\"]?)(https://[^)'\"]+)\\3\\)");

    private final JdbcTemplate jdbcTemplate;
    private final AdminAuditService auditService;
    private final ObjectMapper objectMapper;
    private final AdminProperties properties;
    private final AdminHtmlCoverCaptureService htmlCoverCaptureService;

    public AdminDataService(
            JdbcTemplate jdbcTemplate,
            AdminAuditService auditService,
            ObjectMapper objectMapper,
            AdminProperties properties,
            AdminHtmlCoverCaptureService htmlCoverCaptureService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.htmlCoverCaptureService = htmlCoverCaptureService;
    }

    public Dashboard dashboard() {
        return new Dashboard(
                count("select count(*) from public.alumni_post where status = 'PENDING'"),
                count("select count(*) from public.user_feedback where status in ('OPEN','PROCESSING')"),
                count("select count(*) from public.app_user where deleted_at is null"),
                count("select count(*) from public.app_user where deleted_at is null and created_at >= CURRENT_DATE"),
                count("select count(*) from public.alumni_post where created_at >= CURRENT_DATE"),
                count("select count(*) from public.post_comment where created_at >= CURRENT_DATE"),
                count("select count(*) from public.ai_usage_ledger where created_at >= CURRENT_DATE"),
                count("select count(*) from public.knowledge_document"),
                count("select count(*) from public.campus_place where enabled = true")
        );
    }

    public ActivityDashboard activityDashboard() {
        long activityId = ensureActivityConfig();
        return activityDashboard(activityId);
    }

    public ActivityDashboard activityDashboard(long activityId) {
        ActivityConfigRow activity = jdbcTemplate.queryForObject("""
                select id, public_id, title, short_title, season, theme, slogan, stage, stage_label,
                       participant_limit, max_submissions_per_user, registration_enabled, submission_enabled,
                       voting_enabled, poster_url, group_qr_url, qa_group_qr_url, claim_qr_url, claim_note,
                       content_html, coalesce(prizes::text, '[]') as prizes_json, award_published_at,
                       updated_by, created_at, updated_at
                from public.activity_config
                where id = ?
                """, this::mapActivityConfigRow, activityId);
        return new ActivityDashboard(activity, activityStats(activityId));
    }

    public PageResult<ActivityDashboard> activities(String stage, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.activity_config a
                where 1 = 1
                """);
        if (hasText(stage)) {
            parts.add("and a.stage = ?", normalizeStatus(stage, ACTIVITY_STAGES, "活动阶段无效"));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("""
                    and (
                        a.public_id ilike ? or a.title ilike ? or a.short_title ilike ?
                        or a.season ilike ? or a.theme ilike ? or a.slogan ilike ?
                    )
                    """, like, like, like, like, like, like);
        }
        String select = """
                select a.id, a.public_id, a.title, a.short_title, a.season, a.theme, a.slogan,
                       a.stage, a.stage_label, a.participant_limit, a.max_submissions_per_user,
                       a.registration_enabled, a.submission_enabled, a.voting_enabled,
                       a.poster_url, a.group_qr_url, a.qa_group_qr_url, a.claim_qr_url, a.claim_note,
                       a.content_html, coalesce(a.prizes::text, '[]') as prizes_json,
                       a.award_published_at, a.updated_by, a.created_at, a.updated_at
                """;
        PageResult<ActivityConfigRow> configs = queryPage(select, parts, "order by a.created_at desc, a.id desc", page, size,
                rs -> mapActivityConfigRow(rs, 0));
        return PageResult.of(
                configs.items().stream().map(row -> new ActivityDashboard(row, activityStats(row.id()))).toList(),
                configs.page(),
                configs.size(),
                configs.total()
        );
    }

    @Transactional
    public long createActivity(
            String publicId,
            String title,
            String shortTitle,
            String season,
            String theme,
            String slogan,
            String stage,
            String stageLabel,
            Integer participantLimit,
            Integer maxSubmissionsPerUser,
            boolean registrationEnabled,
            boolean submissionEnabled,
            boolean votingEnabled,
            String posterUrl,
            String groupQrUrl,
            String qaGroupQrUrl,
            String claimQrUrl,
            String claimNote,
            String contentHtml,
            String prizesJson,
            String actorPhone,
            HttpServletRequest request
    ) {
        String normalizedPublicId = normalizeActivityPublicId(publicId);
        String normalizedStage = normalizeStatus(stage, ACTIVITY_STAGES, "活动阶段无效");
        String normalizedPrizes = normalizeJsonArray(prizesJson);
        KeyHolder keyHolder = new GeneratedKeyHolder();
        try {
            jdbcTemplate.update(connection -> {
                var ps = connection.prepareStatement("""
                        insert into public.activity_config(
                            public_id, title, short_title, season, theme, slogan, stage, stage_label,
                            participant_limit, max_submissions_per_user, registration_enabled, submission_enabled,
                            voting_enabled, poster_url, group_qr_url, qa_group_qr_url, claim_qr_url, claim_note,
                            content_html, prizes, created_at, updated_at
                        )
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                        """, new String[]{"id"});
                ps.setString(1, normalizedPublicId);
                ps.setString(2, firstNonBlank(title, "未命名活动"));
                ps.setString(3, nullIfBlank(shortTitle));
                ps.setString(4, nullIfBlank(season));
                ps.setString(5, nullIfBlank(theme));
                ps.setString(6, nullIfBlank(slogan));
                ps.setString(7, normalizedStage);
                ps.setString(8, nullIfBlank(stageLabel));
                ps.setInt(9, Math.max(1, participantLimit == null ? 100 : participantLimit));
                ps.setInt(10, Math.max(1, maxSubmissionsPerUser == null ? 1 : maxSubmissionsPerUser));
                ps.setBoolean(11, registrationEnabled);
                ps.setBoolean(12, submissionEnabled);
                ps.setBoolean(13, votingEnabled);
                ps.setString(14, nullIfBlank(posterUrl));
                ps.setString(15, nullIfBlank(groupQrUrl));
                ps.setString(16, nullIfBlank(qaGroupQrUrl));
                ps.setString(17, nullIfBlank(claimQrUrl));
                ps.setString(18, nullIfBlank(claimNote));
                ps.setString(19, nullIfBlank(contentHtml));
                ps.setString(20, normalizedPrizes);
                return ps;
            }, keyHolder);
        } catch (RuntimeException ex) {
            if (ex.getMessage() != null && ex.getMessage().contains("activity_config")) {
                throw new IllegalArgumentException("活动标识已存在，请换一个 public_id");
            }
            throw ex;
        }
        Number key = keyHolder.getKey();
        long activityId = key == null ? requireActivityIdByPublicId(normalizedPublicId) : key.longValue();
        auditService.record(actorPhone, "CREATE_ACTIVITY", "activity_config", activityId, "publicId=" + normalizedPublicId, request);
        return activityId;
    }

    @Transactional
    public void updateActivity(
            String title,
            String shortTitle,
            String season,
            String theme,
            String slogan,
            String stage,
            String stageLabel,
            Integer participantLimit,
            Integer maxSubmissionsPerUser,
            boolean registrationEnabled,
            boolean submissionEnabled,
            boolean votingEnabled,
            String posterUrl,
            String groupQrUrl,
            String qaGroupQrUrl,
            String claimQrUrl,
            String claimNote,
            String contentHtml,
            String prizesJson,
            String actorPhone,
            HttpServletRequest request
    ) {
        long activityId = ensureActivityConfig();
        updateActivity(activityId, title, shortTitle, season, theme, slogan, stage, stageLabel,
                participantLimit, maxSubmissionsPerUser, registrationEnabled, submissionEnabled, votingEnabled,
                posterUrl, groupQrUrl, qaGroupQrUrl, claimQrUrl, claimNote, contentHtml, prizesJson, actorPhone, request);
    }

    @Transactional
    public void updateActivity(
            long activityId,
            String title,
            String shortTitle,
            String season,
            String theme,
            String slogan,
            String stage,
            String stageLabel,
            Integer participantLimit,
            Integer maxSubmissionsPerUser,
            boolean registrationEnabled,
            boolean submissionEnabled,
            boolean votingEnabled,
            String posterUrl,
            String groupQrUrl,
            String qaGroupQrUrl,
            String claimQrUrl,
            String claimNote,
            String contentHtml,
            String prizesJson,
            String actorPhone,
            HttpServletRequest request
    ) {
        String normalizedStage = normalizeStatus(stage, ACTIVITY_STAGES, "活动阶段无效");
        String normalizedPrizes = normalizeJsonArray(prizesJson);
        int updated = jdbcTemplate.update("""
                update public.activity_config
                set title = ?,
                    short_title = ?,
                    season = ?,
                    theme = ?,
                    slogan = ?,
                    stage = ?,
                    stage_label = ?,
                    participant_limit = ?,
                    max_submissions_per_user = ?,
                    registration_enabled = ?,
                    submission_enabled = ?,
                    voting_enabled = ?,
                    poster_url = ?,
                    group_qr_url = ?,
                    qa_group_qr_url = ?,
                    claim_qr_url = ?,
                    claim_note = ?,
                    content_html = ?,
                    prizes = ?::jsonb,
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                """,
                firstNonBlank(title, "Aha! 啊哈 S1"),
                nullIfBlank(shortTitle),
                nullIfBlank(season),
                nullIfBlank(theme),
                nullIfBlank(slogan),
                normalizedStage,
                nullIfBlank(stageLabel),
                Math.max(1, participantLimit == null ? 100 : participantLimit),
                Math.max(1, maxSubmissionsPerUser == null ? 1 : maxSubmissionsPerUser),
                registrationEnabled,
                submissionEnabled,
                votingEnabled,
                nullIfBlank(posterUrl),
                nullIfBlank(groupQrUrl),
                nullIfBlank(qaGroupQrUrl),
                nullIfBlank(claimQrUrl),
                nullIfBlank(claimNote),
                nullIfBlank(contentHtml),
                normalizedPrizes,
                activityId
        );
        requireUpdated(updated, "活动不存在");
        auditService.record(actorPhone, "UPDATE_ACTIVITY", "activity_config", activityId, "stage=" + normalizedStage, request);
    }

    @Transactional
    public void updateActivityImage(long activityId, String field, String imageUrl, String actorPhone, HttpServletRequest request) {
        String normalizedField = normalizeActivityImageField(field);
        int updated = jdbcTemplate.update(
                "update public.activity_config set " + normalizedField + " = ?, updated_at = CURRENT_TIMESTAMP where id = ?",
                nullIfBlank(imageUrl), activityId);
        requireUpdated(updated, "活动不存在");
        auditService.record(actorPhone, "UPLOAD_ACTIVITY_IMAGE", "activity_config", activityId, normalizedField + "=" + imageUrl, request);
    }

    public PageResult<ActivityRegistrationRow> activityRegistrations(String mode, String status, String keyword, int page, int size) {
        long activityId = ensureActivityConfig();
        return activityRegistrations(activityId, mode, status, keyword, page, size);
    }

    public PageResult<ActivityRegistrationRow> activityRegistrations(long activityId, String mode, String status, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.activity_registration r
                join public.app_user u on u.id = r.user_id
                left join public.activity_team_member tm on tm.registration_id = r.id
                left join public.activity_team t on t.id = tm.team_id
                where r.activity_id = ?
                """, activityId);
        if (hasText(mode)) {
            parts.add("and r.participation_mode = ?", normalizeStatus(mode, ACTIVITY_PARTICIPATION_MODES, "参赛方式无效"));
        }
        if (hasText(status)) {
            parts.add("and r.status = ?", normalizeStatus(status, ACTIVITY_REGISTRATION_STATUSES, "报名状态无效"));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("""
                    and (
                        r.nickname ilike ? or r.wechat ilike ? or r.project_idea ilike ?
                        or r.admin_note ilike ? or u.phone ilike ? or u.nickname ilike ?
                    )
                    """, like, like, like, like, like, like);
        }
        String select = """
                select r.id, r.user_id, u.phone as user_phone, u.nickname as user_nickname,
                       r.nickname, r.wechat, r.participation_mode, r.project_idea, r.status, r.admin_note,
                       t.team_no, r.created_at, r.updated_at
                """;
        return queryPage(select, parts, "order by r.created_at desc", page, size, this::mapActivityRegistrationRow);
    }

    @Transactional
    public void updateActivityRegistration(
            long registrationId,
            String nickname,
            String wechat,
            String participationMode,
            String projectIdea,
            String status,
            String adminNote,
            String actorPhone,
            HttpServletRequest request
    ) {
        String normalizedMode = normalizeStatus(participationMode, ACTIVITY_PARTICIPATION_MODES, "参赛方式无效");
        String normalizedStatus = normalizeStatus(status, ACTIVITY_REGISTRATION_STATUSES, "报名状态无效");
        int updated = jdbcTemplate.update("""
                update public.activity_registration
                set nickname = ?,
                    wechat = ?,
                    participation_mode = ?,
                    project_idea = ?,
                    status = ?,
                    admin_note = ?,
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                """,
                firstNonBlank(nickname, "未命名"),
                firstNonBlank(wechat, "-"),
                normalizedMode,
                nullIfBlank(projectIdea),
                normalizedStatus,
                nullIfBlank(adminNote),
                registrationId
        );
        requireUpdated(updated, "报名记录不存在");
        auditService.record(actorPhone, "UPDATE_ACTIVITY_REGISTRATION", "activity_registration", registrationId,
                "status=" + normalizedStatus, request);
    }

    public PageResult<ActivitySubmissionRow> activitySubmissions(String status, String sourceType, String keyword, boolean awardOnly, int page, int size) {
        long activityId = ensureActivityConfig();
        return activitySubmissions(activityId, status, sourceType, keyword, awardOnly, page, size);
    }

    public PageResult<ActivitySubmissionRow> activitySubmissions(long activityId, String status, String sourceType, String keyword, boolean awardOnly, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.activity_submission s
                join public.app_user u on u.id = s.user_id
                join public.alumni_post p on p.id = s.post_id
                left join public.ai_tool_publication tool on tool.id = p.ai_tool_publication_id
                left join lateral (
                    select id, award_title, award_rank
                    from public.activity_award
                    where submission_id = s.id
                    order by award_rank asc nulls last, id asc
                    limit 1
                ) aw on true
                where s.activity_id = ?
                """, activityId);
        if (hasText(status)) {
            parts.add("and s.status = ?", normalizeStatus(status, ACTIVITY_SUBMISSION_STATUSES, "投稿状态无效"));
        }
        if (hasText(sourceType)) {
            parts.add("and s.source_type = ?", normalizeStatus(sourceType, ACTIVITY_SUBMISSION_SOURCE_TYPES, "投稿来源无效"));
        }
        if (awardOnly) {
            parts.add("and aw.id is not null");
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("""
                    and (
                        s.title ilike ? or s.excerpt ilike ? or s.review_suggestion ilike ?
                        or s.admin_note ilike ? or u.phone ilike ? or u.nickname ilike ?
                        or tool.title ilike ?
                    )
                    """, like, like, like, like, like, like, like);
        }
        String select = """
                select s.id, s.user_id, u.phone as user_phone, u.nickname as user_nickname,
                       s.post_id, p.content_type, p.status as post_status, tool.public_id as ai_tool_id,
                       tool.title as ai_tool_title, tool.category as ai_tool_category,
                       s.source_type, s.status, s.title, s.excerpt, s.review_suggestion, s.admin_note,
                       coalesce(s.featured_synced, false) as featured_synced,
                       (select count(*) from public.activity_vote v where v.submission_id = s.id) as vote_count,
                       aw.id as award_id, aw.award_title, aw.award_rank,
                       s.submitted_at, s.created_at, s.updated_at
                """;
        return queryPage(select, parts, "order by s.submitted_at desc", page, size, this::mapActivitySubmissionRow);
    }

    @Transactional
    public void updateActivitySubmission(
            long submissionId,
            String status,
            String title,
            String excerpt,
            String reviewSuggestion,
            String adminNote,
            String actorPhone,
            HttpServletRequest request
    ) {
        String normalizedStatus = normalizeStatus(status, ACTIVITY_SUBMISSION_STATUSES, "投稿状态无效");
        int updated = jdbcTemplate.update("""
                update public.activity_submission
                set status = ?,
                    title = ?,
                    excerpt = ?,
                    review_suggestion = ?,
                    admin_note = ?,
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                """,
                normalizedStatus,
                nullIfBlank(title),
                nullIfBlank(excerpt),
                nullIfBlank(reviewSuggestion),
                nullIfBlank(adminNote),
                submissionId
        );
        requireUpdated(updated, "活动投稿不存在");
        auditService.record(actorPhone, "UPDATE_ACTIVITY_SUBMISSION", "activity_submission", submissionId,
                "status=" + normalizedStatus, request);
    }

    public void approveActivitySubmission(long submissionId, String actorPhone, HttpServletRequest request) {
        updateActivitySubmissionStatus(submissionId, "APPROVED", null, actorPhone, request);
    }

    public void rejectActivitySubmission(long submissionId, String reason, String actorPhone, HttpServletRequest request) {
        updateActivitySubmissionStatus(submissionId, "REJECTED", reason, actorPhone, request);
    }

    @Transactional
    public void updateActivitySubmissionStatus(long submissionId, String status, String reviewSuggestion, String actorPhone, HttpServletRequest request) {
        String normalizedStatus = normalizeStatus(status, ACTIVITY_SUBMISSION_STATUSES, "投稿状态无效");
        int updated = jdbcTemplate.update("""
                update public.activity_submission
                set status = ?,
                    review_suggestion = coalesce(?, review_suggestion),
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, normalizedStatus, nullIfBlank(reviewSuggestion), submissionId);
        requireUpdated(updated, "活动投稿不存在");
        auditService.record(actorPhone, "UPDATE_ACTIVITY_SUBMISSION_STATUS", "activity_submission", submissionId,
                "status=" + normalizedStatus, request);
    }

    public ActivityAwardsData activityAwards() {
        long activityId = ensureActivityConfig();
        return activityAwards(activityId);
    }

    public ActivityAwardsData activityAwards(long activityId) {
        List<ActivityAwardRow> awards = jdbcTemplate.query("""
                select aw.id, aw.submission_id, s.post_id, s.title as submission_title,
                       u.id as user_id, u.phone as user_phone, u.nickname as user_nickname,
                       p.content_type, tool.public_id as ai_tool_id, tool.title as ai_tool_title,
                       aw.award_type, aw.award_rank, aw.award_title, aw.prize_value,
                       aw.judge_score, aw.judge_note, aw.claim_status, aw.claim_note,
                       aw.published_at, aw.created_at, aw.updated_at
                from public.activity_award aw
                join public.activity_submission s on s.id = aw.submission_id
                join public.app_user u on u.id = s.user_id
                join public.alumni_post p on p.id = s.post_id
                left join public.ai_tool_publication tool on tool.id = p.ai_tool_publication_id
                where aw.activity_id = ?
                order by aw.award_rank asc nulls last, aw.id asc
                """, (rs, rowNum) -> mapActivityAwardRow(rs), activityId);
        List<ActivitySubmissionRow> candidates = activitySubmissions(activityId, "APPROVED", null, null, false, 0, 200).items();
        return new ActivityAwardsData(activityDashboard(activityId), awards, candidates);
    }

    @Transactional
    public void saveActivityAward(
            Long awardId,
            long submissionId,
            String awardType,
            Integer awardRank,
            String awardTitle,
            String prizeValue,
            Integer judgeScore,
            String judgeNote,
            String actorPhone,
            HttpServletRequest request
    ) {
        long activityId = ensureActivityConfig();
        saveActivityAward(activityId, awardId, submissionId, awardType, awardRank, awardTitle, prizeValue, judgeScore, judgeNote, actorPhone, request);
    }

    @Transactional
    public void saveActivityAward(
            long activityId,
            Long awardId,
            long submissionId,
            String awardType,
            Integer awardRank,
            String awardTitle,
            String prizeValue,
            Integer judgeScore,
            String judgeNote,
            String actorPhone,
            HttpServletRequest request
    ) {
        requireActivitySubmission(activityId, submissionId);
        String normalizedType = normalizeStatus(awardType, ACTIVITY_AWARD_TYPES, "奖项类型无效");
        if (!hasText(awardTitle)) {
            throw new IllegalArgumentException("奖项名称不能为空");
        }
        if (awardId == null) {
            KeyHolder keyHolder = new GeneratedKeyHolder();
            jdbcTemplate.update(connection -> {
                var ps = connection.prepareStatement("""
                        insert into public.activity_award(
                            activity_id, submission_id, award_type, award_rank, award_title, prize_value,
                            judge_score, judge_note, updated_by, created_at, updated_at
                        )
                        values (?, ?, ?, ?, ?, ?, ?, ?, null, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                        """, new String[]{"id"});
                ps.setLong(1, activityId);
                ps.setLong(2, submissionId);
                ps.setString(3, normalizedType);
                if (awardRank == null) {
                    ps.setObject(4, null);
                } else {
                    ps.setInt(4, awardRank);
                }
                ps.setString(5, awardTitle.trim());
                ps.setString(6, nullIfBlank(prizeValue));
                if (judgeScore == null) {
                    ps.setObject(7, null);
                } else {
                    ps.setInt(7, judgeScore);
                }
                ps.setString(8, nullIfBlank(judgeNote));
                return ps;
            }, keyHolder);
            Number key = keyHolder.getKey();
            auditService.record(actorPhone, "CREATE_ACTIVITY_AWARD", "activity_award", key == null ? null : key.longValue(),
                    "submissionId=" + submissionId, request);
            return;
        }
        int updated = jdbcTemplate.update("""
                update public.activity_award
                set submission_id = ?,
                    award_type = ?,
                    award_rank = ?,
                    award_title = ?,
                    prize_value = ?,
                    judge_score = ?,
                    judge_note = ?,
                    updated_at = CURRENT_TIMESTAMP
                where id = ? and activity_id = ?
                """, submissionId, normalizedType, awardRank, awardTitle.trim(), nullIfBlank(prizeValue),
                judgeScore, nullIfBlank(judgeNote), awardId, activityId);
        requireUpdated(updated, "获奖记录不存在");
        auditService.record(actorPhone, "UPDATE_ACTIVITY_AWARD", "activity_award", awardId, "submissionId=" + submissionId, request);
    }

    @Transactional
    public void deleteActivityAward(long awardId, String actorPhone, HttpServletRequest request) {
        int updated = jdbcTemplate.update("delete from public.activity_award where id = ?", awardId);
        requireUpdated(updated, "获奖记录不存在");
        auditService.record(actorPhone, "DELETE_ACTIVITY_AWARD", "activity_award", awardId, null, request);
    }

    @Transactional
    public void publishActivityAwards(String actorPhone, HttpServletRequest request) {
        long activityId = ensureActivityConfig();
        publishActivityAwards(activityId, actorPhone, request);
    }

    @Transactional
    public void publishActivityAwards(long activityId, String actorPhone, HttpServletRequest request) {
        Long awardCount = jdbcTemplate.queryForObject("select count(*) from public.activity_award where activity_id = ?", Long.class, activityId);
        if (awardCount == null || awardCount == 0) {
            throw new IllegalArgumentException("还没有获奖记录，不能发布");
        }
        Long notApproved = jdbcTemplate.queryForObject("""
                select count(*)
                from public.activity_award aw
                join public.activity_submission s on s.id = aw.submission_id
                join public.alumni_post p on p.id = s.post_id
                where aw.activity_id = ?
                  and (s.status <> 'APPROVED' or p.status <> 'APPROVED')
                """, Long.class, activityId);
        if (notApproved != null && notApproved > 0) {
            throw new IllegalArgumentException("获奖作品和绑定帖子必须都已通过审核");
        }
        jdbcTemplate.update("update public.activity_award set published_at = coalesce(published_at, CURRENT_TIMESTAMP), updated_at = CURRENT_TIMESTAMP where activity_id = ?", activityId);
        jdbcTemplate.update("update public.activity_config set stage = 'AWARDED', award_published_at = coalesce(award_published_at, CURRENT_TIMESTAMP), updated_at = CURRENT_TIMESTAMP where id = ?", activityId);
        auditService.record(actorPhone, "PUBLISH_ACTIVITY_AWARDS", "activity_config", activityId, null, request);
    }

    @Transactional
    public void syncActivityFeatured(String actorPhone, HttpServletRequest request) {
        long activityId = ensureActivityConfig();
        syncActivityFeatured(activityId, actorPhone, request);
    }

    @Transactional
    public void syncActivityFeatured(long activityId, String actorPhone, HttpServletRequest request) {
        int updated = jdbcTemplate.update("""
                update public.activity_submission s
                set featured_synced = true,
                    updated_at = CURRENT_TIMESTAMP
                where s.activity_id = ?
                  and exists (select 1 from public.activity_award aw where aw.submission_id = s.id)
                """, activityId);
        auditService.record(actorPhone, "SYNC_ACTIVITY_FEATURED", "activity_config", activityId, "count=" + updated, request);
    }

    @Transactional
    public void updateAwardClaim(long awardId, String claimStatus, String claimNote, String actorPhone, HttpServletRequest request) {
        String normalizedStatus = normalizeStatus(claimStatus, ACTIVITY_CLAIM_STATUSES, "领奖状态无效");
        int updated = jdbcTemplate.update("""
                update public.activity_award
                set claim_status = ?,
                    claim_note = ?,
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, normalizedStatus, nullIfBlank(claimNote), awardId);
        requireUpdated(updated, "获奖记录不存在");
        auditService.record(actorPhone, "UPDATE_ACTIVITY_CLAIM", "activity_award", awardId, "status=" + normalizedStatus, request);
    }

    public PageResult<PostRow> posts(String status, String campusId, String keyword, Boolean template, String contentType, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.alumni_post p
                join public.app_user u on u.id = p.author_id
                left join public.campus_place cp on cp.campus_id = p.campus_id and cp.place_id = p.place_id
                left join public.ai_tool_publication tool on tool.id = p.ai_tool_publication_id
                where 1 = 1
                """);
        if (hasText(status)) {
            parts.add("and p.status = ?", status.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(campusId)) {
            parts.add("and p.campus_id = ?", campusId.trim());
        }
        if (hasText(contentType)) {
            parts.add("and p.content_type = ?", contentType.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("""
                    and (
                        p.body ilike ? or p.plain_body ilike ? or p.template_title ilike ?
                        or tool.title ilike ? or tool.description ilike ?
                        or u.phone ilike ? or u.nickname ilike ? or cp.place_name ilike ?
                    )
                    """, like, like, like, like, like, like, like, like);
        }
        if (template != null) {
            parts.add("and p.template_enabled = ?", template);
        }
        String select = """
                select p.id, p.campus_id, p.place_id, cp.place_name, p.content_type, p.status, p.category,
                       left(coalesce(p.plain_body, p.body), 180) as excerpt,
                       tool.public_id as ai_tool_id, tool.title as ai_tool_title, tool.category as ai_tool_category,
                       tool.cover_url as ai_tool_cover_url, tool.active_version_public_id as ai_tool_active_version_id,
                       coalesce(p.template_enabled, false) as template_enabled,
                       u.id as author_id, u.phone as author_phone, u.nickname as author_nickname,
                       p.created_at, p.updated_at,
                       (select count(*) from public.post_like pl where pl.post_id = p.id) as like_count,
                       (select count(*) from public.post_comment pc where pc.post_id = p.id) as comment_count
                """;
        return queryPage(select, parts, "order by p.created_at desc", page, size, this::mapPostRow);
    }

    public PostDetail postDetail(long postId) {
        PostDetail detail = jdbcTemplate.queryForObject("""
                select p.id, p.campus_id, p.place_id, cp.place_name, p.lng, p.lat, p.content_type, p.body,
                       coalesce(p.plain_body, p.body) as plain_body, p.status, p.category, p.reject_reason,
                       tool.public_id as ai_tool_id, tool.title as ai_tool_title, tool.description as ai_tool_description,
                       tool.category as ai_tool_category, tool.cover_url as ai_tool_cover_url,
                       tool.active_version_public_id as ai_tool_active_version_id,
                       coalesce(p.images::text, '[]') as images,
                       coalesce(p.review_required, false) as review_required,
                       coalesce(p.risk_flags::text, '[]') as risk_flags,
                       coalesce(p.external_assets_snapshot::text, '[]') as external_assets_snapshot,
                       coalesce(p.template_enabled, false) as template_enabled, p.template_title,
                       p.template_description, coalesce(p.template_sort_order, 0) as template_sort_order,
                       coalesce(p.template_featured, false) as template_featured, p.templated_at,
                       u.id as author_id, u.phone as author_phone, u.nickname as author_nickname, u.avatar_url,
                       p.created_at, p.updated_at,
                       (select count(*) from public.post_like pl where pl.post_id = p.id) as like_count,
                       (select count(*) from public.post_comment pc where pc.post_id = p.id) as comment_count
                from public.alumni_post p
                join public.app_user u on u.id = p.author_id
                left join public.campus_place cp on cp.campus_id = p.campus_id and cp.place_id = p.place_id
                left join public.ai_tool_publication tool on tool.id = p.ai_tool_publication_id
                where p.id = ?
                """, this::mapPostDetail, postId);
        return detail == null ? null : detail.withModerationRecords(postModerationRecords(postId));
    }

    @Transactional
    public void approvePost(long postId, String actorPhone, HttpServletRequest request) {
        int updated = jdbcTemplate.update("""
                update public.alumni_post
                set status = 'APPROVED', reject_reason = null, review_required = false, updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, postId);
        requireUpdated(updated, "帖子不存在");
        auditService.record(actorPhone, "APPROVE_POST", "post", postId, null, request);
    }

    @Transactional
    public void rejectPost(long postId, String reason, String actorPhone, HttpServletRequest request) {
        if (!hasText(reason)) {
            throw new IllegalArgumentException("拒绝原因不能为空");
        }
        int updated = jdbcTemplate.update("""
                update public.alumni_post
                set status = 'REJECTED', reject_reason = ?, updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, reason.trim(), postId);
        requireUpdated(updated, "帖子不存在");
        auditService.record(actorPhone, "REJECT_POST", "post", postId, limit(reason.trim(), 300), request);
    }

    @Transactional
    public void deletePost(long postId, String actorPhone, HttpServletRequest request) {
        Long aiToolPublicationId = jdbcTemplate.query("""
                select ai_tool_publication_id
                from public.alumni_post
                where id = ? and content_type = 'AI_TOOL'
                """, rs -> rs.next() ? rs.getObject("ai_tool_publication_id", Long.class) : null, postId);
        int updated = jdbcTemplate.update("""
                update public.alumni_post
                set status = 'DELETED', updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, postId);
        requireUpdated(updated, "帖子不存在");
        if (aiToolPublicationId != null) {
            jdbcTemplate.update("""
                    update public.ai_tool_publication
                    set status = 'DELETED', updated_at = CURRENT_TIMESTAMP
                    where id = ?
                    """, aiToolPublicationId);
        }
        auditService.record(actorPhone, "DELETE_POST", "post", postId, null, request);
    }

    @Transactional
    public void enableHtmlTemplate(
            long postId,
            String title,
            String description,
            int sortOrder,
            boolean featured,
            String actorPhone,
            HttpServletRequest request
    ) {
        int updated = jdbcTemplate.update("""
                update public.alumni_post
                set template_enabled = true,
                    template_title = ?,
                    template_description = ?,
                    template_sort_order = ?,
                    template_featured = ?,
                    templated_at = coalesce(templated_at, CURRENT_TIMESTAMP),
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                  and content_type = 'HTML'
                  and status = 'APPROVED'
                """, nullIfBlank(title), nullIfBlank(description), sortOrder, featured, postId);
        requireUpdated(updated, "只有已通过审核的 HTML 帖子可以设为模板");
        auditService.record(actorPhone, "ENABLE_HTML_TEMPLATE", "post", postId, "featured=" + featured + ", sortOrder=" + sortOrder, request);
    }

    @Transactional
    public void updateHtmlTemplate(
            long postId,
            String title,
            String description,
            int sortOrder,
            boolean featured,
            String actorPhone,
            HttpServletRequest request
    ) {
        int updated = jdbcTemplate.update("""
                update public.alumni_post
                set template_title = ?,
                    template_description = ?,
                    template_sort_order = ?,
                    template_featured = ?,
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                  and template_enabled = true
                  and content_type = 'HTML'
                  and status = 'APPROVED'
                """, nullIfBlank(title), nullIfBlank(description), sortOrder, featured, postId);
        requireUpdated(updated, "模板不存在或已下架");
        auditService.record(actorPhone, "UPDATE_HTML_TEMPLATE", "post", postId, "featured=" + featured + ", sortOrder=" + sortOrder, request);
    }

    @Transactional
    public void disableHtmlTemplate(long postId, String actorPhone, HttpServletRequest request) {
        int updated = jdbcTemplate.update("""
                update public.alumni_post
                set template_enabled = false,
                    template_featured = false,
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                  and template_enabled = true
                """, postId);
        requireUpdated(updated, "模板不存在或已下架");
        auditService.record(actorPhone, "DISABLE_HTML_TEMPLATE", "post", postId, null, request);
    }

    public PageResult<HtmlTemplateRow> htmlTemplates(String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.alumni_post p
                join public.app_user u on u.id = p.author_id
                left join public.campus_place cp on cp.campus_id = p.campus_id and cp.place_id = p.place_id
                where p.template_enabled = true
                  and p.content_type = 'HTML'
                  and p.status = 'APPROVED'
                """);
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("""
                    and (
                        p.template_title ilike ? or p.template_description ilike ?
                        or p.plain_body ilike ? or p.body ilike ?
                        or u.phone ilike ? or u.nickname ilike ? or cp.place_name ilike ?
                    )
                    """, like, like, like, like, like, like, like);
        }
        String select = """
                select p.id, p.campus_id, p.place_id, cp.place_name, p.template_title,
                       p.template_description, coalesce(p.template_sort_order, 0) as template_sort_order,
                       coalesce(p.template_featured, false) as template_featured,
                       p.templated_at, left(coalesce(p.plain_body, p.body), 180) as excerpt,
                       u.id as author_id, u.phone as author_phone, u.nickname as author_nickname,
                       p.created_at, p.updated_at
                """;
        return queryPage(select, parts,
                "order by p.template_featured desc, p.template_sort_order asc, p.templated_at desc nulls last, p.created_at desc",
                page, size, this::mapHtmlTemplateRow);
    }

    @Transactional
    public HtmlProjectUploadResult createUploadedHtmlPost(
            AdminHtmlProjectImportService.ImportedHtmlProject imported,
            long authorId,
            String campusId,
            String placeId,
            String category,
            String status,
            boolean templateEnabled,
            String templateTitle,
            String templateDescription,
            int templateSortOrder,
            boolean templateFeatured,
            String actorPhone,
            HttpServletRequest request
    ) {
        requireActiveUser(authorId);
        PlaceLocation place = requireEnabledPlace(campusId, placeId);
        String normalizedStatus = normalizeStatus(status, POST_STATUSES, "帖子状态不合法");
        String normalizedCategory = normalizeStatus(category, POST_CATEGORIES, "帖子分类不合法");
        if (templateEnabled && !"APPROVED".equals(normalizedStatus)) {
            throw new IllegalArgumentException("只有已通过审核的 HTML 帖子可以直接设为模板");
        }
        String imagesJson = writeJsonStringList(imported.imageUrls());
        boolean enabledTemplate = templateEnabled;
        Timestamp templatedAt = enabledTemplate ? Timestamp.valueOf(LocalDateTime.now()) : null;
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into public.alumni_post
                    (author_id, campus_id, lng, lat, place_id, content_type, body, plain_body, status, category,
                     reject_reason, images, template_enabled, template_title, template_description, template_sort_order,
                     template_featured, templated_at, review_required, risk_flags, external_assets_snapshot,
                     version, created_at, updated_at)
                    values (?, ?, ?, ?, ?, 'HTML', ?, ?, ?, ?, null, ?::jsonb, ?, ?, ?, ?, ?, ?, false, ?::jsonb, ?::jsonb,
                            0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    """, new String[]{"id"});
            ps.setLong(1, authorId);
            ps.setString(2, place.campusId());
            ps.setDouble(3, place.lng());
            ps.setDouble(4, place.lat());
            ps.setString(5, place.placeId());
            ps.setString(6, imported.body());
            ps.setString(7, imported.plainBody());
            ps.setString(8, normalizedStatus);
            ps.setString(9, normalizedCategory);
            ps.setString(10, imagesJson);
            ps.setBoolean(11, enabledTemplate);
            ps.setString(12, nullIfBlank(templateTitle));
            ps.setString(13, nullIfBlank(templateDescription));
            ps.setInt(14, templateSortOrder);
            ps.setBoolean(15, templateFeatured);
            ps.setTimestamp(16, templatedAt);
            ps.setString(17, writeJsonStringList(imported.riskFlags()));
            ps.setString(18, writeJson(imported.externalAssets()));
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("创建 HTML 帖子失败");
        }
        long postId = key.longValue();
        String detail = "files=%d, uploadedAssets=%d, mirroredExternalAssets=%d, riskFlags=%s, template=%s".formatted(
                imported.fileCount(), imported.uploadedAssetCount(), imported.externalAssets().size(),
                imported.riskFlags(), enabledTemplate);
        auditService.record(actorPhone, "UPLOAD_HTML_PROJECT", "post", postId, detail, request);
        if ("APPROVED".equals(normalizedStatus)) {
            scheduleHtmlCoverAfterCommit(postId);
        }
        return new HtmlProjectUploadResult(postId, imported.fileCount(), imported.uploadedAssetCount(), imported.warnings());
    }

    private void scheduleHtmlCoverAfterCommit(long postId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    htmlCoverCaptureService.captureApprovedPostCover(postId);
                }
            });
            return;
        }
        htmlCoverCaptureService.captureApprovedPostCover(postId);
    }

    public PageResult<PostUpdateRow> postUpdates(String status, Long postId, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.post_update_submission s
                join public.alumni_post p on p.id = s.post_id
                join public.app_user u on u.id = s.author_user_id
                join public.agent_html_draft_session hs on hs.id = s.session_id
                where 1=1
                """);
        if (hasText(status)) {
            parts.add("and s.status = ?", status.trim().toUpperCase(Locale.ROOT));
        }
        if (postId != null) {
            parts.add("and s.post_id = ?", postId);
        }
        String select = """
                select s.id, s.post_id, s.author_user_id, u.phone as author_phone, u.nickname as author_nickname,
                       hs.public_id as session_public_id, s.revision_id, s.revision_no, s.campus_id, s.place_id,
                       s.category, left(coalesce(s.plain_body_snapshot, ''), 220) as plain_body_snapshot,
                       s.status, s.reject_reason, s.reviewed_at, s.created_at, s.updated_at
                """;
        return queryPage(select, parts, "order by s.updated_at desc", page, size, this::mapPostUpdateRow);
    }

    public PostUpdateRow postUpdateDetail(long submissionId) {
        return jdbcTemplate.query("""
                select s.id, s.post_id, s.author_user_id, u.phone as author_phone, u.nickname as author_nickname,
                       hs.public_id as session_public_id, s.revision_id, s.revision_no, s.campus_id, s.place_id,
                       s.category, coalesce(s.plain_body_snapshot, '') as plain_body_snapshot,
                       s.status, s.reject_reason, s.reviewed_at, s.created_at, s.updated_at
                from public.post_update_submission s
                join public.alumni_post p on p.id = s.post_id
                join public.app_user u on u.id = s.author_user_id
                join public.agent_html_draft_session hs on hs.id = s.session_id
                where s.id = ?
                """, rs -> {
            if (!rs.next()) {
                throw new IllegalArgumentException("帖子更新审核单不存在");
            }
            return mapPostUpdateRow(rs);
        }, submissionId);
    }

    @Transactional
    public void approvePostUpdate(long submissionId, String actorPhone, HttpServletRequest request) {
        PostUpdateRow update = postUpdateDetail(submissionId);
        if (!"PENDING".equals(update.status())) {
            throw new IllegalArgumentException("仅待审核更新可以通过");
        }
        PlaceLocation place = requireEnabledPlace(update.campusId(), update.placeId());
        List<DraftFile> files = draftFiles(update.revisionId());
        String body = composeDraftBody(files);
        String plainBody = Jsoup.parse(body).text();
        if (!hasText(plainBody)) {
            plainBody = "HTML 网页作品";
        }
        jdbcTemplate.update("""
                update public.alumni_post
                set campus_id = ?, lng = ?, lat = ?, place_id = ?, content_type = 'HTML',
                    body = ?, plain_body = ?, category = ?, project_files = ?::jsonb,
                    status = 'APPROVED', reject_reason = null, updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, place.campusId(), place.lng(), place.lat(), place.placeId(), body, plainBody,
                update.category(), writeJson(files), update.postId());
        jdbcTemplate.update("""
                update public.post_update_submission
                set status = 'APPROVED', reject_reason = null, plain_body_snapshot = ?, reviewed_at = CURRENT_TIMESTAMP,
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, plainBody, submissionId);
        auditService.record(actorPhone, "APPROVE_POST_UPDATE", "post_update_submission", submissionId,
                "postId=" + update.postId(), request);
    }

    @Transactional
    public void rejectPostUpdate(long submissionId, String reason, String actorPhone, HttpServletRequest request) {
        if (!hasText(reason)) {
            throw new IllegalArgumentException("拒绝原因不能为空");
        }
        PostUpdateRow update = postUpdateDetail(submissionId);
        if (!"PENDING".equals(update.status())) {
            throw new IllegalArgumentException("仅待审核更新可以拒绝");
        }
        jdbcTemplate.update("""
                update public.post_update_submission
                set status = 'REJECTED', reject_reason = ?, reviewed_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, reason.trim(), submissionId);
        auditService.record(actorPhone, "REJECT_POST_UPDATE", "post_update_submission", submissionId,
                "postId=" + update.postId() + "; reason=" + reason.trim(), request);
    }

    public long defaultHtmlUploadAuthorId() {
        return htmlUploadAuthorId(htmlUploadAuthorPhone());
    }

    public long htmlUploadAuthorId(String phone) {
        String resolvedPhone = resolveHtmlUploadAuthorPhone(phone);
        List<Long> ids = jdbcTemplate.query("""
                select id
                from public.app_user
                where phone = ? and deleted_at is null and disabled = false
                order by id asc
                limit 1
                """, (rs, rowNum) -> rs.getLong("id"), resolvedPhone);
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("HTML 发布用户不存在或已禁用：" + resolvedPhone);
        }
        return ids.get(0);
    }

    public String resolveHtmlUploadAuthorPhone(String phone) {
        return hasText(phone) ? phone.trim() : htmlUploadAuthorPhone();
    }

    public String htmlUploadAuthorPhone() {
        AdminProperties.HtmlProject htmlProject = properties.htmlProject();
        String phone = htmlProject == null ? null : htmlProject.uploadAuthorPhone();
        if (!hasText(phone)) {
            throw new IllegalStateException("请配置 ADMIN_HTML_UPLOAD_AUTHOR_PHONE 后再上传 HTML 项目");
        }
        return phone.trim();
    }


    public PageResult<UserRow> users(String keyword, Boolean disabled, boolean includeDeleted, int page, int size) {
        SqlParts parts = new SqlParts("from public.app_user u where 1 = 1");
        if (!includeDeleted) {
            parts.add("and u.deleted_at is null");
        }
        if (disabled != null) {
            parts.add("and u.disabled = ?", disabled);
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (u.phone ilike ? or u.nickname ilike ? or cast(u.id as text) = ?)", like, like, keyword.trim());
        }
        String select = """
                select u.id, u.phone, u.nickname, u.avatar_url,
                       coalesce(u.permanent_lychee_count, u.lychee_count) as permanent_lychee_count,
                       case when u.daily_lychee_date = CURRENT_DATE then coalesce(u.daily_lychee_count, 0) else 0 end as daily_lychee_count,
                       case when u.daily_lychee_date = CURRENT_DATE then u.daily_lychee_date else null end as daily_lychee_date,
                       coalesce(u.permanent_lychee_count, u.lychee_count)
                           + case when u.daily_lychee_date = CURRENT_DATE then coalesce(u.daily_lychee_count, 0) else 0 end as lychee_count,
                       u.disabled, u.deleted_at,
                       u.token_version, u.last_login_at, u.created_at, u.updated_at,
                       (select count(*) from public.alumni_post p where p.author_id = u.id) as post_count,
                       (select count(*) from public.post_comment c where c.user_id = u.id) as comment_count,
                       (select count(*) from public.post_like l where l.user_id = u.id) as like_count,
                       (select count(*) from public.user_feedback f where f.user_id = u.id) as feedback_count
                """;
        return queryPage(select, parts, "order by u.created_at desc", page, size, this::mapUserRow);
    }

    public UserDetail userDetail(long userId) {
        return jdbcTemplate.queryForObject("""
                select u.id, u.phone, u.nickname, u.avatar_url,
                       coalesce(u.permanent_lychee_count, u.lychee_count) as permanent_lychee_count,
                       case when u.daily_lychee_date = CURRENT_DATE then coalesce(u.daily_lychee_count, 0) else 0 end as daily_lychee_count,
                       case when u.daily_lychee_date = CURRENT_DATE then u.daily_lychee_date else null end as daily_lychee_date,
                       coalesce(u.permanent_lychee_count, u.lychee_count)
                           + case when u.daily_lychee_date = CURRENT_DATE then coalesce(u.daily_lychee_count, 0) else 0 end as lychee_count,
                       u.disabled, u.deleted_at,
                       u.token_version, u.last_login_at, u.created_at, u.updated_at,
                       (select count(*) from public.alumni_post p where p.author_id = u.id) as post_count,
                       (select count(*) from public.post_comment c where c.user_id = u.id) as comment_count,
                       (select count(*) from public.post_like l where l.user_id = u.id) as like_count,
                       (select count(*) from public.user_feedback f where f.user_id = u.id) as feedback_count,
                       (select coalesce(sum(amount), 0) from public.ai_usage_ledger a where a.user_id = u.id and a.status = 'CHARGED') as ai_lychee_spent
                from public.app_user u
                where u.id = ?
                """, this::mapUserDetail, userId);
    }

    @Transactional
    public void banUser(long userId, String actorPhone, HttpServletRequest request) {
        UserDetail target = userDetail(userId);
        if (actorPhone != null && actorPhone.equals(target.phone())) {
            throw new IllegalArgumentException("不能封禁当前登录的管理员手机号");
        }
        int updated = jdbcTemplate.update("""
                update public.app_user
                set disabled = true, token_version = token_version + 1, updated_at = CURRENT_TIMESTAMP
                where id = ? and deleted_at is null
                """, userId);
        requireUpdated(updated, "用户不存在");
        auditService.record(actorPhone, "BAN_USER", "user", userId, "phone=" + target.phone(), request);
    }

    @Transactional
    public void unbanUser(long userId, String actorPhone, HttpServletRequest request) {
        UserDetail target = userDetail(userId);
        int updated = jdbcTemplate.update("""
                update public.app_user
                set disabled = false, token_version = token_version + 1, updated_at = CURRENT_TIMESTAMP
                where id = ? and deleted_at is null
                """, userId);
        requireUpdated(updated, "用户不存在");
        auditService.record(actorPhone, "UNBAN_USER", "user", userId, "phone=" + target.phone(), request);
    }

    @Transactional
    public void adjustUserLychee(
            long userId,
            Integer amountDelta,
            Integer permanentDelta,
            Integer dailyDelta,
            String reason,
            String actorPhone,
            HttpServletRequest request
    ) {
        if (!hasText(reason)) {
            throw new IllegalArgumentException("请填写荔枝调整原因");
        }
        int permanentDeltaValue = amountDelta != null ? amountDelta : (permanentDelta == null ? 0 : permanentDelta);
        int dailyDeltaValue = dailyDelta == null ? 0 : dailyDelta;
        if (permanentDeltaValue == 0 && dailyDeltaValue == 0) {
            throw new IllegalArgumentException("永久荔枝和今日荔枝调整数量不能都为 0");
        }
        UserBalance balance = jdbcTemplate.query("""
                select id, phone,
                       coalesce(permanent_lychee_count, lychee_count) as permanent_lychee_count,
                       coalesce(daily_lychee_count, 0) as daily_lychee_count,
                       daily_lychee_date,
                       lychee_count
                from public.app_user
                where id = ? and deleted_at is null
                for update
                """, rs -> {
            if (!rs.next()) {
                throw new IllegalArgumentException("用户不存在");
            }
            return new UserBalance(
                    rs.getLong("id"),
                    rs.getString("phone"),
                    rs.getInt("permanent_lychee_count"),
                    rs.getInt("daily_lychee_count"),
                    rs.getObject("daily_lychee_date", LocalDate.class),
                    rs.getInt("lychee_count")
            );
        }, userId);
        LocalDate today = LocalDate.now();
        int beforePermanent = balance.permanentLycheeCount();
        int beforeDaily = today.equals(balance.dailyLycheeDate()) ? balance.dailyLycheeCount() : 0;
        int beforeTotal = beforePermanent + beforeDaily;
        int afterPermanent = beforePermanent + permanentDeltaValue;
        int afterDaily = beforeDaily + dailyDeltaValue;
        if (afterPermanent < 0) {
            throw new IllegalArgumentException("调整后永久荔枝不能小于 0");
        }
        if (afterDaily < 0) {
            throw new IllegalArgumentException("调整后今日荔枝不能小于 0");
        }
        int totalDelta = permanentDeltaValue + dailyDeltaValue;
        int after = afterPermanent + afterDaily;
        if (after < 0) {
            throw new IllegalArgumentException("调整后总荔枝余额不能小于 0");
        }
        jdbcTemplate.update("""
                update public.app_user
                set permanent_lychee_count = ?,
                    daily_lychee_count = ?,
                    daily_lychee_date = ?,
                    lychee_count = ?,
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, afterPermanent, afterDaily, afterDaily > 0 ? today : null, after, userId);
        String description = "%s；永久荔枝 %d -> %d (%+d)，今日荔枝 %d -> %d (%+d)"
                .formatted(limit(reason.trim(), 360), beforePermanent, afterPermanent, permanentDeltaValue,
                        beforeDaily, afterDaily, dailyDeltaValue);
        jdbcTemplate.update("""
                insert into public.lychee_ledger(
                    user_id, type, amount, balance_after, source_type, source_id, description, created_at
                )
                values (?, 'ADMIN_ADJUSTMENT', ?, ?, 'ADMIN_MANUAL', null, ?, CURRENT_TIMESTAMP)
                """, userId, totalDelta, after, limit(description, 500));
        auditService.record(actorPhone, "ADJUST_LYCHEE", "user", userId,
                "phone=%s; permanent=%d->%d (%+d); daily=%d->%d (%+d); total=%d->%d (%+d); reason=%s".formatted(
                        balance.phone(),
                        beforePermanent, afterPermanent, permanentDeltaValue,
                        beforeDaily, afterDaily, dailyDeltaValue,
                        beforeTotal, after, totalDelta,
                        limit(reason.trim(), 200)),
                request);
    }

    public List<LycheeLedgerRow> userLycheeLedger(long userId) {
        return jdbcTemplate.query("""
                select l.id, l.user_id, u.phone as user_phone, u.nickname as user_nickname,
                       l.type, l.amount, l.balance_after, l.source_type, l.source_id,
                       l.description, l.created_at
                from public.lychee_ledger l
                join public.app_user u on u.id = l.user_id
                where l.user_id = ?
                order by l.created_at desc, l.id desc
                limit 20
                """, (rs, rowNum) -> mapLycheeLedgerRow(rs), userId);
    }

    public BillingSummary billingSummary(String from, String to) {
        LocalDateTime fromTime = parseDateStart(from);
        LocalDateTime toTime = parseDateEnd(to);
        SqlParts paidParts = new SqlParts("from public.payment_order o where o.status = 'PAID'");
        addDateRange(paidParts, "coalesce(o.paid_at, o.updated_at)", fromTime, toTime);
        long paidOrderCount = countByParts(paidParts);
        long totalAmountCents = sumAmountByParts(paidParts);

        SqlParts membershipParts = new SqlParts("from public.payment_order o where o.status = 'PAID' and o.product_type = 'MEMBERSHIP'");
        addDateRange(membershipParts, "coalesce(o.paid_at, o.updated_at)", fromTime, toTime);
        long membershipAmountCents = sumAmountByParts(membershipParts);

        SqlParts topupParts = new SqlParts("from public.payment_order o where o.status = 'PAID' and o.product_type = 'LYCHEE_TOPUP'");
        addDateRange(topupParts, "coalesce(o.paid_at, o.updated_at)", fromTime, toTime);
        long lycheeTopupAmountCents = sumAmountByParts(topupParts);

        long subscribedUserCount = count("select count(distinct user_id) from public.payment_order where status = 'PAID' and product_type = 'MEMBERSHIP'");
        long activeMembershipCount = count("select count(*) from public.user_membership where status = 'ACTIVE' and expires_at > CURRENT_TIMESTAMP");
        List<MembershipPlanStat> planStats = jdbcTemplate.query("""
                select coalesce(plan_id, '-') as plan_id, count(*) as user_count
                from public.user_membership
                where status = 'ACTIVE' and expires_at > CURRENT_TIMESTAMP
                group by coalesce(plan_id, '-')
                order by user_count desc, plan_id asc
                """, (rs, rowNum) -> new MembershipPlanStat(rs.getString("plan_id"), rs.getLong("user_count")));
        return new BillingSummary(
                paidOrderCount,
                totalAmountCents,
                membershipAmountCents,
                lycheeTopupAmountCents,
                subscribedUserCount,
                activeMembershipCount,
                planStats
        );
    }

    public PageResult<PaymentOrderRow> paymentOrders(
            String status,
            String productType,
            String planId,
            String keyword,
            String from,
            String to,
            int page,
            int size
    ) {
        SqlParts parts = new SqlParts("""
                from public.payment_order o
                join public.app_user u on u.id = o.user_id
                where 1 = 1
                """);
        if (hasText(status)) {
            parts.add("and o.status = ?", normalizeStatus(status, PAYMENT_STATUSES, "订单状态无效"));
        }
        if (hasText(productType)) {
            parts.add("and o.product_type = ?", normalizeStatus(productType, PAYMENT_PRODUCT_TYPES, "商品类型无效"));
        }
        if (hasText(planId)) {
            parts.add("and o.plan_id = ?", normalizeStatus(planId, MEMBERSHIP_PLANS, "会员套餐无效"));
        }
        addDateRange(parts, "coalesce(o.paid_at, o.created_at)", parseDateStart(from), parseDateEnd(to));
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("""
                    and (
                        u.phone ilike ? or u.nickname ilike ? or o.public_id ilike ?
                        or o.out_trade_no ilike ? or o.wechat_transaction_id ilike ?
                        or cast(o.id as text) = ?
                    )
                    """, like, like, like, like, like, keyword.trim());
        }
        String select = """
                select o.id, o.public_id, o.out_trade_no, o.user_id, u.phone as user_phone,
                       u.nickname as user_nickname, o.product_type, o.plan_id, o.lychee_amount,
                       o.order_type, o.pay_channel, o.status, o.amount_cents, o.currency,
                       o.grant_lychee_amount, o.daily_reward_amount, o.membership_started_at,
                       o.membership_expires_at, o.wechat_transaction_id, o.error_code, o.error_message,
                       o.expires_at, o.paid_at, o.created_at, o.updated_at
                """;
        return queryPage(select, parts, "order by o.created_at desc", page, size, this::mapPaymentOrderRow);
    }

    public PageResult<MembershipRow> memberships(String status, String planId, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.user_membership m
                join public.app_user u on u.id = m.user_id
                where 1 = 1
                """);
        if (hasText(status)) {
            parts.add("and m.status = ?", normalizeStatus(status, MEMBERSHIP_STATUSES, "会员状态无效"));
        }
        if (hasText(planId)) {
            parts.add("and m.plan_id = ?", normalizeStatus(planId, MEMBERSHIP_PLANS, "会员套餐无效"));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (u.phone ilike ? or u.nickname ilike ? or cast(u.id as text) = ?)", like, like, keyword.trim());
        }
        String select = """
                select m.id, m.user_id, u.phone as user_phone, u.nickname as user_nickname,
                       m.plan_id, m.status, m.started_at, m.expires_at, m.daily_reward_amount,
                       m.created_at, m.updated_at
                """;
        return queryPage(select, parts, "order by m.updated_at desc", page, size, this::mapMembershipRow);
    }

    public PageResult<LycheeLedgerRow> lycheeLedger(Long userId, String type, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.lychee_ledger l
                join public.app_user u on u.id = l.user_id
                where 1 = 1
                """);
        if (userId != null) {
            parts.add("and l.user_id = ?", userId);
        }
        if (hasText(type)) {
            parts.add("and l.type = ?", type.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (u.phone ilike ? or u.nickname ilike ? or l.description ilike ? or cast(l.user_id as text) = ?)",
                    like, like, like, keyword.trim());
        }
        String select = """
                select l.id, l.user_id, u.phone as user_phone, u.nickname as user_nickname,
                       l.type, l.amount, l.balance_after, l.source_type, l.source_id,
                       l.description, l.created_at
                """;
        return queryPage(select, parts, "order by l.created_at desc, l.id desc", page, size, this::mapLycheeLedgerRow);
    }

    public PageResult<FeedbackRow> feedback(String status, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.user_feedback f
                join public.app_user u on u.id = f.user_id
                where 1 = 1
                """);
        if (hasText(status)) {
            parts.add("and f.status = ?", status.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (f.content ilike ? or f.contact ilike ? or f.page_label ilike ? or f.page_url ilike ? or u.phone ilike ? or u.nickname ilike ?)",
                    like, like, like, like, like, like);
        }
        String select = """
                select f.id, f.user_id, u.phone as user_phone, u.nickname as user_nickname, f.content, f.contact,
                       coalesce(f.image_urls::text, '[]') as image_urls, f.page_label, f.page_url, f.status,
                       f.handler_note, f.created_at, f.updated_at
                """;
        return queryPage(select, parts, "order by f.created_at desc", page, size, this::mapFeedbackRow);
    }

    public FeedbackRow feedbackDetail(long feedbackId) {
        return jdbcTemplate.queryForObject("""
                select f.id, f.user_id, u.phone as user_phone, u.nickname as user_nickname, f.content, f.contact,
                       coalesce(f.image_urls::text, '[]') as image_urls, f.page_label, f.page_url, f.status,
                       f.handler_note, f.created_at, f.updated_at
                from public.user_feedback f
                join public.app_user u on u.id = f.user_id
                where f.id = ?
                """, (rs, rowNum) -> mapFeedbackRow(rs), feedbackId);
    }

    @Transactional
    public void updateFeedback(long feedbackId, String status, String handlerNote, String actorPhone, HttpServletRequest request) {
        String normalized = normalizeStatus(status, FEEDBACK_STATUSES, "反馈状态不合法");
        FeedbackNotificationSeed seed = loadFeedbackNotificationSeed(feedbackId);
        int updated = jdbcTemplate.update("""
                update public.user_feedback
                set status = ?, handler_note = ?, updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, normalized, nullIfBlank(handlerNote), feedbackId);
        requireUpdated(updated, "反馈不存在");
        if (isFeedbackTerminal(normalized)) {
            insertFeedbackProcessedNotification(seed.userId(), actorPhone, feedbackId, handlerNote);
        }
        auditService.record(actorPhone, "UPDATE_FEEDBACK", "feedback", feedbackId, "status=" + normalized, request);
    }

    private FeedbackNotificationSeed loadFeedbackNotificationSeed(long feedbackId) {
        return jdbcTemplate.queryForObject("""
                select user_id, status
                from public.user_feedback
                where id = ?
                """, (rs, rowNum) -> new FeedbackNotificationSeed(
                rs.getLong("user_id"),
                rs.getString("status")
        ), feedbackId);
    }

    private void insertFeedbackProcessedNotification(long recipientUserId, String actorPhone, long feedbackId, String handlerNote) {
        Long actorUserId = findActorUserId(actorPhone);
        if (actorUserId == null) {
            return;
        }
        String content = hasText(handlerNote) ? handlerNote.trim() : "你的反馈已处理，感谢你帮助我们改进。";
        jdbcTemplate.update("""
                insert into public.user_notification (
                    id, recipient_user_id, actor_user_id, type, post_id, comment_id, feedback_id,
                    source_type, source_id, title, content, created_at
                ) values (
                    nextval('public.user_notification_id_seq'), ?, ?, 'FEEDBACK_PROCESSED', null, null, ?,
                    'FEEDBACK', ?, '反馈处理结果', ?, CURRENT_TIMESTAMP
                )
                on conflict (recipient_user_id, type, source_type, source_id) do nothing
                """, recipientUserId, actorUserId, feedbackId, feedbackId, limit(content, 500));
    }

    private Long findActorUserId(String actorPhone) {
        Long actorUserId = findUserIdByPhone(actorPhone);
        if (actorUserId != null) {
            return actorUserId;
        }
        return findUserIdByPhone(htmlUploadAuthorPhone());
    }

    private Long findUserIdByPhone(String phone) {
        if (!hasText(phone)) {
            return null;
        }
        List<Long> ids = jdbcTemplate.query("""
                select id
                from public.app_user
                where phone = ? and deleted_at is null
                order by id asc
                limit 1
                """, (rs, rowNum) -> rs.getLong("id"), phone.trim());
        return ids.isEmpty() ? null : ids.get(0);
    }

    private boolean isFeedbackTerminal(String status) {
        return "RESOLVED".equals(status) || "CLOSED".equals(status);
    }

    public PageResult<CommentRow> comments(Long postId, String status, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.post_comment c
                join public.app_user u on u.id = c.user_id
                join public.alumni_post p on p.id = c.post_id
                where 1 = 1
                """);
        if (postId != null) {
            parts.add("and c.post_id = ?", postId);
        }
        if (hasText(status)) {
            parts.add("and c.status = ?", normalizeStatus(status, COMMENT_STATUSES, "评论状态不合法"));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (c.content ilike ? or u.phone ilike ? or u.nickname ilike ?)", like, like, like);
        }
        String select = """
                select c.id, c.post_id, c.parent_id, c.user_id, u.phone as user_phone, u.nickname as user_nickname,
                       left(c.content, 260) as content, c.status, c.reject_reason, c.moderated_at,
                       p.status as post_status, c.created_at, c.updated_at
                """;
        return queryPage(select, parts, "order by c.created_at desc", page, size, this::mapCommentRow);
    }

    @Transactional
    public void approveComment(long commentId, String actorPhone, HttpServletRequest request) {
        int updated = jdbcTemplate.update("""
                update public.post_comment
                set status = 'APPROVED', reject_reason = null, moderated_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                where id = ? and status <> 'DELETED'
                """, commentId);
        requireUpdated(updated, "评论不存在或已删除");
        auditService.record(actorPhone, "APPROVE_COMMENT", "comment", commentId, null, request);
    }

    @Transactional
    public void rejectComment(long commentId, String reason, String actorPhone, HttpServletRequest request) {
        if (!hasText(reason)) {
            throw new IllegalArgumentException("拒绝原因不能为空");
        }
        int updated = jdbcTemplate.update("""
                update public.post_comment
                set status = 'REJECTED', reject_reason = ?, moderated_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                where id = ? and status <> 'DELETED'
                """, reason.trim(), commentId);
        requireUpdated(updated, "评论不存在或已删除");
        auditService.record(actorPhone, "REJECT_COMMENT", "comment", commentId, limit(reason.trim(), 300), request);
    }

    @Transactional
    public void deleteComment(long commentId, String actorPhone, HttpServletRequest request) {
        int updated = jdbcTemplate.update("""
                update public.post_comment
                set status = 'DELETED', updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, commentId);
        requireUpdated(updated, "评论不存在");
        auditService.record(actorPhone, "DELETE_COMMENT", "comment", commentId, null, request);
    }

    public PageResult<PlaceRow> places(String campusId, Boolean enabled, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("from public.campus_place cp where 1 = 1");
        if (hasText(campusId)) {
            parts.add("and cp.campus_id = ?", campusId.trim());
        }
        if (enabled != null) {
            parts.add("and cp.enabled = ?", enabled);
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (cp.place_name ilike ? or cp.place_id ilike ? or cp.kind ilike ?)", like, like, like);
        }
        String select = """
                select cp.id, cp.campus_id, cp.place_id, cp.place_name, cp.kind, cp.lng, cp.lat, cp.enabled,
                       cp.sort_order, cp.created_at, cp.updated_at,
                       (select count(*) from public.alumni_post p where p.campus_id = cp.campus_id and p.place_id = cp.place_id) as post_count
                """;
        return queryPage(select, parts, "order by cp.campus_id asc, cp.sort_order asc, cp.id asc", page, size, this::mapPlaceRow);
    }

    public List<CampusOption> enabledCampuses() {
        return jdbcTemplate.query("""
                select distinct campus_id
                from public.campus_place
                where enabled = true
                order by campus_id asc
                """, (rs, rowNum) -> {
            String campusId = rs.getString("campus_id");
            return new CampusOption(campusId, campusLabel(campusId));
        });
    }

    public List<PlaceOption> enabledPlaceOptions() {
        return jdbcTemplate.query("""
                select campus_id, place_id, place_name
                from public.campus_place
                where enabled = true
                order by campus_id asc, sort_order asc, place_name asc, id asc
                """, (rs, rowNum) -> new PlaceOption(
                rs.getString("campus_id"),
                rs.getString("place_id"),
                rs.getString("place_name")
        ));
    }

    @Transactional
    public void setPlaceEnabled(long id, boolean enabled, String actorPhone, HttpServletRequest request) {
        int updated = jdbcTemplate.update("""
                update public.campus_place
                set enabled = ?, updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, enabled, id);
        requireUpdated(updated, "地点不存在");
        auditService.record(actorPhone, enabled ? "ENABLE_PLACE" : "DISABLE_PLACE", "place", id, null, request);
    }

    public PageResult<KnowledgeRow> knowledge(String status, String sourceType, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("from public.knowledge_document d where 1 = 1");
        if (hasText(status)) {
            parts.add("and d.status = ?", status.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(sourceType)) {
            parts.add("and d.source_type = ?", sourceType.trim());
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (d.title ilike ? or d.department ilike ? or d.summary ilike ? or d.source_path ilike ?)", like, like, like, like);
        }
        String select = """
                select d.id, d.title, d.source_type, d.source_path, d.source_url, d.department, d.publish_time,
                       d.category, d.status, d.official, d.desensitized, left(coalesce(d.summary, d.clean_text, ''), 220) as summary,
                       d.created_at, d.updated_at,
                       (select count(*) from public.knowledge_chunk c where c.document_id = d.id) as chunk_count
                """;
        return queryPage(select, parts, "order by coalesce(d.publish_time, d.created_at) desc", page, size, this::mapKnowledgeRow);
    }

    @Transactional
    public void setKnowledgeStatus(long id, String status, String actorPhone, HttpServletRequest request) {
        String normalized = normalizeStatus(status, KNOWLEDGE_STATUSES, "知识库状态不合法");
        int updated = jdbcTemplate.update("""
                update public.knowledge_document
                set status = ?, updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, normalized, id);
        requireUpdated(updated, "知识库文档不存在");
        jdbcTemplate.update("update public.knowledge_chunk set status = ? where document_id = ?", normalized, id);
        auditService.record(actorPhone, "UPDATE_KNOWLEDGE_STATUS", "knowledge_document", id, "status=" + normalized, request);
    }

    public PageResult<AiUsageRow> aiUsages(String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.ai_usage_ledger a
                join public.app_user u on u.id = a.user_id
                where 1 = 1
                """);
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (u.phone ilike ? or u.nickname ilike ? or a.request_id ilike ? or a.feature ilike ?)", like, like, like, like);
        }
        String select = """
                select a.id, a.user_id, u.phone as user_phone, u.nickname as user_nickname, a.request_id,
                       a.feature, a.status, a.amount, a.remaining_lychee_count, a.prompt_tokens,
                       a.completion_tokens, a.total_tokens, a.cache_hit_tokens, a.cache_miss_tokens,
                       a.error_code, a.created_at, a.updated_at
                """;
        return queryPage(select, parts, "order by a.created_at desc", page, size, this::mapAiUsageRow);
    }

    public PageResult<AuditRow> auditLogs(String keyword, int page, int size) {
        SqlParts parts = new SqlParts("from public.admin_audit_log l where 1 = 1");
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (l.actor_phone ilike ? or l.action ilike ? or l.target_type ilike ? or l.detail ilike ?)", like, like, like, like);
        }
        String select = """
                select l.id, l.actor_user_id, l.actor_phone, l.action, l.target_type, l.target_id,
                       l.detail, l.ip_address, l.user_agent, l.created_at
                """;
        return queryPage(select, parts, "order by l.created_at desc", page, size, this::mapAuditRow);
    }

    public List<String> postStatuses() {
        return POST_STATUSES;
    }

    public List<String> postContentTypes() {
        return POST_CONTENT_TYPES;
    }

    public List<String> postCategories() {
        return POST_CATEGORIES;
    }

    public List<String> aiToolCategories() {
        return AI_TOOL_CATEGORIES;
    }

    public List<String> activityStages() {
        return ACTIVITY_STAGES;
    }

    public List<String> activityParticipationModes() {
        return ACTIVITY_PARTICIPATION_MODES;
    }

    public List<String> activityRegistrationStatuses() {
        return ACTIVITY_REGISTRATION_STATUSES;
    }

    public List<String> activitySubmissionStatuses() {
        return ACTIVITY_SUBMISSION_STATUSES;
    }

    public List<String> activitySubmissionSourceTypes() {
        return ACTIVITY_SUBMISSION_SOURCE_TYPES;
    }

    public List<String> activityAwardTypes() {
        return ACTIVITY_AWARD_TYPES;
    }

    public List<String> activityClaimStatuses() {
        return ACTIVITY_CLAIM_STATUSES;
    }

    public List<String> feedbackStatuses() {
        return FEEDBACK_STATUSES;
    }

    public List<String> commentStatuses() {
        return COMMENT_STATUSES;
    }

    public List<String> knowledgeStatuses() {
        return KNOWLEDGE_STATUSES;
    }

    public List<String> paymentStatuses() {
        return PAYMENT_STATUSES;
    }

    public List<String> paymentProductTypes() {
        return PAYMENT_PRODUCT_TYPES;
    }

    public List<String> membershipStatuses() {
        return MEMBERSHIP_STATUSES;
    }

    public List<String> membershipPlans() {
        return MEMBERSHIP_PLANS;
    }

    public List<String> moderationTargetTypes() {
        return MODERATION_TARGET_TYPES;
    }

    public List<String> moderationDecisions() {
        return MODERATION_DECISIONS;
    }

    public PageResult<ModerationRecordRow> moderation(String targetType, String decision, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.content_moderation_record r
                left join public.app_user u on u.id = r.user_id
                where 1 = 1
                """);
        if (hasText(targetType)) {
            parts.add("and r.target_type = ?", targetType.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(decision)) {
            parts.add("and r.decision = ?", decision.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("""
                    and (
                        r.target_url ilike ? or r.risk_labels ilike ? or r.reason ilike ?
                        or u.phone ilike ? or u.nickname ilike ?
                    )
                    """, like, like, like, like, like);
        }
        String select = """
                select r.id, r.target_type, r.user_id, r.target_id, r.target_url, r.service_code, r.decision,
                       r.risk_labels, r.reason, r.raw_response, r.created_at
                """;
        return queryPage(select, parts, "order by r.created_at desc", page, size, this::mapModerationRecordRow);
    }

    public List<ModerationRecordRow> moderationRecords(String targetType, long targetId) {
        return jdbcTemplate.query("""
                select id, target_type, user_id, target_id, target_url, service_code, decision,
                       risk_labels, reason, raw_response, created_at
                from public.content_moderation_record
                where target_type = ? and target_id = ?
                order by created_at desc
                limit 20
                """, (rs, rowNum) -> mapModerationRecordRow(rs), targetType, targetId);
    }

    public List<ModerationRecordRow> postModerationRecords(long postId) {
        return jdbcTemplate.query("""
                select id, target_type, user_id, target_id, target_url, service_code, decision,
                       risk_labels, reason, raw_response, created_at
                from public.content_moderation_record
                where target_id = ?
                  and target_type in ('POST', 'POST_IMAGE')
                order by created_at desc
                limit 40
                """, (rs, rowNum) -> mapModerationRecordRow(rs), postId);
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0L : value;
    }

    private long countByParts(SqlParts parts) {
        Long value = jdbcTemplate.queryForObject("select count(*) " + parts.fromWhere, Long.class, parts.args.toArray());
        return value == null ? 0L : value;
    }

    private long sumAmountByParts(SqlParts parts) {
        Long value = jdbcTemplate.queryForObject("select coalesce(sum(amount_cents), 0) " + parts.fromWhere, Long.class, parts.args.toArray());
        return value == null ? 0L : value;
    }

    private void addDateRange(SqlParts parts, String column, LocalDateTime from, LocalDateTime to) {
        if (from != null) {
            parts.add("and " + column + " >= ?", Timestamp.valueOf(from));
        }
        if (to != null) {
            parts.add("and " + column + " < ?", Timestamp.valueOf(to));
        }
    }

    private LocalDateTime parseDateStart(String value) {
        if (!hasText(value)) {
            return null;
        }
        return LocalDate.parse(value.trim()).atStartOfDay();
    }

    private LocalDateTime parseDateEnd(String value) {
        if (!hasText(value)) {
            return null;
        }
        return LocalDate.parse(value.trim()).plusDays(1).atStartOfDay();
    }

    private <T> PageResult<T> queryPage(String select, SqlParts parts, String orderBy, int page, int size, RowMapperWithException<T> mapper) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        String countSql = "select count(*) " + parts.fromWhere;
        Long total = jdbcTemplate.queryForObject(countSql, Long.class, parts.args.toArray());
        String sql = select + " " + parts.fromWhere + " " + orderBy + " limit ? offset ?";
        List<Object> args = new ArrayList<>(parts.args);
        args.add(safeSize);
        args.add(safePage * safeSize);
        List<T> items = jdbcTemplate.query(sql, (rs, rowNum) -> mapper.map(rs), args.toArray());
        return PageResult.of(items, safePage, safeSize, total == null ? 0 : total);
    }

    private PostRow mapPostRow(ResultSet rs) throws SQLException {
        return new PostRow(
                rs.getLong("id"),
                rs.getString("campus_id"),
                rs.getString("place_id"),
                rs.getString("place_name"),
                rs.getString("content_type"),
                rs.getString("status"),
                rs.getString("category"),
                rs.getString("excerpt"),
                rs.getString("ai_tool_id"),
                rs.getString("ai_tool_title"),
                rs.getString("ai_tool_category"),
                rs.getString("ai_tool_cover_url"),
                rs.getString("ai_tool_active_version_id"),
                rs.getBoolean("template_enabled"),
                rs.getLong("author_id"),
                rs.getString("author_phone"),
                rs.getString("author_nickname"),
                rs.getLong("like_count"),
                rs.getLong("comment_count"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private PostUpdateRow mapPostUpdateRow(ResultSet rs) throws SQLException {
        return new PostUpdateRow(
                rs.getLong("id"),
                rs.getLong("post_id"),
                rs.getLong("author_user_id"),
                rs.getString("author_phone"),
                rs.getString("author_nickname"),
                rs.getString("session_public_id"),
                rs.getLong("revision_id"),
                rs.getInt("revision_no"),
                rs.getString("campus_id"),
                rs.getString("place_id"),
                rs.getString("category"),
                rs.getString("plain_body_snapshot"),
                rs.getString("status"),
                rs.getString("reject_reason"),
                rs.getObject("reviewed_at", LocalDateTime.class),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private PostDetail mapPostDetail(ResultSet rs, int rowNum) throws SQLException {
        return new PostDetail(
                rs.getLong("id"),
                rs.getString("campus_id"),
                rs.getString("place_id"),
                rs.getString("place_name"),
                rs.getObject("lng", Double.class),
                rs.getObject("lat", Double.class),
                rs.getString("content_type"),
                rs.getString("body"),
                rs.getString("plain_body"),
                rs.getString("status"),
                rs.getString("category"),
                rs.getString("reject_reason"),
                rs.getString("ai_tool_id"),
                rs.getString("ai_tool_title"),
                rs.getString("ai_tool_description"),
                rs.getString("ai_tool_category"),
                rs.getString("ai_tool_cover_url"),
                rs.getString("ai_tool_active_version_id"),
                readJsonStringList(rs.getString("images")),
                rs.getBoolean("review_required"),
                readJsonStringList(rs.getString("risk_flags")),
                readExternalAssets(rs.getString("external_assets_snapshot")),
                externalScripts(rs.getString("body")),
                externalStylesheets(rs.getString("body")),
                externalAssets(rs.getString("body")),
                List.of(),
                rs.getBoolean("template_enabled"),
                rs.getString("template_title"),
                rs.getString("template_description"),
                rs.getInt("template_sort_order"),
                rs.getBoolean("template_featured"),
                rs.getObject("templated_at", LocalDateTime.class),
                rs.getLong("author_id"),
                rs.getString("author_phone"),
                rs.getString("author_nickname"),
                rs.getString("avatar_url"),
                rs.getLong("like_count"),
                rs.getLong("comment_count"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private List<String> externalScripts(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        Set<String> values = new LinkedHashSet<>();
        Matcher matcher = SCRIPT_SRC_PATTERN.matcher(body);
        while (matcher.find()) {
            String src = matcher.group(2) == null ? "" : matcher.group(2).trim();
            if (src.startsWith("https://") && !src.contains("/web-libs/")) {
                values.add(src);
            }
        }
        return List.copyOf(values);
    }

    private List<String> externalStylesheets(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        Set<String> values = new LinkedHashSet<>();
        Matcher matcher = STYLESHEET_HREF_PATTERN.matcher(body);
        while (matcher.find()) {
            String href = matcher.group(3) == null ? "" : matcher.group(3).trim();
            if (href.startsWith("https://") && !href.contains("/web-libs/")) {
                values.add(href);
            }
        }
        return List.copyOf(values);
    }

    private List<String> externalAssets(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        Set<String> values = new LinkedHashSet<>();
        Matcher matcher = RESOURCE_URL_PATTERN.matcher(body);
        while (matcher.find()) {
            String value = matcher.group(2) != null ? matcher.group(2) : matcher.group(4);
            if (value != null && !value.contains("/web-libs/")) {
                values.add(value.trim());
            }
        }
        values.removeAll(externalScripts(body));
        values.removeAll(externalStylesheets(body));
        return List.copyOf(values);
    }

    private UserRow mapUserRow(ResultSet rs) throws SQLException {
        return new UserRow(
                rs.getLong("id"),
                rs.getString("phone"),
                rs.getString("nickname"),
                rs.getString("avatar_url"),
                rs.getInt("lychee_count"),
                rs.getInt("permanent_lychee_count"),
                rs.getInt("daily_lychee_count"),
                rs.getObject("daily_lychee_date", LocalDate.class),
                rs.getBoolean("disabled"),
                rs.getObject("deleted_at", LocalDateTime.class),
                rs.getInt("token_version"),
                rs.getObject("last_login_at", LocalDateTime.class),
                rs.getLong("post_count"),
                rs.getLong("comment_count"),
                rs.getLong("like_count"),
                rs.getLong("feedback_count"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private UserDetail mapUserDetail(ResultSet rs, int rowNum) throws SQLException {
        UserRow row = mapUserRow(rs);
        return new UserDetail(row, rs.getLong("ai_lychee_spent"));
    }

    private FeedbackRow mapFeedbackRow(ResultSet rs) throws SQLException {
        return new FeedbackRow(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("user_phone"),
                rs.getString("user_nickname"),
                rs.getString("content"),
                rs.getString("contact"),
                readJsonStringList(rs.getString("image_urls")),
                rs.getString("page_label"),
                rs.getString("page_url"),
                rs.getString("status"),
                rs.getString("handler_note"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private CommentRow mapCommentRow(ResultSet rs) throws SQLException {
        return new CommentRow(
                rs.getLong("id"),
                rs.getLong("post_id"),
                rs.getObject("parent_id", Long.class),
                rs.getLong("user_id"),
                rs.getString("user_phone"),
                rs.getString("user_nickname"),
                rs.getString("content"),
                rs.getString("status"),
                rs.getString("reject_reason"),
                rs.getObject("moderated_at", LocalDateTime.class),
                rs.getString("post_status"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private PlaceRow mapPlaceRow(ResultSet rs) throws SQLException {
        return new PlaceRow(
                rs.getLong("id"),
                rs.getString("campus_id"),
                rs.getString("place_id"),
                rs.getString("place_name"),
                rs.getString("kind"),
                rs.getDouble("lng"),
                rs.getDouble("lat"),
                rs.getBoolean("enabled"),
                rs.getInt("sort_order"),
                rs.getLong("post_count"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private KnowledgeRow mapKnowledgeRow(ResultSet rs) throws SQLException {
        return new KnowledgeRow(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("source_type"),
                rs.getString("source_path"),
                rs.getString("source_url"),
                rs.getString("department"),
                rs.getObject("publish_time", LocalDateTime.class),
                rs.getString("category"),
                rs.getString("status"),
                rs.getBoolean("official"),
                rs.getBoolean("desensitized"),
                rs.getString("summary"),
                rs.getLong("chunk_count"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private AiUsageRow mapAiUsageRow(ResultSet rs) throws SQLException {
        return new AiUsageRow(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("user_phone"),
                rs.getString("user_nickname"),
                rs.getString("request_id"),
                rs.getString("feature"),
                rs.getString("status"),
                rs.getInt("amount"),
                rs.getInt("remaining_lychee_count"),
                rs.getInt("prompt_tokens"),
                rs.getInt("completion_tokens"),
                rs.getInt("total_tokens"),
                rs.getInt("cache_hit_tokens"),
                rs.getInt("cache_miss_tokens"),
                rs.getString("error_code"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private PaymentOrderRow mapPaymentOrderRow(ResultSet rs) throws SQLException {
        return new PaymentOrderRow(
                rs.getLong("id"),
                rs.getString("public_id"),
                rs.getString("out_trade_no"),
                rs.getLong("user_id"),
                rs.getString("user_phone"),
                rs.getString("user_nickname"),
                rs.getString("product_type"),
                rs.getString("plan_id"),
                rs.getObject("lychee_amount", Integer.class),
                rs.getString("order_type"),
                rs.getString("pay_channel"),
                rs.getString("status"),
                rs.getInt("amount_cents"),
                rs.getString("currency"),
                rs.getInt("grant_lychee_amount"),
                rs.getInt("daily_reward_amount"),
                rs.getObject("membership_started_at", LocalDateTime.class),
                rs.getObject("membership_expires_at", LocalDateTime.class),
                rs.getString("wechat_transaction_id"),
                rs.getString("error_code"),
                rs.getString("error_message"),
                rs.getObject("expires_at", LocalDateTime.class),
                rs.getObject("paid_at", LocalDateTime.class),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private MembershipRow mapMembershipRow(ResultSet rs) throws SQLException {
        return new MembershipRow(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("user_phone"),
                rs.getString("user_nickname"),
                rs.getString("plan_id"),
                rs.getString("status"),
                rs.getObject("started_at", LocalDateTime.class),
                rs.getObject("expires_at", LocalDateTime.class),
                rs.getInt("daily_reward_amount"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private LycheeLedgerRow mapLycheeLedgerRow(ResultSet rs) throws SQLException {
        return new LycheeLedgerRow(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("user_phone"),
                rs.getString("user_nickname"),
                rs.getString("type"),
                rs.getInt("amount"),
                rs.getInt("balance_after"),
                rs.getString("source_type"),
                rs.getObject("source_id", Long.class),
                rs.getString("description"),
                rs.getObject("created_at", LocalDateTime.class)
        );
    }

    private AuditRow mapAuditRow(ResultSet rs) throws SQLException {
        return new AuditRow(
                rs.getLong("id"),
                rs.getObject("actor_user_id", Long.class),
                rs.getString("actor_phone"),
                rs.getString("action"),
                rs.getString("target_type"),
                rs.getObject("target_id", Long.class),
                rs.getString("detail"),
                rs.getString("ip_address"),
                rs.getString("user_agent"),
                rs.getObject("created_at", LocalDateTime.class)
        );
    }

    private ModerationRecordRow mapModerationRecordRow(ResultSet rs) throws SQLException {
        return new ModerationRecordRow(
                rs.getLong("id"),
                rs.getString("target_type"),
                rs.getObject("user_id", Long.class),
                rs.getObject("target_id", Long.class),
                rs.getString("target_url"),
                rs.getString("service_code"),
                rs.getString("decision"),
                rs.getString("risk_labels"),
                rs.getString("reason"),
                rs.getString("raw_response"),
                rs.getObject("created_at", LocalDateTime.class)
        );
    }

    private ActivityConfigRow mapActivityConfigRow(ResultSet rs, int rowNum) throws SQLException {
        return new ActivityConfigRow(
                rs.getLong("id"),
                rs.getString("public_id"),
                rs.getString("title"),
                rs.getString("short_title"),
                rs.getString("season"),
                rs.getString("theme"),
                rs.getString("slogan"),
                rs.getString("stage"),
                rs.getString("stage_label"),
                rs.getInt("participant_limit"),
                rs.getInt("max_submissions_per_user"),
                rs.getBoolean("registration_enabled"),
                rs.getBoolean("submission_enabled"),
                rs.getBoolean("voting_enabled"),
                rs.getString("poster_url"),
                rs.getString("group_qr_url"),
                rs.getString("qa_group_qr_url"),
                rs.getString("claim_qr_url"),
                rs.getString("claim_note"),
                rs.getString("content_html"),
                rs.getString("prizes_json"),
                rs.getObject("award_published_at", LocalDateTime.class),
                rs.getObject("updated_by", Long.class),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private ActivityRegistrationRow mapActivityRegistrationRow(ResultSet rs) throws SQLException {
        return new ActivityRegistrationRow(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("user_phone"),
                rs.getString("user_nickname"),
                rs.getString("nickname"),
                rs.getString("wechat"),
                rs.getString("participation_mode"),
                rs.getString("project_idea"),
                rs.getString("status"),
                rs.getString("admin_note"),
                rs.getString("team_no"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private ActivitySubmissionRow mapActivitySubmissionRow(ResultSet rs) throws SQLException {
        return new ActivitySubmissionRow(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("user_phone"),
                rs.getString("user_nickname"),
                rs.getLong("post_id"),
                rs.getString("content_type"),
                rs.getString("post_status"),
                rs.getString("ai_tool_id"),
                rs.getString("ai_tool_title"),
                rs.getString("ai_tool_category"),
                rs.getString("source_type"),
                rs.getString("status"),
                rs.getString("title"),
                rs.getString("excerpt"),
                rs.getString("review_suggestion"),
                rs.getString("admin_note"),
                rs.getBoolean("featured_synced"),
                rs.getLong("vote_count"),
                rs.getObject("award_id", Long.class),
                rs.getString("award_title"),
                rs.getObject("award_rank", Integer.class),
                rs.getObject("submitted_at", LocalDateTime.class),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private ActivityAwardRow mapActivityAwardRow(ResultSet rs) throws SQLException {
        return new ActivityAwardRow(
                rs.getLong("id"),
                rs.getLong("submission_id"),
                rs.getLong("post_id"),
                rs.getString("submission_title"),
                rs.getLong("user_id"),
                rs.getString("user_phone"),
                rs.getString("user_nickname"),
                rs.getString("content_type"),
                rs.getString("ai_tool_id"),
                rs.getString("ai_tool_title"),
                rs.getString("award_type"),
                rs.getObject("award_rank", Integer.class),
                rs.getString("award_title"),
                rs.getString("prize_value"),
                rs.getObject("judge_score", Integer.class),
                rs.getString("judge_note"),
                rs.getString("claim_status"),
                rs.getString("claim_note"),
                rs.getObject("published_at", LocalDateTime.class),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private HtmlTemplateRow mapHtmlTemplateRow(ResultSet rs) throws SQLException {
        return new HtmlTemplateRow(
                rs.getLong("id"),
                rs.getString("campus_id"),
                rs.getString("place_id"),
                rs.getString("place_name"),
                rs.getString("template_title"),
                rs.getString("template_description"),
                rs.getInt("template_sort_order"),
                rs.getBoolean("template_featured"),
                rs.getObject("templated_at", LocalDateTime.class),
                rs.getString("excerpt"),
                rs.getLong("author_id"),
                rs.getString("author_phone"),
                rs.getString("author_nickname"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }


    private void requireUpdated(int updated, String message) {
        if (updated <= 0) {
            throw new IllegalArgumentException(message);
        }
    }

    private long ensureActivityConfig() {
        List<Long> ids = jdbcTemplate.query("""
                select id
                from public.activity_config
                where public_id = ?
                limit 1
                """, (rs, rowNum) -> rs.getLong("id"), DEFAULT_ACTIVITY_ID);
        if (!ids.isEmpty()) {
            return ids.get(0);
        }
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            var ps = connection.prepareStatement("""
                    insert into public.activity_config(public_id, title, short_title, season, theme, slogan, stage, stage_label)
                    values (?, 'Aha! 啊哈 S1', 'Aha! 啊哈 S1', 'S1', '', '', 'REGISTRATION', '报名中')
                    on conflict (public_id) do nothing
                    """, new String[]{"id"});
            ps.setString(1, DEFAULT_ACTIVITY_ID);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key != null) {
            return key.longValue();
        }
        Long id = jdbcTemplate.queryForObject("select id from public.activity_config where public_id = ?", Long.class, DEFAULT_ACTIVITY_ID);
        if (id == null) {
            throw new IllegalStateException("活动配置初始化失败");
        }
        return id;
    }

    private long requireActivityIdByPublicId(String publicId) {
        List<Long> ids = jdbcTemplate.query("""
                select id
                from public.activity_config
                where public_id = ?
                limit 1
                """, (rs, rowNum) -> rs.getLong("id"), publicId);
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("活动不存在");
        }
        return ids.get(0);
    }

    private ActivityStats activityStats(long activityId) {
        return new ActivityStats(
                count("select count(*) from public.activity_registration where activity_id = " + activityId + " and status = 'ACTIVE'"),
                count("select count(*) from public.activity_submission where activity_id = " + activityId),
                count("select count(*) from public.activity_submission where activity_id = " + activityId + " and status = 'APPROVED'"),
                count("""
                        select count(*)
                        from public.activity_vote v
                        join public.activity_submission s on s.id = v.submission_id
                        where s.activity_id = """ + activityId),
                count("select count(*) from public.activity_award where activity_id = " + activityId)
        );
    }

    private void requireActivitySubmission(long activityId, long submissionId) {
        Integer count = jdbcTemplate.queryForObject("""
                select count(*)
                from public.activity_submission
                where id = ? and activity_id = ?
                """, Integer.class, submissionId, activityId);
        if (count == null || count == 0) {
            throw new IllegalArgumentException("活动投稿不存在");
        }
    }

    private void requireActiveUser(long userId) {
        Integer count = jdbcTemplate.queryForObject("""
                select count(*)
                from public.app_user
                where id = ? and deleted_at is null and disabled = false
                """, Integer.class, userId);
        if (count == null || count == 0) {
            throw new IllegalArgumentException("作者用户不存在或已禁用");
        }
    }

    private PlaceLocation requireEnabledPlace(String campusId, String placeId) {
        if (!hasText(campusId) || !hasText(placeId)) {
            throw new IllegalArgumentException("校区和地点不能为空");
        }
        List<PlaceLocation> places = jdbcTemplate.query("""
                select campus_id, place_id, lng, lat
                from public.campus_place
                where campus_id = ?
                  and enabled = true
                  and (place_id = ? or place_name = ?)
                order by case when place_id = ? then 0 else 1 end, sort_order asc, id asc
                limit 1
                """, (rs, rowNum) -> new PlaceLocation(
                        rs.getString("campus_id"),
                        rs.getString("place_id"),
                        rs.getDouble("lng"),
                        rs.getDouble("lat")
                ), campusId.trim(), placeId.trim(), placeId.trim(), placeId.trim());
        if (places.isEmpty()) {
            throw new IllegalArgumentException("地点不存在或未启用");
        }
        return places.get(0);
    }

    private String campusLabel(String campusId) {
        if (campusId == null) {
            return "";
        }
        return switch (campusId) {
            case "szu" -> "深圳大学";
            case "yuehai" -> "粤海校区";
            case "lihu" -> "丽湖校区";
            default -> campusId;
        };
    }

    private List<String> readJsonStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> values = objectMapper.readValue(json, new TypeReference<>() {
            });
            return values == null
                    ? List.of()
                    : values.stream().filter(this::hasText).toList();
        } catch (Exception ex) {
            return List.of();
        }
    }

    private List<AdminHtmlProjectImportService.ExternalAssetSnapshot> readExternalAssets(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<AdminHtmlProjectImportService.ExternalAssetSnapshot> values = objectMapper.readValue(json, new TypeReference<>() {
            });
            return values == null ? List.of() : values;
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String writeJsonStringList(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? List.of() : values);
        } catch (Exception ex) {
            return "[]";
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? List.of() : value);
        } catch (Exception ex) {
            return "[]";
        }
    }

    private List<DraftFile> draftFiles(long revisionId) {
        return jdbcTemplate.query("""
                select f.path, f.language, b.content
                from public.agent_web_draft_revision_file f
                join public.agent_web_draft_file_blob b on b.id = f.blob_id
                where f.revision_id = ?
                order by f.sort_order asc, f.id asc
                """, (rs, rowNum) -> new DraftFile(
                rs.getString("path"),
                rs.getString("language"),
                rs.getString("content")
        ), revisionId);
    }

    private String composeDraftBody(List<DraftFile> files) {
        StringBuilder body = new StringBuilder();
        DraftFile index = files.stream()
                .filter(file -> "html".equalsIgnoreCase(file.language()) && file.path().toLowerCase(Locale.ROOT).endsWith("index.html"))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("更新版本缺少 index.html"));
        for (DraftFile file : files) {
            if ("css".equalsIgnoreCase(file.language())) {
                body.append("<style>").append(file.content()).append("</style>\n");
            }
        }
        body.append(Jsoup.parse(index.content()).body().html());
        for (DraftFile file : files) {
            if ("javascript".equalsIgnoreCase(file.language())) {
                body.append("\n<script>").append(file.content()).append("</script>");
            }
        }
        return body.toString().trim();
    }

    private String normalizeStatus(String status, List<String> allowed, String message) {
        String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw new IllegalArgumentException(message);
        }
        return normalized;
    }

    private String normalizeActivityImageField(String field) {
        String normalized = field == null ? "" : field.trim().toLowerCase(Locale.ROOT);
        if (!ACTIVITY_IMAGE_FIELDS.contains(normalized)) {
            throw new IllegalArgumentException("活动图片字段无效");
        }
        return normalized;
    }

    private String normalizeActivityPublicId(String publicId) {
        String normalized = publicId == null ? "" : publicId.trim().toLowerCase(Locale.ROOT);
        if (!normalized.matches("[a-z0-9][a-z0-9_-]{1,62}[a-z0-9]")) {
            throw new IllegalArgumentException("活动标识只能包含小写字母、数字、短横线、下划线，长度 3-64");
        }
        return normalized;
    }

    private String normalizeJsonArray(String json) {
        if (!hasText(json)) {
            return "[]";
        }
        try {
            Object value = objectMapper.readValue(json, Object.class);
            if (!(value instanceof List<?>)) {
                throw new IllegalArgumentException("奖品配置必须是 JSON 数组");
            }
            return objectMapper.writeValueAsString(value);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("奖品配置不是合法 JSON");
        }
    }

    private String firstNonBlank(String first, String fallback) {
        return hasText(first) ? first.trim() : fallback;
    }

    private String nullIfBlank(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private String limit(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static final class SqlParts {
        private String fromWhere;
        private final List<Object> args = new ArrayList<>();

        private SqlParts(String fromWhere) {
            this.fromWhere = fromWhere;
        }

        private SqlParts(String fromWhere, Object... values) {
            this.fromWhere = fromWhere;
            args.addAll(List.of(values));
        }

        private void add(String sql, Object... values) {
            fromWhere = fromWhere + "\n" + sql;
            args.addAll(List.of(values));
        }
    }

    @FunctionalInterface
    private interface RowMapperWithException<T> {
        T map(ResultSet rs) throws SQLException;
    }

    public record Dashboard(
            long pendingPosts,
            long activeFeedback,
            long totalUsers,
            long todayUsers,
            long todayPosts,
            long todayComments,
            long todayAiUsages,
            long knowledgeDocuments,
            long enabledPlaces
    ) {
    }

    public record ActivityDashboard(
            ActivityConfigRow activity,
            ActivityStats stats
    ) {
    }

    public record ActivityStats(
            long participantCount,
            long submissionCount,
            long approvedSubmissionCount,
            long voteCount,
            long awardCount
    ) {
    }

    public record ActivityConfigRow(
            long id,
            String publicId,
            String title,
            String shortTitle,
            String season,
            String theme,
            String slogan,
            String stage,
            String stageLabel,
            int participantLimit,
            int maxSubmissionsPerUser,
            boolean registrationEnabled,
            boolean submissionEnabled,
            boolean votingEnabled,
            String posterUrl,
            String groupQrUrl,
            String qaGroupQrUrl,
            String claimQrUrl,
            String claimNote,
            String contentHtml,
            String prizesJson,
            LocalDateTime awardPublishedAt,
            Long updatedBy,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record ActivityRegistrationRow(
            long id,
            long userId,
            String userPhone,
            String userNickname,
            String nickname,
            String wechat,
            String participationMode,
            String projectIdea,
            String status,
            String adminNote,
            String teamNo,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record ActivitySubmissionRow(
            long id,
            long userId,
            String userPhone,
            String userNickname,
            long postId,
            String contentType,
            String postStatus,
            String aiToolId,
            String aiToolTitle,
            String aiToolCategory,
            String sourceType,
            String status,
            String title,
            String excerpt,
            String reviewSuggestion,
            String adminNote,
            boolean featuredSynced,
            long voteCount,
            Long awardId,
            String awardTitle,
            Integer awardRank,
            LocalDateTime submittedAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        public String renderUrl() {
            return aiToolId == null || aiToolId.isBlank() ? null : "/api/ai-tools/" + aiToolId + "/render";
        }
    }

    public record ActivityAwardRow(
            long id,
            long submissionId,
            long postId,
            String submissionTitle,
            long userId,
            String userPhone,
            String userNickname,
            String contentType,
            String aiToolId,
            String aiToolTitle,
            String awardType,
            Integer awardRank,
            String awardTitle,
            String prizeValue,
            Integer judgeScore,
            String judgeNote,
            String claimStatus,
            String claimNote,
            LocalDateTime publishedAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        public String renderUrl() {
            return aiToolId == null || aiToolId.isBlank() ? null : "/api/ai-tools/" + aiToolId + "/render";
        }
    }

    public record ActivityAwardsData(
            ActivityDashboard dashboard,
            List<ActivityAwardRow> awards,
            List<ActivitySubmissionRow> candidates
    ) {
    }

    public record PostRow(
            long id,
            String campusId,
            String placeId,
            String placeName,
            String contentType,
            String status,
            String category,
            String excerpt,
            String aiToolId,
            String aiToolTitle,
            String aiToolCategory,
            String aiToolCoverUrl,
            String aiToolActiveVersionId,
            boolean templateEnabled,
            long authorId,
            String authorPhone,
            String authorNickname,
            long likeCount,
            long commentCount,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record PostUpdateRow(
            long id,
            long postId,
            long authorUserId,
            String authorPhone,
            String authorNickname,
            String sessionPublicId,
            long revisionId,
            int revisionNo,
            String campusId,
            String placeId,
            String category,
            String plainBodySnapshot,
            String status,
            String rejectReason,
            LocalDateTime reviewedAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record DraftFile(
            String path,
            String language,
            String content
    ) {
    }

    public record PostDetail(
            long id,
            String campusId,
            String placeId,
            String placeName,
            Double lng,
            Double lat,
            String contentType,
            String body,
            String plainBody,
            String status,
            String category,
            String rejectReason,
            String aiToolId,
            String aiToolTitle,
            String aiToolDescription,
            String aiToolCategory,
            String aiToolCoverUrl,
            String aiToolActiveVersionId,
            List<String> images,
            boolean reviewRequired,
            List<String> riskFlags,
            List<AdminHtmlProjectImportService.ExternalAssetSnapshot> mirroredAssets,
            List<String> externalScripts,
            List<String> externalStylesheets,
            List<String> externalAssets,
            List<ModerationRecordRow> moderationRecords,
            boolean templateEnabled,
            String templateTitle,
            String templateDescription,
            int templateSortOrder,
            boolean templateFeatured,
            LocalDateTime templatedAt,
            long authorId,
            String authorPhone,
            String authorNickname,
            String avatarUrl,
            long likeCount,
            long commentCount,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        public PostDetail withModerationRecords(List<ModerationRecordRow> records) {
            return new PostDetail(
                    id, campusId, placeId, placeName, lng, lat, contentType, body, plainBody, status, category,
                    rejectReason, aiToolId, aiToolTitle, aiToolDescription, aiToolCategory, aiToolCoverUrl, aiToolActiveVersionId,
                    images, reviewRequired, riskFlags, mirroredAssets,
                    externalScripts, externalStylesheets, externalAssets, records, templateEnabled, templateTitle, templateDescription,
                    templateSortOrder, templateFeatured, templatedAt, authorId, authorPhone, authorNickname, avatarUrl,
                    likeCount, commentCount, createdAt, updatedAt
            );
        }

        public String aiToolRenderUrl() {
            return aiToolId == null || aiToolId.isBlank() ? null : "/api/ai-tools/" + aiToolId + "/render";
        }
    }

    public record UserRow(
            long id,
            String phone,
            String nickname,
            String avatarUrl,
            int lycheeCount,
            int permanentLycheeCount,
            int dailyLycheeCount,
            LocalDate dailyLycheeDate,
            boolean disabled,
            LocalDateTime deletedAt,
            int tokenVersion,
            LocalDateTime lastLoginAt,
            long postCount,
            long commentCount,
            long likeCount,
            long feedbackCount,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record UserDetail(UserRow user, long aiLycheeSpent) {
        public long id() { return user.id(); }
        public String phone() { return user.phone(); }
        public String nickname() { return user.nickname(); }
        public String avatarUrl() { return user.avatarUrl(); }
        public int lycheeCount() { return user.lycheeCount(); }
        public int permanentLycheeCount() { return user.permanentLycheeCount(); }
        public int dailyLycheeCount() { return user.dailyLycheeCount(); }
        public LocalDate dailyLycheeDate() { return user.dailyLycheeDate(); }
        public boolean disabled() { return user.disabled(); }
        public LocalDateTime deletedAt() { return user.deletedAt(); }
        public int tokenVersion() { return user.tokenVersion(); }
        public LocalDateTime lastLoginAt() { return user.lastLoginAt(); }
        public long postCount() { return user.postCount(); }
        public long commentCount() { return user.commentCount(); }
        public long likeCount() { return user.likeCount(); }
        public long feedbackCount() { return user.feedbackCount(); }
        public LocalDateTime createdAt() { return user.createdAt(); }
        public LocalDateTime updatedAt() { return user.updatedAt(); }
    }

    private record FeedbackNotificationSeed(long userId, String status) {
    }

    public record FeedbackRow(
            long id,
            long userId,
            String userPhone,
            String userNickname,
            String content,
            String contact,
            List<String> imageUrls,
            String pageLabel,
            String pageUrl,
            String status,
            String handlerNote,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record CommentRow(
            long id,
            long postId,
            Long parentId,
            long userId,
            String userPhone,
            String userNickname,
            String content,
            String status,
            String rejectReason,
            LocalDateTime moderatedAt,
            String postStatus,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record ModerationRecordRow(
            long id,
            String targetType,
            Long userId,
            Long targetId,
            String targetRef,
            String serviceCode,
            String decision,
            String riskLabels,
            String reason,
            String rawResponse,
            LocalDateTime createdAt
    ) {
    }

    public record PlaceRow(
            long id,
            String campusId,
            String placeId,
            String placeName,
            String kind,
            double lng,
            double lat,
            boolean enabled,
            int sortOrder,
            long postCount,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record CampusOption(String campusId, String label) {
    }

    public record PlaceOption(String campusId, String placeId, String placeName) {
    }

    public record KnowledgeRow(
            long id,
            String title,
            String sourceType,
            String sourcePath,
            String sourceUrl,
            String department,
            LocalDateTime publishTime,
            String category,
            String status,
            boolean official,
            boolean desensitized,
            String summary,
            long chunkCount,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record AiUsageRow(
            long id,
            long userId,
            String userPhone,
            String userNickname,
            String requestId,
            String feature,
            String status,
            int amount,
            int remainingLycheeCount,
            int promptTokens,
            int completionTokens,
            int totalTokens,
            int cacheHitTokens,
            int cacheMissTokens,
            String errorCode,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record BillingSummary(
            long paidOrderCount,
            long totalAmountCents,
            long membershipAmountCents,
            long lycheeTopupAmountCents,
            long subscribedUserCount,
            long activeMembershipCount,
            List<MembershipPlanStat> planStats
    ) {
        public String totalAmountYuan() {
            return formatCents(totalAmountCents);
        }

        public String membershipAmountYuan() {
            return formatCents(membershipAmountCents);
        }

        public String lycheeTopupAmountYuan() {
            return formatCents(lycheeTopupAmountCents);
        }
    }

    public record MembershipPlanStat(String planId, long userCount) {
    }

    public record PaymentOrderRow(
            long id,
            String publicId,
            String outTradeNo,
            long userId,
            String userPhone,
            String userNickname,
            String productType,
            String planId,
            Integer lycheeAmount,
            String orderType,
            String payChannel,
            String status,
            int amountCents,
            String currency,
            int grantLycheeAmount,
            int dailyRewardAmount,
            LocalDateTime membershipStartedAt,
            LocalDateTime membershipExpiresAt,
            String wechatTransactionId,
            String errorCode,
            String errorMessage,
            LocalDateTime expiresAt,
            LocalDateTime paidAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        public String amountYuan() {
            return formatCents(amountCents);
        }
    }

    public record MembershipRow(
            long id,
            long userId,
            String userPhone,
            String userNickname,
            String planId,
            String status,
            LocalDateTime startedAt,
            LocalDateTime expiresAt,
            int dailyRewardAmount,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record LycheeLedgerRow(
            long id,
            long userId,
            String userPhone,
            String userNickname,
            String type,
            int amount,
            int balanceAfter,
            String sourceType,
            Long sourceId,
            String description,
            LocalDateTime createdAt
    ) {
    }

    public record HtmlTemplateRow(
            long id,
            String campusId,
            String placeId,
            String placeName,
            String templateTitle,
            String templateDescription,
            int templateSortOrder,
            boolean templateFeatured,
            LocalDateTime templatedAt,
            String excerpt,
            long authorId,
            String authorPhone,
            String authorNickname,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record HtmlProjectUploadResult(
            long postId,
            int fileCount,
            int uploadedAssetCount,
            List<String> warnings
    ) {
    }

    public record AuditRow(
            long id,
            Long actorUserId,
            String actorPhone,
            String action,
            String targetType,
            Long targetId,
            String detail,
            String ipAddress,
            String userAgent,
            LocalDateTime createdAt
    ) {
    }

    private record PlaceLocation(String campusId, String placeId, double lng, double lat) {
    }

    private record UserBalance(
            long id,
            String phone,
            int permanentLycheeCount,
            int dailyLycheeCount,
            LocalDate dailyLycheeDate,
            int lycheeCount
    ) {
    }

    private static String formatCents(long cents) {
        return "%.2f".formatted(cents / 100.0);
    }
}
