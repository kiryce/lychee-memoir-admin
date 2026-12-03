package cn.lycheememoir.admin.controller;

import cn.lycheememoir.admin.service.AdminAuditService;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriUtils;

@Controller
public class ContestOperationsController {
    private final JdbcTemplate jdbc;
    private final AdminAuditService audit;
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    public ContestOperationsController(JdbcTemplate jdbc, AdminAuditService audit) { this.jdbc=jdbc; this.audit=audit; }

    @PostMapping("/activities/{id}/schedule")
    @Transactional
    public String schedule(@PathVariable long id, @RequestParam LocalDateTime cutoff, @RequestParam LocalDateTime reveal,
            @RequestParam LocalDateTime closes, @RequestParam int votes, @RequestParam(defaultValue="false") boolean selfVote,
            Principal actor, HttpServletRequest request, RedirectAttributes flash) {
        if (cutoff.isAfter(reveal) || !closes.isAfter(reveal) || votes<1 || votes>100) {
            flash.addFlashAttribute("error","截稿不得晚于公开，投票截止须晚于公开。票额范围为 1 至 100");
        } else {
            int n=jdbc.update("""
                    UPDATE public.activity_config SET submission_deadline=?,public_reveal_at=?,voting_deadline=?,
                      max_votes_per_user=?,max_votes_per_submission=1,allow_self_vote=?,updated_at=now()
                    WHERE id=? AND NOT is_publicly_revealed AND (submission_deadline IS NULL OR submission_deadline>clock_timestamp())
                    """,cutoff.atZone(BEIJING).toOffsetDateTime(),reveal.atZone(BEIJING).toOffsetDateTime(),
                    closes.atZone(BEIJING).toOffsetDateTime(),votes,selfVote,id);
            if(n==1) audit.record(actor.getName(),"UPDATE_ACTIVITY_SCHEDULE","activity_config",id,cutoff+" / "+reveal+" / "+closes,request);
            flash.addFlashAttribute(n==1?"message":"error", n==1?"活动时间已保存":"活动已截稿或公开");
        }
        return "redirect:/activities/"+id;
    }

    @PostMapping("/activities/{id}/reveal")
    @Transactional
    public String reveal(@PathVariable long id,Principal actor,HttpServletRequest request,RedirectAttributes flash) {
        int n=jdbc.update("""
                UPDATE public.activity_config SET is_publicly_revealed=true,registration_enabled=false,submission_enabled=false,
                    voting_enabled=true,stage='REVIEW_VOTING',stage_label='作品已公开',updated_at=now()
                WHERE id=? AND NOT is_publicly_revealed AND submission_deadline<=clock_timestamp()
                    AND public_reveal_at IS NOT NULL AND voting_deadline>clock_timestamp()
                """,id);
        if(n==1) audit.record(actor.getName(),"REVEAL_ACTIVITY","activity_config",id,"公开已通过的参赛条目",request);
        flash.addFlashAttribute(n==1?"message":"error",n==1?"本场已公开并开启投票":"未到截稿时间、已经公开或投票已结束");
        return "redirect:/activities/"+id;
    }

    private static final String VERSION = """
            FROM public.activity_submission s JOIN public.ai_tool_publication t ON s.post_id=t.post_id
                JOIN public.ai_tool_publication_version v ON v.id=t.active_version_id
            """;

    @GetMapping("/contest-preview/{id}")
    public ResponseEntity<?> preview(@PathVariable long id,HttpServletRequest request) {
        var paths=jdbc.queryForList("SELECT v.entry_path "+VERSION+" WHERE s.id=? AND s.managed",String.class,id);
        if(paths.isEmpty()) return ResponseEntity.notFound().build();
        var url=request.getContextPath()+"/contest-preview/"+id+"/files/"+UriUtils.encodePath(paths.get(0), StandardCharsets.UTF_8);
        return ResponseEntity.status(302).header(HttpHeaders.LOCATION,url).cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/contest-preview/{id}/files/{*path}")
    public ResponseEntity<?> asset(@PathVariable long id,@PathVariable String path) {
        var assets=jdbc.query("SELECT a.content_type,a.text_content,a.private_content "+VERSION+"""
                 JOIN public.ai_tool_asset a ON a.version_id=v.id WHERE s.id=? AND s.managed AND a.path=?
                """,(rs,row)->{
                    byte[] bytes=rs.getBytes("private_content");
                    if(bytes==null) bytes=rs.getString("text_content").getBytes(StandardCharsets.UTF_8);
                    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff")
                        .header("Referrer-Policy","no-referrer")
                        .header("Content-Security-Policy","sandbox allow-scripts; default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; font-src 'self'; media-src 'self'; form-action 'none'; base-uri 'none'")
                        .contentType(MediaType.parseMediaType(rs.getString("content_type"))).body(bytes);
                },id,path.startsWith("/")?path.substring(1):path);
        return assets.isEmpty()?ResponseEntity.notFound().build():assets.get(0);
    }
}
