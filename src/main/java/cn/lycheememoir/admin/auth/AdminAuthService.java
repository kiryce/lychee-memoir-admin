package cn.lycheememoir.admin.auth;

import cn.lycheememoir.admin.config.AdminProperties;
import cn.lycheememoir.admin.service.AdminAuditService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

@Service
public class AdminAuthService {

    private final AdminProperties properties;
    private final AdminAuditService auditService;
    private final Map<String, CodeState> codeStates = new ConcurrentHashMap<>();
    private final Map<String, DailyCounter> dailyCounters = new ConcurrentHashMap<>();

    public AdminAuthService(AdminProperties properties, AliyunSmsService smsService, AdminAuditService auditService) {
        this.properties = properties;
        this.auditService = auditService;
    }

    public void sendCode(String username, String phone, HttpServletRequest request) {
        validateUsername(username, phone, "LOGIN_CODE_DENIED", request);
        String normalized = normalizePhone(phone);
        if (!properties.auth().isAllowed(normalized)) {
            auditService.record(null, normalized, "LOGIN_CODE_DENIED", "admin_session", null, "not_allowed", request);
            throw new IllegalArgumentException("该手机号不是管理员手机号");
        }
        CodeState current = codeStates.get(normalized);
        Instant now = Instant.now();
        if (current != null && current.lockedUntil != null && current.lockedUntil.isAfter(now)) {
            throw new IllegalArgumentException("验证码错误次数过多，请稍后再试");
        }
        if (current != null && current.sentAt.plus(properties.auth().cooldown()).isAfter(now)) {
            throw new IllegalArgumentException("发送太频繁，请稍后再试");
        }
        DailyCounter counter = dailyCounters.compute(normalized, (key, value) -> {
            LocalDate today = LocalDate.now();
            if (value == null || !value.date.equals(today)) {
                return new DailyCounter(today, 1);
            }
            return new DailyCounter(today, value.count + 1);
        });
        if (counter.count > properties.auth().maxPhonePerDay()) {
            throw new IllegalArgumentException("今日验证码发送次数已达上限");
        }

        String code = currentTimeCode();
        codeStates.put(normalized, new CodeState(code, now, now.plus(properties.auth().codeTtl()), 0, null));
        auditService.record(null, normalized, "LOGIN_CODE_SENT", "admin_session", null, "local_time_code", request);
    }

    public void verifyCode(String username, String phone, String code, HttpServletRequest request) {
        validateUsername(username, phone, "LOGIN_DENIED", request);
        String normalized = normalizePhone(phone);
        if (!properties.auth().isAllowed(normalized)) {
            auditService.record(null, normalized, "LOGIN_DENIED", "admin_session", null, "not_allowed", request);
            throw new IllegalArgumentException("该手机号不是管理员手机号");
        }
        CodeState state = codeStates.get(normalized);
        Instant now = Instant.now();
        if (state == null || state.expiresAt.isBefore(now)) {
            auditService.record(null, normalized, "LOGIN_FAILED", "admin_session", null, "expired", request);
            throw new IllegalArgumentException("验证码已过期，请重新获取");
        }
        if (state.lockedUntil != null && state.lockedUntil.isAfter(now)) {
            throw new IllegalArgumentException("验证码错误次数过多，请稍后再试");
        }
        if (!state.code.equals(code == null ? "" : code.trim())) {
            int attempts = state.verifyAttempts + 1;
            Instant lockedUntil = attempts >= properties.auth().maxVerifyAttempts()
                    ? now.plus(properties.auth().lockDuration())
                    : null;
            codeStates.put(normalized, new CodeState(state.code, state.sentAt, state.expiresAt, attempts, lockedUntil));
            auditService.record(null, normalized, "LOGIN_FAILED", "admin_session", null, "bad_code", request);
            throw new IllegalArgumentException("验证码错误");
        }
        codeStates.remove(normalized);
        auditService.record(null, normalized, "LOGIN_SUCCESS", "admin_session", null, null, request);
    }

    public String loginUsername() {
        return properties.auth().loginUsername();
    }

    public String loginPhone() {
        return properties.auth().primaryPhone();
    }

    private void validateUsername(String username, String phone, String action, HttpServletRequest request) {
        String expected = properties.auth().loginUsername();
        String actual = username == null ? "" : username.trim();
        if (!expected.equals(actual)) {
            auditService.record(null, normalizePhoneOrBlank(phone), action, "admin_session", null, "bad_username", request);
            throw new IllegalArgumentException("管理员账号不正确");
        }
    }

    private String currentTimeCode() {
        return LocalTime.now().format(DateTimeFormatter.ofPattern("HHmm"));
    }

    private String normalizePhone(String phone) {
        String normalized = phone == null ? "" : phone.trim();
        if (!normalized.matches("^1\\d{10}$")) {
            throw new IllegalArgumentException("请输入正确的手机号");
        }
        return normalized;
    }

    private String normalizePhoneOrBlank(String phone) {
        String normalized = phone == null ? "" : phone.trim();
        return normalized.matches("^1\\d{10}$") ? normalized : "";
    }

    private record CodeState(String code, Instant sentAt, Instant expiresAt, int verifyAttempts, Instant lockedUntil) {
    }

    private record DailyCounter(LocalDate date, int count) {
    }
}
