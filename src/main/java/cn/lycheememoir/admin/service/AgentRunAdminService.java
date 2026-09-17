package cn.lycheememoir.admin.service;

import com.fasterxml.jackson.databind.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class AgentRunAdminService {
    private final JdbcTemplate jdbc; private final ObjectMapper mapper;
    public AgentRunAdminService(JdbcTemplate jdbc,ObjectMapper mapper){this.jdbc=jdbc;this.mapper=mapper;}
    static final String FROM=" FROM ai_workspace_run r JOIN ai_workspace_project p ON p.id=r.project_id LEFT JOIN app_user u ON u.id=r.user_id LEFT JOIN ai_workspace_agent_metric m ON m.run_id=r.public_id ";
    static final String SELECT="""
        SELECT r.public_id run_id,r.user_id,u.nickname,u.phone,p.public_id workspace_id,p.title,
          r.execution_engine engine,r.model,r.status,r.created_at,r.finished_at,r.error_code,
          r.total_tokens,r.prompt_tokens,r.completion_tokens,r.cache_hit_tokens,r.reasoning_tokens,
          r.usage_usd model_cost,r.cost_source model_cost_source,CASE WHEN r.billing_status='REFUNDED' THEN 0 ELSE r.charged_lychee END model_charge,
          m.metrics_json::text metrics
        """;
    public PageResult<Map<String,Object>> list(String user,String workspace,String engine,String model,String status,String from,String to,int page,int size){
        StringBuilder where=new StringBuilder(" WHERE 1=1 ");List<Object> args=new ArrayList<>();
        if(!user.isBlank()){where.append(" AND (u.phone ILIKE ? OR u.nickname ILIKE ? OR r.user_id::text=?)");args.add("%"+user+"%");args.add("%"+user+"%");args.add(user);}
        if(!workspace.isBlank()){where.append(" AND (p.public_id=? OR p.title ILIKE ?)");args.add(workspace);args.add("%"+workspace+"%");}
        filter(where,args,"r.execution_engine",engine);filter(where,args,"r.model",model);filter(where,args,"r.status",status);
        if(!from.isBlank()){where.append(" AND r.created_at>=?");args.add(Timestamp.valueOf(LocalDateTime.parse(from)));}
        if(!to.isBlank()){where.append(" AND r.created_at<?");args.add(Timestamp.valueOf(LocalDateTime.parse(to)));}
        long total=jdbc.queryForObject("SELECT count(*)"+FROM+where,Long.class,args.toArray());
        page=Math.max(0,page);size=Math.max(1,Math.min(100,size));args.add(size);args.add((long)page*size);
        var rows=jdbc.queryForList(SELECT+FROM+where+" ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",args.toArray());
        rows.forEach(this::enrich);return PageResult.of(rows,page,size,total);
    }
    private void filter(StringBuilder where,List<Object> args,String column,String value){if(!value.isBlank()){where.append(" AND ").append(column).append("=?");args.add(value);}}
    public Map<String,Object> detail(String id){var rows=jdbc.queryForList(SELECT+FROM+" WHERE r.public_id=?",id);if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);var row=rows.get(0);enrich(row);return row;}
    public List<Map<String,Object>> images(String id){return jdbc.queryForList("SELECT id,status,model,target_path,provider_cost,error_code,created_at,updated_at FROM ai_workspace_image_job WHERE run_id=? ORDER BY created_at",id);}
    public List<Map<String,Object>> sandboxes(String id){
        var rows=jdbc.queryForList("SELECT id,status,metrics_json::text metrics,result_json->>'code' error_code,created_at,updated_at FROM ai_workspace_sandbox_job WHERE run_id=? ORDER BY created_at",id);
        for(var row:rows){JsonNode m=json(row.remove("metrics"));
            row.put("queue",duration(((Timestamp)row.get("created_at")).toInstant(),instant(m.path("startedAt").asText(null))));
            for(String key:List.of("elapsedMs","peakMemoryBytes","cpuUsageUsec","oomKilled","exitCode"))row.put(key,m.has(key)?m.path(key).asText():"未采集");
            if(!m.has("exitCode") && m.path("peakMemoryBytes").asLong()==0)row.put("peakMemoryBytes","未采集（无有效采样）");
            row.replaceAll((k,v)->v==null?"未采集":v);
        }return rows;
    }
    public List<Map<String,Object>> operations(String id){
        if(jdbc.queryForObject("SELECT to_regclass('ai_workspace_operation_metric') IS NOT NULL",Boolean.class)!=Boolean.TRUE)return List.of();
        var rows=jdbc.queryForList("SELECT operation_id,kind,name,status,started_at,first_activity_at,finished_at,metadata::text metadata FROM ai_workspace_operation_metric WHERE run_id=? ORDER BY started_at,operation_id LIMIT 1000",id);
        for(var row:rows){
            JsonNode m=json(row.remove("metadata"));
            Timestamp start=(Timestamp)row.get("started_at"),first=(Timestamp)row.get("first_activity_at"),end=(Timestamp)row.get("finished_at");
            row.put("elapsed",duration(start.toInstant(),end==null?"RUNNING".equals(row.get("status"))?Instant.now():null:end.toInstant()));
            row.put("first_delta",duration(start.toInstant(),first==null?null:first.toInstant()));
            for(String key:List.of("model","reasoningEffort","contextCharacters","contextItems","input_tokens","output_tokens","total_tokens","cached_tokens","reasoning_tokens","code","httpStatus","costUsd","costSource","action","jobId"))
                row.put(key,m.has(key)?m.path(key).asText():"未采集");
            List<String> paths=new ArrayList<>();if(m.path("changedPaths").isArray())for(JsonNode path:m.path("changedPaths"))if(path.isTextual())paths.add(path.asText());
            row.put("changed_paths",paths.isEmpty()?"—":String.join("、",paths));
            row.put("cache_rate",m.path("input_tokens").asLong()>0 && m.has("cached_tokens")?String.format(Locale.ROOT,"%.1f%%",100.0*m.path("cached_tokens").asLong()/m.path("input_tokens").asLong()):"未采集");
            row.put("costSource",m.path("costSource").asText("").equals("PROVIDER_COST")?"上游实报":m.path("costSource").asText("").equals("PRICE_TABLE_ESTIMATE")?"价格表估算":"未采集");
            row.replaceAll((k,v)->v==null?"未采集":v);
        }return rows;
    }
    private void enrich(Map<String,Object> r){
        String id=r.get("run_id").toString();JsonNode m=json(r.remove("metrics"));
        var image=jdbc.queryForMap("""
            SELECT count(*) image_count,count(*) FILTER(WHERE status IN ('QUEUED','RUNNING','RETRYING','DELIVERING')) pending,
            max(updated_at) image_end,max(updated_at) FILTER(WHERE status='COMPLETED') image_completed,
            sum(provider_cost) provider_cost FROM ai_workspace_image_job WHERE run_id=?
            """,id);
        var billing=jdbc.queryForMap("""
            SELECT sum(image_charge) image_charge,sum(image_cost) image_cost,string_agg(DISTINCT cost_source,', ') image_cost_source FROM (
              SELECT coalesce('usage:'||j.usage_id::text,'job:'||j.id) billing_key,
                max(CASE WHEN l.status='CHARGED' THEN l.amount WHEN l.status='REFUNDED' THEN 0 END) image_charge,
                max(coalesce(l.usage_usd,j.provider_cost)) image_cost,
                max(CASE WHEN l.usage_usd IS NOT NULL THEN l.cost_source WHEN j.provider_cost IS NOT NULL THEN 'PROVIDER_COST' END) cost_source
              FROM ai_workspace_image_job j LEFT JOIN ai_usage_ledger l ON l.id=j.usage_id WHERE j.run_id=?
              GROUP BY coalesce('usage:'||j.usage_id::text,'job:'||j.id)
            ) costs
            """,id);
        var sandbox=jdbc.queryForMap("""
            SELECT count(*) sandbox_count,count(*) FILTER(WHERE status IN ('QUEUED','RUNNING','DELIVERING')) pending,
            max(updated_at) sandbox_end,sum((metrics_json->>'elapsedMs')::bigint) sandbox_ms,
            max((metrics_json->>'peakMemoryBytes')::bigint) sandbox_peak,
            sum((metrics_json->>'cpuUsageUsec')::bigint) sandbox_cpu,
            bool_or((metrics_json->>'oomKilled')::boolean) sandbox_oom FROM ai_workspace_sandbox_job WHERE run_id=?
            """,id);
        Instant accepted=((Timestamp)r.get("created_at")).toLocalDateTime().atZone(ZoneId.of("Asia/Shanghai")).toInstant();
        if(m.has("acceptedAt") && instant(m.path("acceptedAt").asText())!=null) accepted=instant(m.path("acceptedAt").asText());
        Instant started=instant(m.path("executionStartedAt").asText(null));
        Instant ended=r.get("finished_at")==null?null:((Timestamp)r.get("finished_at")).toLocalDateTime().atZone(ZoneId.of("Asia/Shanghai")).toInstant();
        boolean pending=((Number)image.get("pending")).longValue()>0 || ((Number)sandbox.get("pending")).longValue()>0;
        boolean running=ended==null || pending;
        Instant delivered=ended;
        for(Object value:List.of(image.get("image_end")==null?"":image.get("image_end"),sandbox.get("sandbox_end")==null?"":sandbox.get("sandbox_end")))if(value instanceof Timestamp t && (delivered==null || t.toInstant().isAfter(delivered)))delivered=t.toInstant();
        r.put("completion",running?"未完成":"已结束");
        r.put("queue",started!=null ? duration(accepted,started) : m.has("acceptedAt") ? duration(accepted,ended==null?Instant.now():ended)+"（尚未执行）" : legacyMs(m,"queueMs"));
        r.put("first_model",m.has("firstModelAt") ? duration(accepted,instant(m.path("firstModelAt").asText(null))) : m.has("queueMs") && m.has("firstOutputMs") ? String.format(java.util.Locale.ROOT,"%.2f s",(m.path("queueMs").asDouble()+m.path("firstOutputMs").asDouble())/1000) : "未采集");
        r.put("first_preview",duration(accepted,instant(m.path("firstPreviewAt").asText(null))));
        r.put("execution",started==null ? m.has("acceptedAt") ? "未开始" : legacyMs(m,"elapsedMs") : duration(started,ended==null?Instant.now():ended));
        r.put("wait",duration(accepted,running?Instant.now():delivered)+(running?"（进行中）":""));
        r.put("images_completed",image.get("image_completed")==null?"未采集":duration(accepted,((Timestamp)image.get("image_completed")).toInstant()));
        r.put("image_count",image.get("image_count"));r.put("image_pending",image.get("pending"));
        r.put("image_cost",billing.get("image_cost")!=null?billing.get("image_cost"):image.get("provider_cost"));
        r.put("image_cost_source",billing.get("image_cost_source")!=null?billing.get("image_cost_source"):image.get("provider_cost")==null?null:"上游实报");
        r.put("image_charge",billing.get("image_charge"));
        r.put("model_responses",m.has("modelResponses")?m.path("modelResponses").asLong():"未采集");
        r.put("compactions",m.has("compactions")?m.path("compactions").asLong():"未采集");
        r.put("continuations",m.has("continuations")?m.path("continuations").asLong():"未采集");
        r.put("cache_rate",r.get("prompt_tokens") instanceof Number input && input.longValue()>0 && r.get("cache_hit_tokens") instanceof Number cached?String.format(Locale.ROOT,"%.1f%%",100.0*cached.longValue()/input.longValue()):"未采集");
        r.put("model_requests",m.has("modelRequests")?m.path("modelRequests").asLong():"未采集");
        r.put("tool_calls",m.has("toolCalls")?m.path("toolCalls").asLong():"未采集");
        r.put("memory",r.get("engine").equals("LIGHTWEIGHT")?"共享 JVM，不归属单次运行":m.has("codexSampledPeakBytes")?m.path("codexSampledPeakBytes").asLong()+" B（5 秒采样峰值）":"未采集");
        r.put("codex_container_count",m.has("codexContainerCount")?m.path("codexContainerCount").asLong():"未采集");
        r.put("codex_container_ms",m.has("codexContainerMs")?m.path("codexContainerMs").asLong():"未采集");
        r.put("cpu",m.has("codexCpuUsec")?m.path("codexCpuUsec").asLong()+" μs":"未采集");r.put("oom",m.has("codexOom")?m.path("codexOom").asBoolean():"未采集");
        r.put("failure_phase",r.get("error_code")==null?null:m.path("failurePhase").asText(m.path("lastStage").asText(null)));
        r.put("http_status",m.has("upstreamHttpStatus")?m.path("upstreamHttpStatus").asInt():null);
        sandbox.remove("pending");sandbox.remove("sandbox_end");r.putAll(sandbox);
        for(String key:List.of("model_cost_source","image_cost_source")) if(r.get(key)!=null) r.put(key,r.get(key).toString().replace("PROVIDER_COST","上游实报").replace("PRICE_TABLE_ESTIMATE","按价格表估算").replace("MINIMUM","最低扣费规则"));
        r.replaceAll((k,v)->v==null?"未采集":v);
    }
    private JsonNode json(Object value){try{return value==null?mapper.createObjectNode():mapper.readTree(value.toString());}catch(Exception e){return mapper.createObjectNode();}}
    private Instant instant(String value){try{return value==null?null:Instant.parse(value);}catch(Exception e){return null;}}
    private String legacyMs(JsonNode m,String key){return m.has(key)?String.format(Locale.ROOT,"%.2f s",m.path(key).asDouble()/1000):"未采集";}
    private String duration(Instant a,Instant b){return a==null || b==null?"未采集":String.format(Locale.ROOT,"%.2f s",Math.max(0,Duration.between(a,b).toMillis())/1000.0);}
}
