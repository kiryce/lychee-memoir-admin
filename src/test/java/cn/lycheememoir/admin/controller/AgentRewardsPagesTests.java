package cn.lycheememoir.admin.controller;
import cn.lycheememoir.admin.config.SecurityConfig;
import cn.lycheememoir.admin.service.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.hamcrest.Matchers.containsString;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
@WebMvcTest(controllers={AgentRunController.class,RewardSettingsController.class})
@Import(SecurityConfig.class)
class AgentRewardsPagesTests {
 @Autowired MockMvc mvc;
 @MockitoBean AgentRunAdminService runs;
 @MockitoBean RewardSettingsService rewards;
 @BeforeEach void setup(){
  when(rewards.current()).thenReturn(Map.of("registration_bonus",1000,"daily_login_reward",100,"version",1));when(rewards.audit()).thenReturn(List.of());when(rewards.batches()).thenReturn(List.of());
  when(runs.list(anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyString(),anyInt(),anyInt())).thenReturn(PageResult.of(List.of(),0,25,0));
 }
 @Test void pagesRequireAdministratorSession() throws Exception {mvc.perform(get("/agent-runs")).andExpect(status().is3xxRedirection());mvc.perform(get("/billing/reward-settings")).andExpect(status().is3xxRedirection());}
 @Test void rendersTemplatesAndPreservesFilters() throws Exception {
  mvc.perform(get("/admin/billing/reward-settings").contextPath("/admin").with(user("admin"))).andExpect(status().isOk()).andExpect(content().string(containsString("1000"))).andExpect(content().string(containsString("全平台每日登录奖励"))).andExpect(content().string(containsString("/admin/billing/reward-settings")));
  mvc.perform(get("/agent-runs").param("engine","LIGHTWEIGHT").param("workspace","w").param("page","1").with(user("admin"))).andExpect(status().isOk()).andExpect(content().string(containsString("LIGHTWEIGHT")));
  verify(runs).list("","w","LIGHTWEIGHT","","","","",1,25);
  var row=new HashMap<String,Object>();for(String field:List.of("run_id","user_id","workspace_id","title","engine","model","status","completion","created_at","queue","first_model","first_preview","images_completed","execution","wait","model_requests","tool_calls","total_tokens","prompt_tokens","completion_tokens","cache_hit_tokens","reasoning_tokens","model_cost","model_cost_source","image_count","image_pending","image_cost","image_cost_source","model_charge","image_charge","codex_container_count","codex_container_ms","memory","cpu","oom","sandbox_count","sandbox_ms","sandbox_peak","sandbox_cpu","sandbox_oom","failure_phase","error_code","http_status","model_responses","compactions","continuations","cache_rate"))row.put(field,"未采集");
  when(runs.detail("r")).thenReturn(row);when(runs.images("r")).thenReturn(List.of());when(runs.sandboxes("r")).thenReturn(List.of(Map.of("id","sandbox","status","FAILED","queue","0.1 s","elapsedMs","5","peakMemoryBytes","未采集","cpuUsageUsec","未采集","oomKilled","未采集","exitCode","1","error_code","SANDBOX_COMMAND_FAILED")));var op=new HashMap<String,Object>();for(String key:List.of("started_at","operation_id","kind","name","status","elapsed","first_delta","model","reasoningEffort","contextCharacters","contextItems","input_tokens","output_tokens","reasoning_tokens","cached_tokens","cache_rate","costUsd","costSource","action","changed_paths","jobId","code","httpStatus"))op.put(key,"未采集");op.put("changed_paths","<script>alert(1)</script>");when(runs.operations("r")).thenReturn(List.of(op));
  mvc.perform(get("/agent-runs/r").with(user("admin"))).andExpect(status().isOk()).andExpect(content().string(containsString("未采集"))).andExpect(content().string(containsString("&lt;script&gt;"))).andExpect(content().string(containsString("逐次模型请求")));
 }
 @Test void settingsUseCsrfAndAuthenticatedActor() throws Exception {
  mvc.perform(post("/billing/reward-settings").with(user("admin")).param("registrationBonus","1000").param("dailyLoginReward","100").param("version","1")).andExpect(status().isForbidden());verify(rewards,never()).update(anyInt(),anyInt(),anyLong(),anyString());
  mvc.perform(post("/billing/reward-settings").with(user("admin")).with(csrf()).param("registrationBonus","1000").param("dailyLoginReward","100").param("version","1")).andExpect(redirectedUrl("/billing/reward-settings"));verify(rewards).update(1000,100,1,"admin");
  doThrow(new IllegalArgumentException("配置已被修改")).when(rewards).update(1000,100,0,"admin");
  mvc.perform(post("/billing/reward-settings").with(user("admin")).with(csrf()).param("registrationBonus","1000").param("dailyLoginReward","100").param("version","0")).andExpect(flash().attribute("error","配置已被修改"));
 }
}
