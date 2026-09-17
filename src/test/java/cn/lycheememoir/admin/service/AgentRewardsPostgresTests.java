package cn.lycheememoir.admin.service;
import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
@EnabledIfEnvironmentVariable(named="AHA_TEST_DB_URL",matches=".+")
class AgentRewardsPostgresTests {
 JdbcTemplate jdbc;TransactionTemplate tx;RewardSettingsService rewards;AgentRunAdminService runs;
 @BeforeEach void setup() throws Exception {
  var ds=new DriverManagerDataSource(System.getenv("AHA_TEST_DB_URL"),System.getenv("AHA_TEST_DB_USER"),System.getenv("AHA_TEST_DB_PASSWORD"));jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));assertThat(jdbc.queryForObject("SELECT current_database()",String.class)).startsWith("aha_workspace_generation_test_");
  jdbc.execute("DROP TABLE IF EXISTS ai_workspace_run,ai_workspace_project,ai_workspace_image_job,ai_workspace_sandbox_job,ai_usage_ledger,membership_plan_config,user_membership CASCADE");
  jdbc.execute(new org.springframework.core.io.ClassPathResource("db/reward-policy-fixture.sql").getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
  jdbc.execute("CREATE TABLE IF NOT EXISTS app_user(id bigint PRIMARY KEY,nickname text,phone text)");
  jdbc.execute("CREATE TABLE membership_plan_config(plan_id text primary key,base_lychee int,daily_reward int,updated_at timestamp); INSERT INTO membership_plan_config VALUES('FREE',1000,100,now()),('PRO',15000,100,now())");
  jdbc.execute("CREATE TABLE user_membership(user_id bigint,status text,daily_reward_amount int);INSERT INTO user_membership VALUES(1,'ACTIVE',160)");
  jdbc.execute("UPDATE reward_policy SET registration_bonus=1000,daily_login_reward=100,version=1;TRUNCATE reward_policy_audit");
  jdbc.execute("ALTER TABLE app_user ADD COLUMN IF NOT EXISTS nickname text;ALTER TABLE app_user ADD COLUMN IF NOT EXISTS phone text; INSERT INTO app_user(id,nickname,phone) VALUES(1,'test','123') ON CONFLICT(id) DO UPDATE SET nickname='test',phone='123'");
  jdbc.execute("CREATE TABLE ai_workspace_project(id bigint PRIMARY KEY,public_id text,title text);INSERT INTO ai_workspace_project VALUES(1,'w','测试工作区')");
  jdbc.execute("CREATE TABLE ai_workspace_run(id bigserial PRIMARY KEY,public_id text,user_id bigint,project_id bigint,execution_engine text,model text,status text,created_at timestamp,finished_at timestamp,error_code text,total_tokens int,prompt_tokens int,completion_tokens int,cache_hit_tokens int,reasoning_tokens int,usage_usd numeric,cost_source text,charged_lychee int,billing_status text)");
  jdbc.execute("CREATE TABLE IF NOT EXISTS ai_workspace_agent_metric(run_id varchar(64) PRIMARY KEY,metrics_json jsonb,updated_at timestamptz);TRUNCATE ai_workspace_agent_metric");
  jdbc.execute("CREATE TABLE ai_workspace_image_job(id text,run_id text,status text,usage_id bigint,provider_cost numeric,updated_at timestamptz,created_at timestamptz,model text,target_path text,error_code text)");
  jdbc.execute("CREATE TABLE ai_workspace_sandbox_job(id text,run_id text,status text,metrics_json jsonb,updated_at timestamptz,created_at timestamptz)");
  jdbc.execute("CREATE TABLE ai_usage_ledger(id bigint PRIMARY KEY,status text,amount int,usage_usd numeric,cost_source text)");
  rewards=new RewardSettingsService(jdbc);runs=new AgentRunAdminService(jdbc,new ObjectMapper());
 }
 @Test void policySaveIsAtomicAuditedVersionedAndKeepsPaidPurchaseGrant(){
  tx.executeWithoutResult(s->rewards.update(1200,110,1,"admin"));assertThat(rewards.current().get("registration_bonus")).isEqualTo(1200);
  assertThat(jdbc.queryForObject("SELECT base_lychee FROM membership_plan_config WHERE plan_id='PRO'",Integer.class)).isEqualTo(15000);
  assertThat(jdbc.queryForObject("SELECT daily_reward_amount FROM user_membership",Integer.class)).isEqualTo(110);assertThat(rewards.audit()).hasSize(1);
  assertThatThrownBy(()->tx.executeWithoutResult(s->rewards.update(1500,120,1,"admin"))).hasMessageContaining("刷新");
  assertThatThrownBy(()->tx.executeWithoutResult(s->rewards.update(-1,100,2,"admin"))).isInstanceOf(IllegalArgumentException.class);
  jdbc.execute("ALTER TABLE reward_policy_audit ADD CONSTRAINT reject_audit CHECK(actor <> 'reject')");
  assertThatThrownBy(()->tx.executeWithoutResult(s->rewards.update(1500,120,2,"reject"))).isInstanceOf(RuntimeException.class);
  assertThat(rewards.current().get("registration_bonus")).isEqualTo(1200);jdbc.execute("ALTER TABLE reward_policy_audit DROP CONSTRAINT reject_audit");
 }
 @Test void concurrentImagesDoNotMultiplyCostsAndPendingJobsKeepDeliveryOpen(){
  jdbc.execute("INSERT INTO ai_workspace_run(public_id,user_id,project_id,execution_engine,model,status,created_at,finished_at,usage_usd,cost_source,charged_lychee) VALUES('r',1,1,'LIGHTWEIGHT','model','COMPLETED',now()-interval '2 minutes',now(),0.25,'PROVIDER_COST',30)");
  jdbc.execute("INSERT INTO ai_workspace_agent_metric VALUES('r',jsonb_build_object('executionStartedAt',now()-interval '110 seconds','firstModelAt',now()-interval '100 seconds','modelRequests',3),now())");
  jdbc.execute("INSERT INTO ai_usage_ledger VALUES(1,'CHARGED',10,0.10,'PROVIDER_COST'),(2,'CHARGED',20,0.20,'PRICE_TABLE_ESTIMATE')");
  jdbc.execute("INSERT INTO ai_workspace_image_job(id,run_id,status,usage_id,provider_cost,updated_at) VALUES('i1','r','COMPLETED',1,.1,now()),('i2','r','RUNNING',2,null,now())");
  jdbc.execute("INSERT INTO ai_workspace_sandbox_job(id,run_id,status,metrics_json,updated_at) VALUES('s1','r','COMPLETED','{\"peakMemoryBytes\":1234,\"elapsedMs\":500,\"cpuUsageUsec\":50,\"oomKilled\":false}',now()),('s2','r','COMPLETED','{\"peakMemoryBytes\":4321,\"elapsedMs\":600,\"cpuUsageUsec\":60,\"oomKilled\":true}',now())");
  var row=runs.detail("r");assertThat(row.get("completion")).isEqualTo("未完成");assertThat(row.get("memory")).isEqualTo("共享 JVM，不归属单次运行");assertThat(row.get("image_cost").toString()).isEqualTo("0.30");assertThat(row.get("model_cost").toString()).isEqualTo("0.25");assertThat(row.get("image_charge")).isEqualTo(30L);assertThat(row.get("sandbox_peak")).isEqualTo(4321L);assertThat(((Number)row.get("sandbox_ms")).longValue()).isEqualTo(1100L);assertThat(row.get("sandbox_oom")).isEqualTo(true);
  jdbc.execute("INSERT INTO ai_workspace_image_job(id,run_id,status,usage_id,provider_cost,updated_at) VALUES('i3','r','CANCELLED',null,.05,now()),('same-usage','r','COMPLETED',1,.1,now())");
  assertThat(runs.detail("r").get("image_cost").toString()).isEqualTo("0.35");
  assertThat(runs.detail("r").get("image_charge")).isEqualTo(30L);
  assertThat(runs.list("123","w","LIGHTWEIGHT","model","COMPLETED","","",0,1).total()).isEqualTo(1);
  assertThat(runs.list("","","CODEX","","","","",0,25).total()).isZero();
 }
 @Test void acceptedButNotStartedRunShowsLiveQueueAndCancelledQueueKeepsItsDuration(){
  jdbc.execute("INSERT INTO ai_workspace_run(public_id,user_id,project_id,execution_engine,model,status,created_at) VALUES('q',1,1,'LIGHTWEIGHT','model','RUNNING',now())");
  jdbc.execute("INSERT INTO ai_workspace_agent_metric VALUES('q',jsonb_build_object('acceptedAt',now()-interval '3 seconds'),now())");
  var queued=runs.detail("q");assertThat(queued.get("queue").toString()).contains("尚未执行").doesNotContain("未采集");assertThat(queued.get("execution")).isEqualTo("未开始");assertThat(queued.get("completion")).isEqualTo("未完成");
  jdbc.execute("UPDATE ai_workspace_run SET status='STOPPED',finished_at=now() WHERE public_id='q'");assertThat(runs.detail("q").get("completion")).isEqualTo("已结束");
 }
 @Test void historicalDataIsNotFabricatedAndFailuresRetainKnownValues(){
  jdbc.execute("INSERT INTO ai_workspace_run(public_id,user_id,project_id,execution_engine,model,status,created_at,finished_at,error_code) VALUES('old',1,1,'CODEX','model','FAILED',now()-interval '1 hour',now(),'RESTART')");
  var row=runs.detail("old");assertThat(row.get("queue")).isEqualTo("未采集");assertThat(row.get("memory")).isEqualTo("未采集");assertThat(row.get("first_model")).isEqualTo("未采集");assertThat(row.get("model_cost")).isEqualTo("未采集");assertThat(row.get("error_code")).isEqualTo("RESTART");assertThat(row.get("completion")).isEqualTo("已结束");
  assertThat(runs.list("","","","","","2000-01-01T00:00","2000-01-02T00:00",0,25).total()).isZero();
 }
 @Test void operationDetailsUseRealPersistedTimingsAndSanitizedMetadata(){
  jdbc.execute("CREATE TABLE IF NOT EXISTS ai_workspace_operation_metric(run_id varchar(64),operation_id varchar(128),kind varchar(16),name varchar(100),status varchar(24),started_at timestamptz,first_activity_at timestamptz,finished_at timestamptz,metadata jsonb,PRIMARY KEY(run_id,operation_id))");
  jdbc.update("DELETE FROM ai_workspace_operation_metric WHERE run_id='admin-detail'");
  jdbc.execute("INSERT INTO ai_workspace_operation_metric VALUES('admin-detail','m','MODEL','RESPONSES','COMPLETED','2026-09-17T00:00:00Z','2026-09-17T00:00:02Z','2026-09-17T00:00:05Z','{\"input_tokens\":200,\"cached_tokens\":100,\"costUsd\":0.01,\"costSource\":\"PROVIDER_COST\",\"prompt\":\"SECRET\"}')");
  var row=runs.operations("admin-detail").get(0);assertThat(row.get("elapsed")).isEqualTo("5.00 s");assertThat(row.get("first_delta")).isEqualTo("2.00 s");assertThat(row.get("cache_rate")).isEqualTo("50.0%");assertThat(row.get("costSource")).isEqualTo("上游实报");assertThat(row.toString()).doesNotContain("SECRET");
 }
}
