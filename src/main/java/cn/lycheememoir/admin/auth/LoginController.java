package cn.lycheememoir.admin.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class LoginController {

    private final AdminAuthService authService;

    public LoginController(AdminAuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/login")
    public String login(Model model) {
        model.addAttribute("pageTitle", "管理员登录");
        return "login";
    }

    @PostMapping("/login/send-code")
    public String sendCode(
            @RequestParam String username,
            @RequestParam String phone,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes
    ) {
        try {
            authService.sendCode(username, phone, request);
            redirectAttributes.addFlashAttribute("message", "验证码已发送");
            redirectAttributes.addFlashAttribute("inputUsername", trim(username));
            redirectAttributes.addFlashAttribute("inputPhone", trim(phone));
        } catch (RuntimeException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
            redirectAttributes.addFlashAttribute("inputUsername", trim(username));
            redirectAttributes.addFlashAttribute("inputPhone", trim(phone));
        }
        return "redirect:/login";
    }

    @PostMapping("/login/verify")
    public String verify(
            @RequestParam String username,
            @RequestParam String phone,
            @RequestParam String code,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes
    ) {
        try {
            authService.verifyCode(username, phone, code, request);
            var authentication = new UsernamePasswordAuthenticationToken(
                    trim(phone),
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
            SecurityContextHolder.getContext().setAuthentication(authentication);
            request.getSession(true).setAttribute(
                    HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                    SecurityContextHolder.getContext());
            return "redirect:/dashboard";
        } catch (RuntimeException ex) {
            redirectAttributes.addFlashAttribute("error", ex.getMessage());
            redirectAttributes.addFlashAttribute("inputUsername", trim(username));
            redirectAttributes.addFlashAttribute("inputPhone", trim(phone));
            return "redirect:/login";
        }
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
