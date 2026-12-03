package cn.lycheememoir.admin.service;

import cn.lycheememoir.admin.config.AdminProperties;
import jakarta.servlet.http.HttpServletRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminDataService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_CREATOR_SHARE_BPS = 1_000_000;
    private static final List<String> FEEDBACK_STATUSES = List.of("OPEN", "PROCESSING", "RESOLVED", "CLOSED");
    private static final List<String> POST_STATUSES = List.of("PENDING", "APPROVED", "REJECTED", "DELETED");
    private static final List<String> POST_CONTENT_TYPES = List.of("TEXT", "AI_TOOL", "AI_SKILL","EXTERNAL_URL");
    private static final List<String> POST_CATEGORIES = List.of("SECOND_HAND", "TUTORING", "QNA", "RENTAL", "OTHER");
    private static final List<String> AI_TOOL_CATEGORIES = List.of("ARTWORK", "PROFILE", "UTILITY", "GAME", "EXPERIMENT");
    private static final List<String> COMMENT_STATUSES = List.of("PENDING", "APPROVED", "REJECTED", "DELETED");
    private static final String DEFAULT_ACTIVITY_ID = "aha-s1";
    private static final List<String> ACTIVITY_STAGES = List.of("REGISTRATION", "BUILDING", "REVIEW_VOTING", "AWARDED");
    private static final List<String> ACTIVITY_PARTICIPATION_MODES = List.of("SOLO", "TEAM", "MATCH");
    private static final List<String> ACTIVITY_REGISTRATION_STATUSES = List.of("ACTIVE", "CANCELLED", "INVALID");
    private static final List<String> ACTIVITY_SUBMISSION_STATUSES = List.of("DRAFT", "PENDING_REVIEW", "APPROVED", "REJECTED", "WITHDRAWN");
    private static final List<String> ACTIVITY_SUBMISSION_SOURCE_TYPES = List.of("CREATE_CENTER", "ZIP_UPLOAD", "FOLDER_UPLOAD", "EXTERNAL_URL");
    private static final List<String> ACTIVITY_AWARD_TYPES = List.of("JUDGE", "POPULARITY", "OTHER");
    private static final List<String> ACTIVITY_CLAIM_STATUSES = List.of("AVAILABLE", "CLAIMED");
    private static final List<String> PAYMENT_STATUSES = List.of("CREATED", "PREPAY", "PAID", "CLOSED", "FAILED", "ABNORMAL");
    private static final List<String> PAYMENT_PRODUCT_TYPES = List.of("MEMBERSHIP", "LYCHEE_TOPUP");
    private static final List<String> MEMBERSHIP_STATUSES = List.of("ACTIVE", "EXPIRED");
    private static final List<String> MEMBERSHIP_PLANS = List.of("FREE", "STARTER", "PRO", "ADVANCED", "FLAGSHIP");
    private static final List<String> CREATOR_APPLICATION_STATUSES = List.of("PENDING", "APPROVED", "REJECTED");
    private static final List<String> CREATOR_EARNING_STATUSES = List.of("EARNED", "PAID", "VOIDED");
    private static final List<String> CREATOR_PAYOUT_REQUEST_STATUSES = List.of("PENDING", "PAID", "REJECTED");
    private static final List<String> ACTIVITY_IMAGE_FIELDS = List.of("poster_url", "group_qr_url", "qa_group_qr_url", "claim_qr_url");
    private static final List<String> MODERATION_TARGET_TYPES = List.of("POST", "COMMENT", "POST_IMAGE", "AVATAR", "FEEDBACK_IMAGE", "USER_PROFILE");
    private static final List<String> MODERATION_DECISIONS = List.of("PASS", "REVIEW", "BLOCK", "ERROR");
    private static final List<String> USER_REPORT_STATUSES = List.of("PENDING", "REVIEWING", "RESOLVED", "REJECTED");
    private static final List<String> USER_REPORT_TARGET_TYPES = List.of("POST", "COMMENT", "USER", "AI_TOOL", "AI_SKILL", "AI_TOOL_SNAPSHOT");
    private static final List<String> CONTENT_AGE_RATINGS = List.of("AGE_16_PLUS", "AGE_18_PLUS");

    private final JdbcTemplate jdbcTemplate;
    private final AdminAuditService auditService;
    private final ObjectMapper objectMapper;
    private final String aiToolRenderUrlTemplate;

    public AdminDataService(
            JdbcTemplate jdbcTemplate,
            AdminAuditService auditService,
            ObjectMapper objectMapper,
            AdminProperties properties
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
        AdminProperties.AiTool aiTool = properties == null ? null : properties.aiTool();
        this.aiToolRenderUrlTemplate = aiTool == null
                ? "https://{toolId}.apps.aha-idea.com/"
                : aiTool.resolvedRenderUrlTemplate();
    }

    public Dashboard dashboard() {
        return new Dashboard(
                count("select count(*) from public.alumni_post where status = 'PENDING'"),
                count("select count(*) from public.user_feedback where status in ('OPEN','PROCESSING')"),
                count("select count(*) from public.app_user where deleted_at is null"),
                count("select count(*) from public.app_user where deleted_at is null and created_at >= CURRENT_DATE"),
                count("select count(*) from public.alumni_post where created_at >= CURRENT_DATE"),
                count("select count(*) from public.post_comment where created_at >= CURRENT_DATE"),
                count("select count(*) from public.ai_usage_ledger where created_at >= CURRENT_DATE")
        );
    }

    public PageResult<UserReportRow> userReports(String status, String targetType, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.user_report r
                join public.app_user u on u.id = r.reporter_user_id
                where 1 = 1
                """);
        if (hasText(status)) parts.add("and r.status = ?", normalizeStatus(status, USER_REPORT_STATUSES, "举报状态无效"));
        if (hasText(targetType)) parts.add("and r.target_type = ?", normalizeStatus(targetType, USER_REPORT_TARGET_TYPES, "举报目标类型无效"));
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (coalesce(u.nickname,'') ilike ? or u.phone ilike ? or r.target_id ilike ? or r.reason ilike ? or coalesce(r.detail,'') ilike ?)",
                    like, like, like, like, like);
        }
        String select = """
                select r.id, r.reporter_user_id, u.phone as reporter_phone, u.nickname as reporter_nickname,
                       r.target_type, r.target_id, r.reason, r.detail, r.status, r.reviewed_by,
                       r.review_note, r.reviewed_at, r.created_at, r.updated_at
                """;
        return queryPage(select, parts, "order by case when r.status='PENDING' then 0 else 1 end, r.created_at asc", page, size,
                this::mapUserReportRow);
    }

    public UserReportRow userReport(long id) {
        return jdbcTemplate.queryForObject("""
                select r.id, r.reporter_user_id, u.phone as reporter_phone, u.nickname as reporter_nickname,
                       r.target_type, r.target_id, r.reason, r.detail, r.status, r.reviewed_by,
                       r.review_note, r.reviewed_at, r.created_at, r.updated_at
                from public.user_report r join public.app_user u on u.id=r.reporter_user_id
                where r.id=?
                """, (rs, rowNum) -> mapUserReportRow(rs), id);
    }

    @Transactional
    public void reviewUserReport(long id, String status, String reviewNote, String ageRating,
                                 String actorPhone, HttpServletRequest request) {
        String normalizedStatus = normalizeStatus(status, USER_REPORT_STATUSES, "举报状态无效");
        UserReportRow report = userReport(id);
        int updated = jdbcTemplate.update("""
                update public.user_report set status=?, reviewed_by=?, review_note=?, reviewed_at=CURRENT_TIMESTAMP,
                       updated_at=CURRENT_TIMESTAMP where id=?
                """, normalizedStatus, actorPhone, hasText(reviewNote) ? reviewNote.trim() : null, id);
        requireUpdated(updated, "举报记录不存在");
        if (hasText(ageRating)) {
            updateTargetAgeRating(report, normalizeStatus(ageRating, CONTENT_AGE_RATINGS, "年龄等级无效"));
        }
        auditService.record(actorPhone, "REVIEW_USER_REPORT", "user_report", id,
                "status=" + normalizedStatus + (hasText(ageRating) ? ", ageRating=" + ageRating : ""), request);
    }

    @Transactional
    public void disableReportedSnapshot(long reportId, String actorPhone, HttpServletRequest request) {
        UserReportRow report = userReport(reportId);
        if (!"AI_TOOL_SNAPSHOT".equals(report.targetType())) {
            throw new IllegalArgumentException("该举报目标不是 AI 应用快照");
        }
        int updated = jdbcTemplate.update("""
                update public.ai_tool_usage_snapshot set status='DISABLED', updated_at=CURRENT_TIMESTAMP
                where public_id=? and status <> 'DELETED'
                """, report.targetId());
        requireUpdated(updated, "分享内容不存在或已删除");
        auditService.record(actorPhone, "DISABLE_AI_TOOL_SNAPSHOT", "ai_tool_usage_snapshot", reportId,
                "reportId=" + reportId, request);
    }

    private void updateTargetAgeRating(UserReportRow report, String rating) {
        switch (report.targetType()) {
            case "POST" -> {
                jdbcTemplate.update("update public.alumni_post set age_rating=? where public_id=? or id::text=?",
                        rating, report.targetId(), report.targetId());
                jdbcTemplate.update("""
                        update public.ai_tool_publication p set age_rating=? from public.alumni_post post
                        where post.ai_tool_publication_id=p.id and (post.public_id=? or post.id::text=?)
                        """, rating, report.targetId(), report.targetId());
                jdbcTemplate.update("""
                        update public.ai_skill_publication p set age_rating=? from public.alumni_post post
                        where post.ai_skill_publication_id=p.id and (post.public_id=? or post.id::text=?)
                        """, rating, report.targetId(), report.targetId());
            }
            case "AI_TOOL" -> {
                jdbcTemplate.update("update public.ai_tool_publication set age_rating=? where public_id=?", rating, report.targetId());
                jdbcTemplate.update("""
                        update public.alumni_post post set age_rating=? from public.ai_tool_publication publication
                        where post.ai_tool_publication_id=publication.id and publication.public_id=?
                        """, rating, report.targetId());
            }
            case "AI_SKILL" -> {
                jdbcTemplate.update("update public.ai_skill_publication set age_rating=? where public_id=?", rating, report.targetId());
                jdbcTemplate.update("""
                        update public.alumni_post post set age_rating=? from public.ai_skill_publication publication
                        where post.ai_skill_publication_id=publication.id and publication.public_id=?
                        """, rating, report.targetId());
            }
            default -> throw new IllegalArgumentException("该举报目标不支持设置年龄等级");
        }
    }

    public PageResult<InviteCodeRow> inviteCodes(Boolean enabled, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("from public.invite_code c where 1=1");
        if (enabled != null) {
            parts.add("and c.enabled = ?", enabled);
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (c.code ilike ? or coalesce(c.note, '') ilike ?)", like, like);
        }
        return queryPage("""
                select c.id, c.code, c.enabled, c.note, c.use_count,
                       c.created_by, c.updated_by, c.created_at, c.updated_at
                """, parts, "order by c.updated_at desc, c.id desc", page, size, rs -> new InviteCodeRow(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getBoolean("enabled"),
                rs.getString("note"),
                rs.getLong("use_count"),
                rs.getString("created_by"),
                rs.getString("updated_by"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        ));
    }

    public PageResult<ReferralRow> referrals(String status, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.user_referral r
                join public.app_user inviter on inviter.id = r.inviter_user_id
                join public.app_user invitee on invitee.id = r.invitee_user_id
                where 1=1
                """);
        if (hasText(status)) {
            parts.add("and r.status = ?", status.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (r.code_snapshot ilike ? or inviter.nickname ilike ? or invitee.nickname ilike ? or inviter.phone ilike ? or invitee.phone ilike ?)",
                    like, like, like, like, like);
        }
        return queryPage("""
                select r.id, r.code_snapshot, r.status, r.risk_reason,
                       r.inviter_reward_lychee, r.invitee_reward_lychee, r.rewarded_at, r.created_at,
                       inviter.id inviter_id, inviter.nickname inviter_name, inviter.phone inviter_phone,
                       invitee.id invitee_id, invitee.nickname invitee_name, invitee.phone invitee_phone
                """, parts, "order by r.created_at desc, r.id desc", page, size, rs -> new ReferralRow(
                rs.getLong("id"), rs.getString("code_snapshot"), rs.getString("status"), rs.getString("risk_reason"),
                rs.getInt("inviter_reward_lychee"), rs.getInt("invitee_reward_lychee"),
                rs.getObject("rewarded_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class),
                rs.getLong("inviter_id"), rs.getString("inviter_name"), rs.getString("inviter_phone"),
                rs.getLong("invitee_id"), rs.getString("invitee_name"), rs.getString("invitee_phone")
        ));
    }

    @Transactional
    public long createInviteCode(
            String code,
            boolean enabled,
            String note,
            String actorPhone,
            HttpServletRequest request
    ) {
        String normalizedCode = normalizeInviteCode(code);
        String normalizedNote = normalizeInviteNote(note);
        Long existing = jdbcTemplate.queryForObject(
                "select count(*) from public.invite_code where code = ?", Long.class, normalizedCode);
        if (existing != null && existing > 0) {
            throw new IllegalArgumentException("邀请码已存在");
        }
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            var statement = connection.prepareStatement("""
                    insert into public.invite_code
                    (code, enabled, note, use_count, created_by, updated_by, created_at, updated_at)
                    values (?, ?, ?, 0, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    """, new String[]{"id"});
            statement.setString(1, normalizedCode);
            statement.setBoolean(2, enabled);
            statement.setString(3, normalizedNote);
            statement.setString(4, actorPhone);
            statement.setString(5, actorPhone);
            return statement;
        }, keyHolder);
        Number key = keyHolder.getKey();
        long id = key == null
                ? jdbcTemplate.queryForObject("select id from public.invite_code where code = ?", Long.class, normalizedCode)
                : key.longValue();
        auditService.record(actorPhone, "CREATE_INVITE_CODE", "invite_code", id,
                "code=" + normalizedCode + ", enabled=" + enabled, request);
        return id;
    }

    @Transactional
    public void updateInviteCode(
            long id,
            String code,
            boolean enabled,
            String note,
            String actorPhone,
            HttpServletRequest request
    ) {
        String normalizedCode = normalizeInviteCode(code);
        String normalizedNote = normalizeInviteNote(note);
        Long existing = jdbcTemplate.queryForObject(
                "select count(*) from public.invite_code where code = ? and id <> ?", Long.class, normalizedCode, id);
        if (existing != null && existing > 0) {
            throw new IllegalArgumentException("邀请码已存在");
        }
        int updated = jdbcTemplate.update("""
                update public.invite_code
                set code = ?, enabled = ?, note = ?, updated_by = ?, updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, normalizedCode, enabled, normalizedNote, actorPhone, id);
        requireUpdated(updated, "邀请码不存在");
        auditService.record(actorPhone, "UPDATE_INVITE_CODE", "invite_code", id,
                "code=" + normalizedCode + ", enabled=" + enabled, request);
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
                       submission_deadline at time zone 'Asia/Shanghai' as cutoff, public_reveal_at at time zone 'Asia/Shanghai' as reveal,
                       voting_deadline at time zone 'Asia/Shanghai' as closes, is_publicly_revealed,max_votes_per_user,allow_self_vote,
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
                       a.submission_deadline at time zone 'Asia/Shanghai' as cutoff,a.public_reveal_at at time zone 'Asia/Shanghai' as reveal,
                       a.voting_deadline at time zone 'Asia/Shanghai' as closes,a.is_publicly_revealed,a.max_votes_per_user,a.allow_self_vote,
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
                ps.setObject(9, participantLimit == null ? null : Math.max(1, participantLimit), java.sql.Types.INTEGER);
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
                participantLimit == null ? null : Math.max(1, participantLimit),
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
                        r.nickname ilike ? or coalesce(r.contact_value,r.wechat) ilike ? or concat_ws(' ',r.project_idea,r.real_name,r.college_or_major) ilike ?
                        or r.admin_note ilike ? or u.phone ilike ? or u.nickname ilike ?
                    )
                    """, like, like, like, like, like, like);
        }
        String select = """
                select r.id, r.user_id, u.phone as user_phone, u.nickname as user_nickname,
                       r.nickname, r.wechat, r.participation_mode, r.project_idea, r.status, r.admin_note,
                       r.real_name,r.contact_type,r.contact_value,r.is_student,r.college_or_major,r.expectation,r.ai_level,r.joined_group_chat,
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
                nullIfBlank(wechat),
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
                left join public.alumni_post p on p.id = s.post_id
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
                       s.workspace_public_id,s.external_url,s.managed,s.post_id, p.content_type, p.status as post_status, tool.public_id as ai_tool_id,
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
        if (awardId != null) requireActivityAward(activityId,awardId);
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
        if (!Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select is_publicly_revealed from public.activity_config where id=? for update", Boolean.class, activityId))) {
            throw new IllegalArgumentException("请先公开本场参赛作品，再发布获奖结果");
        }
        Long awardCount = jdbcTemplate.queryForObject("select count(*) from public.activity_award where activity_id = ?", Long.class, activityId);
        if (awardCount == null || awardCount == 0) {
            throw new IllegalArgumentException("还没有获奖记录，不能发布");
        }
        Long notApproved = jdbcTemplate.queryForObject("""
                select count(*)
                from public.activity_award aw
                join public.activity_submission s on s.id = aw.submission_id
                left join public.alumni_post p on p.id = s.post_id
                where aw.activity_id = ?
                  and (s.status <> 'APPROVED' or p.status is distinct from 'APPROVED')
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
        jdbcTemplate.update("""
                update public.activity_submission
                set featured_synced = false,
                    updated_at = CURRENT_TIMESTAMP
                where activity_id = ?
                  and featured_synced = true
                """, activityId);
        int updated = jdbcTemplate.update("""
                with ranked as (
                    select s.id as submission_id,
                           p.id as post_id,
                           row_number() over (order by aw.award_rank asc nulls last, aw.id asc) - 1 as sort_order
                    from public.activity_award aw
                    join public.activity_submission s on s.id = aw.submission_id
                    join public.alumni_post p on p.id = s.post_id
                    where aw.activity_id = ?
                      and s.status = 'APPROVED'
                      and p.status = 'APPROVED'
                      and p.content_type = 'AI_TOOL'
                )
                update public.alumni_post p
                set featured = true,
                    featured_sort_order = ranked.sort_order,
                    featured_at = coalesce(p.featured_at, CURRENT_TIMESTAMP),
                    updated_at = CURRENT_TIMESTAMP
                from ranked
                where p.id = ranked.post_id
                """, activityId);
        jdbcTemplate.update("""
                with ranked as (
                    select s.id as submission_id
                    from public.activity_award aw
                    join public.activity_submission s on s.id = aw.submission_id
                    join public.alumni_post p on p.id = s.post_id
                    where aw.activity_id = ?
                      and s.status = 'APPROVED'
                      and p.status = 'APPROVED'
                      and p.content_type = 'AI_TOOL'
                )
                update public.activity_submission s
                set featured_synced = true,
                    updated_at = CURRENT_TIMESTAMP
                from ranked
                where s.id = ranked.submission_id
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

    public PageResult<PostRow> posts(String status, String keyword, String contentType, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.alumni_post p
                join public.app_user u on u.id = p.author_id
                left join public.ai_tool_publication tool on tool.id = p.ai_tool_publication_id
                where 1 = 1
                """);
        if (hasText(status)) {
            parts.add("and p.status = ?", status.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(contentType)) {
            parts.add("and p.content_type = ?", contentType.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("""
                    and (
                        p.body ilike ? or p.plain_body ilike ?
                        or tool.title ilike ? or tool.description ilike ?
                        or u.phone ilike ? or u.nickname ilike ?
                    )
                    """, like, like, like, like, like, like);
        }
        String select = """
                select p.id, p.content_type, p.status, p.category,
                       left(coalesce(p.plain_body, p.body), 180) as excerpt,
                       tool.public_id as ai_tool_id, tool.title as ai_tool_title, tool.category as ai_tool_category,
                       tool.cover_url as ai_tool_cover_url, tool.active_version_public_id as ai_tool_active_version_id,
                       u.id as author_id, u.phone as author_phone, u.nickname as author_nickname,
                       coalesce(p.featured, false) as featured, coalesce(p.featured_sort_order, 0) as featured_sort_order,
                       p.featured_at,
                       p.created_at, p.updated_at,
                       (select count(*) from public.post_like pl where pl.post_id = p.id) as like_count,
                       (select count(*) from public.post_comment pc where pc.post_id = p.id) as comment_count
                """;
        return queryPage(select, parts, "order by p.created_at desc", page, size, this::mapPostRow);
    }

    public HomepageWorks homepageWorks(String campusId) {
        String campus = normalizeCampusId(campusId);
        List<HomepageWorkSlotRow> slots = jdbcTemplate.query("""
                select s.slot_type, s.position, s.post_id, s.updated_at,
                       p.public_id as post_public_id, p.status as post_status,
                       tool.public_id as tool_public_id, coalesce(tool.title,p.title) as title, coalesce(tool.cover_url,p.html_cover_url) as cover_url, coalesce(p.work_category,tool.category) as category,
                       u.nickname as author_nickname, u.phone as author_phone,
                       (p.status = 'APPROVED'
                         and (p.content_type='EXTERNAL_URL' or (p.content_type='AI_SKILL' and p.work_category='SKILL_CASE') or
                          (p.content_type = 'AI_TOOL' and tool.id = p.ai_tool_publication_id
                         and tool.post_id = p.id
                         and tool.status = 'PUBLISHED'
                         and tool.visibility = 'PUBLIC'
                         and tool.active_version_id is not null))) as eligible
                from public.homepage_work_slot s
                join public.alumni_post p on p.id = s.post_id
                left join public.ai_tool_publication tool on tool.id = p.ai_tool_publication_id
                left join public.app_user u on u.id = p.author_id
                where s.campus_id = ?
                order by case when s.slot_type = 'TODAY_FEATURED' then 0 else 1 end, s.position
                """, (rs, rowNum) -> mapHomepageWorkSlotRow(rs), campus);
        HomepageWorkSlotRow featured = slots.stream()
                .filter(slot -> "TODAY_FEATURED".equals(slot.slotType()))
                .findFirst()
                .orElse(null);
        List<HomepageWorkSlotRow> recommendations = slots.stream()
                .filter(slot -> "RECOMMENDED".equals(slot.slotType()))
                .toList();
        return new HomepageWorks(campus, featured, recommendations);
    }

    public PageResult<HomepageCandidateRow> homepageWorkCandidates(String campusId, String keyword, int page, int size) {
        String campus = normalizeCampusId(campusId);
        SqlParts parts = new SqlParts("""
                from public.alumni_post p
                left join public.ai_tool_publication tool on tool.id = p.ai_tool_publication_id
                join public.app_user u on u.id = p.author_id
                where p.status = 'APPROVED'
                  and p.campus_id in (?, ?)
                  and (p.content_type='EXTERNAL_URL' or (p.content_type='AI_SKILL' and p.work_category='SKILL_CASE') or
                    (p.content_type='AI_TOOL' and tool.post_id = p.id
                  and tool.status = 'PUBLISHED'
                  and tool.visibility = 'PUBLIC'
                  and tool.active_version_id is not null))
                """);
        parts.args.add(campus);
        parts.args.add("szu".equals(campus) ? "yuehai" : campus);
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (coalesce(tool.title,p.title) ilike ? or coalesce(u.nickname, '') ilike ? or u.phone ilike ? or tool.public_id ilike ?)",
                    like, like, like, like);
        }
        String select = """
                select p.id as post_id, p.public_id as post_public_id,
                       tool.public_id as tool_public_id, coalesce(tool.title,p.title) as title, coalesce(tool.cover_url,p.html_cover_url) as cover_url, coalesce(p.work_category,tool.category) as category,
                       u.nickname as author_nickname, u.phone as author_phone, p.created_at
                """;
        return queryPage(select, parts, "order by p.created_at desc, p.id desc", page, size,
                rs -> new HomepageCandidateRow(
                        rs.getLong("post_id"),
                        rs.getString("post_public_id"),
                        rs.getString("tool_public_id"),
                        rs.getString("title"),
                        rs.getString("cover_url"),
                        rs.getString("category"),
                        rs.getString("author_nickname"),
                        rs.getString("author_phone"),
                        rs.getObject("created_at", LocalDateTime.class)
                ));
    }

    @Transactional
    public void updateHomepageWorks(
            String campusId,
            Long todayFeaturedPostId,
            List<Long> recommendedPostIds,
            String actorPhone,
            HttpServletRequest request
    ) {
        String campus = normalizeCampusId(campusId);
        if (todayFeaturedPostId == null || recommendedPostIds == null || recommendedPostIds.size() != 4
                || recommendedPostIds.stream().anyMatch(java.util.Objects::isNull)) {
            throw new IllegalArgumentException("请选择 1 个今日精选和 4 个推荐作品");
        }
        List<Long> orderedIds = new ArrayList<>(5);
        orderedIds.add(todayFeaturedPostId);
        orderedIds.addAll(recommendedPostIds);
        if (new LinkedHashSet<>(orderedIds).size() != 5) {
            throw new IllegalArgumentException("精选和推荐作品不能重复");
        }
        jdbcTemplate.query(
                "select pg_advisory_xact_lock(hashtext(?))",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> { },
                "homepage-works:" + campus
        );
        String placeholders = String.join(",", java.util.Collections.nCopies(orderedIds.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(campus);
        args.add("szu".equals(campus) ? "yuehai" : campus);
        args.addAll(orderedIds);
        Integer eligible = jdbcTemplate.queryForObject("""
                select count(*)
                from public.alumni_post p
                left join public.ai_tool_publication tool on tool.id = p.ai_tool_publication_id
                where p.status = 'APPROVED'
                  and p.campus_id in (?, ?)
                  and (p.content_type='EXTERNAL_URL' or (p.content_type='AI_SKILL' and p.work_category='SKILL_CASE') or
                    (p.content_type='AI_TOOL' and tool.post_id = p.id
                  and tool.status = 'PUBLISHED'
                  and tool.visibility = 'PUBLIC'
                  and tool.active_version_id is not null))
                  and p.id in (%s)
                """.formatted(placeholders), Integer.class, args.toArray());
        if (eligible == null || eligible != 5) {
            throw new IllegalArgumentException("所选作品已下架或不再满足首页展示条件，请刷新后重选");
        }
        jdbcTemplate.update("delete from public.homepage_work_slot where campus_id = ?", campus);
        insertHomepageSlot(campus, "TODAY_FEATURED", 0, todayFeaturedPostId);
        for (int index = 0; index < recommendedPostIds.size(); index++) {
            insertHomepageSlot(campus, "RECOMMENDED", index + 1, recommendedPostIds.get(index));
        }
        auditService.record(actorPhone, "UPDATE_HOMEPAGE_WORKS", "homepage_work_slot", null,
                "campus=%s; featured=%d; recommended=%s".formatted(campus, todayFeaturedPostId, recommendedPostIds), request);
    }

    private void insertHomepageSlot(String campus, String slotType, int position, long postId) {
        jdbcTemplate.update("""
                insert into public.homepage_work_slot(
                    campus_id, slot_type, position, post_id, updated_by_user_id, created_at, updated_at)
                values (?, ?, ?, ?, null, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, campus, slotType, position, postId);
    }

    private String normalizeCampusId(String campusId) {
        String normalized = campusId == null ? "" : campusId.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return "szu";
        }
        if (normalized.length() > 64 || !normalized.matches("[a-z0-9_-]+")) {
            throw new IllegalArgumentException("校区 ID 格式无效");
        }
        return normalized;
    }

    public PostDetail postDetail(long postId) {
        PostDetail detail = jdbcTemplate.queryForObject("""
                select p.id, p.content_type, p.body,
                       coalesce(p.plain_body, p.body) as plain_body, p.status, p.category, p.reject_reason,
                       tool.public_id as ai_tool_id, tool.title as ai_tool_title, tool.description as ai_tool_description,
                       tool.category as ai_tool_category, tool.cover_url as ai_tool_cover_url,
                       tool.active_version_public_id as ai_tool_active_version_id,
                       coalesce(p.images::text, '[]') as images,
                       coalesce(p.featured, false) as featured, coalesce(p.featured_sort_order, 0) as featured_sort_order,
                       p.featured_at,
                       coalesce(p.review_required, false) as review_required,
                       coalesce(p.risk_flags::text, '[]') as risk_flags,
                       u.id as author_id, u.phone as author_phone, u.nickname as author_nickname, u.avatar_url,
                       p.created_at, p.updated_at,
                       (select count(*) from public.post_like pl where pl.post_id = p.id) as like_count,
                       (select count(*) from public.post_comment pc where pc.post_id = p.id) as comment_count
                from public.alumni_post p
                join public.app_user u on u.id = p.author_id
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
    public void featurePost(long postId, Integer sortOrder, String actorPhone, HttpServletRequest request) {
        int normalizedSortOrder = sortOrder == null ? 0 : sortOrder;
        int updated = jdbcTemplate.update("""
                update public.alumni_post
                set featured = true,
                    featured_sort_order = ?,
                    featured_at = coalesce(featured_at, CURRENT_TIMESTAMP),
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                  and status = 'APPROVED'
                  and content_type = 'AI_TOOL'
                """, normalizedSortOrder, postId);
        if (updated == 0) {
            throw new IllegalArgumentException("只有已通过的 AI 工具帖子可以设为精选");
        }
        auditService.record(actorPhone, "FEATURE_AI_TOOL_POST", "post", postId, "sortOrder=" + normalizedSortOrder, request);
    }

    @Transactional
    public void unfeaturePost(long postId, String actorPhone, HttpServletRequest request) {
        int updated = jdbcTemplate.update("""
                update public.alumni_post
                set featured = false,
                    featured_sort_order = 0,
                    featured_at = null,
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, postId);
        requireUpdated(updated, "帖子不存在");
        auditService.record(actorPhone, "UNFEATURE_AI_TOOL_POST", "post", postId, null, request);
    }

    @Transactional
    public void deletePost(long postId, String actorPhone, HttpServletRequest request) {
        WorkPublicationIds publicationIds = jdbcTemplate.query("""
                select ai_tool_publication_id, ai_skill_publication_id
                from public.alumni_post
                where id = ?
                """, rs -> rs.next()
                        ? new WorkPublicationIds(
                                rs.getObject("ai_tool_publication_id", Long.class),
                                rs.getObject("ai_skill_publication_id", Long.class))
                        : new WorkPublicationIds(null, null), postId);
        int updated = jdbcTemplate.update("""
                update public.alumni_post
                set status = 'DELETED',
                    featured = false,
                    featured_sort_order = 0,
                    featured_at = null,
                    updated_at = CURRENT_TIMESTAMP
                where id = ?
                """, postId);
        requireUpdated(updated, "帖子不存在");
        if (publicationIds.aiToolPublicationId() != null) {
            jdbcTemplate.update("""
                    update public.ai_tool_publication p
                    set status = case when exists (
                            select 1 from public.creator_work_access_purchase x
                            where x.work_type = 'AI_TOOL' and x.work_public_id = p.public_id and x.status = 'PAID'
                        ) then 'RETIRED' else 'DELETED' end,
                        updated_at = CURRENT_TIMESTAMP
                    where p.id = ?
                    """, publicationIds.aiToolPublicationId());
        }
        if (publicationIds.aiSkillPublicationId() != null) {
            jdbcTemplate.update("""
                    update public.ai_skill_publication p
                    set status = case when exists (
                            select 1 from public.creator_work_access_purchase x
                            where x.work_type = 'AI_SKILL' and x.work_public_id = p.public_id and x.status = 'PAID'
                        ) then 'RETIRED' else 'DELETED' end,
                        updated_at = CURRENT_TIMESTAMP
                    where p.id = ?
                    """, publicationIds.aiSkillPublicationId());
        }
        auditService.record(actorPhone, "DELETE_POST", "post", postId, null, request);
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
                       case when u.monthly_lychee_expires_at > CURRENT_TIMESTAMP then coalesce(u.monthly_lychee_count, 0) else 0 end as monthly_lychee_count,
                       u.monthly_lychee_expires_at,
                       case when u.daily_lychee_date = CURRENT_DATE then coalesce(u.daily_lychee_count, 0) else 0 end as daily_lychee_count,
                       case when u.daily_lychee_date = CURRENT_DATE then u.daily_lychee_date else null end as daily_lychee_date,
                       coalesce(u.permanent_lychee_count, u.lychee_count)
                           + case when u.monthly_lychee_expires_at > CURRENT_TIMESTAMP then coalesce(u.monthly_lychee_count, 0) else 0 end
                           + case when u.daily_lychee_date = CURRENT_DATE then coalesce(u.daily_lychee_count, 0) else 0 end as lychee_count,
                       coalesce(u.ai_treasure_engineer, false) as ai_treasure_engineer,
                       u.creator_enabled_at, u.alipay_account, u.alipay_real_name, u.alipay_updated_at,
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
                       case when u.monthly_lychee_expires_at > CURRENT_TIMESTAMP then coalesce(u.monthly_lychee_count, 0) else 0 end as monthly_lychee_count,
                       u.monthly_lychee_expires_at,
                       case when u.daily_lychee_date = CURRENT_DATE then coalesce(u.daily_lychee_count, 0) else 0 end as daily_lychee_count,
                       case when u.daily_lychee_date = CURRENT_DATE then u.daily_lychee_date else null end as daily_lychee_date,
                       coalesce(u.permanent_lychee_count, u.lychee_count)
                           + case when u.monthly_lychee_expires_at > CURRENT_TIMESTAMP then coalesce(u.monthly_lychee_count, 0) else 0 end
                           + case when u.daily_lychee_date = CURRENT_DATE then coalesce(u.daily_lychee_count, 0) else 0 end as lychee_count,
                       coalesce(u.ai_treasure_engineer, false) as ai_treasure_engineer,
                       u.creator_enabled_at, u.alipay_account, u.alipay_real_name, u.alipay_updated_at,
                       u.disabled, u.deleted_at,
                       u.token_version, u.last_login_at, u.created_at, u.updated_at,
                       (select count(*) from public.alumni_post p where p.author_id = u.id) as post_count,
                       (select count(*) from public.post_comment c where c.user_id = u.id) as comment_count,
                       (select count(*) from public.post_like l where l.user_id = u.id) as like_count,
                       (select count(*) from public.user_feedback f where f.user_id = u.id) as feedback_count,
                       (select coalesce(sum(amount), 0) from public.ai_usage_ledger a where a.user_id = u.id and a.status = 'CHARGED') as ai_lychee_spent,
                       (select coalesce(sum(case when coalesce(e.earning_type, 'USAGE') = 'USAGE' then e.gross_lychee_amount else 0 end), 0)
                        from public.creator_earning_ledger e where e.creator_user_id = u.id) as creator_gross_lychee,
                       (select coalesce(sum(coalesce(e.creator_amount_centi_cents, e.creator_amount_cents::bigint * 100)), 0) / 100
                        from public.creator_earning_ledger e
                        where e.creator_user_id = u.id and e.status <> 'VOIDED') as creator_total_cents,
                       (select coalesce(sum(greatest(coalesce(e.creator_amount_centi_cents, e.creator_amount_cents::bigint * 100)
                            - coalesce(e.paid_creator_amount_centi_cents, 0), 0)), 0) / 100
                        from public.creator_earning_ledger e
                        where e.creator_user_id = u.id and e.status = 'EARNED'
                          and coalesce(e.payout_eligible, true) = true) as creator_payable_cents,
                       (select coalesce(sum(case
                            when e.creator_amount_centi_cents is null and e.status = 'PAID' then e.creator_amount_cents::bigint * 100
                            else coalesce(e.paid_creator_amount_centi_cents, 0)
                        end), 0) / 100
                        from public.creator_earning_ledger e
                        where e.creator_user_id = u.id and e.status <> 'VOIDED') as creator_paid_cents
                from public.app_user u
                where u.id = ?
                """, this::mapUserDetail, userId);
    }

    @Transactional
    public void updateCreatorStatus(long userId, boolean enabled, String actorPhone, HttpServletRequest request) {
        UserDetail target = userDetail(userId);
        int updated = jdbcTemplate.update("""
                update public.app_user
                set ai_treasure_engineer = ?,
                    creator_enabled_at = case
                        when ? = true and creator_enabled_at is null then CURRENT_TIMESTAMP
                        when ? = false then null
                        else creator_enabled_at
                    end,
                    updated_at = CURRENT_TIMESTAMP
                where id = ? and deleted_at is null
                """, enabled, enabled, enabled, userId);
        requireUpdated(updated, "用户不存在");
        auditService.record(actorPhone, enabled ? "ENABLE_CREATOR" : "DISABLE_CREATOR", "user", userId,
                "phone=%s; enabled=%s".formatted(target.phone(), enabled), request);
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
                       case when monthly_lychee_expires_at > CURRENT_TIMESTAMP then coalesce(monthly_lychee_count, 0) else 0 end as monthly_lychee_count,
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
                    rs.getInt("monthly_lychee_count"),
                    rs.getInt("daily_lychee_count"),
                    rs.getObject("daily_lychee_date", LocalDate.class),
                    rs.getInt("lychee_count")
            );
        }, userId);
        LocalDate today = LocalDate.now();
        int beforePermanent = balance.permanentLycheeCount();
        int monthly = balance.monthlyLycheeCount();
        int beforeDaily = today.equals(balance.dailyLycheeDate()) ? balance.dailyLycheeCount() : 0;
        int beforeTotal = beforePermanent + monthly + beforeDaily;
        int afterPermanent = beforePermanent + permanentDeltaValue;
        int afterDaily = beforeDaily + dailyDeltaValue;
        if (afterPermanent < 0) {
            throw new IllegalArgumentException("调整后永久荔枝不能小于 0");
        }
        if (afterDaily < 0) {
            throw new IllegalArgumentException("调整后今日荔枝不能小于 0");
        }
        int totalDelta = permanentDeltaValue + dailyDeltaValue;
        int after = afterPermanent + monthly + afterDaily;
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
        String description = "%s；永久荔枝 %d -> %d (%+d)，会员月度荔枝 %d（保持不变），今日荔枝 %d -> %d (%+d)"
                .formatted(limit(reason.trim(), 360), beforePermanent, afterPermanent, permanentDeltaValue,
                        monthly, beforeDaily, afterDaily, dailyDeltaValue);
        jdbcTemplate.update("""
                insert into public.lychee_ledger(
                    user_id, type, amount, balance_after, source_type, source_id, description, created_at
                )
                values (?, 'ADMIN_ADJUSTMENT', ?, ?, 'ADMIN_MANUAL', null, ?, CURRENT_TIMESTAMP)
                """, userId, totalDelta, after, limit(description, 500));
        auditService.record(actorPhone, "ADJUST_LYCHEE", "user", userId,
                "phone=%s; permanent=%d->%d (%+d); monthly=%d (unchanged); daily=%d->%d (%+d); total=%d->%d (%+d); reason=%s".formatted(
                        balance.phone(),
                        beforePermanent, afterPermanent, permanentDeltaValue,
                        monthly,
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

    public CreatorProgramConfig creatorProgramConfig() {
        ensureCreatorProgramConfig();
        return jdbcTemplate.queryForObject("""
                select id, creator_share_bps, access_fee_creator_share_bps,
                       revenue_unit_lychee, revenue_cents_per_unit,
                       cost_unit_lychee, cost_cents_per_unit, updated_by, updated_at
                from public.creator_program_config
                where id = 1
                """, (rs, rowNum) -> new CreatorProgramConfig(
                rs.getLong("id"),
                rs.getInt("creator_share_bps"),
                rs.getInt("access_fee_creator_share_bps"),
                rs.getInt("revenue_unit_lychee"),
                rs.getInt("revenue_cents_per_unit"),
                rs.getInt("cost_unit_lychee"),
                rs.getInt("cost_cents_per_unit"),
                rs.getString("updated_by"),
                rs.getObject("updated_at", LocalDateTime.class)
        ));
    }

    @Transactional
    public void updateCreatorProgramConfig(
            Integer creatorShareBps,
            Integer accessFeeCreatorShareBps,
            Integer revenueUnitLychee,
            Integer revenueCentsPerUnit,
            Integer costUnitLychee,
            Integer costCentsPerUnit,
            String actorPhone,
            HttpServletRequest request
    ) {
        int share = creatorShareBps == null ? 2000 : creatorShareBps;
        int accessFeeShare = accessFeeCreatorShareBps == null ? 5000 : accessFeeCreatorShareBps;
        int revenueUnit = revenueUnitLychee == null ? 100 : revenueUnitLychee;
        int revenueCents = revenueCentsPerUnit == null ? 42 : revenueCentsPerUnit;
        int unit = costUnitLychee == null ? 534 : costUnitLychee;
        int cost = costCentsPerUnit == null ? 100 : costCentsPerUnit;
        if (share < 0 || share > MAX_CREATOR_SHARE_BPS) {
            throw new IllegalArgumentException("创作者分成比例必须在 0% 到 10000% 之间");
        }
        if (accessFeeShare < 0 || accessFeeShare > MAX_CREATOR_SHARE_BPS) {
            throw new IllegalArgumentException("门槛费创作者分成比例必须在 0% 到 10000% 之间");
        }
        if (revenueUnit <= 0) {
            throw new IllegalArgumentException("收入灵感单位必须大于 0");
        }
        if (revenueCents < 0) {
            throw new IllegalArgumentException("收入金额不能为负数");
        }
        if (unit <= 0) {
            throw new IllegalArgumentException("成本灵感单位必须大于 0");
        }
        if (cost < 0) {
            throw new IllegalArgumentException("成本金额不能为负数");
        }
        ensureCreatorProgramConfig();
        jdbcTemplate.update("""
                update public.creator_program_config
                set creator_share_bps = ?,
                    access_fee_creator_share_bps = ?,
                    revenue_unit_lychee = ?,
                    revenue_cents_per_unit = ?,
                    cost_unit_lychee = ?,
                    cost_cents_per_unit = ?,
                    updated_by = ?,
                    updated_at = CURRENT_TIMESTAMP
                where id = 1
                """, share, accessFeeShare, revenueUnit, revenueCents, unit, cost, actorPhone);
        auditService.record(actorPhone, "UPDATE_CREATOR_PROGRAM_CONFIG", "creator_program_config", 1L,
                "creatorShareBps=%d; accessFeeCreatorShareBps=%d; revenueUnitLychee=%d; revenueCentsPerUnit=%d; costUnitLychee=%d; costCentsPerUnit=%d"
                        .formatted(share, accessFeeShare, revenueUnit, revenueCents, unit, cost), request);
    }

    public CreatorRevenueSummary creatorRevenueSummary() {
        return jdbcTemplate.queryForObject("""
                select
                    (select count(*) from public.app_user where coalesce(ai_treasure_engineer, false) = true and deleted_at is null) as creator_count,
                    coalesce(sum(case when coalesce(earning_type, 'USAGE') = 'USAGE' then gross_lychee_amount else 0 end), 0) as gross_lychee_amount,
                    coalesce(sum(coalesce(gross_revenue_centi_cents, gross_revenue_cents::bigint * 100)), 0) / 100 as gross_revenue_cents,
                    coalesce(sum(coalesce(platform_cost_centi_cents, platform_cost_cents::bigint * 100)), 0) / 100 as platform_cost_cents,
                    coalesce(sum(coalesce(profit_centi_cents, profit_cents::bigint * 100)), 0) / 100 as profit_cents,
                    coalesce(sum(coalesce(creator_amount_centi_cents, creator_amount_cents::bigint * 100)), 0) / 100 as creator_amount_cents,
                    coalesce(sum(case when status = 'EARNED' and coalesce(payout_eligible, true) = true
                        then greatest(coalesce(creator_amount_centi_cents, creator_amount_cents::bigint * 100)
                            - coalesce(paid_creator_amount_centi_cents, 0), 0)
                        else 0 end), 0) / 100 as payable_cents,
                    coalesce(sum(case
                        when creator_amount_centi_cents is null and status = 'PAID' then creator_amount_cents::bigint * 100
                        else coalesce(paid_creator_amount_centi_cents, 0)
                    end), 0) / 100 as paid_cents
                from public.creator_earning_ledger
                where status <> 'VOIDED'
                """, (rs, rowNum) -> new CreatorRevenueSummary(
                rs.getLong("creator_count"),
                rs.getLong("gross_lychee_amount"),
                rs.getLong("gross_revenue_cents"),
                rs.getLong("platform_cost_cents"),
                rs.getLong("profit_cents"),
                rs.getLong("creator_amount_cents"),
                rs.getLong("payable_cents"),
                rs.getLong("paid_cents")
        ));
    }

    public PageResult<CreatorApplicationRow> creatorApplications(String status, Long userId, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.creator_application a
                join public.app_user u on u.id = a.user_id
                where 1 = 1
                """);
        if (hasText(status)) {
            parts.add("and a.status = ?", normalizeStatus(status, CREATOR_APPLICATION_STATUSES, "创作者申请状态无效"));
        }
        if (userId != null) {
            parts.add("and a.user_id = ?", userId);
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("""
                    and (
                        u.phone ilike ? or u.nickname ilike ? or a.wechat_id ilike ?
                        or a.reason ilike ? or cast(a.id as text) = ?
                    )
                    """, like, like, like, like, keyword.trim());
        }
        String select = """
                select a.id, a.user_id, u.phone as user_phone, u.nickname as user_nickname,
                       coalesce(u.ai_treasure_engineer, false) as ai_treasure_engineer,
                       a.wechat_id, a.reason, a.status, a.reviewed_by, a.review_note,
                       a.reviewed_at, a.created_at, a.updated_at
                """;
        return queryPage(select, parts, "order by a.created_at desc, a.id desc", page, size, this::mapCreatorApplicationRow);
    }

    public CreatorApplicationRow creatorApplication(long id) {
        return jdbcTemplate.queryForObject("""
                select a.id, a.user_id, u.phone as user_phone, u.nickname as user_nickname,
                       coalesce(u.ai_treasure_engineer, false) as ai_treasure_engineer,
                       a.wechat_id, a.reason, a.status, a.reviewed_by, a.review_note,
                       a.reviewed_at, a.created_at, a.updated_at
                from public.creator_application a
                join public.app_user u on u.id = a.user_id
                where a.id = ?
                """, (rs, rowNum) -> mapCreatorApplicationRow(rs), id);
    }

    @Transactional
    public CreatorApplicationRow approveCreatorApplication(long id, String reviewNote, String actorPhone, HttpServletRequest request) {
        CreatorApplicationSeed seed = lockCreatorApplication(id);
        if (!"PENDING".equals(seed.status())) {
            throw new IllegalArgumentException("创作者申请已审核");
        }
        int reviewed = jdbcTemplate.update("""
                update public.creator_application
                set status = 'APPROVED',
                    reviewed_by = ?,
                    review_note = ?,
                    reviewed_at = CURRENT_TIMESTAMP,
                    updated_at = CURRENT_TIMESTAMP
                where id = ? and status = 'PENDING'
                """, actorPhone, limit(nullIfBlank(reviewNote), 500), id);
        requireUpdated(reviewed, "创作者申请已审核");
        int enabled = jdbcTemplate.update("""
                update public.app_user
                set ai_treasure_engineer = true,
                    creator_enabled_at = coalesce(creator_enabled_at, CURRENT_TIMESTAMP),
                    updated_at = CURRENT_TIMESTAMP
                where id = ? and deleted_at is null
                """, seed.userId());
        requireUpdated(enabled, "申请用户不存在");
        auditService.record(actorPhone, "APPROVE_CREATOR_APPLICATION", "creator_application", id,
                "userId=%d; wechatId=%s".formatted(seed.userId(), seed.wechatId()), request);
        return creatorApplication(id);
    }

    @Transactional
    public CreatorApplicationRow rejectCreatorApplication(long id, String reviewNote, String actorPhone, HttpServletRequest request) {
        CreatorApplicationSeed seed = lockCreatorApplication(id);
        if (!"PENDING".equals(seed.status())) {
            throw new IllegalArgumentException("创作者申请已审核");
        }
        int reviewed = jdbcTemplate.update("""
                update public.creator_application
                set status = 'REJECTED',
                    reviewed_by = ?,
                    review_note = ?,
                    reviewed_at = CURRENT_TIMESTAMP,
                    updated_at = CURRENT_TIMESTAMP
                where id = ? and status = 'PENDING'
                """, actorPhone, limit(nullIfBlank(reviewNote), 500), id);
        requireUpdated(reviewed, "创作者申请已审核");
        auditService.record(actorPhone, "REJECT_CREATOR_APPLICATION", "creator_application", id,
                "userId=%d; wechatId=%s".formatted(seed.userId(), seed.wechatId()), request);
        return creatorApplication(id);
    }

    public PageResult<CreatorEarningRow> creatorEarnings(Long creatorUserId, String status, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.creator_earning_ledger e
                join public.app_user cu on cu.id = e.creator_user_id
                left join public.app_user uu on uu.id = e.consumer_user_id
                where 1 = 1
                """);
        if (creatorUserId != null) {
            parts.add("and e.creator_user_id = ?", creatorUserId);
        }
        if (hasText(status)) {
            parts.add("and e.status = ?", normalizeStatus(status, CREATOR_EARNING_STATUSES, "收益状态无效"));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("""
                    and (
                        cu.phone ilike ? or cu.nickname ilike ? or uu.phone ilike ? or uu.nickname ilike ?
                        or e.tool_public_id ilike ? or e.tool_title_snapshot ilike ?
                        or e.subsidy_reference ilike ? or e.subsidy_note ilike ? or cast(e.id as text) = ?
                    )
                    """, like, like, like, like, like, like, like, like, keyword.trim());
        }
        String select = """
                select e.id, e.creator_user_id, cu.phone as creator_phone, cu.nickname as creator_nickname,
                       e.consumer_user_id, uu.phone as consumer_phone, uu.nickname as consumer_nickname,
                       e.tool_public_id, e.tool_title_snapshot, e.ai_usage_ledger_id,
                       e.access_purchase_id, e.subsidy_reference, e.subsidy_note, e.earning_type, e.work_type,
                       e.gross_lychee_amount, e.gross_revenue_cents, e.platform_cost_cents,
                       e.profit_cents, e.creator_share_bps, e.creator_amount_cents,
                       coalesce(e.creator_amount_centi_cents, e.creator_amount_cents::bigint * 100) as creator_amount_centi_cents,
                       (e.creator_user_id = e.consumer_user_id) as self_use,
                       coalesce(e.payout_eligible, true) as payout_eligible,
                       e.status, e.payout_id, e.earned_at
                """;
        return queryPage(select, parts, "order by e.earned_at desc, e.id desc", page, size, this::mapCreatorEarningRow);
    }

    public List<CreatorPayableRow> creatorPayableRows() {
        return jdbcTemplate.query("""
                select e.creator_user_id, u.phone as creator_phone, u.nickname as creator_nickname,
                       u.alipay_account, u.alipay_real_name,
                       count(*) as ledger_count,
                       coalesce(sum(case when coalesce(e.earning_type, 'USAGE') = 'USAGE'
                           then e.gross_lychee_amount else 0 end), 0) as consumed_lychee,
                       coalesce(sum(case when e.earning_type = 'PROMOTIONAL_SUBSIDY'
                           then e.gross_lychee_amount else 0 end), 0) as subsidy_lychee,
                       coalesce(sum(greatest(coalesce(e.creator_amount_centi_cents, e.creator_amount_cents::bigint * 100)
                           - coalesce(e.paid_creator_amount_centi_cents, 0), 0)), 0) / 100 as payable_cents
                from public.creator_earning_ledger e
                join public.app_user u on u.id = e.creator_user_id
                where e.status = 'EARNED' and coalesce(e.payout_eligible, true) = true
                group by e.creator_user_id, u.phone, u.nickname, u.alipay_account, u.alipay_real_name
                having coalesce(sum(greatest(coalesce(e.creator_amount_centi_cents, e.creator_amount_cents::bigint * 100)
                    - coalesce(e.paid_creator_amount_centi_cents, 0), 0)), 0) / 100 > 0
                order by payable_cents desc, e.creator_user_id asc
                limit 50
                """, (rs, rowNum) -> new CreatorPayableRow(
                rs.getLong("creator_user_id"),
                rs.getString("creator_phone"),
                rs.getString("creator_nickname"),
                rs.getString("alipay_account"),
                rs.getString("alipay_real_name"),
                rs.getLong("ledger_count"),
                rs.getLong("consumed_lychee"),
                rs.getLong("subsidy_lychee"),
                rs.getLong("payable_cents")
        ));
    }

    public PageResult<CreatorPayoutRow> creatorPayouts(Long creatorUserId, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.creator_payout p
                join public.app_user u on u.id = p.creator_user_id
                where 1 = 1
                """);
        if (creatorUserId != null) {
            parts.add("and p.creator_user_id = ?", creatorUserId);
        }
        String select = """
                select p.id, p.creator_user_id, u.phone as creator_phone, u.nickname as creator_nickname,
                       p.amount_cents, p.alipay_account_snapshot, p.alipay_real_name_snapshot,
                       p.status, p.paid_at, p.operator, p.external_trade_no, p.note, p.created_at
                """;
        return queryPage(select, parts, "order by p.created_at desc, p.id desc", page, size, this::mapCreatorPayoutRow);
    }

    public PageResult<CreatorPayoutRequestRow> creatorPayoutRequests(Long creatorUserId, String status, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.creator_payout_request r
                join public.app_user u on u.id = r.creator_user_id
                where 1 = 1
                """);
        if (creatorUserId != null) {
            parts.add("and r.creator_user_id = ?", creatorUserId);
        }
        if (hasText(status)) {
            parts.add("and r.status = ?", normalizeStatus(status, CREATOR_PAYOUT_REQUEST_STATUSES, "提现申请状态无效"));
        }
        String select = """
                select r.id, r.creator_user_id, u.phone as creator_phone, u.nickname as creator_nickname,
                       r.amount_cents, r.alipay_account_snapshot, r.alipay_real_name_snapshot,
                       r.status, r.payout_id, r.request_note, r.reviewed_by, r.review_note,
                       r.reviewed_at, r.paid_at, r.created_at, r.updated_at
                """;
        return queryPage(select, parts, "order by r.created_at desc, r.id desc", page, size, this::mapCreatorPayoutRequestRow);
    }

    @Transactional
    public CreatorPayoutRequestRow payCreatorPayoutRequest(
            long requestId,
            String externalTradeNo,
            String note,
            String actorPhone,
            HttpServletRequest request
    ) {
        CreatorPayoutRequestSeed seed = lockCreatorPayoutRequest(requestId);
        if (!"PENDING".equals(seed.status())) {
            throw new IllegalArgumentException("提现申请已处理");
        }
        if (seed.amountCents() <= 0) {
            throw new IllegalArgumentException("提现申请金额无效");
        }
        long payoutId = createCreatorPayoutInternal(
                seed.creatorUserId(),
                (long) seed.amountCents(),
                externalTradeNo,
                note,
                actorPhone,
                request,
                false,
                seed.alipayAccount(),
                seed.alipayRealName());
        int updated = jdbcTemplate.update("""
                update public.creator_payout_request
                set status = 'PAID',
                    payout_id = ?,
                    reviewed_by = ?,
                    review_note = ?,
                    reviewed_at = CURRENT_TIMESTAMP,
                    paid_at = CURRENT_TIMESTAMP,
                    updated_at = CURRENT_TIMESTAMP
                where id = ? and status = 'PENDING'
                """, payoutId, actorPhone, limit(nullIfBlank(note), 500), requestId);
        requireUpdated(updated, "提现申请已处理");
        auditService.record(actorPhone, "PAY_CREATOR_PAYOUT_REQUEST", "creator_payout_request", requestId,
                "creatorUserId=%d; payoutId=%d; amountCents=%d".formatted(seed.creatorUserId(), payoutId, seed.amountCents()), request);
        return creatorPayoutRequest(requestId);
    }

    @Transactional
    public CreatorPayoutRequestRow rejectCreatorPayoutRequest(
            long requestId,
            String reviewNote,
            String actorPhone,
            HttpServletRequest request
    ) {
        CreatorPayoutRequestSeed seed = lockCreatorPayoutRequest(requestId);
        if (!"PENDING".equals(seed.status())) {
            throw new IllegalArgumentException("提现申请已处理");
        }
        int updated = jdbcTemplate.update("""
                update public.creator_payout_request
                set status = 'REJECTED',
                    reviewed_by = ?,
                    review_note = ?,
                    reviewed_at = CURRENT_TIMESTAMP,
                    updated_at = CURRENT_TIMESTAMP
                where id = ? and status = 'PENDING'
                """, actorPhone, limit(nullIfBlank(reviewNote), 500), requestId);
        requireUpdated(updated, "提现申请已处理");
        auditService.record(actorPhone, "REJECT_CREATOR_PAYOUT_REQUEST", "creator_payout_request", requestId,
                "creatorUserId=%d; amountCents=%d".formatted(seed.creatorUserId(), seed.amountCents()), request);
        return creatorPayoutRequest(requestId);
    }

    public CreatorPayoutRequestRow creatorPayoutRequest(long requestId) {
        return jdbcTemplate.queryForObject("""
                select r.id, r.creator_user_id, u.phone as creator_phone, u.nickname as creator_nickname,
                       r.amount_cents, r.alipay_account_snapshot, r.alipay_real_name_snapshot,
                       r.status, r.payout_id, r.request_note, r.reviewed_by, r.review_note,
                       r.reviewed_at, r.paid_at, r.created_at, r.updated_at
                from public.creator_payout_request r
                join public.app_user u on u.id = r.creator_user_id
                where r.id = ?
                """, (rs, rowNum) -> mapCreatorPayoutRequestRow(rs), requestId);
    }

    @Transactional
    public long createCreatorPayout(
            long creatorUserId,
            Long amountCents,
            String externalTradeNo,
            String note,
            String actorPhone,
            HttpServletRequest request
    ) {
        return createCreatorPayoutInternal(creatorUserId, amountCents, externalTradeNo, note, actorPhone, request, true, null, null);
    }

    private long createCreatorPayoutInternal(
            long creatorUserId,
            Long amountCents,
            String externalTradeNo,
            String note,
            String actorPhone,
            HttpServletRequest request,
            boolean requireFullAmount,
            String alipayAccountOverride,
            String alipayRealNameOverride
    ) {
        CreatorPayoutSeed seed = jdbcTemplate.query("""
                select u.id, u.phone, u.nickname, u.alipay_account, u.alipay_real_name
                from public.app_user u
                where u.id = ? and coalesce(u.ai_treasure_engineer, false) = true and u.deleted_at is null
                for update
                """, rs -> {
            if (!rs.next()) {
                throw new IllegalArgumentException("创作者不存在或未开启");
            }
            return new CreatorPayoutSeed(
                    rs.getLong("id"),
                    rs.getString("phone"),
                    rs.getString("nickname"),
                    rs.getString("alipay_account"),
                    rs.getString("alipay_real_name")
            );
        }, creatorUserId);
        List<CreatorPayoutLedgerSeed> ledgers = jdbcTemplate.query("""
                select id,
                       coalesce(creator_amount_centi_cents, creator_amount_cents::bigint * 100) as total_centi_cents,
                       coalesce(paid_creator_amount_centi_cents, 0) as paid_centi_cents
                from public.creator_earning_ledger
                where creator_user_id = ? and status = 'EARNED'
                  and coalesce(payout_eligible, true) = true
                order by earned_at asc, id asc
                for update
                """, (rs, rowNum) -> new CreatorPayoutLedgerSeed(
                rs.getLong("id"),
                rs.getLong("total_centi_cents"),
                rs.getLong("paid_centi_cents")
        ), creatorUserId);
        long payableCentiCents = ledgers.stream().mapToLong(CreatorPayoutLedgerSeed::unpaidCentiCents).sum();
        long payableCents = payableCentiCents / 100;
        String payoutAlipayAccount = firstNonBlank(alipayAccountOverride, seed.alipayAccount());
        String payoutAlipayRealName = firstNonBlank(alipayRealNameOverride, seed.alipayRealName());
        if (!hasText(payoutAlipayAccount) || !hasText(payoutAlipayRealName)) {
            throw new IllegalArgumentException("创作者尚未配置支付宝账号和实名");
        }
        if (payableCents <= 0) {
            throw new IllegalArgumentException("当前没有可打款收益");
        }
        long payoutCents = amountCents == null ? payableCents : amountCents;
        if (requireFullAmount && amountCents != null && amountCents.longValue() != payableCents) {
            throw new IllegalArgumentException("当前版本请按可打款金额全额登记打款");
        }
        if (payoutCents <= 0 || payoutCents > payableCents) {
            throw new IllegalArgumentException("打款金额不能大于当前可打款金额");
        }
        Long payoutId = jdbcTemplate.queryForObject("""
                insert into public.creator_payout(
                    creator_user_id, amount_cents, alipay_account_snapshot, alipay_real_name_snapshot,
                    status, paid_at, operator, external_trade_no, note, created_at
                )
                values (?, ?, ?, ?, 'PAID', CURRENT_TIMESTAMP, ?, ?, ?, CURRENT_TIMESTAMP)
                returning id
                """, Long.class,
                creatorUserId,
                payoutCents,
                payoutAlipayAccount,
                payoutAlipayRealName,
                actorPhone,
                nullIfBlank(externalTradeNo),
                limit(nullIfBlank(note), 500));
        long remainingPayoutCentiCents = payoutCents * 100;
        for (CreatorPayoutLedgerSeed ledger : ledgers) {
            if (remainingPayoutCentiCents <= 0) {
                break;
            }
            long allocated = Math.min(remainingPayoutCentiCents, ledger.unpaidCentiCents());
            if (allocated <= 0) {
                continue;
            }
            long paidCentiCents = ledger.paidCentiCents() + allocated;
            String status = paidCentiCents >= ledger.totalCentiCents() ? "PAID" : "EARNED";
            jdbcTemplate.update("""
                    update public.creator_earning_ledger
                    set status = ?, payout_id = ?, paid_creator_amount_centi_cents = ?
                    where id = ? and status = 'EARNED'
                      and coalesce(payout_eligible, true) = true
                    """, status, payoutId, paidCentiCents, ledger.id());
            remainingPayoutCentiCents -= allocated;
        }
        auditService.record(actorPhone, "CREATE_CREATOR_PAYOUT", "creator_payout", payoutId,
                "creatorUserId=%d; amountCents=%d; alipay=%s; note=%s".formatted(
                        creatorUserId, payoutCents, maskAlipay(payoutAlipayAccount), limit(note, 120)),
                request);
        return payoutId == null ? 0 : payoutId;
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
        return findUserIdByPhone(actorPhone);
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

    public BehaviorAnalytics behaviorAnalytics(String from, String to, String eventName, String keyword, int page, int size) {
        LocalDateTime fromDate = parseDateStart(from);
        LocalDateTime toDate = parseDateEnd(to);
        if (fromDate == null && toDate == null) {
            fromDate = LocalDate.now().minusDays(13).atStartOfDay();
            toDate = LocalDate.now().plusDays(1).atStartOfDay();
        }
        LocalDateTime effectiveFrom = fromDate;
        LocalDateTime effectiveTo = toDate;
        BehaviorSummary summary = behaviorSummary(effectiveFrom, effectiveTo);
        List<ConversionMetric> funnel = conversionFunnel(effectiveFrom, effectiveTo);
        List<TopBehaviorObjectRow> topObjects = topBehaviorObjects(effectiveFrom, effectiveTo);
        List<CreatorWorkRevenueRow> creatorWorkRevenue = creatorWorkRevenueRows(effectiveFrom, effectiveTo);
        RetentionSummary retention = retentionSummary(effectiveFrom, effectiveTo);
        List<BehaviorTrendRow> trend = behaviorTrend(effectiveFrom, effectiveTo);
        List<EventBreakdownRow> eventBreakdown = eventBreakdown(effectiveFrom, effectiveTo);
        List<SourceBreakdownRow> sourceBreakdown = sourceBreakdown(effectiveFrom, effectiveTo);
        List<ToolDiagnosticRow> toolDiagnostics = toolDiagnostics(effectiveFrom, effectiveTo);
        BusinessValueSummary businessValue = businessValueSummary(
                summary,
                repeatPayingUsers(effectiveFrom, effectiveTo),
                effectiveFrom,
                effectiveTo
        );
        return new BehaviorAnalytics(
                summary,
                businessValue,
                commercialInsights(summary, businessValue, funnel),
                funnel,
                retention,
                trend,
                eventBreakdown,
                sourceBreakdown,
                topObjects,
                creatorWorkRevenue,
                toolDiagnostics,
                analyticsChartDataJson(trend, funnel, eventBreakdown, sourceBreakdown, topObjects, creatorWorkRevenue),
                behaviorEvents(eventName, keyword, effectiveFrom, effectiveTo, page, size)
        );
    }

    private BehaviorSummary behaviorSummary(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = behaviorDateParts(from, to);
        return jdbcTemplate.queryForObject("""
                select count(*) as total_events,
                       count(distinct coalesce(user_id::text, anonymous_id, session_id)) as active_visitors,
                       count(distinct user_id) filter (where user_id is not null) as active_users,
                       count(distinct user_id) filter (where event_name = 'AI_TOOL_RUN_SUCCESS') as ai_users,
                       count(*) filter (where event_name = 'AI_TOOL_RUN_SUCCESS') as ai_runs,
                       coalesce(sum(amount_lychee) filter (where event_name = 'LYCHEE_CONSUMED'), 0) as lychee_consumed,
                       count(*) filter (where event_name = 'PAYMENT_SUCCESS') as paid_orders,
                       count(distinct user_id) filter (where event_name = 'PAYMENT_SUCCESS') as paid_users,
                       coalesce(sum(amount_cents) filter (where event_name = 'PAYMENT_SUCCESS'), 0) as revenue_cents,
                       count(*) filter (where event_name = 'POST_CREATED') as post_created,
                       count(*) filter (where event_name in ('POST_SHARE', 'POST_SHARE_CLICKED')) as post_shares,
                       count(*) filter (where event_name = 'POST_SHARE_OPEN') as post_share_opens
                """ + parts.fromWhere, (rs, rowNum) -> new BehaviorSummary(
                rs.getLong("total_events"),
                rs.getLong("active_visitors"),
                rs.getLong("active_users"),
                rs.getLong("ai_users"),
                rs.getLong("ai_runs"),
                rs.getLong("lychee_consumed"),
                rs.getLong("paid_orders"),
                rs.getLong("paid_users"),
                rs.getLong("revenue_cents"),
                rs.getLong("post_created"),
                rs.getLong("post_shares"),
                rs.getLong("post_share_opens")
        ), parts.args.toArray());
    }

    private List<ConversionMetric> conversionFunnel(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = behaviorDateParts(from, to);
        EventCounts counts = jdbcTemplate.queryForObject("""
                select count(*) filter (where event_name = 'AI_TOOL_CARD_EXPOSED') as exposed,
                       count(*) filter (where event_name = 'AI_TOOL_CARD_CLICKED') as clicked,
                       count(*) filter (where event_name = 'AI_TOOL_DETAIL_VIEW') as detail_views,
                       count(*) filter (where event_name = 'AI_TOOL_RUN_CLICKED') as run_clicks,
                       count(*) filter (where event_name = 'AI_TOOL_RUN_SUCCESS') as run_success,
                       count(*) filter (where event_name = 'RECHARGE_ENTRY_CLICKED') as recharge_clicks,
                       count(*) filter (where event_name = 'PAYMENT_BUTTON_CLICKED') as payment_clicks,
                       count(*) filter (where event_name = 'PAYMENT_ORDER_CREATED') as payment_orders,
                       count(*) filter (where event_name = 'PAYMENT_SUCCESS') as payment_success
                """ + parts.fromWhere, (rs, rowNum) -> new EventCounts(
                rs.getLong("exposed"),
                rs.getLong("clicked"),
                rs.getLong("detail_views"),
                rs.getLong("run_clicks"),
                rs.getLong("run_success"),
                rs.getLong("recharge_clicks"),
                rs.getLong("payment_clicks"),
                rs.getLong("payment_orders"),
                rs.getLong("payment_success")
        ), parts.args.toArray());
        if (counts == null) {
            counts = new EventCounts(0, 0, 0, 0, 0, 0, 0, 0, 0);
        }
        return List.of(
                new ConversionMetric("工具曝光 -> 点击", counts.exposed(), counts.clicked()),
                new ConversionMetric("详情查看 -> 点击运行", counts.detailViews(), counts.runClicks()),
                new ConversionMetric("点击运行 -> 运行成功", counts.runClicks(), counts.runSuccess()),
                new ConversionMetric("充值入口 -> 支付按钮", counts.rechargeClicks(), counts.paymentClicks()),
                new ConversionMetric("支付按钮 -> 创建订单", counts.paymentClicks(), counts.paymentOrders()),
                new ConversionMetric("创建订单 -> 支付成功", counts.paymentOrders(), counts.paymentSuccess())
        );
    }

    private BusinessValueSummary businessValueSummary(
            BehaviorSummary summary,
            long repeatPayingUsers,
            LocalDateTime from,
            LocalDateTime to
    ) {
        RevenueAggregate toolRevenue = toolRevenueAggregate(from, to);
        RevenueAggregate creatorWorkRevenue = creatorWorkRevenueAggregate(from, to);
        return new BusinessValueSummary(
                repeatPayingUsers,
                toolRevenue.itemCount(),
                toolRevenue.revenueCents(),
                safeDivideCents(toolRevenue.revenueCents(), toolRevenue.itemCount()),
                creatorWorkRevenue.itemCount(),
                creatorWorkRevenue.revenueCents(),
                safeDivideCents(creatorWorkRevenue.revenueCents(), creatorWorkRevenue.itemCount())
        );
    }

    private RevenueAggregate toolRevenueAggregate(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = behaviorDateParts(from, to);
        parts.add("and object_type = 'AI_TOOL' and object_id is not null and event_name = 'LYCHEE_CONSUMED'");
        return jdbcTemplate.queryForObject("""
                select count(distinct object_id) as item_count,
                       coalesce(sum(amount_lychee), 0) as revenue_cents
                """ + parts.fromWhere, (rs, rowNum) -> new RevenueAggregate(
                rs.getLong("item_count"),
                rs.getLong("revenue_cents")
        ), parts.args.toArray());
    }

    private RevenueAggregate creatorWorkRevenueAggregate(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = new SqlParts("""
                from public.creator_earning_ledger e
                where e.status <> 'VOIDED'
                  and e.tool_public_id is not null
                """);
        addDateRange(parts, "e.earned_at", from, to);
        return jdbcTemplate.queryForObject("""
                select count(*) as item_count,
                       coalesce(sum(gross_revenue_cents), 0) as revenue_cents
                from (
                    select e.tool_public_id,
                           e.creator_user_id,
                           coalesce(sum(coalesce(e.gross_revenue_centi_cents, e.gross_revenue_cents::bigint * 100)), 0) / 100 as gross_revenue_cents
                    """ + parts.fromWhere + """
                    group by e.tool_public_id, e.creator_user_id
                ) works
                """, (rs, rowNum) -> new RevenueAggregate(
                rs.getLong("item_count"),
                rs.getLong("revenue_cents")
        ), parts.args.toArray());
    }

    private long repeatPayingUsers(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = behaviorDateParts(from, to);
        parts.add("and event_name = 'PAYMENT_SUCCESS' and user_id is not null");
        Long count = jdbcTemplate.queryForObject("""
                select count(*) from (
                    select user_id
                    """ + parts.fromWhere + """
                    group by user_id
                    having count(*) >= 2
                ) repeated
                """, Long.class, parts.args.toArray());
        return count == null ? 0L : count;
    }

    private List<CommercialInsightMetric> commercialInsights(
            BehaviorSummary summary,
            BusinessValueSummary businessValue,
            List<ConversionMetric> funnel
    ) {
        ConversionMetric exposureToClick = metricByName(funnel, "工具曝光 -> 点击");
        ConversionMetric detailToRun = metricByName(funnel, "详情查看 -> 点击运行");
        ConversionMetric runToSuccess = metricByName(funnel, "点击运行 -> 运行成功");
        ConversionMetric orderToPaid = metricByName(funnel, "创建订单 -> 支付成功");
        return List.of(
                new CommercialInsightMetric("工具点击率", exposureToClick.rateText(), "%s / %s".formatted(exposureToClick.convertedCount(), exposureToClick.baseCount()), "吸引"),
                new CommercialInsightMetric("详情运行率", detailToRun.rateText(), "%s / %s".formatted(detailToRun.convertedCount(), detailToRun.baseCount()), "意愿"),
                new CommercialInsightMetric("运行成功率", runToSuccess.rateText(), "%s / %s".formatted(runToSuccess.convertedCount(), runToSuccess.baseCount()), "体验"),
                new CommercialInsightMetric("支付成功率", orderToPaid.rateText(), "%s / %s".formatted(orderToPaid.convertedCount(), orderToPaid.baseCount()), "收入"),
                new CommercialInsightMetric("ARPU", "¥" + businessValue.arpuYuan(summary), "%s 活跃登录用户".formatted(summary.activeUsers()), "收入"),
                new CommercialInsightMetric("ARPPU", "¥" + businessValue.arppuYuan(summary), "%s 付费用户".formatted(summary.paidUsers()), "收入"),
                new CommercialInsightMetric("活跃用户付费率", businessValue.activeUserPaymentRateText(summary), "%s 付费 / %s 活跃用户".formatted(summary.paidUsers(), summary.activeUsers()), "变现"),
                new CommercialInsightMetric("AI 用户付费率", rate(summary.paidUsers(), summary.aiUsers()), "%s 付费 / %s AI 用户".formatted(summary.paidUsers(), summary.aiUsers()), "变现"),
                new CommercialInsightMetric("复购率", businessValue.repeatPurchaseRateText(summary), "%s 复购 / %s 付费用户".formatted(businessValue.repeatPayingUsers(), summary.paidUsers()), "复购"),
                new CommercialInsightMetric("人均 AI 运行", "%.2f 次".formatted(safeRatio(summary.aiRuns(), summary.aiUsers())), "%s 次运行 / %s AI 用户".formatted(summary.aiRuns(), summary.aiUsers()), "复用"),
                new CommercialInsightMetric("人均消耗灵感", "%.2f".formatted(safeRatio(summary.lycheeConsumed(), summary.aiUsers())), "%s 灵感 / %s AI 用户".formatted(summary.lycheeConsumed(), summary.aiUsers()), "消耗"),
                new CommercialInsightMetric("单工具平均折算收入", "¥" + businessValue.avgToolRevenueYuan(), "%s 个有使用工具".formatted(businessValue.toolCount()), "折算"),
                new CommercialInsightMetric("单创作者作品平均折算收入", "¥" + businessValue.avgCreatorWorkRevenueYuan(), "%s 个创作者作品".formatted(businessValue.creatorWorkCount()), "折算")
        );
    }

    private ConversionMetric metricByName(List<ConversionMetric> metrics, String name) {
        if (metrics == null) {
            return new ConversionMetric(name, 0, 0);
        }
        return metrics.stream()
                .filter(metric -> name.equals(metric.name()))
                .findFirst()
                .orElse(new ConversionMetric(name, 0, 0));
    }

    private RetentionSummary retentionSummary(LocalDateTime from, LocalDateTime to) {
        LocalDateTime cohortFrom = from == null ? LocalDate.now().minusDays(30).atStartOfDay() : from;
        LocalDateTime cohortTo = to == null ? LocalDate.now().plusDays(1).atStartOfDay() : to;
        return jdbcTemplate.queryForObject("""
                with first_ai as (
                    select user_id, min(occurred_at) as first_at
                    from public.user_behavior_event
                    where event_name = 'AI_TOOL_RUN_SUCCESS'
                      and user_id is not null
                      and occurred_at >= ?
                      and occurred_at < ?
                    group by user_id
                ),
                first_paid as (
                    select user_id, min(occurred_at) as first_at
                    from public.user_behavior_event
                    where event_name = 'PAYMENT_SUCCESS'
                      and user_id is not null
                      and occurred_at >= ?
                      and occurred_at < ?
                    group by user_id
                )
                select (select count(*) from first_ai) as first_ai_users,
                       (select count(*) from first_ai f where exists (
                           select 1 from public.user_behavior_event e
                           where e.user_id = f.user_id
                             and e.event_name = 'AI_TOOL_RUN_SUCCESS'
                             and e.occurred_at >= f.first_at + interval '1 day'
                             and e.occurred_at < f.first_at + interval '2 day'
                       )) as ai_d1_users,
                       (select count(*) from first_ai f where exists (
                           select 1 from public.user_behavior_event e
                           where e.user_id = f.user_id
                             and e.event_name = 'AI_TOOL_RUN_SUCCESS'
                             and e.occurred_at > f.first_at
                             and e.occurred_at < f.first_at + interval '8 day'
                       )) as ai_d7_users,
                       (select count(*) from first_paid) as first_paid_users,
                       (select count(*) from first_paid f where exists (
                           select 1 from public.user_behavior_event e
                           where e.user_id = f.user_id
                             and e.event_name in ('AI_TOOL_RUN_SUCCESS', 'LYCHEE_CONSUMED')
                             and e.occurred_at > f.first_at
                             and e.occurred_at < f.first_at + interval '8 day'
                       )) as paid_d7_users
                """, (rs, rowNum) -> new RetentionSummary(
                rs.getLong("first_ai_users"),
                rs.getLong("ai_d1_users"),
                rs.getLong("ai_d7_users"),
                rs.getLong("first_paid_users"),
                rs.getLong("paid_d7_users")
        ), Timestamp.valueOf(cohortFrom), Timestamp.valueOf(cohortTo), Timestamp.valueOf(cohortFrom), Timestamp.valueOf(cohortTo));
    }

    private List<BehaviorTrendRow> behaviorTrend(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = behaviorDateParts(from, to);
        return jdbcTemplate.query("""
                select occurred_at::date as day,
                       count(distinct coalesce(user_id::text, anonymous_id, session_id)) as visitors,
                       count(distinct user_id) filter (where event_name = 'AI_TOOL_RUN_SUCCESS') as ai_users,
                       count(*) filter (where event_name = 'AI_TOOL_RUN_SUCCESS') as ai_runs,
                       coalesce(sum(amount_lychee) filter (where event_name = 'LYCHEE_CONSUMED'), 0) as lychee_consumed,
                       count(*) filter (where event_name = 'PAYMENT_SUCCESS') as paid_orders,
                       coalesce(sum(amount_cents) filter (where event_name = 'PAYMENT_SUCCESS'), 0) as revenue_cents,
                       count(*) filter (where event_name in ('POST_SHARE', 'POST_SHARE_CLICKED')) as post_shares,
                       count(*) filter (where event_name = 'POST_SHARE_OPEN') as post_share_opens
                """ + parts.fromWhere + """
                group by occurred_at::date
                order by day desc
                limit 30
                """, (rs, rowNum) -> new BehaviorTrendRow(
                rs.getDate("day").toLocalDate(),
                rs.getLong("visitors"),
                rs.getLong("ai_users"),
                rs.getLong("ai_runs"),
                rs.getLong("lychee_consumed"),
                rs.getLong("paid_orders"),
                rs.getLong("revenue_cents"),
                rs.getLong("post_shares"),
                rs.getLong("post_share_opens")
        ), parts.args.toArray());
    }

    private List<TopBehaviorObjectRow> topBehaviorObjects(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = behaviorDateParts(from, to);
        parts.add("and object_type = 'AI_TOOL' and object_id is not null");
        return jdbcTemplate.query("""
                select object_id,
                       max(object_title_snapshot) as object_title,
                       count(*) filter (where event_name = 'AI_TOOL_CARD_EXPOSED') as exposures,
                       count(*) filter (where event_name in ('AI_TOOL_CARD_CLICKED', 'AI_TOOL_DETAIL_VIEW')) as clicks,
                       count(*) filter (where event_name in ('POST_SHARE', 'POST_SHARE_CLICKED')) as shares,
                       count(*) filter (where event_name = 'POST_SHARE_OPEN') as share_opens,
                       count(*) filter (where event_name = 'AI_TOOL_RUN_SUCCESS') as runs,
                       coalesce(sum(amount_lychee) filter (where event_name = 'LYCHEE_CONSUMED'), 0) as lychee_consumed
                """ + parts.fromWhere + """
                group by object_id
                order by runs desc, share_opens desc, shares desc, clicks desc, exposures desc
                limit 20
                """, (rs, rowNum) -> new TopBehaviorObjectRow(
                rs.getString("object_id"),
                rs.getString("object_title"),
                rs.getLong("exposures"),
                rs.getLong("clicks"),
                rs.getLong("shares"),
                rs.getLong("share_opens"),
                rs.getLong("runs"),
                rs.getLong("lychee_consumed")
        ), parts.args.toArray());
    }

    private List<EventBreakdownRow> eventBreakdown(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = behaviorDateParts(from, to);
        return jdbcTemplate.query("""
                select event_name,
                       max(event_category) as event_category,
                       count(*) as events,
                       count(distinct coalesce(user_id::text, anonymous_id, session_id)) as visitors,
                       coalesce(sum(amount_lychee), 0) as lychee_consumed,
                       coalesce(sum(amount_cents), 0) as revenue_cents
                """ + parts.fromWhere + """
                group by event_name
                order by events desc
                limit 14
                """, (rs, rowNum) -> new EventBreakdownRow(
                rs.getString("event_name"),
                rs.getString("event_category"),
                rs.getLong("events"),
                rs.getLong("visitors"),
                rs.getLong("lychee_consumed"),
                rs.getLong("revenue_cents")
        ), parts.args.toArray());
    }

    private List<SourceBreakdownRow> sourceBreakdown(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = behaviorDateParts(from, to);
        return jdbcTemplate.query("""
                select coalesce(nullif(source, ''), nullif(utm_source, ''), nullif(page_key, ''), '未知来源') as source_name,
                       count(*) as events,
                       count(distinct coalesce(user_id::text, anonymous_id, session_id)) as visitors,
                       count(*) filter (where event_name = 'AI_TOOL_RUN_SUCCESS') as ai_runs,
                       count(*) filter (where event_name = 'PAYMENT_SUCCESS') as paid_orders,
                       coalesce(sum(amount_cents) filter (where event_name = 'PAYMENT_SUCCESS'), 0) as revenue_cents
                """ + parts.fromWhere + """
                group by 1
                order by visitors desc, events desc
                limit 12
                """, (rs, rowNum) -> new SourceBreakdownRow(
                rs.getString("source_name"),
                rs.getLong("events"),
                rs.getLong("visitors"),
                rs.getLong("ai_runs"),
                rs.getLong("paid_orders"),
                rs.getLong("revenue_cents")
        ), parts.args.toArray());
    }

    private List<ToolDiagnosticRow> toolDiagnostics(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = behaviorDateParts(from, to);
        parts.add("and object_type = 'AI_TOOL' and object_id is not null");
        return jdbcTemplate.query("""
                select object_id,
                       max(object_title_snapshot) as object_title,
                       count(*) filter (where event_name = 'AI_TOOL_CARD_EXPOSED') as exposures,
                       count(*) filter (where event_name in ('AI_TOOL_CARD_CLICKED', 'AI_TOOL_DETAIL_VIEW')) as clicks,
                       count(*) filter (where event_name = 'AI_TOOL_DETAIL_VIEW') as detail_views,
                       count(*) filter (where event_name = 'AI_TOOL_RUN_CLICKED') as run_clicks,
                       count(*) filter (where event_name = 'AI_TOOL_RUN_SUCCESS') as runs,
                       coalesce(sum(amount_lychee) filter (where event_name = 'LYCHEE_CONSUMED'), 0) as lychee_consumed
                """ + parts.fromWhere + """
                group by object_id
                order by exposures desc, clicks desc, runs desc
                limit 24
                """, (rs, rowNum) -> new ToolDiagnosticRow(
                rs.getString("object_id"),
                rs.getString("object_title"),
                rs.getLong("exposures"),
                rs.getLong("clicks"),
                rs.getLong("detail_views"),
                rs.getLong("run_clicks"),
                rs.getLong("runs"),
                rs.getLong("lychee_consumed")
        ), parts.args.toArray());
    }

    private List<CreatorWorkRevenueRow> creatorWorkRevenueRows(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = new SqlParts("""
                from public.creator_earning_ledger e
                left join public.app_user u on u.id = e.creator_user_id
                where e.status <> 'VOIDED'
                  and e.tool_public_id is not null
                """);
        addDateRange(parts, "e.earned_at", from, to);
        return jdbcTemplate.query("""
                select e.tool_public_id,
                       max(e.tool_title_snapshot) as tool_title,
                       e.creator_user_id,
                       max(u.phone) as creator_phone,
                       max(u.nickname) as creator_nickname,
                       count(*) as usage_count,
                       coalesce(sum(e.gross_lychee_amount), 0) as gross_lychee_amount,
                       coalesce(sum(coalesce(e.gross_revenue_centi_cents, e.gross_revenue_cents::bigint * 100)), 0) / 100 as gross_revenue_cents,
                       coalesce(sum(coalesce(e.platform_cost_centi_cents, e.platform_cost_cents::bigint * 100)), 0) / 100 as platform_cost_cents,
                       coalesce(sum(coalesce(e.profit_centi_cents, e.profit_cents::bigint * 100)), 0) / 100 as profit_cents,
                       coalesce(sum(coalesce(e.creator_amount_centi_cents, e.creator_amount_cents::bigint * 100)), 0) / 100 as creator_amount_cents
                """ + parts.fromWhere + """
                group by e.tool_public_id, e.creator_user_id
                order by gross_revenue_cents desc, usage_count desc
                limit 20
                """, (rs, rowNum) -> new CreatorWorkRevenueRow(
                rs.getString("tool_public_id"),
                rs.getString("tool_title"),
                rs.getLong("creator_user_id"),
                rs.getString("creator_phone"),
                rs.getString("creator_nickname"),
                rs.getLong("usage_count"),
                rs.getLong("gross_lychee_amount"),
                rs.getLong("gross_revenue_cents"),
                rs.getLong("platform_cost_cents"),
                rs.getLong("profit_cents"),
                rs.getLong("creator_amount_cents")
        ), parts.args.toArray());
    }

    private String analyticsChartDataJson(
            List<BehaviorTrendRow> trend,
            List<ConversionMetric> funnel,
            List<EventBreakdownRow> eventBreakdown,
            List<SourceBreakdownRow> sourceBreakdown,
            List<TopBehaviorObjectRow> topObjects,
            List<CreatorWorkRevenueRow> creatorWorkRevenue
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("trend", trendChartRows(trend));
        payload.put("funnel", funnelChartRows(funnel));
        payload.put("events", eventChartRows(eventBreakdown));
        payload.put("sources", sourceChartRows(sourceBreakdown));
        payload.put("tools", toolChartRows(topObjects));
        payload.put("creatorWorks", creatorWorkChartRows(creatorWorkRevenue));
        try {
            return objectMapper == null ? "{}" : objectMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private List<Map<String, Object>> trendChartRows(List<BehaviorTrendRow> rows) {
        List<Map<String, Object>> chartRows = new ArrayList<>();
        if (rows == null) {
            return chartRows;
        }
        for (int i = rows.size() - 1; i >= 0; i--) {
            BehaviorTrendRow row = rows.get(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", row.day().toString());
            item.put("visitors", row.visitors());
            item.put("aiRuns", row.aiRuns());
            item.put("revenueCents", row.revenueCents());
            item.put("postShares", row.postShares());
            item.put("postShareOpens", row.postShareOpens());
            chartRows.add(item);
        }
        return chartRows;
    }

    private List<Map<String, Object>> funnelChartRows(List<ConversionMetric> rows) {
        List<Map<String, Object>> chartRows = new ArrayList<>();
        if (rows == null) {
            return chartRows;
        }
        for (ConversionMetric row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", row.name());
            item.put("base", row.baseCount());
            item.put("converted", row.convertedCount());
            item.put("rate", row.rateValue());
            chartRows.add(item);
        }
        return chartRows;
    }

    private List<Map<String, Object>> eventChartRows(List<EventBreakdownRow> rows) {
        List<Map<String, Object>> chartRows = new ArrayList<>();
        if (rows == null) {
            return chartRows;
        }
        for (EventBreakdownRow row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", row.eventName());
            item.put("events", row.events());
            item.put("visitors", row.visitors());
            chartRows.add(item);
        }
        return chartRows;
    }

    private List<Map<String, Object>> sourceChartRows(List<SourceBreakdownRow> rows) {
        List<Map<String, Object>> chartRows = new ArrayList<>();
        if (rows == null) {
            return chartRows;
        }
        for (SourceBreakdownRow row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", row.sourceName());
            item.put("visitors", row.visitors());
            item.put("aiRuns", row.aiRuns());
            item.put("revenueCents", row.revenueCents());
            chartRows.add(item);
        }
        return chartRows;
    }

    private List<Map<String, Object>> toolChartRows(List<TopBehaviorObjectRow> rows) {
        List<Map<String, Object>> chartRows = new ArrayList<>();
        if (rows == null) {
            return chartRows;
        }
        int limit = Math.min(rows.size(), 12);
        for (int i = 0; i < limit; i++) {
            TopBehaviorObjectRow row = rows.get(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", firstNonBlank(row.objectTitle(), row.objectId(), "-"));
            item.put("exposures", row.exposures());
            item.put("clicks", row.clicks());
            item.put("shares", row.shares());
            item.put("shareOpens", row.shareOpens());
            item.put("runs", row.runs());
            item.put("lycheeConsumed", row.lycheeConsumed());
            item.put("estimatedRevenueCents", row.estimatedRevenueCents());
            chartRows.add(item);
        }
        return chartRows;
    }

    private List<Map<String, Object>> creatorWorkChartRows(List<CreatorWorkRevenueRow> rows) {
        List<Map<String, Object>> chartRows = new ArrayList<>();
        if (rows == null) {
            return chartRows;
        }
        int limit = Math.min(rows.size(), 12);
        for (int i = 0; i < limit; i++) {
            CreatorWorkRevenueRow row = rows.get(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", firstNonBlank(row.toolTitle(), row.toolPublicId(), "-"));
            item.put("usageCount", row.usageCount());
            item.put("grossRevenueCents", row.grossRevenueCents());
            item.put("profitCents", row.profitCents());
            item.put("creatorAmountCents", row.creatorAmountCents());
            chartRows.add(item);
        }
        return chartRows;
    }

    private PageResult<BehaviorEventRow> behaviorEvents(String eventName, String keyword, LocalDateTime from, LocalDateTime to, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.user_behavior_event e
                left join public.app_user u on u.id = e.user_id
                where 1 = 1
                """);
        addDateRange(parts, "e.occurred_at", from, to);
        if (hasText(eventName)) {
            parts.add("and e.event_name = ?", eventName.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("""
                    and (
                        u.phone ilike ? or u.nickname ilike ? or e.anonymous_id ilike ?
                        or e.session_id ilike ? or e.object_id ilike ? or e.object_title_snapshot ilike ?
                        or e.event_name ilike ?
                    )
                    """, like, like, like, like, like, like, like);
        }
        String select = """
                select e.id, e.user_id, u.phone as user_phone, u.nickname as user_nickname,
                       e.anonymous_id, e.session_id, e.event_name, e.event_category, e.page_key, e.source,
                       e.object_type, e.object_id, e.object_title_snapshot, e.amount_lychee, e.amount_cents,
                       e.path, e.referrer, e.utm_source, e.utm_campaign, e.ip_address, e.user_agent,
                       e.metadata::text as metadata_json, e.occurred_at
                """;
        return queryPage(select, parts, "order by e.occurred_at desc, e.id desc", page, size, this::mapBehaviorEventRow);
    }

    private SqlParts behaviorDateParts(LocalDateTime from, LocalDateTime to) {
        SqlParts parts = new SqlParts("from public.user_behavior_event e where 1 = 1");
        addDateRange(parts, "e.occurred_at", from, to);
        return parts;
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

    public List<String> creatorEarningStatuses() {
        return CREATOR_EARNING_STATUSES;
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

    public WorkScoreConfig workScoreConfig() {
        return jdbcTemplate.queryForObject("""
                select id, version, safety_weight, cost_weight, reliability_weight, usefulness_weight,
                       usability_weight, originality_weight, ai_prior_count, observed_cost_min_samples,
                       model, rubric_version, updated_by, updated_at
                from public.creator_work_score_config where active = true
                """, (rs, rowNum) -> new WorkScoreConfig(
                rs.getLong("id"), rs.getInt("version"), rs.getInt("safety_weight"), rs.getInt("cost_weight"),
                rs.getInt("reliability_weight"), rs.getInt("usefulness_weight"), rs.getInt("usability_weight"),
                rs.getInt("originality_weight"), rs.getInt("ai_prior_count"), rs.getInt("observed_cost_min_samples"),
                rs.getString("model"), rs.getString("rubric_version"), rs.getString("updated_by"),
                rs.getTimestamp("updated_at").toLocalDateTime()));
    }

    public WorkScoreSummary workScoreSummary() {
        Map<String, Object> row = jdbcTemplate.queryForMap("""
                select count(*) as total,
                       count(*) filter (where review_status = 'PENDING') as pending,
                       count(*) filter (where review_status = 'FAILED') as failed,
                       count(*) filter (where review_status = 'COMPLETED') as completed,
                       coalesce(avg(combined_score), 0) as average_score,
                       coalesce(sum(rating_count), 0) as rating_count
                from public.creator_work_score_snapshot
                """);
        return new WorkScoreSummary(number(row.get("total")).longValue(), number(row.get("pending")).longValue(),
                number(row.get("failed")).longValue(), number(row.get("completed")).longValue(),
                number(row.get("average_score")).doubleValue(), number(row.get("rating_count")).longValue());
    }

    public List<WorkScoreRatingTag> workScoreRatingTags() {
        return jdbcTemplate.query("""
                select tag.id, tag.tag_key, tag.label, tag.sentiment, tag.enabled, tag.sort_order,
                       tag.updated_by, tag.created_at, tag.updated_at,
                       (select count(*)
                        from public.creator_work_user_rating rating
                        where jsonb_exists(coalesce(rating.tag_keys, '[]'::jsonb), tag.tag_key)
                           or jsonb_exists(coalesce(rating.tags, '[]'::jsonb), tag.label)) as usage_count
                from public.creator_work_rating_tag_config tag
                order by tag.sort_order asc, tag.id asc
                """, (rs, rowNum) -> new WorkScoreRatingTag(
                rs.getLong("id"), rs.getString("tag_key"), rs.getString("label"),
                rs.getString("sentiment"), rs.getBoolean("enabled"), rs.getInt("sort_order"),
                rs.getLong("usage_count"), rs.getString("updated_by"),
                rs.getObject("created_at", LocalDateTime.class), rs.getObject("updated_at", LocalDateTime.class)
        ));
    }

    @Transactional
    public long createWorkScoreRatingTag(
            String tagKey,
            String label,
            String sentiment,
            boolean enabled,
            int sortOrder,
            String actorPhone,
            HttpServletRequest request
    ) {
        String normalizedKey = normalizeRatingTagKey(tagKey);
        String normalizedLabel = normalizeRatingTagLabel(label);
        String normalizedSentiment = normalizeRatingTagSentiment(sentiment);
        int normalizedSortOrder = normalizeRatingTagSortOrder(sortOrder);
        requireUniqueRatingTag(null, normalizedKey, normalizedLabel);
        Long id = jdbcTemplate.queryForObject("""
                insert into public.creator_work_rating_tag_config(
                    tag_key, label, sentiment, enabled, sort_order, updated_by, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, now(), now())
                returning id
                """, Long.class, normalizedKey, normalizedLabel, normalizedSentiment,
                enabled, normalizedSortOrder, actorPhone);
        if (id == null) {
            throw new IllegalStateException("用户评分标签创建失败");
        }
        auditService.record(actorPhone, "CREATE_WORK_SCORE_RATING_TAG", "creator_work_rating_tag_config", id,
                "key=" + normalizedKey + ",label=" + normalizedLabel + ",sentiment=" + normalizedSentiment, request);
        return id;
    }

    @Transactional
    public void updateWorkScoreRatingTag(
            long id,
            String label,
            String sentiment,
            boolean enabled,
            int sortOrder,
            String actorPhone,
            HttpServletRequest request
    ) {
        String tagKey = jdbcTemplate.query("select tag_key from public.creator_work_rating_tag_config where id = ?",
                rs -> rs.next() ? rs.getString(1) : null, id);
        if (tagKey == null) {
            throw new IllegalArgumentException("评分标签不存在");
        }
        String normalizedLabel = normalizeRatingTagLabel(label);
        String normalizedSentiment = normalizeRatingTagSentiment(sentiment);
        int normalizedSortOrder = normalizeRatingTagSortOrder(sortOrder);
        requireUniqueRatingTag(id, tagKey, normalizedLabel);
        int updated = jdbcTemplate.update("""
                update public.creator_work_rating_tag_config
                set label = ?, sentiment = ?, enabled = ?, sort_order = ?, updated_by = ?, updated_at = now()
                where id = ?
                """, normalizedLabel, normalizedSentiment, enabled, normalizedSortOrder, actorPhone, id);
        requireUpdated(updated, "评分标签不存在");
        auditService.record(actorPhone, "UPDATE_WORK_SCORE_RATING_TAG", "creator_work_rating_tag_config", id,
                "key=" + tagKey + ",label=" + normalizedLabel + ",sentiment=" + normalizedSentiment
                        + ",enabled=" + enabled + ",sort=" + normalizedSortOrder, request);
    }

    private void requireUniqueRatingTag(Long currentId, String tagKey, String label) {
        Long duplicates = currentId == null
                ? jdbcTemplate.queryForObject("""
                        select count(*) from public.creator_work_rating_tag_config
                        where tag_key = ? or lower(label) = lower(?)
                        """, Long.class, tagKey, label)
                : jdbcTemplate.queryForObject("""
                        select count(*) from public.creator_work_rating_tag_config
                        where id <> ? and (tag_key = ? or lower(label) = lower(?))
                        """, Long.class, currentId, tagKey, label);
        if (duplicates != null && duplicates > 0) {
            throw new IllegalArgumentException("标签 key 或显示名称已存在");
        }
    }

    private String normalizeRatingTagKey(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (!normalized.matches("[a-z][a-z0-9_]{1,31}")) {
            throw new IllegalArgumentException("标签 key 需要以字母开头，只能包含小写字母、数字和下划线，长度 2-32 位");
        }
        return normalized;
    }

    private String normalizeRatingTagLabel(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > 20) {
            throw new IllegalArgumentException("标签名称长度必须为 1-20 个字符");
        }
        return normalized;
    }

    private String normalizeRatingTagSentiment(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!List.of("POSITIVE", "NEGATIVE", "NEUTRAL").contains(normalized)) {
            throw new IllegalArgumentException("标签倾向必须是正面、负面或中性");
        }
        return normalized;
    }

    private int normalizeRatingTagSortOrder(int value) {
        if (value < 0 || value > 10000) {
            throw new IllegalArgumentException("标签排序必须在 0-10000 之间");
        }
        return value;
    }

    public PageResult<WorkScoreReviewRow> workScoreReviews(String status, String workType, String keyword, int page, int size) {
        SqlParts parts = new SqlParts("""
                from public.creator_work_ai_review r
                left join public.app_user u on u.id = r.owner_user_id
                left join public.ai_tool_publication t on r.work_type = 'AI_TOOL' and t.public_id = r.work_public_id
                left join public.ai_skill_publication s on r.work_type = 'AI_SKILL' and s.public_id = r.work_public_id
                where 1 = 1
                """);
        if (hasText(status)) parts.add("and r.status = ?", status.trim().toUpperCase(Locale.ROOT));
        if (hasText(workType)) parts.add("and r.work_type = ?", workType.trim().toUpperCase(Locale.ROOT));
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("and (r.work_public_id ilike ? or coalesce(t.title, s.title, '') ilike ? or u.nickname ilike ? or u.phone ilike ?)",
                    like, like, like, like);
        }
        return queryPage("""
                select r.id, r.work_type, r.work_public_id, r.version_public_id, r.owner_user_id,
                       coalesce(t.title, s.title, r.work_public_id) as work_title,
                       u.nickname as owner_nickname, u.phone as owner_phone, r.status, r.model, r.config_version,
                       r.safety_score, r.cost_score, r.reliability_score, r.usefulness_score,
                       r.usability_score, r.originality_score, r.ai_overall_score, r.risk_level,
                       r.predicted_cost_level, r.public_summary, r.attempt_count, r.error_code, r.error_message,
                       r.admin_findings::text as admin_findings, r.creator_suggestions::text as creator_suggestions,
                       r.created_at, r.completed_at
                """, parts, "order by r.id desc", page, size, this::mapWorkScoreReviewRow);
    }

    public WorkScoreReviewRow workScoreReview(long id) {
        return jdbcTemplate.queryForObject("""
                select r.id, r.work_type, r.work_public_id, r.version_public_id, r.owner_user_id,
                       coalesce(t.title, s.title, r.work_public_id) as work_title,
                       u.nickname as owner_nickname, u.phone as owner_phone, r.status, r.model, r.config_version,
                       r.safety_score, r.cost_score, r.reliability_score, r.usefulness_score,
                       r.usability_score, r.originality_score, r.ai_overall_score, r.risk_level,
                       r.predicted_cost_level, r.public_summary, r.attempt_count, r.error_code, r.error_message,
                       r.admin_findings::text as admin_findings, r.creator_suggestions::text as creator_suggestions,
                       r.created_at, r.completed_at
                from public.creator_work_ai_review r
                left join public.app_user u on u.id = r.owner_user_id
                left join public.ai_tool_publication t on r.work_type = 'AI_TOOL' and t.public_id = r.work_public_id
                left join public.ai_skill_publication s on r.work_type = 'AI_SKILL' and s.public_id = r.work_public_id
                where r.id = ?
                """, (rs, rowNum) -> mapWorkScoreReviewRow(rs), id);
    }

    @Transactional
    public long rerunWorkScoreReview(long id, String actorPhone, HttpServletRequest request) {
        Long reviewId = jdbcTemplate.queryForObject("""
                insert into public.creator_work_ai_review(
                    work_type, work_public_id, version_public_id, owner_user_id, status, model,
                    rubric_version, config_version, artifact_hash, attempt_count, next_attempt_at, created_at, updated_at)
                select review.work_type, review.work_public_id, review.version_public_id, review.owner_user_id,
                       'PENDING', config.model, config.rubric_version, config.version, review.artifact_hash,
                       0, now(), now(), now()
                from public.creator_work_ai_review review
                cross join public.creator_work_score_config config
                where review.id = ? and config.active = true
                on conflict (work_type, work_public_id, version_public_id, config_version) do update
                set status = 'PENDING', model = excluded.model, rubric_version = excluded.rubric_version,
                    attempt_count = 0, next_attempt_at = now(), error_code = null, error_message = null,
                    started_at = null, completed_at = null, updated_at = now()
                returning id
                """, Long.class, id);
        if (reviewId == null) throw new IllegalArgumentException("评测任务不存在");
        jdbcTemplate.update("""
                update public.creator_work_score_snapshot snapshot
                set review_status = 'PENDING', stale = snapshot.current_review_id is not null,
                    config_version = review.config_version, updated_at = now()
                from public.creator_work_ai_review review
                where review.id = ? and snapshot.work_type = review.work_type
                  and snapshot.work_public_id = review.work_public_id
                  and snapshot.active_version_public_id = review.version_public_id
                """, reviewId);
        auditService.record(actorPhone, "RERUN_WORK_SCORE_REVIEW", "creator_work_ai_review", reviewId,
                "sourceReviewId=" + id, request);
        return reviewId;
    }

    @Transactional
    public int rerunAllCurrentWorkScores(String actorPhone, HttpServletRequest request) {
        int queued = jdbcTemplate.update("""
                insert into public.creator_work_ai_review(
                    work_type, work_public_id, version_public_id, owner_user_id, status, model,
                    rubric_version, config_version, artifact_hash, attempt_count, next_attempt_at, created_at, updated_at)
                select works.work_type, works.work_public_id, works.version_public_id, works.owner_user_id,
                       'PENDING', config.model, config.rubric_version, config.version,
                       md5(works.work_type || ':' || works.work_public_id || ':' || works.version_public_id),
                       0, now(), now(), now()
                from (
                    select 'AI_TOOL'::varchar as work_type, public_id as work_public_id,
                           active_version_public_id as version_public_id, user_id as owner_user_id
                    from public.ai_tool_publication
                    where status <> 'DELETED' and active_version_public_id is not null
                    union all
                    select 'AI_SKILL'::varchar, public_id, active_version_public_id, user_id
                    from public.ai_skill_publication
                    where status <> 'DELETED' and active_version_public_id is not null
                ) works
                cross join public.creator_work_score_config config
                where config.active = true
                on conflict (work_type, work_public_id, version_public_id, config_version) do update
                set status = 'PENDING', model = excluded.model, rubric_version = excluded.rubric_version,
                    attempt_count = 0, next_attempt_at = now(), error_code = null, error_message = null,
                started_at = null, completed_at = null, updated_at = now()
                """);
        jdbcTemplate.update("""
                insert into public.creator_work_score_snapshot(
                    work_type, work_public_id, active_version_public_id, review_status, stale, config_version, updated_at)
                select works.work_type, works.work_public_id, works.version_public_id, 'PENDING', false, config.version, now()
                from (
                    select 'AI_TOOL'::varchar as work_type, public_id as work_public_id,
                           active_version_public_id as version_public_id
                    from public.ai_tool_publication
                    where status <> 'DELETED' and active_version_public_id is not null
                    union all
                    select 'AI_SKILL'::varchar, public_id, active_version_public_id
                    from public.ai_skill_publication
                    where status <> 'DELETED' and active_version_public_id is not null
                ) works
                cross join public.creator_work_score_config config
                where config.active = true
                on conflict (work_type, work_public_id) do update
                set active_version_public_id = excluded.active_version_public_id,
                    review_status = 'PENDING', stale = creator_work_score_snapshot.current_review_id is not null,
                    config_version = excluded.config_version, updated_at = now()
                """);
        auditService.record(actorPhone, "RERUN_ALL_WORK_SCORE_REVIEWS", "creator_work_ai_review", null,
                "queued=" + queued, request);
        return queued;
    }

    @Transactional
    public WorkScoreConfig updateWorkScoreConfig(
            int safetyWeight, int costWeight, int reliabilityWeight, int usefulnessWeight,
            int usabilityWeight, int originalityWeight, int aiPriorCount, int observedCostMinSamples,
            String model, String rubricVersion, String actorPhone, HttpServletRequest request
    ) {
        int totalWeight = safetyWeight + costWeight + reliabilityWeight + usefulnessWeight + usabilityWeight + originalityWeight;
        if (safetyWeight < 0 || costWeight < 0 || reliabilityWeight < 0 || usefulnessWeight < 0
                || usabilityWeight < 0 || originalityWeight < 0 || totalWeight <= 0) {
            throw new IllegalArgumentException("评分权重不能为负数，且总和必须大于 0");
        }
        if (aiPriorCount < 1 || aiPriorCount > 100 || observedCostMinSamples < 1 || observedCostMinSamples > 1000) {
            throw new IllegalArgumentException("AI 先验数量或真实成本样本阈值不正确");
        }
        String normalizedModel = hasText(model) ? limit(model.trim(), 80) : "gpt-5.6-luna";
        String normalizedRubric = hasText(rubricVersion) ? limit(rubricVersion.trim(), 40) : "work-score-v2-balanced";
        Integer version = jdbcTemplate.queryForObject("select coalesce(max(version), 0) + 1 from public.creator_work_score_config", Integer.class);
        jdbcTemplate.update("update public.creator_work_score_config set active = false, updated_at = now() where active = true");
        jdbcTemplate.update("""
                insert into public.creator_work_score_config(
                    version, safety_weight, cost_weight, reliability_weight, usefulness_weight, usability_weight,
                    originality_weight, ai_prior_count, observed_cost_min_samples, model, rubric_version,
                    active, updated_by, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, true, ?, now(), now())
                """, version, safetyWeight, costWeight, reliabilityWeight, usefulnessWeight, usabilityWeight,
                originalityWeight, aiPriorCount, observedCostMinSamples, normalizedModel, normalizedRubric, actorPhone);
        auditService.record(actorPhone, "UPDATE_WORK_SCORE_CONFIG", "creator_work_score_config", null,
                "version=" + version + ",weights=" + totalWeight, request);
        return workScoreConfig();
    }

    private WorkScoreReviewRow mapWorkScoreReviewRow(ResultSet rs) throws SQLException {
        return new WorkScoreReviewRow(rs.getLong("id"), rs.getString("work_type"), rs.getString("work_public_id"),
                rs.getString("version_public_id"), rs.getLong("owner_user_id"), rs.getString("work_title"),
                rs.getString("owner_nickname"), rs.getString("owner_phone"), rs.getString("status"), rs.getString("model"),
                rs.getInt("config_version"), nullableInteger(rs, "safety_score"), nullableInteger(rs, "cost_score"),
                nullableInteger(rs, "reliability_score"), nullableInteger(rs, "usefulness_score"),
                nullableInteger(rs, "usability_score"), nullableInteger(rs, "originality_score"),
                nullableDouble(rs, "ai_overall_score"), rs.getString("risk_level"), rs.getString("predicted_cost_level"),
                rs.getString("public_summary"), rs.getInt("attempt_count"), rs.getString("error_code"),
                rs.getString("error_message"), rs.getString("admin_findings"), rs.getString("creator_suggestions"),
                rs.getTimestamp("created_at").toLocalDateTime(),
                rs.getTimestamp("completed_at") == null ? null : rs.getTimestamp("completed_at").toLocalDateTime());
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0L : value;
    }

    private static Number number(Object value) {
        return value instanceof Number number ? number : 0;
    }

    private static Integer nullableInteger(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        return value instanceof Number number ? number.intValue() : null;
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        return value instanceof Number number ? number.doubleValue() : null;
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
                rs.getString("content_type"),
                rs.getString("status"),
                rs.getString("category"),
                rs.getString("excerpt"),
                rs.getString("ai_tool_id"),
                rs.getString("ai_tool_title"),
                rs.getString("ai_tool_category"),
                rs.getString("ai_tool_cover_url"),
                rs.getString("ai_tool_active_version_id"),
                rs.getLong("author_id"),
                rs.getString("author_phone"),
                rs.getString("author_nickname"),
                rs.getBoolean("featured"),
                rs.getInt("featured_sort_order"),
                rs.getObject("featured_at", LocalDateTime.class),
                rs.getLong("like_count"),
                rs.getLong("comment_count"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private HomepageWorkSlotRow mapHomepageWorkSlotRow(ResultSet rs) throws SQLException {
        return new HomepageWorkSlotRow(
                rs.getString("slot_type"),
                rs.getInt("position"),
                rs.getLong("post_id"),
                rs.getString("post_public_id"),
                rs.getString("tool_public_id"),
                rs.getString("title"),
                rs.getString("cover_url"),
                rs.getString("category"),
                rs.getString("author_nickname"),
                rs.getString("author_phone"),
                rs.getBoolean("eligible"),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private PostDetail mapPostDetail(ResultSet rs, int rowNum) throws SQLException {
        return new PostDetail(
                rs.getLong("id"),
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
                aiToolRenderUrl(rs.getString("ai_tool_id")),
                readJsonStringList(rs.getString("images")),
                rs.getBoolean("featured"),
                rs.getInt("featured_sort_order"),
                rs.getObject("featured_at", LocalDateTime.class),
                rs.getBoolean("review_required"),
                readJsonStringList(rs.getString("risk_flags")),
                List.of(),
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

    private UserRow mapUserRow(ResultSet rs) throws SQLException {
        return new UserRow(
                rs.getLong("id"),
                rs.getString("phone"),
                rs.getString("nickname"),
                rs.getString("avatar_url"),
                rs.getInt("lychee_count"),
                rs.getInt("permanent_lychee_count"),
                rs.getInt("monthly_lychee_count"),
                rs.getObject("monthly_lychee_expires_at", LocalDateTime.class),
                rs.getInt("daily_lychee_count"),
                rs.getObject("daily_lychee_date", LocalDate.class),
                rs.getBoolean("ai_treasure_engineer"),
                rs.getObject("creator_enabled_at", LocalDateTime.class),
                rs.getString("alipay_account"),
                rs.getString("alipay_real_name"),
                rs.getObject("alipay_updated_at", LocalDateTime.class),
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
        return new UserDetail(
                row,
                rs.getLong("ai_lychee_spent"),
                rs.getLong("creator_gross_lychee"),
                rs.getLong("creator_total_cents"),
                rs.getLong("creator_payable_cents"),
                rs.getLong("creator_paid_cents")
        );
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

    private BehaviorEventRow mapBehaviorEventRow(ResultSet rs) throws SQLException {
        return new BehaviorEventRow(
                rs.getLong("id"),
                rs.getObject("user_id", Long.class),
                rs.getString("user_phone"),
                rs.getString("user_nickname"),
                rs.getString("anonymous_id"),
                rs.getString("session_id"),
                rs.getString("event_name"),
                rs.getString("event_category"),
                rs.getString("page_key"),
                rs.getString("source"),
                rs.getString("object_type"),
                rs.getString("object_id"),
                rs.getString("object_title_snapshot"),
                rs.getObject("amount_lychee", Integer.class),
                rs.getObject("amount_cents", Integer.class),
                rs.getString("path"),
                rs.getString("referrer"),
                rs.getString("utm_source"),
                rs.getString("utm_campaign"),
                rs.getString("ip_address"),
                rs.getString("user_agent"),
                rs.getString("metadata_json"),
                rs.getObject("occurred_at", LocalDateTime.class)
        );
    }

    private record EventCounts(
            long exposed,
            long clicked,
            long detailViews,
            long runClicks,
            long runSuccess,
            long rechargeClicks,
            long paymentClicks,
            long paymentOrders,
            long paymentSuccess
    ) {
    }

    private record RevenueAggregate(
            long itemCount,
            long revenueCents
    ) {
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

    private CreatorEarningRow mapCreatorEarningRow(ResultSet rs) throws SQLException {
        return new CreatorEarningRow(
                rs.getLong("id"),
                rs.getLong("creator_user_id"),
                rs.getString("creator_phone"),
                rs.getString("creator_nickname"),
                rs.getObject("consumer_user_id", Long.class),
                rs.getString("consumer_phone"),
                rs.getString("consumer_nickname"),
                rs.getString("tool_public_id"),
                rs.getString("tool_title_snapshot"),
                rs.getObject("ai_usage_ledger_id", Long.class),
                rs.getObject("access_purchase_id", Long.class),
                rs.getString("subsidy_reference"),
                rs.getString("subsidy_note"),
                rs.getString("earning_type"),
                rs.getString("work_type"),
                rs.getInt("gross_lychee_amount"),
                rs.getInt("gross_revenue_cents"),
                rs.getInt("platform_cost_cents"),
                rs.getInt("profit_cents"),
                rs.getInt("creator_share_bps"),
                rs.getInt("creator_amount_cents"),
                rs.getLong("creator_amount_centi_cents"),
                rs.getBoolean("self_use"),
                rs.getBoolean("payout_eligible"),
                rs.getString("status"),
                rs.getObject("payout_id", Long.class),
                rs.getObject("earned_at", LocalDateTime.class)
        );
    }

    private CreatorApplicationRow mapCreatorApplicationRow(ResultSet rs) throws SQLException {
        return new CreatorApplicationRow(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("user_phone"),
                rs.getString("user_nickname"),
                rs.getBoolean("ai_treasure_engineer"),
                rs.getString("wechat_id"),
                rs.getString("reason"),
                rs.getString("status"),
                rs.getString("reviewed_by"),
                rs.getString("review_note"),
                rs.getObject("reviewed_at", LocalDateTime.class),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
        );
    }

    private UserReportRow mapUserReportRow(ResultSet rs) throws SQLException {
        return new UserReportRow(
                rs.getLong("id"), rs.getLong("reporter_user_id"), rs.getString("reporter_phone"),
                rs.getString("reporter_nickname"), rs.getString("target_type"), rs.getString("target_id"),
                rs.getString("reason"), rs.getString("detail"), rs.getString("status"),
                rs.getString("reviewed_by"), rs.getString("review_note"),
                rs.getObject("reviewed_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class));
    }

    private CreatorPayoutRow mapCreatorPayoutRow(ResultSet rs) throws SQLException {
        return new CreatorPayoutRow(
                rs.getLong("id"),
                rs.getLong("creator_user_id"),
                rs.getString("creator_phone"),
                rs.getString("creator_nickname"),
                rs.getInt("amount_cents"),
                rs.getString("alipay_account_snapshot"),
                rs.getString("alipay_real_name_snapshot"),
                rs.getString("status"),
                rs.getObject("paid_at", LocalDateTime.class),
                rs.getString("operator"),
                rs.getString("external_trade_no"),
                rs.getString("note"),
                rs.getObject("created_at", LocalDateTime.class)
        );
    }

    private CreatorPayoutRequestRow mapCreatorPayoutRequestRow(ResultSet rs) throws SQLException {
        return new CreatorPayoutRequestRow(
                rs.getLong("id"),
                rs.getLong("creator_user_id"),
                rs.getString("creator_phone"),
                rs.getString("creator_nickname"),
                rs.getInt("amount_cents"),
                rs.getString("alipay_account_snapshot"),
                rs.getString("alipay_real_name_snapshot"),
                rs.getString("status"),
                rs.getObject("payout_id", Long.class),
                rs.getString("request_note"),
                rs.getString("reviewed_by"),
                rs.getString("review_note"),
                rs.getObject("reviewed_at", LocalDateTime.class),
                rs.getObject("paid_at", LocalDateTime.class),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)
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
                rs.getObject("participant_limit", Integer.class),
                rs.getObject("cutoff",LocalDateTime.class),rs.getObject("reveal",LocalDateTime.class),rs.getObject("closes",LocalDateTime.class),
                rs.getBoolean("is_publicly_revealed"),rs.getInt("max_votes_per_user"),rs.getBoolean("allow_self_vote"),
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
                rs.getString("real_name"),rs.getString("contact_type"),rs.getString("contact_value"),
                rs.getObject("is_student",Boolean.class),rs.getString("college_or_major"),rs.getString("expectation"),
                rs.getString("ai_level"),rs.getObject("joined_group_chat",Boolean.class),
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
                rs.getObject("post_id",Long.class),rs.getString("workspace_public_id"),rs.getString("external_url"),rs.getBoolean("managed"),
                rs.getString("content_type"),
                rs.getString("post_status"),
                rs.getString("ai_tool_id"),
                rs.getString("ai_tool_title"),
                rs.getString("ai_tool_category"),
                aiToolRenderUrl(rs.getString("ai_tool_id")),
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
                aiToolRenderUrl(rs.getString("ai_tool_id")),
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

    private String aiToolRenderUrl(String aiToolId) {
        if (aiToolId == null || aiToolId.isBlank()) {
            return null;
        }
        return aiToolRenderUrlTemplate.replace("{toolId}", aiToolId.trim());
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

    public void requireActivityRegistration(long activityId, long id) {
        if (!Boolean.TRUE.equals(jdbcTemplate.queryForObject("SELECT EXISTS(SELECT 1 FROM activity_registration WHERE id=? AND activity_id=?)",Boolean.class,id,activityId)))
            throw new IllegalArgumentException("报名不属于本场活动");
    }

    public void requireActivityAward(long activityId, long id) {
        if (!Boolean.TRUE.equals(jdbcTemplate.queryForObject("SELECT EXISTS(SELECT 1 FROM activity_award WHERE id=? AND activity_id=?)",Boolean.class,id,activityId)))
            throw new IllegalArgumentException("奖项不属于本场活动");
    }

    public void requireActivitySubmission(long activityId, long submissionId) {
        Integer count = jdbcTemplate.queryForObject("""
                select count(*)
                from public.activity_submission
                where id = ? and activity_id = ?
                """, Integer.class, submissionId, activityId);
        if (count == null || count == 0) {
            throw new IllegalArgumentException("活动投稿不存在");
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

    private List<String> readJsonStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> values = objectMapper.readValue(json, new TypeReference<>() {
            });
            return values == null
                    ? List.of()
                    : values.stream().filter(AdminDataService::hasText).toList();
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String normalizeStatus(String status, List<String> allowed, String message) {
        String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw new IllegalArgumentException(message);
        }
        return normalized;
    }

    private String normalizeInviteCode(String code) {
        String normalized = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9_-]{4,32}")) {
            throw new IllegalArgumentException("邀请码只能包含字母、数字、短横线或下划线，长度 4-32 位");
        }
        if (normalized.startsWith("U_")) {
            throw new IllegalArgumentException("U_ 前缀由平台个人邀请码保留，博主邀请码不能使用该前缀");
        }
        return normalized;
    }

    private String normalizeInviteNote(String note) {
        String normalized = nullIfBlank(note);
        if (normalized != null && normalized.length() > 500) {
            throw new IllegalArgumentException("备注不能超过 500 个字符");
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

    private static String firstNonBlank(String first, String fallback) {
        return hasText(first) ? first.trim() : fallback;
    }

    private static String firstNonBlank(String first, String second, String fallback) {
        if (hasText(first)) {
            return first.trim();
        }
        return firstNonBlank(second, fallback);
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

    private void ensureCreatorProgramConfig() {
        jdbcTemplate.update("""
                insert into public.creator_program_config(
                    id, creator_share_bps, access_fee_creator_share_bps,
                    revenue_unit_lychee, revenue_cents_per_unit, cost_unit_lychee, cost_cents_per_unit, updated_at)
                values (1, 2000, 5000, 100, 42, 534, 100, CURRENT_TIMESTAMP)
                on conflict (id) do nothing
                """);
    }

    private CreatorApplicationSeed lockCreatorApplication(long id) {
        return jdbcTemplate.query("""
                select id, user_id, wechat_id, status
                from public.creator_application
                where id = ?
                for update
                """, rs -> {
            if (!rs.next()) {
                throw new IllegalArgumentException("创作者申请不存在");
            }
            return new CreatorApplicationSeed(
                    rs.getLong("id"),
                    rs.getLong("user_id"),
                    rs.getString("wechat_id"),
                    rs.getString("status")
            );
        }, id);
    }

    private CreatorPayoutRequestSeed lockCreatorPayoutRequest(long id) {
        return jdbcTemplate.query("""
                select id, creator_user_id, amount_cents, alipay_account_snapshot, alipay_real_name_snapshot, status
                from public.creator_payout_request
                where id = ?
                for update
                """, rs -> {
            if (!rs.next()) {
                throw new IllegalArgumentException("提现申请不存在");
            }
            return new CreatorPayoutRequestSeed(
                    rs.getLong("id"),
                    rs.getLong("creator_user_id"),
                    rs.getInt("amount_cents"),
                    rs.getString("alipay_account_snapshot"),
                    rs.getString("alipay_real_name_snapshot"),
                    rs.getString("status")
            );
        }, id);
    }

    private String maskAlipay(String account) {
        if (!hasText(account)) {
            return "-";
        }
        String value = account.trim();
        int at = value.indexOf('@');
        if (at > 1) {
            return value.charAt(0) + "***" + value.substring(at);
        }
        if (value.length() <= 4) {
            return "****";
        }
        return value.substring(0, 2) + "****" + value.substring(value.length() - 2);
    }

    public PageResult<ToolDataSpaceRow> toolDataSpaces(String scope, String status, String keyword, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        SqlParts parts = new SqlParts("""
                FROM public.tool_data_base b
                LEFT JOIN public.ai_tool_publication p ON p.public_id = b.tool_public_id
                LEFT JOIN public.ai_workspace_project w ON w.public_id = b.workspace_public_id
                WHERE 1=1
                """);
        if (hasText(scope)) {
            parts.add("AND b.scope = ?", scope.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(status)) {
            parts.add("AND b.status = ?", status.trim().toUpperCase(Locale.ROOT));
        }
        if (hasText(keyword)) {
            String like = "%" + keyword.trim() + "%";
            parts.add("AND (b.workspace_public_id ILIKE ? OR b.tool_public_id ILIKE ? OR p.title ILIKE ? OR w.title ILIKE ?)",
                    like, like, like, like);
        }
        long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + parts.fromWhere, Long.class, parts.args.toArray());
        List<Object> args = new ArrayList<>(parts.args);
        args.add(safeSize);
        args.add((long) safePage * safeSize);
        List<ToolDataSpaceRow> rows = jdbcTemplate.query("""
                SELECT b.id, b.scope, b.owner_user_id, b.workspace_public_id, b.tool_public_id, b.status,
                       COALESCE(p.title, w.title, '') AS title,
                       COUNT(DISTINCT t.id) FILTER (WHERE t.status = 'ACTIVE') AS table_count,
                       COUNT(DISTINCT r.id) FILTER (WHERE r.status = 'ACTIVE') AS record_count,
                       b.created_at, b.updated_at
                """ + parts.fromWhere + """
                GROUP BY b.id, p.title, w.title
                ORDER BY b.updated_at DESC, b.id DESC
                LIMIT ? OFFSET ?
                """, (rs, rowNum) -> new ToolDataSpaceRow(
                        rs.getLong("id"),
                        rs.getString("scope"),
                        rs.getLong("owner_user_id"),
                        rs.getString("workspace_public_id"),
                        rs.getString("tool_public_id"),
                        rs.getString("title"),
                        rs.getString("status"),
                        rs.getLong("table_count"),
                        rs.getLong("record_count"),
                        toLocalDateTime(rs.getTimestamp("created_at")),
                        toLocalDateTime(rs.getTimestamp("updated_at"))
                ), args.toArray());
        return PageResult.of(rows, safePage, safeSize, total);
    }

    public ToolDataSpaceDetail toolDataSpace(long baseId) {
        ToolDataSpaceRow space = jdbcTemplate.queryForObject("""
                SELECT b.id, b.scope, b.owner_user_id, b.workspace_public_id, b.tool_public_id, b.status,
                       COALESCE(p.title, w.title, '') AS title,
                       COUNT(DISTINCT t.id) FILTER (WHERE t.status = 'ACTIVE') AS table_count,
                       COUNT(DISTINCT r.id) FILTER (WHERE r.status = 'ACTIVE') AS record_count,
                       b.created_at, b.updated_at
                FROM public.tool_data_base b
                LEFT JOIN public.ai_tool_publication p ON p.public_id = b.tool_public_id
                LEFT JOIN public.ai_workspace_project w ON w.public_id = b.workspace_public_id
                LEFT JOIN public.tool_data_table t ON t.base_id = b.id
                LEFT JOIN public.tool_data_record r ON r.table_id = t.id
                WHERE b.id = ?
                GROUP BY b.id, p.title, w.title
                """, (rs, rowNum) -> new ToolDataSpaceRow(
                        rs.getLong("id"),
                        rs.getString("scope"),
                        rs.getLong("owner_user_id"),
                        rs.getString("workspace_public_id"),
                        rs.getString("tool_public_id"),
                        rs.getString("title"),
                        rs.getString("status"),
                        rs.getLong("table_count"),
                        rs.getLong("record_count"),
                        toLocalDateTime(rs.getTimestamp("created_at")),
                        toLocalDateTime(rs.getTimestamp("updated_at"))
                ), baseId);
        List<ToolDataTableRow> tables = jdbcTemplate.query("""
                SELECT t.id, t.table_key, t.name, t.access, t.status,
                       COUNT(r.id) FILTER (WHERE r.status = 'ACTIVE') AS record_count,
                       t.created_at, t.updated_at
                FROM public.tool_data_table t
                LEFT JOIN public.tool_data_record r ON r.table_id = t.id
                WHERE t.base_id = ?
                GROUP BY t.id
                ORDER BY t.id ASC
                """, (rs, rowNum) -> new ToolDataTableRow(
                        rs.getLong("id"),
                        rs.getString("table_key"),
                        rs.getString("name"),
                        rs.getString("access"),
                        rs.getString("status"),
                        rs.getLong("record_count"),
                        toLocalDateTime(rs.getTimestamp("created_at")),
                        toLocalDateTime(rs.getTimestamp("updated_at"))
                ), baseId);
        return new ToolDataSpaceDetail(space, tables);
    }

    @Transactional
    public ToolDataSpaceRow updateToolDataSpaceStatus(long baseId, boolean enabled, String actorPhone, HttpServletRequest request) {
        String status = enabled ? "ACTIVE" : "DISABLED";
        jdbcTemplate.update("UPDATE public.tool_data_base SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?", status, baseId);
        auditService.record(actorPhone, enabled ? "ENABLE_TOOL_DATA_SPACE" : "DISABLE_TOOL_DATA_SPACE",
                "tool_data_base", baseId, "status=" + status, request);
        return toolDataSpace(baseId).space();
    }

    public PageResult<ToolDataAuditRow> toolDataAudits(Long baseId, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        SqlParts parts = new SqlParts("FROM public.tool_data_audit_event a WHERE 1=1");
        if (baseId != null) {
            parts.add("AND a.base_id = ?", baseId);
        }
        long total = jdbcTemplate.queryForObject("SELECT COUNT(*) " + parts.fromWhere, Long.class, parts.args.toArray());
        List<Object> args = new ArrayList<>(parts.args);
        args.add(safeSize);
        args.add((long) safePage * safeSize);
        List<ToolDataAuditRow> rows = jdbcTemplate.query("""
                SELECT a.id, a.base_id, a.actor_user_id, a.action, a.table_key, a.detail, a.created_at
                """ + parts.fromWhere + """
                ORDER BY a.created_at DESC, a.id DESC
                LIMIT ? OFFSET ?
                """, (rs, rowNum) -> new ToolDataAuditRow(
                        rs.getLong("id"),
                        (Long) rs.getObject("base_id"),
                        (Long) rs.getObject("actor_user_id"),
                        rs.getString("action"),
                        rs.getString("table_key"),
                        rs.getString("detail"),
                        toLocalDateTime(rs.getTimestamp("created_at"))
                ), args.toArray());
        return PageResult.of(rows, safePage, safeSize, total);
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    private static final class SqlParts {
        private String fromWhere;
        private final List<Object> args = new ArrayList<>();

        private SqlParts(String fromWhere) {
            this.fromWhere = withTrailingLineBreak(fromWhere);
        }

        private SqlParts(String fromWhere, Object... values) {
            this.fromWhere = withTrailingLineBreak(fromWhere);
            args.addAll(List.of(values));
        }

        private void add(String sql, Object... values) {
            fromWhere = withTrailingLineBreak(fromWhere) + withTrailingLineBreak(sql);
            args.addAll(List.of(values));
        }

        private static String withTrailingLineBreak(String sql) {
            if (sql == null || sql.isEmpty()) {
                return "\n";
            }
            if (sql.endsWith("\n") || sql.endsWith("\r")) {
                return sql;
            }
            return sql + "\n";
        }
    }

    @FunctionalInterface
    private interface RowMapperWithException<T> {
        T map(ResultSet rs) throws SQLException;
    }

    public record WorkScoreConfig(
            long id, int version, int safetyWeight, int costWeight, int reliabilityWeight, int usefulnessWeight,
            int usabilityWeight, int originalityWeight, int aiPriorCount, int observedCostMinSamples,
            String model, String rubricVersion, String updatedBy, LocalDateTime updatedAt
    ) {
        public int totalWeight() {
            return safetyWeight + costWeight + reliabilityWeight + usefulnessWeight + usabilityWeight + originalityWeight;
        }
    }

    public record WorkScoreSummary(long total, long pending, long failed, long completed, double averageScore, long ratingCount) {
        public String averageScoreText() { return "%.1f".formatted(averageScore); }
    }

    public record WorkScoreRatingTag(
            long id,
            String tagKey,
            String label,
            String sentiment,
            boolean enabled,
            int sortOrder,
            long usageCount,
            String updatedBy,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        public String sentimentLabel() {
            return switch (sentiment) {
                case "POSITIVE" -> "正面";
                case "NEGATIVE" -> "负面";
                default -> "中性";
            };
        }
    }

    public record WorkScoreReviewRow(
            long id, String workType, String workPublicId, String versionPublicId, long ownerUserId,
            String workTitle, String ownerNickname, String ownerPhone, String status, String model, int configVersion,
            Integer safetyScore, Integer costScore, Integer reliabilityScore, Integer usefulnessScore,
            Integer usabilityScore, Integer originalityScore, Double aiOverallScore, String riskLevel,
            String predictedCostLevel, String publicSummary, int attemptCount, String errorCode, String errorMessage,
            String adminFindings, String creatorSuggestions, LocalDateTime createdAt, LocalDateTime completedAt
    ) {
        public String overallText() { return aiOverallScore == null ? "-" : "%.1f".formatted(aiOverallScore); }
        public String ownerDisplay() { return ownerNickname == null || ownerNickname.isBlank() ? ownerPhone : ownerNickname; }
        public String dimensionsText() {
            return "安 " + scoreText(safetyScore) + " / 成 " + scoreText(costScore)
                    + " / 稳 " + scoreText(reliabilityScore) + " / 用 " + scoreText(usefulnessScore)
                    + " / 易 " + scoreText(usabilityScore) + " / 创 " + scoreText(originalityScore);
        }
        private static String scoreText(Integer value) { return value == null ? "-" : value.toString(); }
    }

    public record Dashboard(
            long pendingPosts,
            long activeFeedback,
            long totalUsers,
            long todayUsers,
            long todayPosts,
            long todayComments,
            long todayAiUsages
    ) {
    }

    public record ToolDataSpaceRow(
            long id,
            String scope,
            long ownerUserId,
            String workspacePublicId,
            String toolPublicId,
            String title,
            String status,
            long tableCount,
            long recordCount,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record ToolDataTableRow(
            long id,
            String tableKey,
            String name,
            String access,
            String status,
            long recordCount,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record ToolDataSpaceDetail(
            ToolDataSpaceRow space,
            List<ToolDataTableRow> tables
    ) {
    }

    public record ToolDataAuditRow(
            long id,
            Long baseId,
            Long actorUserId,
            String action,
            String tableKey,
            String detail,
            LocalDateTime createdAt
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
            Integer participantLimit,
            LocalDateTime cutoff,LocalDateTime reveal,LocalDateTime closes,boolean revealed,int votesPerUser,boolean selfVote,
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
            String realName, String contactType, String contactValue, Boolean student,
            String collegeOrMajor, String expectation, String aiLevel, Boolean joinedGroupChat,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record ActivitySubmissionRow(
            long id,
            long userId,
            String userPhone,
            String userNickname,
            Long postId, String workspaceId, String externalUrl, boolean managed,
            String contentType,
            String postStatus,
            String aiToolId,
            String aiToolTitle,
            String aiToolCategory,
            String renderUrl,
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
            String renderUrl,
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
    }

    public record ActivityAwardsData(
            ActivityDashboard dashboard,
            List<ActivityAwardRow> awards,
            List<ActivitySubmissionRow> candidates
    ) {
    }

    public record PostRow(
            long id,
            String contentType,
            String status,
            String category,
            String excerpt,
            String aiToolId,
            String aiToolTitle,
            String aiToolCategory,
            String aiToolCoverUrl,
            String aiToolActiveVersionId,
            long authorId,
            String authorPhone,
            String authorNickname,
            boolean featured,
            int featuredSortOrder,
            LocalDateTime featuredAt,
            long likeCount,
            long commentCount,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record HomepageWorks(
            String campusId,
            HomepageWorkSlotRow todayFeatured,
            List<HomepageWorkSlotRow> recommendations
    ) {
    }

    public record HomepageWorkSlotRow(
            String slotType,
            int position,
            long postId,
            String postPublicId,
            String toolPublicId,
            String title,
            String coverUrl,
            String category,
            String authorNickname,
            String authorPhone,
            boolean eligible,
            LocalDateTime updatedAt
    ) {
    }

    public record HomepageCandidateRow(
            long postId,
            String postPublicId,
            String toolPublicId,
            String title,
            String coverUrl,
            String category,
            String authorNickname,
            String authorPhone,
            LocalDateTime createdAt
    ) {
    }

    public record PostDetail(
            long id,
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
            String aiToolRenderUrl,
            List<String> images,
            boolean featured,
            int featuredSortOrder,
            LocalDateTime featuredAt,
            boolean reviewRequired,
            List<String> riskFlags,
            List<ModerationRecordRow> moderationRecords,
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
                    id, contentType, body, plainBody, status, category,
                    rejectReason, aiToolId, aiToolTitle, aiToolDescription, aiToolCategory, aiToolCoverUrl, aiToolActiveVersionId,
                    aiToolRenderUrl,
                    images, featured, featuredSortOrder, featuredAt, reviewRequired, riskFlags,
                    records, authorId, authorPhone, authorNickname, avatarUrl,
                    likeCount, commentCount, createdAt, updatedAt
            );
        }
    }

    public record UserRow(
            long id,
            String phone,
            String nickname,
            String avatarUrl,
            int lycheeCount,
            int permanentLycheeCount,
            int monthlyLycheeCount,
            LocalDateTime monthlyLycheeExpiresAt,
            int dailyLycheeCount,
            LocalDate dailyLycheeDate,
            boolean aiTreasureEngineer,
            LocalDateTime creatorEnabledAt,
            String alipayAccount,
            String alipayRealName,
            LocalDateTime alipayUpdatedAt,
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
        public String alipayAccountMasked() {
            if (alipayAccount == null || alipayAccount.isBlank()) {
                return "-";
            }
            int at = alipayAccount.indexOf('@');
            if (at > 1) {
                return alipayAccount.charAt(0) + "***" + alipayAccount.substring(at);
            }
            if (alipayAccount.length() <= 4) {
                return "****";
            }
            return alipayAccount.substring(0, 2) + "****" + alipayAccount.substring(alipayAccount.length() - 2);
        }
    }

    public record UserDetail(
            UserRow user,
            long aiLycheeSpent,
            long creatorGrossLychee,
            long creatorTotalCents,
            long creatorPayableCents,
            long creatorPaidCents
    ) {
        public long id() { return user.id(); }
        public String phone() { return user.phone(); }
        public String nickname() { return user.nickname(); }
        public String avatarUrl() { return user.avatarUrl(); }
        public int lycheeCount() { return user.lycheeCount(); }
        public int permanentLycheeCount() { return user.permanentLycheeCount(); }
        public int monthlyLycheeCount() { return user.monthlyLycheeCount(); }
        public LocalDateTime monthlyLycheeExpiresAt() { return user.monthlyLycheeExpiresAt(); }
        public int dailyLycheeCount() { return user.dailyLycheeCount(); }
        public LocalDate dailyLycheeDate() { return user.dailyLycheeDate(); }
        public boolean aiTreasureEngineer() { return user.aiTreasureEngineer(); }
        public LocalDateTime creatorEnabledAt() { return user.creatorEnabledAt(); }
        public String alipayAccount() { return user.alipayAccount(); }
        public String alipayAccountMasked() { return user.alipayAccountMasked(); }
        public String alipayRealName() { return user.alipayRealName(); }
        public LocalDateTime alipayUpdatedAt() { return user.alipayUpdatedAt(); }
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
        public String creatorTotalYuan() { return formatCents(creatorTotalCents); }
        public String creatorPayableYuan() { return formatCents(creatorPayableCents); }
        public String creatorPaidYuan() { return formatCents(creatorPaidCents); }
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

    public record BehaviorAnalytics(
            BehaviorSummary summary,
            BusinessValueSummary businessValue,
            List<CommercialInsightMetric> insights,
            List<ConversionMetric> funnel,
            RetentionSummary retention,
            List<BehaviorTrendRow> trend,
            List<EventBreakdownRow> eventBreakdown,
            List<SourceBreakdownRow> sourceBreakdown,
            List<TopBehaviorObjectRow> topObjects,
            List<CreatorWorkRevenueRow> creatorWorkRevenue,
            List<ToolDiagnosticRow> toolDiagnostics,
            String chartDataJson,
            PageResult<BehaviorEventRow> events
    ) {
        public String visitorTrendPoints() { return trendPoints(trend, "visitors"); }
        public String aiRunTrendPoints() { return trendPoints(trend, "aiRuns"); }
        public String revenueTrendPoints() { return trendPoints(trend, "revenue"); }
        public long maxTrendVisitors() { return trendMax(trend, "visitors"); }
        public long maxTrendAiRuns() { return trendMax(trend, "aiRuns"); }
        public long maxTrendRevenueCents() { return trendMax(trend, "revenue"); }
        public String maxTrendRevenueYuan() { return formatCents(maxTrendRevenueCents()); }
        public long maxEventCount() { return AdminDataService.maxEventCount(eventBreakdown); }
        public long maxSourceVisitors() { return AdminDataService.maxSourceVisitors(sourceBreakdown); }
        public long maxToolExposure() { return AdminDataService.maxToolExposure(topObjects); }
        public long maxToolRuns() { return AdminDataService.maxToolRuns(topObjects); }
        public long maxToolLychee() { return AdminDataService.maxToolLychee(topObjects); }
        public long maxCreatorWorkRevenueCents() { return AdminDataService.maxCreatorWorkRevenueCents(creatorWorkRevenue); }
    }

    public record BehaviorSummary(
            long totalEvents,
            long activeVisitors,
            long activeUsers,
            long aiUsers,
            long aiRuns,
            long lycheeConsumed,
            long paidOrders,
            long paidUsers,
            long revenueCents,
            long postCreated,
            long postShares,
            long postShareOpens
    ) {
        public String revenueYuan() { return formatCents(revenueCents); }
    }

    public record BusinessValueSummary(
            long repeatPayingUsers,
            long toolCount,
            long toolRevenueCents,
            long avgToolRevenueCents,
            long creatorWorkCount,
            long creatorWorkRevenueCents,
            long avgCreatorWorkRevenueCents
    ) {
        public String arpuYuan(BehaviorSummary summary) {
            return formatCents(safeDivideCents(summary == null ? 0L : summary.revenueCents(), summary == null ? 0L : summary.activeUsers()));
        }
        public String arppuYuan(BehaviorSummary summary) {
            return formatCents(safeDivideCents(summary == null ? 0L : summary.revenueCents(), summary == null ? 0L : summary.paidUsers()));
        }
        public String activeUserPaymentRateText(BehaviorSummary summary) {
            return rate(summary == null ? 0L : summary.paidUsers(), summary == null ? 0L : summary.activeUsers());
        }
        public String repeatPurchaseRateText(BehaviorSummary summary) {
            return rate(repeatPayingUsers, summary == null ? 0L : summary.paidUsers());
        }
        public String lycheePerAiUserText(BehaviorSummary summary) {
            return "%.2f".formatted(safeRatio(summary == null ? 0L : summary.lycheeConsumed(), summary == null ? 0L : summary.aiUsers()));
        }
        public String toolRevenueYuan() { return formatCents(toolRevenueCents); }
        public String avgToolRevenueYuan() { return formatCents(avgToolRevenueCents); }
        public String creatorWorkRevenueYuan() { return formatCents(creatorWorkRevenueCents); }
        public String avgCreatorWorkRevenueYuan() { return formatCents(avgCreatorWorkRevenueCents); }
    }

    public record ConversionMetric(
            String name,
            long baseCount,
            long convertedCount
    ) {
        public double rateValue() {
            return percent(convertedCount, baseCount);
        }
        public String rateText() {
            if (baseCount <= 0) {
                return "0.00%";
            }
            return "%.2f%%".formatted(rateValue());
        }
        public String widthStyle() { return AdminDataService.widthStyle(rateValue(), 100); }
    }

    public record CommercialInsightMetric(
            String name,
            String value,
            String description,
            String tag
    ) {
    }

    public record RetentionSummary(
            long firstAiUsers,
            long aiD1Users,
            long aiD7Users,
            long firstPaidUsers,
            long paidD7Users
    ) {
        public String aiD1RateText() { return rate(aiD1Users, firstAiUsers); }
        public String aiD7RateText() { return rate(aiD7Users, firstAiUsers); }
        public String paidD7RateText() { return rate(paidD7Users, firstPaidUsers); }
    }

    public record BehaviorTrendRow(
            LocalDate day,
            long visitors,
            long aiUsers,
            long aiRuns,
            long lycheeConsumed,
            long paidOrders,
            long revenueCents,
            long postShares,
            long postShareOpens
    ) {
        public String revenueYuan() { return formatCents(revenueCents); }
    }

    public record EventBreakdownRow(
            String eventName,
            String eventCategory,
            long events,
            long visitors,
            long lycheeConsumed,
            long revenueCents
    ) {
        public String widthStyle(long max) { return AdminDataService.widthStyle(events, max); }
        public String revenueYuan() { return formatCents(revenueCents); }
    }

    public record SourceBreakdownRow(
            String sourceName,
            long events,
            long visitors,
            long aiRuns,
            long paidOrders,
            long revenueCents
    ) {
        public String widthStyle(long max) { return AdminDataService.widthStyle(visitors, max); }
        public String revenueYuan() { return formatCents(revenueCents); }
    }

    public record TopBehaviorObjectRow(
            String objectId,
            String objectTitle,
            long exposures,
            long clicks,
            long shares,
            long shareOpens,
            long runs,
            long lycheeConsumed
    ) {
        public String clickRateText() { return rate(clicks, exposures); }
        public String shareOpenRateText() { return rate(shareOpens, shares); }
        public String runRateText() { return rate(runs, clicks); }
        public String exposureWidthStyle(long max) { return widthStyle(exposures, max); }
        public String runWidthStyle(long max) { return widthStyle(runs, max); }
        public String lycheeWidthStyle(long max) { return widthStyle(lycheeConsumed, max); }
        public long estimatedRevenueCents() { return lycheeConsumed; }
        public String estimatedRevenueYuan() { return formatCents(estimatedRevenueCents()); }
        public String avgRunRevenueYuan() { return formatCents(safeDivideCents(estimatedRevenueCents(), runs)); }
    }

    public record CreatorWorkRevenueRow(
            String toolPublicId,
            String toolTitle,
            long creatorUserId,
            String creatorPhone,
            String creatorNickname,
            long usageCount,
            long grossLycheeAmount,
            long grossRevenueCents,
            long platformCostCents,
            long profitCents,
            long creatorAmountCents
    ) {
        public String creatorLabel() {
            if (creatorNickname != null && !creatorNickname.isBlank()) {
                return creatorNickname;
            }
            if (creatorPhone != null && !creatorPhone.isBlank()) {
                return creatorPhone;
            }
            return "用户 #" + creatorUserId;
        }
        public String grossRevenueYuan() { return formatCents(grossRevenueCents); }
        public String platformCostYuan() { return formatCents(platformCostCents); }
        public String profitYuan() { return formatCents(profitCents); }
        public String creatorAmountYuan() { return formatCents(creatorAmountCents); }
        public String avgUsageRevenueYuan() { return formatCents(safeDivideCents(grossRevenueCents, usageCount)); }
        public String revenueWidthStyle(long max) { return widthStyle(grossRevenueCents, max); }
    }

    public record ToolDiagnosticRow(
            String objectId,
            String objectTitle,
            long exposures,
            long clicks,
            long detailViews,
            long runClicks,
            long runs,
            long lycheeConsumed
    ) {
        public String clickRateText() { return rate(clicks, exposures); }
        public String runRateText() { return rate(runs, clicks); }
        public String successRateText() { return rate(runs, runClicks); }
        public String diagnosis() {
            if (exposures >= 20 && percent(clicks, exposures) < 8.0) {
                return "高曝光低点击";
            }
            if (clicks >= 8 && percent(runs, clicks) < 25.0) {
                return "高点击低运行";
            }
            if (runs >= 5 && lycheeConsumed >= 100) {
                return "高使用高消耗";
            }
            if (runClicks >= 5 && percent(runs, runClicks) < 60.0) {
                return "运行成功偏低";
            }
            return "稳定观察";
        }
    }

    public record BehaviorEventRow(
            long id,
            Long userId,
            String userPhone,
            String userNickname,
            String anonymousId,
            String sessionId,
            String eventName,
            String eventCategory,
            String pageKey,
            String source,
            String objectType,
            String objectId,
            String objectTitleSnapshot,
            Integer amountLychee,
            Integer amountCents,
            String path,
            String referrer,
            String utmSource,
            String utmCampaign,
            String ipAddress,
            String userAgent,
            String metadataJson,
            LocalDateTime occurredAt
    ) {
        public String amountYuan() {
            return amountCents == null ? "-" : formatCents(amountCents);
        }
        public String actorLabel() {
            if (userId != null) {
                return firstNonBlank(userNickname, userPhone);
            }
            return firstNonBlank(anonymousId, sessionId);
        }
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

    public record CreatorProgramConfig(
            long id,
            int creatorShareBps,
            int accessFeeCreatorShareBps,
            int revenueUnitLychee,
            int revenueCentsPerUnit,
            int costUnitLychee,
            int costCentsPerUnit,
            String updatedBy,
            LocalDateTime updatedAt
    ) {
        public String creatorSharePercent() {
            return "%.2f".formatted(creatorShareBps / 100.0);
        }

        public String accessFeeCreatorSharePercent() {
            return "%.2f".formatted(accessFeeCreatorShareBps / 100.0);
        }

        public String creatorSubsidyMultiple() {
            return "%.1f".formatted(creatorShareBps / 2000.0);
        }

        public String revenueYuan() {
            return formatCents(revenueCentsPerUnit);
        }

        public String costYuan() {
            return formatCents(costCentsPerUnit);
        }

        public String trialRevenueYuan() { return formatCentiCents(trialRevenueCentiCents()); }
        public String trialCostYuan() { return formatCentiCents(trialCostCentiCents()); }
        public String trialProfitYuan() { return formatCentiCents(trialProfitCentiCents()); }
        public String trialCreatorYuan() {
            return formatCentiCents(divideHalfUp(trialProfitCentiCents() * creatorShareBps, 10_000));
        }
        public String trialAccessCreatorYuan() {
            return formatCentiCents(divideHalfUp(trialRevenueCentiCents() * accessFeeCreatorShareBps, 10_000));
        }

        private long trialRevenueCentiCents() {
            return divideHalfUp(100L * revenueCentsPerUnit * 100L, Math.max(1, revenueUnitLychee));
        }

        private long trialCostCentiCents() {
            return divideHalfUp(100L * costCentsPerUnit * 100L, Math.max(1, costUnitLychee));
        }

        private long trialProfitCentiCents() {
            return Math.max(0L, trialRevenueCentiCents() - trialCostCentiCents());
        }

        private static long divideHalfUp(long numerator, long denominator) {
            return numerator <= 0 ? 0 : (numerator + denominator / 2) / denominator;
        }

        private static String formatCentiCents(long centiCents) {
            return "%.4f".formatted(centiCents / 10_000.0);
        }
    }

    private record WorkPublicationIds(Long aiToolPublicationId, Long aiSkillPublicationId) {
    }

    public record CreatorRevenueSummary(
            long creatorCount,
            long grossLycheeAmount,
            long grossRevenueCents,
            long platformCostCents,
            long profitCents,
            long creatorAmountCents,
            long payableCents,
            long paidCents
    ) {
        public String grossRevenueYuan() { return formatCents(grossRevenueCents); }
        public String platformCostYuan() { return formatCents(platformCostCents); }
        public String profitYuan() { return formatCents(profitCents); }
        public String creatorAmountYuan() { return formatCents(creatorAmountCents); }
        public String payableYuan() { return formatCents(payableCents); }
        public String paidYuan() { return formatCents(paidCents); }
    }

    public record CreatorEarningRow(
            long id,
            long creatorUserId,
            String creatorPhone,
            String creatorNickname,
            Long consumerUserId,
            String consumerPhone,
            String consumerNickname,
            String toolPublicId,
            String toolTitleSnapshot,
            Long aiUsageLedgerId,
            Long accessPurchaseId,
            String subsidyReference,
            String subsidyNote,
            String earningType,
            String workType,
            int grossLycheeAmount,
            int grossRevenueCents,
            int platformCostCents,
            int profitCents,
            int creatorShareBps,
            int creatorAmountCents,
            long creatorAmountCentiCents,
            boolean selfUse,
            boolean payoutEligible,
            String status,
            Long payoutId,
            LocalDateTime earnedAt
    ) {
        public String grossRevenueYuan() { return formatCents(grossRevenueCents); }
        public String platformCostYuan() { return formatCents(platformCostCents); }
        public String profitYuan() { return formatCents(profitCents); }
        public String creatorAmountYuan() { return formatCents(creatorAmountCents); }
        public String creatorAmountPreciseYuan() { return formatCentiCents(creatorAmountCentiCents); }
        public String creatorSharePercent() { return "%.2f".formatted(creatorShareBps / 100.0); }
    }

    public record CreatorApplicationRow(
            long id,
            long userId,
            String userPhone,
            String userNickname,
            boolean aiTreasureEngineer,
            String wechatId,
            String reason,
            String status,
            String reviewedBy,
            String reviewNote,
            LocalDateTime reviewedAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record UserReportRow(
            long id,
            long reporterUserId,
            String reporterPhone,
            String reporterNickname,
            String targetType,
            String targetId,
            String reason,
            String detail,
            String status,
            String reviewedBy,
            String reviewNote,
            LocalDateTime reviewedAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        public boolean supportsAgeRating() {
            return "POST".equals(targetType) || "AI_TOOL".equals(targetType) || "AI_SKILL".equals(targetType);
        }

        public boolean isToolSnapshot() {
            return "AI_TOOL_SNAPSHOT".equals(targetType);
        }
    }

    public record CreatorPayableRow(
            long creatorUserId,
            String creatorPhone,
            String creatorNickname,
            String alipayAccount,
            String alipayRealName,
            long ledgerCount,
            long consumedLychee,
            long subsidyLychee,
            long payableCents
    ) {
        public String payableYuan() { return formatCents(payableCents); }
        public boolean hasPayoutAccount() {
            return alipayAccount != null && !alipayAccount.isBlank() && alipayRealName != null && !alipayRealName.isBlank();
        }
        public String alipayAccountMasked() {
            if (alipayAccount == null || alipayAccount.isBlank()) {
                return "-";
            }
            int at = alipayAccount.indexOf('@');
            if (at > 1) {
                return alipayAccount.charAt(0) + "***" + alipayAccount.substring(at);
            }
            if (alipayAccount.length() <= 4) {
                return "****";
            }
            return alipayAccount.substring(0, 2) + "****" + alipayAccount.substring(alipayAccount.length() - 2);
        }
    }

    public record CreatorPayoutRow(
            long id,
            long creatorUserId,
            String creatorPhone,
            String creatorNickname,
            int amountCents,
            String alipayAccountSnapshot,
            String alipayRealNameSnapshot,
            String status,
            LocalDateTime paidAt,
            String operator,
            String externalTradeNo,
            String note,
            LocalDateTime createdAt
    ) {
        public String amountYuan() { return formatCents(amountCents); }
    }

    public record CreatorPayoutRequestRow(
            long id,
            long creatorUserId,
            String creatorPhone,
            String creatorNickname,
            int amountCents,
            String alipayAccount,
            String alipayRealName,
            String status,
            Long payoutId,
            String requestNote,
            String reviewedBy,
            String reviewNote,
            LocalDateTime reviewedAt,
            LocalDateTime paidAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        public String amountYuan() { return formatCents(amountCents); }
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

    public record InviteCodeRow(
            long id,
            String code,
            boolean enabled,
            String note,
            long useCount,
            String createdBy,
            String updatedBy,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record ReferralRow(
            long id, String code, String status, String riskReason,
            int inviterRewardLychee, int inviteeRewardLychee,
            LocalDateTime rewardedAt, LocalDateTime createdAt,
            long inviterId, String inviterName, String inviterPhone,
            long inviteeId, String inviteeName, String inviteePhone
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
            int monthlyLycheeCount,
            int dailyLycheeCount,
            LocalDate dailyLycheeDate,
            int lycheeCount
    ) {
    }

    private record CreatorPayoutSeed(
            long creatorUserId,
            String creatorPhone,
            String creatorNickname,
            String alipayAccount,
            String alipayRealName
    ) {
    }

    private record CreatorPayoutLedgerSeed(
            long id,
            long totalCentiCents,
            long paidCentiCents
    ) {
        long unpaidCentiCents() {
            return Math.max(0L, totalCentiCents - paidCentiCents);
        }
    }

    private record CreatorApplicationSeed(
            long id,
            long userId,
            String wechatId,
            String status
    ) {
    }

    private record CreatorPayoutRequestSeed(
            long id,
            long creatorUserId,
            int amountCents,
            String alipayAccount,
            String alipayRealName,
            String status
    ) {
    }

    private static String formatCents(long cents) {
        return "%.2f".formatted(cents / 100.0);
    }

    private static String formatCentiCents(long centiCents) {
        return BigDecimal.valueOf(centiCents, 4)
                .stripTrailingZeros()
                .toPlainString();
    }

    private static String rate(long numerator, long denominator) {
        if (denominator <= 0) {
            return "0.00%";
        }
        return "%.2f%%".formatted(percent(numerator, denominator));
    }

    private static double percent(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return numerator * 100.0 / denominator;
    }

    private static double safeRatio(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return numerator * 1.0 / denominator;
    }

    private static long safeDivideCents(long cents, long denominator) {
        if (denominator <= 0) {
            return 0L;
        }
        return Math.round(cents * 1.0 / denominator);
    }

    private static String widthStyle(long value, long max) {
        if (max <= 0) {
            return "width: 0%";
        }
        return widthStyle(value, max * 1.0);
    }

    private static String widthStyle(double value, double max) {
        if (max <= 0) {
            return "width: 0%";
        }
        double width = Math.max(0.0, Math.min(100.0, value * 100.0 / max));
        return "width: %.2f%%".formatted(width);
    }

    private static long trendMax(List<BehaviorTrendRow> rows, String metric) {
        if (rows == null || rows.isEmpty()) {
            return 0L;
        }
        long max = 0L;
        for (BehaviorTrendRow row : rows) {
            max = Math.max(max, trendValue(row, metric));
        }
        return max;
    }

    private static String trendPoints(List<BehaviorTrendRow> rows, String metric) {
        if (rows == null || rows.isEmpty()) {
            return "0,92 100,92";
        }
        long max = trendMax(rows, metric);
        if (max <= 0) {
            return "0,92 100,92";
        }
        int size = rows.size();
        StringBuilder points = new StringBuilder();
        for (int i = 0; i < size; i++) {
            BehaviorTrendRow row = rows.get(size - 1 - i);
            double x = size == 1 ? 50.0 : i * 100.0 / (size - 1);
            double y = 92.0 - (trendValue(row, metric) * 84.0 / max);
            if (!points.isEmpty()) {
                points.append(' ');
            }
            points.append(String.format(Locale.ROOT, "%.2f,%.2f", x, y));
        }
        return points.toString();
    }

    private static long trendValue(BehaviorTrendRow row, String metric) {
        if (row == null) {
            return 0L;
        }
        return switch (metric) {
            case "visitors" -> row.visitors();
            case "aiRuns" -> row.aiRuns();
            case "revenue" -> row.revenueCents();
            default -> 0L;
        };
    }

    private static long maxEventCount(List<EventBreakdownRow> rows) {
        long max = 0L;
        if (rows != null) {
            for (EventBreakdownRow row : rows) {
                max = Math.max(max, row.events());
            }
        }
        return max;
    }

    private static long maxSourceVisitors(List<SourceBreakdownRow> rows) {
        long max = 0L;
        if (rows != null) {
            for (SourceBreakdownRow row : rows) {
                max = Math.max(max, row.visitors());
            }
        }
        return max;
    }

    private static long maxToolExposure(List<TopBehaviorObjectRow> rows) {
        long max = 0L;
        if (rows != null) {
            for (TopBehaviorObjectRow row : rows) {
                max = Math.max(max, row.exposures());
            }
        }
        return max;
    }

    private static long maxToolRuns(List<TopBehaviorObjectRow> rows) {
        long max = 0L;
        if (rows != null) {
            for (TopBehaviorObjectRow row : rows) {
                max = Math.max(max, row.runs());
            }
        }
        return max;
    }

    private static long maxToolLychee(List<TopBehaviorObjectRow> rows) {
        long max = 0L;
        if (rows != null) {
            for (TopBehaviorObjectRow row : rows) {
                max = Math.max(max, row.lycheeConsumed());
            }
        }
        return max;
    }

    private static long maxCreatorWorkRevenueCents(List<CreatorWorkRevenueRow> rows) {
        long max = 0L;
        if (rows != null) {
            for (CreatorWorkRevenueRow row : rows) {
                max = Math.max(max, row.grossRevenueCents());
            }
        }
        return max;
    }
}
