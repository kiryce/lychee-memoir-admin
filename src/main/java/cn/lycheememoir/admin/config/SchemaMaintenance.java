package cn.lycheememoir.admin.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class SchemaMaintenance implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SchemaMaintenance.class);

    private final JdbcTemplate jdbcTemplate;

    public SchemaMaintenance(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        ensureSupportTables();
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.admin_audit_log_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.admin_audit_log (
                    id bigint NOT NULL DEFAULT nextval('public.admin_audit_log_id_seq'::regclass),
                    actor_user_id bigint,
                    actor_phone varchar(20),
                    action varchar(64) NOT NULL,
                    target_type varchar(64) NOT NULL,
                    target_id bigint,
                    detail text,
                    ip_address varchar(128),
                    user_agent varchar(500),
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_admin_audit_log PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.admin_audit_log ADD COLUMN IF NOT EXISTS actor_user_id bigint");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.admin_audit_log ADD COLUMN IF NOT EXISTS actor_phone varchar(20)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.admin_audit_log ADD COLUMN IF NOT EXISTS action varchar(64) NOT NULL DEFAULT 'UNKNOWN'");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.admin_audit_log ADD COLUMN IF NOT EXISTS target_type varchar(64) NOT NULL DEFAULT 'unknown'");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.admin_audit_log ADD COLUMN IF NOT EXISTS target_id bigint");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.admin_audit_log ADD COLUMN IF NOT EXISTS detail text");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.admin_audit_log ADD COLUMN IF NOT EXISTS ip_address varchar(128)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.admin_audit_log ADD COLUMN IF NOT EXISTS user_agent varchar(500)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.admin_audit_log ADD COLUMN IF NOT EXISTS created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_admin_audit_log_created ON public.admin_audit_log(created_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_admin_audit_log_actor_created ON public.admin_audit_log(actor_phone, created_at DESC)");
        ensurePostModerationColumns();
        ensureCreatorRevenueSchema();
        ensureUserBehaviorEventSchema();
        ensureToolDataSchema();
        ensureCreatorWorkScoreSchema();
        ensureInviteCodeSchema();
        ensureAppStoreComplianceSchema();
        log.info("Admin schema maintenance completed.");
    }

    private void ensureAppStoreComplianceSchema() {
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.app_user ADD COLUMN IF NOT EXISTS age_band varchar(20)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.app_user ADD COLUMN IF NOT EXISTS age_policy_version varchar(32)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.app_user ADD COLUMN IF NOT EXISTS age_confirmed_at timestamp");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.alumni_post ADD COLUMN IF NOT EXISTS age_rating varchar(20) NOT NULL DEFAULT 'AGE_16_PLUS'");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.ai_tool_publication ADD COLUMN IF NOT EXISTS age_rating varchar(20) NOT NULL DEFAULT 'AGE_16_PLUS'");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.ai_skill_publication ADD COLUMN IF NOT EXISTS age_rating varchar(20) NOT NULL DEFAULT 'AGE_16_PLUS'");
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.user_report_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.user_report (
                    id bigint PRIMARY KEY DEFAULT nextval('public.user_report_id_seq'), reporter_user_id bigint NOT NULL,
                    target_type varchar(24) NOT NULL, target_id varchar(64) NOT NULL, reason varchar(64) NOT NULL,
                    detail varchar(1000), status varchar(20) NOT NULL DEFAULT 'PENDING', reviewed_by varchar(120),
                    review_note varchar(1000), reviewed_at timestamp, created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """);
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_user_report_status_created ON public.user_report(status, created_at DESC)");
    }

    private void ensureInviteCodeSchema() {
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.invite_code_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.invite_code_redemption_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.invite_code (
                    id bigint PRIMARY KEY DEFAULT nextval('public.invite_code_id_seq'),
                    code varchar(32) NOT NULL,
                    enabled boolean NOT NULL DEFAULT true,
                    note varchar(500),
                    use_count bigint NOT NULL DEFAULT 0,
                    created_by varchar(120),
                    updated_by varchar(120),
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_invite_code_code ON public.invite_code(code)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_invite_code_enabled_updated ON public.invite_code(enabled, updated_at DESC)");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.invite_code_redemption (
                    id bigint PRIMARY KEY DEFAULT nextval('public.invite_code_redemption_id_seq'),
                    invite_code_id bigint NOT NULL REFERENCES public.invite_code(id),
                    user_id bigint NOT NULL REFERENCES public.app_user(id),
                    code_snapshot varchar(32) NOT NULL,
                    reward_lychee integer NOT NULL,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_invite_code_redemption_user ON public.invite_code_redemption(user_id)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_invite_code_redemption_code_created ON public.invite_code_redemption(invite_code_id, created_at DESC)");
    }

    private void ensureCreatorWorkScoreSchema() {
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.creator_work_ai_review_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.creator_work_user_rating_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.creator_work_experience_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.creator_work_score_config_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.creator_work_rating_tag_config_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_work_score_config (
                    id bigint PRIMARY KEY DEFAULT nextval('public.creator_work_score_config_id_seq'), version integer NOT NULL,
                    safety_weight integer NOT NULL DEFAULT 25, cost_weight integer NOT NULL DEFAULT 15,
                    reliability_weight integer NOT NULL DEFAULT 20, usefulness_weight integer NOT NULL DEFAULT 15,
                    usability_weight integer NOT NULL DEFAULT 10, originality_weight integer NOT NULL DEFAULT 15,
                    ai_prior_count integer NOT NULL DEFAULT 5, observed_cost_min_samples integer NOT NULL DEFAULT 5,
                    model varchar(80) NOT NULL DEFAULT 'gpt-5.6-luna', rubric_version varchar(40) NOT NULL DEFAULT 'work-score-v2-balanced',
                    active boolean NOT NULL DEFAULT true, updated_by varchar(120),
                    created_at timestamp NOT NULL DEFAULT now(), updated_at timestamp NOT NULL DEFAULT now()
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_work_score_config_version ON public.creator_work_score_config(version)");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_work_score_config_active ON public.creator_work_score_config(active) WHERE active");
        jdbcTemplate.execute("INSERT INTO public.creator_work_score_config(version) SELECT 1 WHERE NOT EXISTS (SELECT 1 FROM public.creator_work_score_config)");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_work_rating_tag_config (
                    id bigint PRIMARY KEY DEFAULT nextval('public.creator_work_rating_tag_config_id_seq'),
                    tag_key varchar(32) NOT NULL,
                    label varchar(20) NOT NULL,
                    sentiment varchar(16) NOT NULL DEFAULT 'NEUTRAL',
                    enabled boolean NOT NULL DEFAULT true,
                    sort_order integer NOT NULL DEFAULT 0,
                    updated_by varchar(120),
                    created_at timestamp NOT NULL DEFAULT now(),
                    updated_at timestamp NOT NULL DEFAULT now(),
                    CONSTRAINT ck_creator_work_rating_tag_sentiment
                        CHECK (sentiment IN ('POSITIVE', 'NEGATIVE', 'NEUTRAL'))
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_work_rating_tag_key ON public.creator_work_rating_tag_config(tag_key)");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_work_rating_tag_label ON public.creator_work_rating_tag_config(lower(label))");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_work_rating_tag_active ON public.creator_work_rating_tag_config(enabled, sort_order, id)");
        jdbcTemplate.execute("""
                INSERT INTO public.creator_work_rating_tag_config(tag_key, label, sentiment, enabled, sort_order)
                VALUES
                    ('useful', '实用', 'POSITIVE', true, 10),
                    ('fun', '有趣', 'POSITIVE', true, 20),
                    ('stable', '稳定', 'POSITIVE', true, 30),
                    ('easy_to_use', '容易使用', 'POSITIVE', true, 40),
                    ('creative', '有创意', 'POSITIVE', true, 50),
                    ('good_value', '性价比高', 'POSITIVE', true, 60),
                    ('surprising', '令人惊喜', 'POSITIVE', true, 70),
                    ('hard_to_understand', '难以理解', 'NEGATIVE', true, 110),
                    ('unstable', '不稳定', 'NEGATIVE', true, 120),
                    ('high_cost', '消耗较高', 'NEGATIVE', true, 130),
                    ('not_helpful', '帮助不大', 'NEGATIVE', true, 140)
                ON CONFLICT (tag_key) DO NOTHING
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_work_ai_review (
                    id bigint PRIMARY KEY DEFAULT nextval('public.creator_work_ai_review_id_seq'), work_type varchar(24) NOT NULL,
                    work_public_id varchar(64) NOT NULL, version_public_id varchar(64) NOT NULL, owner_user_id bigint NOT NULL,
                    status varchar(20) NOT NULL DEFAULT 'PENDING', model varchar(80) NOT NULL, rubric_version varchar(40) NOT NULL,
                    config_version integer NOT NULL, artifact_hash varchar(64) NOT NULL,
                    safety_score integer, cost_score integer, reliability_score integer, usefulness_score integer,
                    usability_score integer, originality_score integer, ai_overall_score numeric(6,2), risk_level varchar(16),
                    predicted_cost_level varchar(16), typical_token_min integer, typical_token_max integer,
                    estimated_ai_calls integer, cost_confidence varchar(16), dimension_summaries jsonb NOT NULL DEFAULT '{}'::jsonb,
                    cost_drivers jsonb NOT NULL DEFAULT '[]'::jsonb, public_summary varchar(2000),
                    public_flags jsonb NOT NULL DEFAULT '[]'::jsonb, creator_suggestions jsonb NOT NULL DEFAULT '[]'::jsonb,
                    admin_findings jsonb NOT NULL DEFAULT '[]'::jsonb, extracted_facts jsonb NOT NULL DEFAULT '{}'::jsonb,
                    attempt_count integer NOT NULL DEFAULT 0, next_attempt_at timestamp NOT NULL DEFAULT now(),
                    error_code varchar(80), error_message varchar(1000), started_at timestamp, completed_at timestamp,
                    created_at timestamp NOT NULL DEFAULT now(), updated_at timestamp NOT NULL DEFAULT now()
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_work_review_version_config ON public.creator_work_ai_review(work_type, work_public_id, version_public_id, config_version)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_work_review_pending ON public.creator_work_ai_review(status, next_attempt_at, id)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_work_review_work ON public.creator_work_ai_review(work_type, work_public_id, created_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_work_review_reuse ON public.creator_work_ai_review(work_type, artifact_hash, config_version, status)");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_work_user_rating (
                    id bigint PRIMARY KEY DEFAULT nextval('public.creator_work_user_rating_id_seq'), work_type varchar(24) NOT NULL,
                    work_public_id varchar(64) NOT NULL, user_id bigint NOT NULL REFERENCES public.app_user(id),
                    rated_version_public_id varchar(64), stars integer NOT NULL CHECK (stars BETWEEN 1 AND 5),
                    tags jsonb NOT NULL DEFAULT '[]'::jsonb, tag_keys jsonb NOT NULL DEFAULT '[]'::jsonb,
                    created_at timestamp NOT NULL DEFAULT now(), updated_at timestamp NOT NULL DEFAULT now()
                )
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_work_user_rating ADD COLUMN IF NOT EXISTS tag_keys jsonb NOT NULL DEFAULT '[]'::jsonb");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_work_rating_user ON public.creator_work_user_rating(work_type, work_public_id, user_id)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_work_rating_tag_keys ON public.creator_work_user_rating USING gin(tag_keys)");
        jdbcTemplate.execute("""
                UPDATE public.creator_work_user_rating rating
                SET tag_keys = (
                    SELECT COALESCE(jsonb_agg(config.tag_key ORDER BY item.ordinality), '[]'::jsonb)
                    FROM jsonb_array_elements_text(COALESCE(rating.tags, '[]'::jsonb))
                         WITH ORDINALITY AS item(label, ordinality)
                    JOIN public.creator_work_rating_tag_config config ON config.label = item.label
                )
                WHERE rating.tag_keys = '[]'::jsonb AND rating.tags <> '[]'::jsonb
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_work_experience (
                    id bigint PRIMARY KEY DEFAULT nextval('public.creator_work_experience_id_seq'), work_type varchar(24) NOT NULL,
                    work_public_id varchar(64) NOT NULL, user_id bigint NOT NULL REFERENCES public.app_user(id), source varchar(32) NOT NULL,
                    first_experienced_at timestamp NOT NULL DEFAULT now(), last_experienced_at timestamp NOT NULL DEFAULT now(),
                    experience_count bigint NOT NULL DEFAULT 1
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_work_experience_user ON public.creator_work_experience(work_type, work_public_id, user_id)");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_work_score_snapshot (
                    work_type varchar(24) NOT NULL, work_public_id varchar(64) NOT NULL, active_version_public_id varchar(64),
                    current_review_id bigint REFERENCES public.creator_work_ai_review(id), review_status varchar(20) NOT NULL DEFAULT 'PENDING',
                    safety_score integer, cost_score integer, reliability_score integer, usefulness_score integer,
                    usability_score integer, originality_score integer, ai_overall_score numeric(6,2), user_average_stars numeric(4,2),
                    rating_count bigint NOT NULL DEFAULT 0, rating_distribution jsonb NOT NULL DEFAULT '{}'::jsonb,
                    combined_score numeric(6,2), provisional boolean NOT NULL DEFAULT false, stale boolean NOT NULL DEFAULT false,
                    risk_level varchar(16), public_summary varchar(2000), predicted_cost_level varchar(16),
                    typical_token_min integer, typical_token_max integer, estimated_ai_calls integer, cost_confidence varchar(16),
                    cost_drivers jsonb NOT NULL DEFAULT '[]'::jsonb, dimension_summaries jsonb NOT NULL DEFAULT '{}'::jsonb,
                    observed_sample_count bigint NOT NULL DEFAULT 0, observed_average_lychee numeric(12,2),
                    observed_p50_lychee bigint, observed_p90_lychee bigint,
                    observed_average_tokens numeric(14,2), observed_p50_tokens bigint, observed_p90_tokens bigint,
                    config_version integer NOT NULL DEFAULT 1,
                    updated_at timestamp NOT NULL DEFAULT now(), PRIMARY KEY (work_type, work_public_id)
                )
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_work_score_snapshot ADD COLUMN IF NOT EXISTS observed_average_tokens numeric(14,2)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_work_score_snapshot ADD COLUMN IF NOT EXISTS observed_p50_tokens bigint");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_work_score_snapshot ADD COLUMN IF NOT EXISTS observed_p90_tokens bigint");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_work_score_rank ON public.creator_work_score_snapshot(combined_score DESC NULLS LAST, rating_count DESC)");
    }

    private void ensureToolDataSchema() {
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.tool_data_base_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.tool_data_table_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.tool_data_field_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.tool_data_record_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.tool_data_audit_event_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.tool_data_base (
                    id bigint NOT NULL DEFAULT nextval('public.tool_data_base_id_seq'::regclass),
                    scope varchar(16) NOT NULL DEFAULT 'WORKSPACE',
                    owner_user_id bigint NOT NULL,
                    workspace_public_id varchar(64),
                    tool_public_id varchar(64),
                    status varchar(16) NOT NULL DEFAULT 'ACTIVE',
                    max_tables integer NOT NULL DEFAULT 10,
                    max_records_per_table integer NOT NULL DEFAULT 10000,
                    max_record_bytes integer NOT NULL DEFAULT 16384,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_tool_data_base PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.tool_data_table (
                    id bigint NOT NULL DEFAULT nextval('public.tool_data_table_id_seq'::regclass),
                    base_id bigint NOT NULL,
                    table_key varchar(32) NOT NULL,
                    name varchar(80) NOT NULL DEFAULT '',
                    access varchar(32) NOT NULL DEFAULT 'PRIVATE',
                    unique_by_json jsonb NOT NULL DEFAULT '[]'::jsonb,
                    status varchar(16) NOT NULL DEFAULT 'ACTIVE',
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_tool_data_table PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.tool_data_field (
                    id bigint NOT NULL DEFAULT nextval('public.tool_data_field_id_seq'::regclass),
                    table_id bigint NOT NULL,
                    field_key varchar(32) NOT NULL,
                    name varchar(80) NOT NULL DEFAULT '',
                    type varchar(16) NOT NULL,
                    required boolean NOT NULL DEFAULT false,
                    indexed boolean NOT NULL DEFAULT false,
                    max_length integer,
                    default_value jsonb NOT NULL DEFAULT 'null'::jsonb,
                    options_json jsonb NOT NULL DEFAULT '[]'::jsonb,
                    status varchar(16) NOT NULL DEFAULT 'ACTIVE',
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_tool_data_field PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.tool_data_record (
                    id bigint NOT NULL DEFAULT nextval('public.tool_data_record_id_seq'::regclass),
                    table_id bigint NOT NULL,
                    record_id varchar(64) NOT NULL,
                    owner_user_id bigint NOT NULL,
                    record_key varchar(500),
                    data jsonb NOT NULL DEFAULT '{}'::jsonb,
                    status varchar(16) NOT NULL DEFAULT 'ACTIVE',
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_tool_data_record PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.tool_data_audit_event (
                    id bigint NOT NULL DEFAULT nextval('public.tool_data_audit_event_id_seq'::regclass),
                    base_id bigint,
                    actor_user_id bigint,
                    action varchar(64) NOT NULL,
                    table_key varchar(32),
                    detail text,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_tool_data_audit_event PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_tool_data_base_workspace ON public.tool_data_base(scope, workspace_public_id) WHERE scope = 'WORKSPACE'");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_tool_data_base_tool ON public.tool_data_base(scope, tool_public_id) WHERE scope = 'TOOL'");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_tool_data_table_active_key ON public.tool_data_table(base_id, table_key) WHERE status = 'ACTIVE'");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_tool_data_field_active_key ON public.tool_data_field(table_id, field_key) WHERE status = 'ACTIVE'");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_tool_data_record_id ON public.tool_data_record(record_id)");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_tool_data_record_key ON public.tool_data_record(table_id, record_key) WHERE status = 'ACTIVE' AND record_key IS NOT NULL");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_tool_data_record_table_owner ON public.tool_data_record(table_id, owner_user_id, updated_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_tool_data_record_data_gin ON public.tool_data_record USING gin(data)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_tool_data_audit_base_created ON public.tool_data_audit_event(base_id, created_at DESC)");
    }

    private void ensureUserBehaviorEventSchema() {
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.user_behavior_event_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.user_behavior_event (
                    id bigint NOT NULL DEFAULT nextval('public.user_behavior_event_id_seq'::regclass),
                    user_id bigint,
                    anonymous_id varchar(96),
                    session_id varchar(96),
                    event_name varchar(64) NOT NULL,
                    event_category varchar(32) NOT NULL,
                    page_key varchar(64),
                    source varchar(64),
                    object_type varchar(32),
                    object_id varchar(96),
                    object_title_snapshot varchar(200),
                    amount_lychee integer,
                    amount_cents integer,
                    path varchar(500),
                    method varchar(16),
                    referrer varchar(1000),
                    utm_source varchar(128),
                    utm_campaign varchar(128),
                    ip_address varchar(128),
                    user_agent varchar(500),
                    metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
                    occurred_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_user_behavior_event PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS user_id bigint");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS anonymous_id varchar(96)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS session_id varchar(96)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS event_name varchar(64) NOT NULL DEFAULT 'UNKNOWN'");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS event_category varchar(32) NOT NULL DEFAULT 'OTHER'");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS page_key varchar(64)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS source varchar(64)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS object_type varchar(32)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS object_id varchar(96)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS object_title_snapshot varchar(200)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS amount_lychee integer");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS amount_cents integer");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS path varchar(500)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS method varchar(16)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS referrer varchar(1000)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS utm_source varchar(128)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS utm_campaign varchar(128)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS ip_address varchar(128)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS user_agent varchar(500)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS metadata jsonb NOT NULL DEFAULT '{}'::jsonb");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS occurred_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_behavior_event ADD COLUMN IF NOT EXISTS created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_user_behavior_event_occurred ON public.user_behavior_event(occurred_at DESC, id DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_user_behavior_event_name_occurred ON public.user_behavior_event(event_name, occurred_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_user_behavior_event_user_occurred ON public.user_behavior_event(user_id, occurred_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_user_behavior_event_object_occurred ON public.user_behavior_event(object_type, object_id, occurred_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_user_behavior_event_session_occurred ON public.user_behavior_event(session_id, occurred_at DESC)");
    }

    private void ensureCreatorRevenueSchema() {
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.ai_tool_publication ADD COLUMN IF NOT EXISTS access_mode varchar(24) NOT NULL DEFAULT 'USAGE_ONLY'");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.ai_tool_publication ADD COLUMN IF NOT EXISTS unlock_price_lychee integer");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.ai_skill_publication ADD COLUMN IF NOT EXISTS access_mode varchar(24) NOT NULL DEFAULT 'USAGE_ONLY'");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.ai_skill_publication ADD COLUMN IF NOT EXISTS unlock_price_lychee integer");
        jdbcTemplate.execute("""
                DO $$
                BEGIN
                    IF to_regclass('public.ai_tool_publication') IS NOT NULL THEN
                        ALTER TABLE public.ai_tool_publication DROP CONSTRAINT IF EXISTS ck_ai_tool_publication_status;
                        ALTER TABLE public.ai_tool_publication ADD CONSTRAINT ck_ai_tool_publication_status
                        CHECK (status = ANY (ARRAY['PUBLISHED','RETIRED','DELETED'])) NOT VALID;
                    END IF;
                    IF to_regclass('public.ai_skill_publication') IS NOT NULL THEN
                        ALTER TABLE public.ai_skill_publication DROP CONSTRAINT IF EXISTS ck_ai_skill_publication_status;
                        ALTER TABLE public.ai_skill_publication ADD CONSTRAINT ck_ai_skill_publication_status
                        CHECK (status = ANY (ARRAY['PUBLISHED','RETIRED','DELETED'])) NOT VALID;
                    END IF;
                END
                $$;
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.app_user ADD COLUMN IF NOT EXISTS ai_treasure_engineer boolean NOT NULL DEFAULT false");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.app_user ADD COLUMN IF NOT EXISTS creator_enabled_at timestamp");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.app_user ADD COLUMN IF NOT EXISTS alipay_account varchar(128)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.app_user ADD COLUMN IF NOT EXISTS alipay_real_name varchar(64)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.app_user ADD COLUMN IF NOT EXISTS alipay_updated_at timestamp");

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_program_config (
                    id bigint NOT NULL DEFAULT 1,
                    creator_share_bps integer NOT NULL DEFAULT 2000,
                    access_fee_creator_share_bps integer NOT NULL DEFAULT 5000,
                    revenue_unit_lychee integer NOT NULL DEFAULT 100,
                    revenue_cents_per_unit integer NOT NULL DEFAULT 42,
                    cost_unit_lychee integer NOT NULL DEFAULT 534,
                    cost_cents_per_unit integer NOT NULL DEFAULT 100,
                    updated_by varchar(64),
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_creator_program_config PRIMARY KEY (id),
                    CONSTRAINT ck_creator_program_config_singleton CHECK (id = 1)
                )
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_program_config ADD COLUMN IF NOT EXISTS access_fee_creator_share_bps integer NOT NULL DEFAULT 5000");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_program_config ADD COLUMN IF NOT EXISTS revenue_unit_lychee integer NOT NULL DEFAULT 100");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_program_config ADD COLUMN IF NOT EXISTS revenue_cents_per_unit integer NOT NULL DEFAULT 42");
        jdbcTemplate.execute("""
                INSERT INTO public.creator_program_config(
                    id, creator_share_bps, access_fee_creator_share_bps,
                    revenue_unit_lychee, revenue_cents_per_unit, cost_unit_lychee, cost_cents_per_unit, updated_at)
                VALUES (1, 2000, 5000, 100, 42, 534, 100, CURRENT_TIMESTAMP)
                ON CONFLICT (id) DO NOTHING
                """);
        jdbcTemplate.execute("""
                UPDATE public.creator_program_config
                SET cost_unit_lychee = 534,
                    cost_cents_per_unit = 100
                WHERE id = 1
                  AND cost_unit_lychee = 100
                  AND cost_cents_per_unit = 42
                """);

        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.creator_earning_ledger_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_earning_ledger (
                    id bigint NOT NULL DEFAULT nextval('public.creator_earning_ledger_id_seq'::regclass),
                    creator_user_id bigint NOT NULL,
                    consumer_user_id bigint,
                    tool_public_id varchar(64) NOT NULL,
                    tool_title_snapshot varchar(160),
                    ai_usage_ledger_id bigint,
                    access_purchase_id bigint,
                    subsidy_reference varchar(96),
                    subsidy_note varchar(500),
                    earning_type varchar(20) NOT NULL DEFAULT 'USAGE',
                    work_type varchar(20) NOT NULL DEFAULT 'AI_TOOL',
                    gross_lychee_amount integer NOT NULL,
                    gross_revenue_cents integer NOT NULL,
                    gross_revenue_centi_cents bigint,
                    platform_cost_cents integer NOT NULL,
                    platform_cost_centi_cents bigint,
                    profit_cents integer NOT NULL,
                    profit_centi_cents bigint,
                    creator_share_bps integer NOT NULL,
                    creator_amount_cents integer NOT NULL,
                    creator_amount_centi_cents bigint,
                    paid_creator_amount_centi_cents bigint NOT NULL DEFAULT 0,
                    payout_eligible boolean NOT NULL DEFAULT true,
                    status varchar(20) NOT NULL DEFAULT 'EARNED',
                    payout_id bigint,
                    earned_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_creator_earning_ledger PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ADD COLUMN IF NOT EXISTS gross_revenue_centi_cents bigint");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ADD COLUMN IF NOT EXISTS platform_cost_centi_cents bigint");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ADD COLUMN IF NOT EXISTS profit_centi_cents bigint");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ADD COLUMN IF NOT EXISTS creator_amount_centi_cents bigint");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ADD COLUMN IF NOT EXISTS paid_creator_amount_centi_cents bigint NOT NULL DEFAULT 0");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ADD COLUMN IF NOT EXISTS payout_eligible boolean NOT NULL DEFAULT true");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ALTER COLUMN consumer_user_id DROP NOT NULL");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ALTER COLUMN ai_usage_ledger_id DROP NOT NULL");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ADD COLUMN IF NOT EXISTS access_purchase_id bigint");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ADD COLUMN IF NOT EXISTS subsidy_reference varchar(96)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ADD COLUMN IF NOT EXISTS subsidy_note varchar(500)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ADD COLUMN IF NOT EXISTS earning_type varchar(20) NOT NULL DEFAULT 'USAGE'");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_earning_ledger ADD COLUMN IF NOT EXISTS work_type varchar(20) NOT NULL DEFAULT 'AI_TOOL'");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_earning_usage ON public.creator_earning_ledger(ai_usage_ledger_id)");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_earning_subsidy_reference ON public.creator_earning_ledger(subsidy_reference) WHERE subsidy_reference IS NOT NULL");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_earning_creator_status ON public.creator_earning_ledger(creator_user_id, status, earned_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_earning_tool ON public.creator_earning_ledger(tool_public_id, earned_at DESC)");

        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.creator_work_access_purchase_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_work_access_purchase (
                    id bigint NOT NULL DEFAULT nextval('public.creator_work_access_purchase_id_seq'::regclass),
                    public_id varchar(64) NOT NULL,
                    consumer_user_id bigint NOT NULL,
                    creator_user_id bigint NOT NULL,
                    work_type varchar(20) NOT NULL,
                    work_public_id varchar(64) NOT NULL,
                    work_title_snapshot varchar(160),
                    request_id varchar(96) NOT NULL,
                    unlock_price_lychee integer NOT NULL,
                    creator_share_bps integer NOT NULL,
                    creator_amount_centi_cents bigint NOT NULL,
                    daily_lychee_spent integer NOT NULL DEFAULT 0,
                    monthly_lychee_spent integer NOT NULL DEFAULT 0,
                    permanent_lychee_spent integer NOT NULL DEFAULT 0,
                    daily_lychee_date date,
                    monthly_lychee_expires_at timestamp,
                    balance_after integer NOT NULL DEFAULT 0,
                    status varchar(20) NOT NULL DEFAULT 'PAID',
                    purchased_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_creator_work_access_purchase PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_work_access_public_id ON public.creator_work_access_purchase(public_id)");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_work_access_entitlement ON public.creator_work_access_purchase(consumer_user_id, work_type, work_public_id) WHERE status = 'PAID'");
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_work_access_request ON public.creator_work_access_purchase(consumer_user_id, request_id)");

        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.creator_payout_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_payout (
                    id bigint NOT NULL DEFAULT nextval('public.creator_payout_id_seq'::regclass),
                    creator_user_id bigint NOT NULL,
                    amount_cents integer NOT NULL,
                    alipay_account_snapshot varchar(128),
                    alipay_real_name_snapshot varchar(64),
                    status varchar(20) NOT NULL DEFAULT 'PAID',
                    paid_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    operator varchar(64),
                    external_trade_no varchar(128),
                    note varchar(500),
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_creator_payout PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_payout_creator_created ON public.creator_payout(creator_user_id, created_at DESC)");
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.creator_payout_request_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_payout_request (
                    id bigint NOT NULL DEFAULT nextval('public.creator_payout_request_id_seq'::regclass),
                    creator_user_id bigint NOT NULL,
                    amount_cents integer NOT NULL DEFAULT 0,
                    alipay_account_snapshot varchar(128) NOT NULL,
                    alipay_real_name_snapshot varchar(64) NOT NULL,
                    status varchar(20) NOT NULL DEFAULT 'PENDING',
                    payout_id bigint,
                    request_note varchar(500),
                    reviewed_by varchar(64),
                    review_note varchar(500),
                    reviewed_at timestamp,
                    paid_at timestamp,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_creator_payout_request PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_payout_request ADD COLUMN IF NOT EXISTS payout_id bigint");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_payout_request ADD COLUMN IF NOT EXISTS request_note varchar(500)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_payout_request ADD COLUMN IF NOT EXISTS reviewed_by varchar(64)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_payout_request ADD COLUMN IF NOT EXISTS review_note varchar(500)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_payout_request ADD COLUMN IF NOT EXISTS reviewed_at timestamp");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_payout_request ADD COLUMN IF NOT EXISTS paid_at timestamp");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_payout_request ADD COLUMN IF NOT EXISTS updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_payout_request_status_created ON public.creator_payout_request(status, created_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_payout_request_creator_created ON public.creator_payout_request(creator_user_id, created_at DESC)");
        jdbcTemplate.execute("""
                CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_payout_request_creator_pending
                ON public.creator_payout_request(creator_user_id)
                WHERE status = 'PENDING'
                """);
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.creator_application_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.creator_application (
                    id bigint NOT NULL DEFAULT nextval('public.creator_application_id_seq'::regclass),
                    user_id bigint NOT NULL,
                    wechat_id varchar(128) NOT NULL,
                    reason varchar(1000) NOT NULL,
                    status varchar(20) NOT NULL DEFAULT 'PENDING',
                    reviewed_by varchar(64),
                    review_note varchar(500),
                    reviewed_at timestamp,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_creator_application PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_application ADD COLUMN IF NOT EXISTS reviewed_by varchar(64)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_application ADD COLUMN IF NOT EXISTS review_note varchar(500)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_application ADD COLUMN IF NOT EXISTS reviewed_at timestamp");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.creator_application ADD COLUMN IF NOT EXISTS updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_application_status_created ON public.creator_application(status, created_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_creator_application_user_created ON public.creator_application(user_id, created_at DESC)");
        jdbcTemplate.execute("""
                CREATE UNIQUE INDEX IF NOT EXISTS uk_creator_application_user_pending
                ON public.creator_application(user_id)
                WHERE status = 'PENDING'
                """);
    }

    private void ensurePostModerationColumns() {
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.alumni_post ADD COLUMN IF NOT EXISTS featured boolean NOT NULL DEFAULT false");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.alumni_post ADD COLUMN IF NOT EXISTS featured_sort_order integer NOT NULL DEFAULT 0");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.alumni_post ADD COLUMN IF NOT EXISTS featured_at timestamp");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.alumni_post ADD COLUMN IF NOT EXISTS review_required boolean NOT NULL DEFAULT false");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.alumni_post ADD COLUMN IF NOT EXISTS risk_flags jsonb NOT NULL DEFAULT '[]'::jsonb");
        jdbcTemplate.execute("UPDATE public.alumni_post SET featured = false WHERE featured IS NULL");
        jdbcTemplate.execute("UPDATE public.alumni_post SET featured_sort_order = 0 WHERE featured_sort_order IS NULL");
        jdbcTemplate.execute("UPDATE public.alumni_post SET review_required = false WHERE review_required IS NULL");
        jdbcTemplate.execute("UPDATE public.alumni_post SET risk_flags = '[]'::jsonb WHERE risk_flags IS NULL");
        jdbcTemplate.execute("DROP INDEX IF EXISTS public.idx_alumni_post_html_template");
        jdbcTemplate.execute("""
                UPDATE public.alumni_post
                SET featured = false,
                    featured_at = NULL,
                    featured_sort_order = 0
                WHERE featured = true
                  AND (content_type <> 'AI_TOOL' OR status <> 'APPROVED')
                """);
        jdbcTemplate.execute("""
                CREATE INDEX IF NOT EXISTS idx_alumni_post_featured_ai_tool
                ON public.alumni_post(featured_sort_order ASC, featured_at DESC, id DESC)
                WHERE featured = true
                  AND content_type = 'AI_TOOL'
                  AND status = 'APPROVED'
                """);
    }

    private void ensureSupportTables() {
        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.post_comment_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.post_comment (
                    id bigint NOT NULL DEFAULT nextval('public.post_comment_id_seq'::regclass),
                    post_id bigint NOT NULL,
                    user_id bigint NOT NULL,
                    parent_id bigint,
                    reply_to_user_id bigint,
                    content text NOT NULL,
                    status varchar(20) NOT NULL DEFAULT 'APPROVED',
                    reject_reason text,
                    moderated_at timestamp,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_post_comment PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.post_comment ADD COLUMN IF NOT EXISTS status varchar(20) NOT NULL DEFAULT 'APPROVED'");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.post_comment ADD COLUMN IF NOT EXISTS reject_reason text");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.post_comment ADD COLUMN IF NOT EXISTS moderated_at timestamp");
        jdbcTemplate.execute("UPDATE public.post_comment SET status = 'APPROVED' WHERE status IS NULL");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_post_comment_post_created ON public.post_comment(post_id, created_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_post_comment_user_created ON public.post_comment(user_id, created_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_post_comment_status_created ON public.post_comment(status, created_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_post_comment_post_status_created ON public.post_comment(post_id, status, created_at DESC)");

        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.post_like_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.post_like (
                    id bigint NOT NULL DEFAULT nextval('public.post_like_id_seq'::regclass),
                    post_id bigint NOT NULL,
                    user_id bigint NOT NULL,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_post_like PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_post_like_post_user ON public.post_like(post_id, user_id)");

        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.campus_place_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.campus_place (
                    id bigint NOT NULL DEFAULT nextval('public.campus_place_id_seq'::regclass),
                    campus_id varchar(64) NOT NULL,
                    place_id varchar(128) NOT NULL,
                    place_name varchar(100) NOT NULL,
                    kind varchar(32) NOT NULL DEFAULT 'poi',
                    lng double precision NOT NULL,
                    lat double precision NOT NULL,
                    enabled boolean NOT NULL DEFAULT true,
                    sort_order integer NOT NULL DEFAULT 0,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_campus_place PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_campus_place_campus_place_id ON public.campus_place(campus_id, place_id)");

        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.user_feedback_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.user_feedback (
                    id bigint NOT NULL DEFAULT nextval('public.user_feedback_id_seq'::regclass),
                    user_id bigint NOT NULL,
                    content text NOT NULL,
                    contact varchar(255),
                    image_urls jsonb NOT NULL DEFAULT '[]'::jsonb,
                    page_label varchar(255),
                    page_url varchar(1000),
                    status varchar(32) NOT NULL DEFAULT 'OPEN',
                    handler_note text,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_user_feedback PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_user_feedback_status_created ON public.user_feedback(status, created_at DESC)");

        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.user_notification_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.user_notification (
                    id bigint NOT NULL DEFAULT nextval('public.user_notification_id_seq'::regclass),
                    recipient_user_id bigint NOT NULL,
                    actor_user_id bigint NOT NULL,
                    type varchar(32) NOT NULL,
                    post_id bigint,
                    comment_id bigint,
                    feedback_id bigint,
                    source_type varchar(32) NOT NULL,
                    source_id bigint NOT NULL,
                    title varchar(120) NOT NULL,
                    content varchar(500) NOT NULL,
                    read_at timestamp,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_user_notification PRIMARY KEY (id),
                    CONSTRAINT uk_user_notification_source UNIQUE (recipient_user_id, type, source_type, source_id)
                )
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.user_notification ADD COLUMN IF NOT EXISTS feedback_id bigint");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_user_notification_recipient_read_created ON public.user_notification(recipient_user_id, read_at, created_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_user_notification_recipient_created ON public.user_notification(recipient_user_id, created_at DESC)");

        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.ai_usage_ledger_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.ai_usage_ledger (
                    id bigint NOT NULL DEFAULT nextval('public.ai_usage_ledger_id_seq'::regclass),
                    user_id bigint NOT NULL,
                    request_id varchar(96),
                    feature varchar(32) NOT NULL DEFAULT 'AGENT_CHAT',
                    status varchar(16) NOT NULL DEFAULT 'PENDING',
                    amount integer NOT NULL DEFAULT 1,
                    remaining_lychee_count integer NOT NULL DEFAULT 0,
                    prompt_tokens integer NOT NULL DEFAULT 0,
                    completion_tokens integer NOT NULL DEFAULT 0,
                    total_tokens integer NOT NULL DEFAULT 0,
                    cache_hit_tokens integer NOT NULL DEFAULT 0,
                    cache_miss_tokens integer NOT NULL DEFAULT 0,
                    error_code varchar(64),
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_ai_usage_ledger PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_ai_usage_ledger_user_created ON public.ai_usage_ledger(user_id, created_at DESC)");

        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.knowledge_document_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.knowledge_document (
                    id bigint NOT NULL DEFAULT nextval('public.knowledge_document_id_seq'::regclass),
                    title varchar(500) NOT NULL,
                    source_path varchar(1000) NOT NULL,
                    source_url varchar(1000),
                    source_type varchar(64) NOT NULL DEFAULT 'gongwentong',
                    department varchar(200),
                    publish_time timestamp,
                    category varchar(64) NOT NULL DEFAULT 'OFFICIAL_NOTICE',
                    status varchar(32) NOT NULL DEFAULT 'ACTIVE',
                    official boolean NOT NULL DEFAULT true,
                    desensitized boolean NOT NULL DEFAULT false,
                    summary text,
                    raw_text text,
                    clean_text text,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_knowledge_document PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_knowledge_document_source_path ON public.knowledge_document(source_path)");

        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.knowledge_chunk_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.knowledge_chunk (
                    id bigint NOT NULL DEFAULT nextval('public.knowledge_chunk_id_seq'::regclass),
                    document_id bigint NOT NULL,
                    chunk_index integer NOT NULL DEFAULT 0,
                    section_title varchar(500),
                    content text NOT NULL,
                    token_count integer NOT NULL DEFAULT 0,
                    keywords text,
                    campus_id varchar(64) NOT NULL DEFAULT 'szu',
                    department varchar(200),
                    publish_time timestamp,
                    category varchar(64) NOT NULL DEFAULT 'OFFICIAL_NOTICE',
                    status varchar(32) NOT NULL DEFAULT 'ACTIVE',
                    sensitive_level varchar(32) NOT NULL DEFAULT 'PUBLIC',
                    embedding_indexed boolean NOT NULL DEFAULT false,
                    opensearch_indexed boolean NOT NULL DEFAULT false,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_knowledge_chunk PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_knowledge_chunk_document ON public.knowledge_chunk(document_id)");

        jdbcTemplate.execute("CREATE SEQUENCE IF NOT EXISTS public.content_moderation_record_id_seq INCREMENT 1 START 1");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS public.content_moderation_record (
                    id bigint NOT NULL DEFAULT nextval('public.content_moderation_record_id_seq'::regclass),
                    target_type varchar(32) NOT NULL,
                    user_id bigint,
                    target_id bigint,
                    target_url varchar(1000),
                    provider varchar(64) NOT NULL DEFAULT 'aliyun-green',
                    service_code varchar(128) NOT NULL,
                    decision varchar(16) NOT NULL,
                    risk_labels text,
                    reason text,
                    raw_response text,
                    created_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    CONSTRAINT pk_content_moderation_record PRIMARY KEY (id)
                )
                """);
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.content_moderation_record ADD COLUMN IF NOT EXISTS target_url varchar(1000)");
        jdbcTemplate.execute("ALTER TABLE IF EXISTS public.content_moderation_record ADD COLUMN IF NOT EXISTS provider varchar(64) NOT NULL DEFAULT 'aliyun-green'");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_content_moderation_record_target ON public.content_moderation_record(target_type, target_id, created_at DESC)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_content_moderation_record_user_created ON public.content_moderation_record(user_id, created_at DESC)");
    }
}
