package cn.lycheememoir.admin.service;

import jakarta.servlet.http.HttpServletRequest;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AdminAuditService {

    private static final Logger log = LoggerFactory.getLogger(AdminAuditService.class);

    private final JdbcTemplate jdbcTemplate;

    public AdminAuditService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void record(String actorPhone, String action, String targetType, Long targetId, String detail, HttpServletRequest request) {
        record(null, actorPhone, action, targetType, targetId, detail, request);
    }

    public void record(Long actorUserId, String actorPhone, String action, String targetType, Long targetId, String detail, HttpServletRequest request) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO public.admin_audit_log
                    (actor_user_id, actor_phone, action, target_type, target_id, detail, ip_address, user_agent, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    actorUserId,
                    actorPhone,
                    action,
                    targetType,
                    targetId,
                    detail,
                    clientIp(request),
                    request == null ? null : request.getHeader("User-Agent"),
                    Timestamp.valueOf(LocalDateTime.now()));
        } catch (RuntimeException ex) {
            log.warn("Failed to write admin audit log. action={}, actor={}, targetType={}, targetId={}, error={}",
                    action, actorPhone, targetType, targetId, ex.getMessage());
        }
    }

    private String clientIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        return realIp == null || realIp.isBlank() ? request.getRemoteAddr() : realIp.trim();
    }
}
