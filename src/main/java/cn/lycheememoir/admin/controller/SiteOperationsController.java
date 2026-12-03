package cn.lycheememoir.admin.controller;

import cn.lycheememoir.admin.service.AdminAuditService;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.security.Principal;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class SiteOperationsController {
    private final JdbcTemplate db;
    private final ObjectMapper mapper;
    private final AdminAuditService audit;
    private static final Set<String> CATEGORIES=Set.of("PROFILE","HUMANITIES_TOOL","INTERACTIVE_SHOWCASE","SKILL_CASE");

    public SiteOperationsController(JdbcTemplate db,ObjectMapper mapper,AdminAuditService audit) {
        this.db=db;this.mapper=mapper;this.audit=audit;
    }

    @GetMapping("/site-config")
    public String site(Model model) throws com.fasterxml.jackson.core.JsonProcessingException {
        var settings=db.queryForMap("SELECT data::text AS config,version FROM public.site_config WHERE id=1");
        model.addAttribute("config",mapper.readTree((String)settings.get("config")).toPrettyString());
        model.addAttribute("version",settings.get("version"));
        return "site-config";
    }

    @PostMapping("/site-config")
    @Transactional
    public String save(@RequestParam String config,@RequestParam long version,Principal actor,HttpServletRequest request,RedirectAttributes flash) {
        try {
            if(config.length()>100000) throw invalid("配置过长");
            var data=mapper.readTree(config);
            checkConfig(data);
            int changed=db.update("UPDATE public.site_config SET data=?::jsonb,version=version+1,updated_at=now() WHERE id=1 AND version=?",data.toString(),version);
            if(changed==0)throw invalid("配置已更新，请刷新后重试");
            audit.record(actor.getName(),"UPDATE_SITE_CONFIG","site_config",1L,"version="+(version+1),request);
            flash.addFlashAttribute("message","官网配置已保存");
        }catch(com.fasterxml.jackson.core.JsonProcessingException | IllegalArgumentException ex) {
            flash.addFlashAttribute("error",ex instanceof IllegalArgumentException?ex.getMessage():"配置须为合法 JSON");
        }
        return "redirect:/site-config";
    }

    static void checkConfig(JsonNode data) {
        if(data==null||!data.isObject()) throw invalid("配置须为对象");
        var expected=Set.of("home_banners","featured_activities","works_banner","recharge_presets","setup_assistant_url","partners");
        var actual=new HashSet<String>();data.fieldNames().forEachRemaining(actual::add);
        if(!actual.equals(expected))throw invalid("请保留页面说明中的六项配置");
        for(String key:List.of("home_banners","featured_activities","partners","recharge_presets")) {
            var array=data.path(key);
            if(!array.isArray()||array.size()>100)throw invalid(key+" 须为最多 100 条的列表");
            var amounts=new HashSet<Integer>();
            for(var item:array) {
                if(!item.isObject()) throw invalid(key+" 条目须为对象");
                if(key.equals("recharge_presets")) {
                    var n=item.path("amount_cents");
                    if(!n.isIntegralNumber()||!n.canConvertToInt()||n.intValue()<1||!amounts.add(n.intValue()))throw invalid("充值档位须为不重复的正整数分");
                    if(item.has("badge")&&(!item.get("badge").isTextual()||item.get("badge").textValue().length()>40))throw invalid("角标最多 40 字");
                } else {
                    checkCard(item,key);
                }
            }
        }
        if(!data.get("works_banner").isNull())checkCard(data.get("works_banner"),"works_banner");
        if(!data.get("setup_assistant_url").isNull())safeUrl(data.get("setup_assistant_url").asText(),false);
    }

    private static void checkCard(JsonNode item,String section) {
        if(!item.isObject()||!item.path("title").isTextual()||item.path("title").asText().isBlank()||item.path("title").asText().length()>160)
            throw invalid(section+" 的每条记录需要标题");
        for(String key:List.of("url","image_url","logo_url"))if(item.hasNonNull(key))safeUrl(item.path(key).asText(),true);
        if(section.equals("featured_activities")&&!item.path("activity_id").asText().matches("[a-zA-Z0-9_-]{1,64}"))throw invalid("重点活动需要活动标识");
    }

    static String safeUrl(String raw,boolean local) {
        String value=raw==null?"":raw.strip();
        if(value.isEmpty()||value.length()>2048||value.contains("\\"))throw invalid("链接无效");
        URI uri=URI.create(value);
        if(local && value.startsWith("/") && !value.startsWith("//") && uri.getRawAuthority()==null)return value;
        if(!("https".equalsIgnoreCase(uri.getScheme())||"http".equalsIgnoreCase(uri.getScheme()))||uri.getHost()==null||uri.getRawUserInfo()!=null)
            throw invalid("请填写完整的 HTTP(S) 地址或站内路径");
        return value;
    }

    private static IllegalArgumentException invalid(String message){return new IllegalArgumentException(message);}

    @GetMapping("/village-courses")
    public String courses(@RequestParam(required=false) Long edit,Model model) {
        var rows=db.queryForList("""
                SELECT id,title,summary,level,difficulty,array_to_string(categories,',') AS categories,format,
                       delivery_type,target_url,qr_code_url,enabled,sort_order,version FROM public.village_course ORDER BY sort_order,id
                """);
        model.addAttribute("courses",rows);
        model.addAttribute("course", rows.stream().filter(row->Objects.equals(row.get("id"),edit)).findFirst().orElse(Map.of()));
        return "village-courses";
    }

    @PostMapping("/village-courses")
    @Transactional
    public String saveCourse(@RequestParam(required=false) Long id,@RequestParam(defaultValue="0") long version,
            @RequestParam String title,@RequestParam String summary,@RequestParam int level,@RequestParam String difficulty,
            @RequestParam String format,@RequestParam String delivery,@RequestParam(defaultValue="") String categories,
            @RequestParam(defaultValue="") String url,@RequestParam(defaultValue="") String qr,
            @RequestParam(defaultValue="0") int sort,@RequestParam(defaultValue="false") boolean enabled,
            Principal actor,HttpServletRequest request,RedirectAttributes flash) {
        try {
            if(title.isBlank()||title.length()>160||summary.length()>4000||level<1||level>4||
                    !Set.of("BEGINNER","INTERMEDIATE","ADVANCED").contains(difficulty)||
                    !Set.of("FEISHU_DOC","VIDEO","RESOURCE_PACK").contains(format)||
                    !Set.of("DIRECT_LINK","LOGIN_REQUIRED_LINK","WECHAT_QR_MODAL").contains(delivery))throw invalid("请核对课程标题、等级及交付类型");
            String target=delivery.equals("WECHAT_QR_MODAL")?null:safeUrl(url,true);
            String image=delivery.equals("WECHAT_QR_MODAL")?safeUrl(qr,true):null;
            var tags=Arrays.stream(categories.split("[,，]")).map(String::strip).filter(s->!s.isEmpty()).distinct().toList();
            if(tags.size()>20||tags.stream().anyMatch(s->s.length()>80))throw invalid("分类最多 20 项，每项最多 80 字");
            String joined=String.join(",",tags);
            if(id==null){
                id=db.queryForObject("""
                        INSERT INTO public.village_course(title,summary,level,difficulty,format,delivery_type,categories,target_url,qr_code_url,sort_order,enabled)
                        VALUES(?,?,?,?,?,?,string_to_array(?,','),?,?,?,?) RETURNING id
                        """,Long.class,title.strip(),summary.strip(),level,difficulty,format,delivery,joined,target,image,sort,enabled);
            }else if(db.update("""
                    UPDATE public.village_course SET title=?,summary=?,level=?,difficulty=?,format=?,delivery_type=?,
                      categories=string_to_array(?,','),target_url=?,qr_code_url=?,sort_order=?,enabled=?,version=version+1 WHERE id=? AND version=?
                    """,title.strip(),summary.strip(),level,difficulty,format,delivery,joined,target,image,sort,enabled,id,version)!=1)
                throw invalid("课程已由其他管理员更新，请刷新后重试");
            audit.record(actor.getName(),"SAVE_VILLAGE_COURSE","village_course",id,"enabled="+enabled,request);
            flash.addFlashAttribute("message","课程已保存");
        }catch(IllegalArgumentException ex){flash.addFlashAttribute("error",ex.getMessage());}
        return "redirect:/village-courses";
    }

    @PostMapping("/site-config/work-category")
    @Transactional
    public String classify(@RequestParam long postId,@RequestParam String category,Principal actor,HttpServletRequest request,RedirectAttributes flash) {
        if(!category.isEmpty()&&!CATEGORIES.contains(category))throw invalid("作品分类无效");
        int n=db.update("""
                UPDATE public.alumni_post SET work_category=nullif(?,'') WHERE id=? AND status='APPROVED'
                  AND contest_activity_id IS NULL AND (content_type IN ('AI_TOOL','EXTERNAL_URL')
                    OR (content_type='AI_SKILL' AND work_category='SKILL_CASE'))
                """,category,postId);
        if(n>0)audit.record(actor.getName(),"CLASSIFY_PUBLIC_WORK","post",postId,category,request);
        flash.addFlashAttribute(n>0?"message":"error",n>0?"作品分类已保存":"找不到可分类的公开作品");
        return "redirect:/site-config";
    }
}
