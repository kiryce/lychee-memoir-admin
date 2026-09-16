package cn.lycheememoir.admin.service;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RewardSettingsService {
    private final JdbcTemplate jdbc;
    public RewardSettingsService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public Map<String,Object> current(){return jdbc.queryForMap("SELECT * FROM reward_policy WHERE id=1");}
    public List<Map<String,Object>> audit(){return jdbc.queryForList("SELECT actor,before_json::text,after_json::text,created_at FROM reward_policy_audit ORDER BY id DESC LIMIT 50");}
    public List<Map<String,Object>> batches(){return jdbc.queryForList("SELECT b.batch_id,b.cutoff_at,count(i.user_id) users,coalesce(sum(i.amount),0) planned,sum(CASE WHEN i.status='COMPLETED' THEN coalesce(i.actual_amount,0) ELSE 0 END) granted,count(*) FILTER(WHERE i.status='PENDING') pending FROM registration_backfill_batch b LEFT JOIN registration_backfill_item i USING(batch_id) GROUP BY b.batch_id,b.cutoff_at ORDER BY b.created_at DESC");}
    @Transactional
    public void update(int registration,int daily,long version,String actor){
        if(registration<0 || registration>1000000 || daily<0 || daily>1000000)throw new IllegalArgumentException("奖励必须为 0 至 1,000,000 的整数");
        var before=jdbc.queryForMap("SELECT registration_bonus,daily_login_reward,version FROM reward_policy WHERE id=1 FOR UPDATE");
        if(((Number)before.get("version")).longValue()!=version)throw new IllegalArgumentException("配置已被其他管理员修改，请刷新后再保存");
        String oldJson=String.format("{\"registration_bonus\":%s,\"daily_login_reward\":%s,\"version\":%s}",before.get("registration_bonus"),before.get("daily_login_reward"),version);
        String newJson=String.format("{\"registration_bonus\":%d,\"daily_login_reward\":%d,\"version\":%d}",registration,daily,version+1);
        jdbc.update("UPDATE reward_policy SET registration_bonus=?,daily_login_reward=?,version=version+1,updated_at=CURRENT_TIMESTAMP WHERE id=1",registration,daily);
        jdbc.update("UPDATE membership_plan_config SET daily_reward=?,base_lychee=CASE WHEN plan_id='FREE' THEN ? ELSE base_lychee END,updated_at=CURRENT_TIMESTAMP",daily,registration);
        jdbc.update("UPDATE user_membership SET daily_reward_amount=? WHERE status='ACTIVE'",daily);
        jdbc.update("INSERT INTO reward_policy_audit(actor,before_json,after_json) VALUES(?,?::jsonb,?::jsonb)",actor,oldJson,newJson);
    }
}
